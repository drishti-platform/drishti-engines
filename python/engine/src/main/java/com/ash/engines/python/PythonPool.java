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
import com.ash.engine.EngineException;
import com.ash.engine.RequestClass;
import com.ash.engine.Worker;
import com.ash.engine.Workers;
import com.ash.engines.python.PoolException.Code;
import com.ash.engine.text.Canonical;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One pool of the python engine: a {@link Worker} (the host's supervised set of worker processes, engine API 0.1.2) and the few rules that are
 * the engine's own. It starts no process, makes no thread and reads no property: the supervisor starts, watches, restarts, queues (interactive
 * before event before batch, batch at most its share) and kills; the pool says what a call means.
 *
 * <ul>
 *   <li><b>The engine's rules:</b> the engines it serves (a request names one), the time budget of the request's class, one person's
 *       requests running at once ({@code max-inflight-per-user}: a request over it waits to its deadline, then {@code ENG-5001}), the body of the
 *       call and the reading of its answer. Round robin among waiting people is not kept: the supervisor's set knows no user.</li>
 *   <li><b>Failure:</b> a worker that exits mid-call is {@code ENG-7001} with a retry time, a late or cancelled call {@code ENG-5011} and
 *       {@code ENG-5010}, an answer that breaks the wire {@code ENG-7002}: all the supervisor's, passed on with their own codes.</li>
 *   <li><b>Off:</b> a pool the host cannot offer (strict where it is Linux only, no Python) is a pool with its sentence; a request to it is
 *       {@code ENG-7004} in those words. One pool off never turns another off.</li>
 * </ul>
 */
public final class PythonPool implements AutoCloseable {

    /** What Admin shows. */
    public record Stats(int workers, int busy, int idle, int waiting, long served, int restarts) {}

    private final String name;
    private final PoolSettings settings;
    private final Worker worker;
    private final String off;
    private final Clock clock;
    private final Path scratchRoot;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition freed = lock.newCondition();
    private final Map<String, Integer> running = new HashMap<>();
    private volatile boolean closed;
    private volatile boolean suspended;

    private PythonPool(Clock clock, String name, PoolSettings settings, Worker worker, String off, Path scratchRoot) {
        this.clock = clock;
        this.name = name;
        this.settings = settings;
        this.worker = worker;
        this.off = off;
        this.scratchRoot = scratchRoot;
    }

    /**
     * Makes pool {@code name} on the host's seam: resolved against {@code workers.offers()}, then started (a set of 0 to {@code max}
     * processes; nothing runs until its first call unless {@code workers-min} says). A pool the host cannot offer, or whose worker the seam
     * refuses, is returned off, with the sentence. A second set of the same name ({@code ENG-5020}) is thrown.
     *
     * @param clock the engine context's clock: the one clock the pool's deadlines read
     * @param scratchRoot where the requests' scratch folders are made (under the engine's work folder)
     * @param codePath the worker package (and any folder of worker engines), relative to the engine's work folder
     */
    public static PythonPool open(Clock clock, String name, PoolSettings settings, Workers workers, Path scratchRoot, List<String> codePath)
            throws EngineException {
        PoolSettings.Plan plan = settings.resolve(name, workers.offers());
        if (plan.isOff()) {
            return new PythonPool(clock, name, settings, null, plan.off(), scratchRoot);
        }
        try {
            return new PythonPool(clock, name, settings, workers.start(settings.spec(name, plan, codePath)), null, scratchRoot);
        } catch (EngineException e) {
            if ("ENG-5020".equals(e.code())) {
                throw e;                                                  // a second set of the same name: loud, never an off pool
            }
            return new PythonPool(clock, name, settings, null, "pool " + name + " is off on this node: " + e.getMessage(), scratchRoot);
        } catch (IllegalArgumentException e) {
            return new PythonPool(clock, name, settings, null, "pool " + name + " is off on this node: " + e.getMessage(), scratchRoot);
        }
    }

    /** A pool that is off, for the sentence (the host could not offer it). */
    public static PythonPool off(String name, PoolSettings settings, String words, Path scratchRoot) {
        return new PythonPool(null, name, settings, null, words, scratchRoot);
    }

    public String name() {
        return name;
    }

    public PoolSettings settings() {
        return settings;
    }

    public Path scratchRoot() {
        return scratchRoot;
    }

