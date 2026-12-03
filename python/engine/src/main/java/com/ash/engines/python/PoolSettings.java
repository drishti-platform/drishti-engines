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

import com.ash.engine.Options;
import com.ash.engine.WorkerSpec;
import com.ash.engine.Workers;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One pool's settings: the descriptor's options of the {@code python} engine (the unnamed pool, {@code default}) or one entry of its
 * {@code pools} document (a named pool). A plain value: it reads no system property, asks no operating system and knows no interpreter;
 * {@code auto} and the defaults are resolved against what the host offers ({@link #resolve}), and a pool the host cannot offer is a pool
 * state {@code off} with its sentence, never an exception.
 *
 * @param workersMin workers kept warm
 * @param workersMax the most workers on this node: configuration only, no limit in the code
 * @param memoryBytes address space per request (0: none)
 * @param cpuSeconds CPU time per request (0: none)
 * @param recycleAfter requests after which a worker is replaced (0: 200, or 50 in warm mode)
 * @param batchShare the share of the workers batch requests may hold at once
 * @param idleStop a worker idle this long is stopped (down to workersMin)
 * @param mode how a worker isolates one request from the next
 * @param isolation {@code standard} or {@code strict} (no network and kernel-held files; Linux only); the default is {@code standard}
 * @param timeout an interactive or event request's wall-time budget
 * @param timeoutBatch a batch request's wall-time budget
 * @param startTimeout how long a worker may take to say ready
 * @param maxInflightPerUser one person's requests running at once; one over it waits (to its deadline, then {@code ENG-5001})
 * @param maxResultBytes the largest result a worker may hand back
 * @param maxInputRows the most rows of one frame handed to code
 * @param maxRows the most rows a transform may return
 * @param maxGroups the most groups a measure may return
 * @param packages the allow-list of packages approved code may import (besides the safe standard library)
 * @param engines the worker engines the pool serves ({@code module:Class} each); empty: the python engine's own
 */
public record PoolSettings(int workersMin, int workersMax, long memoryBytes, int cpuSeconds, int recycleAfter, double batchShare, Duration idleStop,
        Mode mode, String isolation, Duration timeout, Duration timeoutBatch, Duration startTimeout, int maxInflightPerUser, long maxResultBytes,
        int maxInputRows, int maxRows, int maxGroups, List<String> packages, List<String> engines) {

    /** How a worker isolates one request from the next. */
    public enum Mode {
        AUTO, FORK, WARM
    }

    /** The module:Class of the python engine's own worker engine. */
    public static final String PYTHON_ENGINE = "engine_python.engine:PythonEngine";

    /** The keys of a pool's entry in the {@code pools} document; any other key is refused in words. */
    static final Set<String> POOL_KEYS = Set.of("workers", "workers-min", "workers-max", "memory-mb", "cpu-seconds", "recycle-after", "batch-share", "idle-stop-seconds", "mode",
            "isolation", "timeout-seconds", "timeout-batch-seconds", "start-timeout-seconds", "max-inflight-per-user", "max-result-mb", "max-input-rows",
            "max-rows", "max-groups", "packages", "engines");

    /** How a pool runs on a host, or why it does not: what {@link #resolve} answers. */
    public record Plan(String mode, String isolation, String off) {
        /** True when the pool does not run on this host: {@link #off} says why. */
        public boolean isOff() {
            return off != null;
        }
    }

    public PoolSettings {
        if (workersMax < 1 || workersMin < 0 || workersMin > workersMax) {
            throw new IllegalArgumentException("workers: min " + workersMin + ", max " + workersMax + " (0 <= min <= max, max >= 1)");
        }
        mode = mode == null ? Mode.AUTO : mode;
        if (batchShare < 0 || batchShare > 1) {
            throw new IllegalArgumentException("batch-share is between 0 and 1, not " + batchShare);
        }
        isolation = isolation == null || isolation.isBlank() ? "standard" : isolation;
        if (!"standard".equals(isolation) && !"strict".equals(isolation)) {
            throw new IllegalArgumentException("isolation is standard or strict, not '" + isolation + "'");
        }
        packages = List.copyOf(packages == null ? List.of() : packages);
        engines = List.copyOf(engines == null || engines.isEmpty() ? List.of(PYTHON_ENGINE) : engines);
        for (String e : engines) {
            if (!e.matches("[A-Za-z_][A-Za-z0-9_.]*:[A-Za-z_][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("'" + e + "' is not module:Class");
            }
        }
    }

    /** The shipped defaults of the unnamed pool: standard isolation (a pool that needs strict says so). */
    public static PoolSettings defaults() {
        return new PoolSettings(0, 4, 6L << 30, 120, 0, 0.5, Duration.ofMinutes(5), Mode.AUTO, "standard", Duration.ofSeconds(60),
                Duration.ofMinutes(10), Duration.ofSeconds(60), 4, 256L << 20, 50_000, 100_000, 5_000,
                List.of("numpy", "pandas", "pyarrow", "scipy", "polars"), List.of());
    }

    /** The unnamed pool's settings from the descriptor's options (defaults already filled by the host). */
    public static PoolSettings of(Options o) {
        List<String> packages = o.all().get("packages") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
        return new PoolSettings((int) o.integer("workers-min"), (int) o.integer("workers-max"), o.integer("memory-mb") << 20,
                (int) o.integer("cpu-seconds"), (int) o.integer("recycle-after"), o.number("batch-share"),
                Duration.ofSeconds(o.integer("idle-stop-seconds")), Mode.valueOf(o.text("mode").toUpperCase(Locale.ROOT)), o.text("isolation"),
                Duration.ofSeconds(o.integer("timeout-seconds")), Duration.ofSeconds(o.integer("timeout-batch-seconds")),
                Duration.ofSeconds(o.integer("start-timeout-seconds")), (int) o.integer("max-inflight-per-user"),
                o.integer("max-result-mb") << 20, (int) o.integer("max-input-rows"), (int) o.integer("max-rows"), (int) o.integer("max-groups"), packages,
                List.of());
    }

    /**
     * The named pools of the {@code pools} document: each entry starts from {@code base} and changes the keys it names. An unknown key, a
     * name that is not lower case, digits and dashes, or a value of the wrong kind is refused in words ({@link IllegalArgumentException}),
     * never replaced by a default.
     */
    public static Map<String, PoolSettings> pools(Object document, PoolSettings base) {
        Map<String, PoolSettings> out = new LinkedHashMap<>();
        if (document == null) {
            return out;
        }
        Map<Object, Object> all = new LinkedHashMap<>();
        if (document instanceof List<?> records) {                       // the option: one record a pool, its name in the field name
            for (Object r : records) {
                if (!(r instanceof Map<?, ?> rec) || rec.get("name") == null) {
                    throw new IllegalArgumentException("each pool of pools names itself (name) and lists its settings");
                }
                Map<Object, Object> rest = new LinkedHashMap<>(rec);
                rest.remove("name");
                rest.values().removeIf(java.util.Objects::isNull);
                if (all.put(String.valueOf(rec.get("name")), rest) != null) {
                    throw new IllegalArgumentException("pool " + rec.get("name") + " is named twice");
                }
            }
        } else if (document instanceof Map<?, ?> named) {                // a host's own map (Drishti's compute.yaml): the same, by name
            all.putAll(named);
        } else {
            throw new IllegalArgumentException("pools is a list of pools (name and settings) or a map of pool name to its settings");
        }
        for (Map.Entry<?, ?> e : all.entrySet()) {
            String name = String.valueOf(e.getKey());
            if (!name.matches("[a-z0-9][a-z0-9-]{0,39}")) {
                throw new IllegalArgumentException("a pool's name is lower case, digits and dashes, at most 40: " + name);
            }
            if (name.equals("default")) {
                throw new IllegalArgumentException("the pool 'default' is the engine's own options; name another pool");
            }
            if (!(e.getValue() instanceof Map<?, ?> m)) {
                throw new IllegalArgumentException("pool " + name + " is a map of settings");
            }
            out.put(name, entry(name, m, base));
        }
        return out;
    }

    private static PoolSettings entry(String name, Map<?, ?> m, PoolSettings b) {
        for (Object k : m.keySet()) {
            if (!POOL_KEYS.contains(String.valueOf(k))) {
                throw new IllegalArgumentException("pool " + name + ": '" + k + "' is not a pool setting (known: " + new java.util.TreeSet<>(POOL_KEYS) + ")");
            }
        }
        try {
            int min = m.containsKey("workers-min") ? number(m.get("workers-min")).intValue() : b.workersMin();
            int max = m.containsKey("workers-max") ? number(m.get("workers-max")).intValue() : b.workersMax();
            if (m.get("workers") instanceof Map<?, ?> w) {
                for (Object k : w.keySet()) {
                    if (!"min".equals(k) && !"max".equals(k)) {
                        throw new IllegalArgumentException("workers has min and max, not '" + k + "'");
                    }
                }
                min = w.containsKey("min") ? number(w.get("min")).intValue() : min;
                max = w.containsKey("max") ? number(w.get("max")).intValue() : max;
            } else if (m.containsKey("workers")) {
                throw new IllegalArgumentException("workers is {min, max}");
            }
            return new PoolSettings(min, max,
                    m.containsKey("memory-mb") ? number(m.get("memory-mb")).longValue() << 20 : b.memoryBytes(),
                    m.containsKey("cpu-seconds") ? number(m.get("cpu-seconds")).intValue() : b.cpuSeconds(),
                    m.containsKey("recycle-after") ? number(m.get("recycle-after")).intValue() : b.recycleAfter(),
                    m.containsKey("batch-share") ? number(m.get("batch-share")).doubleValue() : b.batchShare(),
                    m.containsKey("idle-stop-seconds") ? Duration.ofSeconds(number(m.get("idle-stop-seconds")).longValue()) : b.idleStop(),
                    m.containsKey("mode") ? mode(m.get("mode")) : b.mode(),
                    m.containsKey("isolation") ? String.valueOf(m.get("isolation")) : "python".equals(name) ? "strict" : b.isolation(),
                    m.containsKey("timeout-seconds") ? Duration.ofSeconds(number(m.get("timeout-seconds")).longValue()) : b.timeout(),
                    m.containsKey("timeout-batch-seconds") ? Duration.ofSeconds(number(m.get("timeout-batch-seconds")).longValue()) : b.timeoutBatch(),
                    m.containsKey("start-timeout-seconds") ? Duration.ofSeconds(number(m.get("start-timeout-seconds")).longValue()) : b.startTimeout(),
                    m.containsKey("max-inflight-per-user") ? number(m.get("max-inflight-per-user")).intValue() : b.maxInflightPerUser(),
                    m.containsKey("max-result-mb") ? number(m.get("max-result-mb")).longValue() << 20 : b.maxResultBytes(),
                    m.containsKey("max-input-rows") ? number(m.get("max-input-rows")).intValue() : b.maxInputRows(),
                    m.containsKey("max-rows") ? number(m.get("max-rows")).intValue() : b.maxRows(),
                    m.containsKey("max-groups") ? number(m.get("max-groups")).intValue() : b.maxGroups(),
                    m.containsKey("packages") ? texts(m.get("packages")) : b.packages(),
                    m.containsKey("engines") ? texts(m.get("engines")) : List.of());
        } catch (IllegalArgumentException | ClassCastException e) {
            throw new IllegalArgumentException("pool " + name + ": " + e.getMessage());
        }
    }

    private static Number number(Object v) {
        if (v instanceof Number n) {
            return n;
        }
        throw new IllegalArgumentException("'" + v + "' is not a number");
    }

    private static Mode mode(Object v) {
        try {
            return Mode.valueOf(String.valueOf(v).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("mode is auto, fork or warm, not '" + v + "'");
        }
    }

    private static List<String> texts(Object v) {
        if (v instanceof List<?> l) {
            return l.stream().map(String::valueOf).toList();
        }
        throw new IllegalArgumentException("'" + v + "' is not a list");
    }

    /** The same settings, strict: the implicit pool of the code people write (the unnamed pool's sizes, never its weaker isolation). */
    static PoolSettings strictCopy(PoolSettings b) {
        return new PoolSettings(b.workersMin, b.workersMax, b.memoryBytes, b.cpuSeconds, b.recycleAfter, b.batchShare, b.idleStop, b.mode, "strict",
                b.timeout, b.timeoutBatch, b.startTimeout, b.maxInflightPerUser, b.maxResultBytes, b.maxInputRows, b.maxRows, b.maxGroups, b.packages,
                b.engines);
    }

    /** True when the workers run in the strict sandbox. */
    public boolean strict() {
        return "strict".equals(isolation);
    }

    /** The most batch requests that may run at once: the batch share of the workers, at least one. */
    public int batchSlots() {
        return Math.max(1, (int) Math.floor(workersMax * batchShare));
    }

    /** The wall-time budget of a request of class {@code batch} or not. */
    public Duration budget(boolean batch) {
        return batch ? timeoutBatch : timeout;
    }

    /**
     * How pool {@code name} runs on a host that offers {@code offers} ({@link Workers#offers()}), or why it does not: {@code auto} is fork
     * where the host offers it and warm where it does not; strict where the host does not offer it, strict with warm, fork where it is not
     * offered, and a host with no Python at all are each a plan that is off, with the sentence for the person who runs the node.
     */
    public Plan resolve(String name, Set<String> offers) {
        if (!offers.contains(Workers.PYTHON)) {
            return new Plan(null, isolation, "pool " + name + " is off on this node: the host found no Python interpreter it accepts "
                    + "(set the host's Python interpreter to a Python 3.10 or later)");
        }
        String m = switch (mode) {
            case FORK -> Workers.FORK;
            case WARM -> Workers.WARM;
            case AUTO -> offers.contains(Workers.FORK) ? Workers.FORK : Workers.WARM;
        };
        if (!offers.contains(m)) {
            return new Plan(null, isolation, "pool " + name + " is off on this node: the mode " + m + " is not available here");
        }
        if (strict() && !offers.contains(Workers.STRICT)) {
            return new Plan(m, isolation, "pool " + name + " is off on this node: the strict sandbox (no network, files held by the kernel) is Linux only; "
                    + "its standard pools run on");
        }
        if (strict() && Workers.WARM.equals(m)) {
            return new Plan(m, isolation, "pool " + name + " is off on this node: strict isolation needs a fresh child per request (mode fork), not warm");
        }
        return new Plan(m, isolation, null);
    }

    /**
     * The recycle count in force: the setting, or 200 when it is 0. A warm worker that serves the python engine is replaced after every call
     * (1), unless the pool says otherwise: the code people write runs under an audit hook that cannot be taken off and is for one request's
     * scratch folder, so the supervisor retires the process (the wire has no way for a worker to say so); other warm workers get 50.
     */
    int recycle(String resolvedMode) {
        if (recycleAfter > 0) {
            return recycleAfter;
        }
        if (Workers.WARM.equals(resolvedMode)) {
            return engines.contains(PYTHON_ENGINE) ? 1 : 50;
        }
        return 200;
    }

    /**
     * The worker set this pool is, as the supervisor starts it.
     *
     * @param name the pool's name (lower case, digits and dashes)
     * @param plan how it runs here (not off)
     * @param codePath the worker package (and any folder of worker engines), relative to the engine's work folder
     */
    WorkerSpec spec(String name, Plan plan, List<String> codePath) {
        return new WorkerSpec(name, WorkerSpec.Kind.PYTHON, "engine_python.worker", List.of("--engines", String.join(",", engines)), codePath,
                workersMin, workersMax, plan.mode(), plan.isolation(), memoryBytes, cpuSeconds, recycle(plan.mode()), idleStop, startTimeout,
                batchShare > 0 ? batchShare : 1.0 / workersMax);
    }
}
