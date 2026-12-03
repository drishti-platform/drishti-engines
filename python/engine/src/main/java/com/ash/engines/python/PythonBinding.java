/*
 * Drishti Engines · first-party engines by contract.
 *
 * Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>.
 * All rights reserved.
 *
 * PROPRIETARY AND CONFIDENTIAL.
 *
 * This file is the confidential and proprietary property of Ashutosh Sinha.
 * Unauthorised copying, use, modification, distribution or disclosure of this
 * file, via any medium, is strictly prohibited except with the express prior
 * written permission of the copyright holder.
 *
 * See the LICENSE file in the root of this repository for the full terms.
 */
package com.ash.engines.python;

import com.ash.engine.Control;
import com.ash.engine.Descriptor;
import com.ash.engine.EngineBase;
import com.ash.engine.EngineMeter;
import com.ash.engine.EngineContext;
import com.ash.engine.EngineException;
import com.ash.engine.TableFiles;
import com.ash.engine.EngineException.Kind;
import com.ash.engine.InputTable;
import com.ash.engine.Inputs;
import com.ash.engine.MemoryBudget;
import com.ash.engine.Missing;
import com.ash.engine.Session;
import com.ash.engine.Snapshot;
import com.ash.engine.Worker;
import com.ash.engine.Workers;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The process binding of the {@code python} engine (specification 14.1): the engine's Java class ({@link PythonEngine} registers it in the
 * JAR). It starts no process itself (a JAR's scan forbids it): it asks the host's worker seam ({@code EngineContext.workers()}) for one
 * supervised set of worker processes a pool (the unnamed {@code default} pool from the engine's options, and each named pool of the
 * {@code pools} document). The binding owns its pools and its sessions.
 *
 * <p>The lifecycle rules, the meter, the failure words and the health are {@link EngineBase}'s: a binding extends it through the
 * constructor that takes the descriptor (one class serves every engine written in Python, so the descriptor is handed in, not read
 * beside the class). The binding's own work is in the hooks.
 */
public class PythonBinding extends EngineBase {

    /** The pool that runs the code people write: strict where the host has it. Without it in {@code pools}, the unnamed pool serves them. */
    static final String PEOPLE = "python";
    /** The unnamed pool: the engine's own options. */
    static final String DEFAULT = "default";

    private final ClassLoader resources;
    private volatile Map<String, PoolSettings> settings = Map.of();
    private volatile Map<String, PythonPool> pools = Map.of();
    private volatile Path scratch;
    private volatile List<String> codePath = List.of();
    private volatile Workers workers = Workers.NONE;

    /**
     * @param resources the loader the engine JAR's worker package is read from
     * @param node the node's name in logs (unused by the pool: the supervisor names its processes)
     */
    PythonBinding(Descriptor descriptor, String node, ClassLoader resources) {
        super(descriptor);
        this.resources = resources;
    }

    /**
     * A binding on the host's worker seam: its pools are made at start from the engine's options (the unnamed pool, then the named {@code pools}),
     * in the instance's work folder, and stopped at close.
     *
     * @param resources the loader the engine JAR's worker package is read from
     */
    public static PythonBinding owning(Descriptor descriptor, String node, ClassLoader resources) {
        return new PythonBinding(descriptor, node, resources);
    }

    /** Lifecycle 1: the options are checked and the host's worker seam is held; a host without one refuses in words (the engine is off there). */
    @Override
    protected void onInit(EngineContext ctx) throws EngineException {
        Descriptor descriptor = descriptor();
        Workers w = ctx.workers();
        if (w.offers().isEmpty()) {
            throw new EngineException("ENG-7005", Kind.UNAVAILABLE, "this host starts no worker processes: the python engine cannot run here, "
                    + "and is off on this host");
        }
        if (ctx.tableFiles() == TableFiles.NONE) {
            throw new EngineException("ENG-7006", Kind.UNAVAILABLE, "this host writes no table files: the python engine hands frames to its workers "
                    + "as table files and takes results back the same way, so it cannot run here, and is off on this host");
        }
        Map<String, PoolSettings> all = new LinkedHashMap<>();
        try {
            PoolSettings base = PoolSettings.of(ctx.options());
            all.put(DEFAULT, base);
            all.putAll(PoolSettings.pools(ctx.options().all().get("pools"), base));
        } catch (IllegalArgumentException e) {
            throw new EngineException(Codes.REQUEST, Kind.REFUSED, "the options of " + descriptor.id() + " do not make a pool: " + e.getMessage());
        }
        this.workers = w;
        this.settings = Map.copyOf(all);
    }

    /** Lifecycle 2: the worker package is laid under the work folder and every pool is made (a pool the host cannot offer is off, in words). */
    @Override
    protected void onStart() throws EngineException {
        EngineContext ctx = context();
        Path work = ctx.workDir().toAbsolutePath().normalize();
        String codePath;
        try {
            Folders.privateFolder(work);
            Scratch.sweep(work.resolve("scratch"));
            codePath = work.relativize(Sdk.install(work.resolve("sdk"), resources)).toString().replace('\\', '/');
        } catch (java.io.IOException | RuntimeException e) {
            throw new EngineException("ENG-5020", Kind.UNAVAILABLE, "the python engine's worker package could not be laid under " + work + ": " + e.getMessage());
        }
        Map<String, PythonPool> made = new LinkedHashMap<>();
        for (Map.Entry<String, PoolSettings> e : settings.entrySet()) {
            made.put(e.getKey(), PythonPool.open(ctx.clock(), e.getKey(), e.getValue(), workers, work.resolve("scratch"), List.of(codePath)));
        }
        this.scratch = work.resolve("scratch");
        this.codePath = List.of(codePath);
        this.pools = made;
    }

    /** Lifecycle 3: no new work; requests in flight finish; workers stay. */
    @Override
    protected void onSuspend() {
        pools.values().forEach(PythonPool::suspend);
    }

    /** Lifecycle 4: cheap; the workers were kept. */
    @Override
    protected void onResume() {
        pools.values().forEach(PythonPool::resume);
    }

    /** Lifecycle 5: no worker process is left (the pools are closed and the extracted worker package removed). */
    @Override
    protected void onShutdown() {
        EngineContext ctx = context();
        Map<String, PythonPool> made = pools;
        pools = Map.of();
        made.values().forEach(PythonPool::close);
        if (ctx != null) {
            try {
                Folders.delete(ctx.workDir().resolve("sdk"));
            } catch (java.io.IOException e) {
                System.getLogger(PythonBinding.class.getName()).log(System.Logger.Level.WARNING, "the worker package could not be removed: {0}", e.getMessage());
            }
        }
    }

    /**
     * Why a running engine is impaired, from the pools' own states ({@code Worker.status()}): a set whose breaker opened or that is stopped, and
     * the pool the code people write runs in when the host cannot offer it. Another pool being off is in the notes, not in the health.
     */
    @Override
    protected List<String> healthReasons() {
        List<String> why = new ArrayList<>();
        PythonPool people = pools.get(PEOPLE);
        for (PythonPool p : pools.values()) {
            Worker.Status s = p.status();
            if (p.offWords() != null) {
                if (p == people) {
                    why.add(p.offWords());
                }
            } else if (s.failed() || Worker.Status.STOPPED.equals(s.state())) {
                why.add("worker pool " + p.name() + ": " + s.state() + (s.words() == null || s.words().isBlank() ? "" : " (" + s.words() + ")"));
            }
        }
        return why;
    }

    /**
     * The pool the code people write runs in: the configured {@code python} pool (strict unless its configuration says otherwise, explicitly), else
     * an implicit strict pool made on first use with the unnamed pool's sizes. Never the unnamed (standard) pool. Null before start.
     */
    synchronized PythonPool peoplePool() throws EngineException {
        Map<String, PythonPool> made = pools;
        PythonPool p = made.get(PEOPLE);
        if (p != null || scratch == null || settings.isEmpty()) {
            return p;
        }
        PoolSettings base = settings.get(DEFAULT);
        PoolSettings strict = PoolSettings.strictCopy(base);
        p = PythonPool.open(context().clock(), PEOPLE, strict, workers, scratch, codePath);
        Map<String, PythonPool> next = new LinkedHashMap<>(made);
        next.put(PEOPLE, p);
        pools = Map.copyOf(next);
        return p;
    }

    /** A named pool, or null (for tests and Admin). */
    PythonPool pool(String name) {
        return pools.get(name);
    }

    @Override
    public Session session(Snapshot snapshot, Inputs inputs, Control control) throws EngineException {
        requireServing();
        return open(context(), meter(), snapshot, inputs, control);
    }

    /** A session on the pool: the caller has checked that the engine is serving. */
    Session open(EngineContext context, EngineMeter meter, Snapshot snapshot, Inputs inputs, Control control) throws EngineException {
        PythonPool p = peoplePool();
        if (p == null) {
            throw new EngineException("ENG-5020", Kind.REFUSED, "the python engine has no pool; no session opens");
        }
        InputTable t = inputs.table("code");
        if (!t.present()) {
            return new PythonSession(context, descriptor(), p, snapshot, inputs, meter, null, List.of(), null);
        }
        List<String> lacking = new ArrayList<>();
        for (String c : ApprovedCode.REQUIRED) {
            if (!t.columns().contains(c)) {
                lacking.add(c);
            }
        }
        if (!lacking.isEmpty()) {
            return new PythonSession(context, descriptor(), p, snapshot, inputs, meter, null, lacking, null);
        }
        MemoryBudget.Reservation hold = context.memory().reserve(65_536 + 4_096L * Math.max(t.rows(), 0), "code");
        try {
            return new PythonSession(context, descriptor(), p, snapshot, inputs, meter, ApprovedCode.read(t, control), List.of(), hold);
        } catch (EngineException | RuntimeException e) {
            hold.close();
            throw e;
        }
    }

    @Override
    public List<String> notes() {
        List<String> notes = new ArrayList<>();
        pools.values().forEach(p -> notes.addAll(p.notes()));
        return notes.isEmpty() ? List.of("python pool: not started") : notes;
    }

    /** A missing input of the code table, in words (for hosts that show it before any ask). */
    static Missing missingCode(Snapshot snapshot, List<String> columns, List<String> outputs) {
        return new Missing("code", "platform/code-item@1", snapshot, columns, outputs);
    }

    /** The pool's time budget, for a host's own timers. */
    Duration budget() {
        PythonPool p = pools.get(PEOPLE);
        return p == null ? Duration.ZERO : p.settings().timeout();
    }
}