    /** The sentence of why this pool does not run on this node, or null when it does. */
    public String offWords() {
        return off;
    }

    /** The set's state as Admin shows it: {@code running}, {@code restarting}, {@code failed} (with its words), {@code stopped}, or {@code off}. */
    public Worker.Status status() {
        return worker == null ? new Worker.Status("off", off, 0, 0, 0, 0, null, 0) : worker.status();
    }

    /**
     * Runs one request and waits for its result. Waits behind other requests in the supervisor's order; throws {@link EngineException} for
     * every failure (the person's cap, timeout, cancelled, crashed, limit, the code's own refusal, a worker that could not start).
     */
    public PoolResult submit(PoolRequest r) throws EngineException {
        if (off != null) {
            throw new EngineException("ENG-7004", EngineException.Kind.UNAVAILABLE, off, Map.of("request", r.id()), null);
        }
        if (closed) {
            throw new PoolException(Code.OFF, "the python pool " + name + " is not running").forRequest(r.id()).toEngine();
        }
        if (suspended) {
            throw new PoolException(Code.UNAVAILABLE, "the python engine is suspended: it takes no new work until it is resumed").forRequest(r.id()).toEngine();
        }
        if (!settings.engines().contains(r.engine())) {
            throw new PoolException(Code.REFUSED, "this pool has no engine " + r.engine() + " (engines: " + settings.engines() + ")").forRequest(r.id()).toEngine();
        }
        Duration budget = settings.budget(r.cls() == RequestClass.BATCH);
        // The host's request deadline is a point on the host's own clock and is the one the supervisor holds the call to; the pool's budget is
        // counted on the engine context's clock, so it applies when the request names no deadline (a context clock that is not the host's
        // wall clock, as the kit's fixed one, would put a budget-made deadline in the past).
        Instant deadline = deadlineFor(r.deadline(), clock, budget);
        RequestControl control = new RequestControl(clock, deadline, r);
        admit(r, control);
        try {
            byte[] answer = worker.call(r.id(), r.kind(), Canonical.json(message(r)).getBytes(StandardCharsets.UTF_8), r.cls(), control);
            return PoolResult.of(Json.object(new String(answer, StandardCharsets.UTF_8)));
        } catch (EngineException e) {
            throw typed(e);
        } catch (IllegalArgumentException e) {
            throw new PoolException(Code.INVALID, "the worker's answer is not a result: " + e.getMessage()).forRequest(r.id()).toEngine();
        } finally {
            leave(r.user());
        }
    }

    /**
     * The deadline a request runs to: its own when it names one, else the pool's budget from now. A host's control always carries a deadline
     * object, {@link Instant#MAX} for "none", so none means null or MAX. A request's own deadline replaces the budget (it is not the earlier
     * of the two: the two may be on different clocks). On a fixed clock (the kit's: time never passes, and its instant is not the supervisor's
     * wall clock, so a deadline made from it would already be past) no budget can be counted and the request stays as it came.
     */
    static Instant deadlineFor(Instant requested, Clock clock, Duration budget) {
        boolean none = requested == null || Instant.MAX.equals(requested);
        if (!none) {
            return requested;
        }
        boolean fixed = clock.equals(Clock.fixed(clock.instant(), clock.getZone()));
        return fixed ? (requested == null ? Instant.MAX : requested) : clock.instant().plus(budget);
    }

    /** One person's requests running at once: over the cap a request waits to its deadline, then ENG-5001. */
    private void admit(PoolRequest r, RequestControl control) throws EngineException {
        lock.lock();
        try {
            while (running.getOrDefault(r.user(), 0) >= settings.maxInflightPerUser()) {
                if (control.cancelled()) {
                    throw new PoolException(Code.CANCELLED, "the request was cancelled before it ran", r.id(), null).toEngine();
                }
                if (clock.instant().isAfter(control.deadline())) {
                    throw new PoolException(Code.BUSY, "the python pool " + name + " is running as many of this person's requests as it allows ("
                            + settings.maxInflightPerUser() + "); ask again shortly", r.id(), null).toEngine();
                }
                try {
                    freed.await(50, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    // an interrupt is the request's cancellation: it ends here as ENG-5010 (the engine holds no thread of its own to restore it on)
                    throw new PoolException(Code.CANCELLED, "interrupted", r.id(), e).toEngine();
                }
            }
            running.merge(r.user(), 1, Integer::sum);
        } finally {
            lock.unlock();
        }
    }

    private void leave(String user) {
        lock.lock();
        try {
            running.computeIfPresent(user, (u, n) -> n <= 1 ? null : n - 1);
            freed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /** The supervisor's codes keep their meaning; the worker's own codes are given their kind (a refusal, a limit). */
    private static EngineException typed(EngineException e) {
        EngineException.Kind kind = switch (e.code()) {
            case Codes.ENGINE_REFUSED -> EngineException.Kind.REFUSED;
            case Codes.LIMIT -> EngineException.Kind.LIMIT;
            default -> e.kind();
        };
        return kind == e.kind() ? e : new EngineException(e.code(), kind, e.getMessage(), e.detail(), e);
    }

    /** The call's body: the request as the worker reads it. */
    private Map<String, Object> message(PoolRequest r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id());
        m.put("engine", r.engine());
        m.put("kind", r.kind());
        m.put("params", r.params());
        m.put("user", r.user());
        m.put("roles", r.roles());
        m.put("viewSignature", r.viewSignature());
        m.put("cls", r.cls().name().toLowerCase());
        m.put("seed", r.seed());
        m.put("scratch", r.scratch().dir().toString());
        m.put("inputs", r.inputs());
        if (r.cpuSeconds() > 0) {
            m.put("cpuSeconds", settings.cpuSeconds() > 0 ? Math.min(r.cpuSeconds(), settings.cpuSeconds()) : r.cpuSeconds());
        }
        return m;
    }

    public Stats stats() {
        Worker.Status s = status();
        return new Stats(s.processes(), s.busy(), Math.max(0, s.processes() - s.busy()), s.waiting(), s.calls(), (int) Math.min(Integer.MAX_VALUE, s.exits()));
    }

    /** Words for the host's administrator: how many workers, how many busy, how many waiting. */
    public List<String> notes() {
        if (off != null) {
            return List.of("python pool " + name + ": off: " + off);
        }
        Stats s = stats();
        Worker.Status st = status();
        return List.of("python pool " + name + ": " + st.state() + ", " + s.workers() + " workers (" + s.busy() + " busy, " + s.idle() + " idle), "
                + s.waiting() + " waiting, " + s.served() + " served, isolation " + settings.isolation() + ", mode " + settings.mode().name().toLowerCase()
                + (st.words() == null || st.words().isBlank() ? "" : "; " + st.words()));
    }

    /** Stops taking new work; requests in flight finish, workers stay up (resume is then cheap). */
    public void suspend() {
        suspended = true;
    }

    /** Takes work again; the workers were kept, so nothing starts. */
    public void resume() {
        suspended = false;
    }

    public boolean suspended() {
        return suspended;
    }

    /** True when the pool is on and its set has not failed or stopped. */
    public boolean running() {
        return off == null && !closed && worker != null && !worker.status().failed() && !"stopped".equals(worker.status().state());
    }

    @Override
    public void close() {
        closed = true;
        if (worker != null) {
            worker.close();
        }
    }

    /** The control a call to the worker is made with: the request's own cancel, and its own deadline, else the pool's budget (see {@link PythonPool#deadlineFor}). */
    private static final class RequestControl implements Control {
        private final Clock clock;
        private final Instant deadline;
        private final PoolRequest request;

        RequestControl(Clock clock, Instant deadline, PoolRequest request) {
            this.clock = clock;
            this.deadline = deadline;
            this.request = request;
        }

        @Override
        public boolean cancelled() {
            return request.cancelled().getAsBoolean();
        }

        @Override
        public void check() throws EngineException {
            if (cancelled()) {
                throw new EngineException("ENG-5010", EngineException.Kind.CANCELLED, "the request was cancelled");
            }
            if (clock.instant().isAfter(deadline)) {
                throw new EngineException("ENG-5011", EngineException.Kind.TIMED_OUT, "the request passed its time budget");
            }
        }

        @Override
        public Instant deadline() {
            return deadline;
        }

        @Override
        public void progress(double fraction, String words) {
            // the seam relays no progress frame: nothing to say
        }

        @Override
        public void interim(com.ash.engine.Answer answer) {
            // the python engine gives no interim answer
        }
    }
}
