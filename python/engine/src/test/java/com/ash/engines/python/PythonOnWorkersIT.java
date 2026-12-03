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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.ash.engine.EngineException;
import com.ash.engine.RequestClass;
import com.ash.engine.Workers;
import com.ash.engine.host.process.Supervisor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The pool on the host's worker seam (lane W2): a real {@link Supervisor} made by the test (the engine-host is a test dependency only)
 * starts real Python workers from the shipped worker package; the pool's cases of the old IT (echo, refusals, suspend and resume) and the
 * seam's own: a worker killed by its exact PID mid-call is {@code ENG-7001} with a retry time and the next call starts one, one person's
 * cap waits to the deadline then {@code ENG-5001}, and a pool the host cannot offer is off in words while another runs on. The interpreter is
 * the one in {@code DRISHTI_PYTHON} (else {@code python3}); where none is found the cases are skipped, in words.
 */
class PythonOnWorkersIT {

    private static final String SAMPLE = "engine_python.samples.vectors:VectorEngine";
    private static final String SLOW = "slow_engine:Slow";
    private static final String SLOW_PY = """
            import os
            import time

            from engine_python import Engine, Result


            class Slow(Engine):
                kinds = ("sleep", "who")
                version = "test"

                def compute(self, req, inputs, progress):
                    if req.kind == "sleep":
                        time.sleep(float(req.param("seconds", 1)))
                    return Result(rows=[{"user": req.user, "pid": os.getpid()}])
            """;

    @TempDir Path dir;
    Path work;
    Supervisor supervisor;
    PythonPool pool;

    private static String python() {
        String named = System.getenv("DRISHTI_PYTHON");
        return named == null || named.isBlank() ? "python3" : named;
    }

    private static boolean hasPyarrow(String python) {
        try {
            Process p = new ProcessBuilder(python, "-c", "import pyarrow").redirectErrorStream(true).start();
            p.getInputStream().readAllBytes();
            return p.waitFor() == 0;
        } catch (java.io.IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static PoolSettings settings(int max, int perUser) {
        return new PoolSettings(0, max, 0, 0, 0, 0.5, Duration.ofMinutes(1), PoolSettings.Mode.AUTO, "standard", Duration.ofSeconds(30),
                Duration.ofSeconds(30), Duration.ofSeconds(30), perUser, 1 << 20, 1000, 1000, 100, List.of(), List.of(SAMPLE, SLOW));
    }

    private Workers seam(Supervisor s) {
        return s.workersFor("python", work);
    }

    @BeforeEach
    void up() throws Exception {
        work = Files.createDirectories(dir.resolve("work"));
        supervisor = new Supervisor(dir.resolve("engines"), Supervisor.Os.current(), python());
        String why = supervisor.pythonVerdict();
        assumeTrue(why == null, "no Python for the workers: " + why);
        assumeTrue(hasPyarrow(python()), "the worker needs pyarrow and " + python() + " has none: install it yourself ('" + python() + " -m pip install pyarrow'); nothing is installed here");
        Path sdk = Sdk.install(work.resolve("sdk"), PythonPool.class.getClassLoader());
        Path extra = Files.createDirectories(work.resolve("extra"));
        Files.writeString(extra.resolve("slow_engine.py"), SLOW_PY);
        pool = PythonPool.open(java.time.Clock.systemUTC(), "default", settings(2, 4), seam(supervisor), work.resolve("scratch"),
                List.of(work.relativize(sdk).toString(), "extra"));
    }

    @AfterEach
    void down() {
        if (pool != null) {
            pool.close();
            pool.close();                                    // idempotent
        }
        if (supervisor != null) {
            supervisor.close();
        }
        Writable.tree(dir);
    }

    private PoolResult ask(PythonPool p, String engine, String kind, String user, Instant deadline, Map<String, Object> params) throws EngineException {
        try (Scratch sc = Scratch.create(p.scratchRoot(), "r" + System.nanoTime())) {
            return p.submit(new PoolRequest(sc.dir().getFileName().toString(), engine, kind, params, user, List.of(), "", RequestClass.INTERACTIVE, 0, sc,
                    Map.of(), deadline, () -> false, null, 0));
        }
    }

    private PoolResult ask(String engine, String kind, Map<String, Object> params) throws EngineException {
        return ask(pool, engine, kind, "u", null, params);
    }

    @Test
    void echoRoundTripsAndTheSupervisorCountsTheCall() throws Exception {
        PoolResult r = ask(SAMPLE, "echo", Map.of("k", "v"));
        assertThat(r.rows().get(0)).containsEntry("kind", "echo");
        assertThat(pool.stats().served()).isEqualTo(1);
        assertThat(pool.status().state()).isEqualTo("running");
    }

    @Test
    void anUnknownEngineAndAnUnknownKindAreRefusedInWords() {
        assertThatThrownBy(() -> ask("no.such:Engine", "echo", Map.of())).isInstanceOf(EngineException.class).hasMessageContaining("no engine");
        assertThatThrownBy(() -> ask(SAMPLE, "nonsense", Map.of())).isInstanceOfSatisfying(EngineException.class, e -> {
            assertThat(e.code()).isEqualTo("PYT-4002");
            assertThat(e.kind()).isEqualTo(EngineException.Kind.REFUSED);
            assertThat(e.getMessage()).contains("nonsense");
        });
    }

    @Test
    void suspendRefusesNewWorkAndResumeTakesIt() throws Exception {
        pool.suspend();
        assertThatThrownBy(() -> ask(SAMPLE, "echo", Map.of())).isInstanceOf(EngineException.class).hasMessageContaining("suspended");
        pool.resume();
        assertThat(ask(SAMPLE, "echo", Map.of()).rows()).hasSize(1);
    }

    @Test
    void aWorkerKilledByItsExactPidMidCallIsEng7001WithARetryTimeAndTheNextCallStartsOne() throws Exception {
        Instant since = Instant.now().minusSeconds(1);
        CompletableFuture<PoolResult> slow = CompletableFuture.supplyAsync(() -> {
            try {
                return ask(SLOW, "sleep", Map.of("seconds", 20));
            } catch (EngineException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        long pid = workerPid(since);
        ProcessHandle.of(pid).orElseThrow().destroyForcibly();                       // the exact PID of the worker we started
        assertThatThrownBy(slow::join).hasCauseInstanceOf(EngineException.class).satisfies(t -> {
            EngineException e = (EngineException) t.getCause();
            assertThat(e.code()).isEqualTo("ENG-7001");
            assertThat(e.kind()).isEqualTo(EngineException.Kind.UNAVAILABLE);
            assertThat(e.detail()).containsKey("retry-after-seconds");
        });
        PoolResult next = awaitRestart();
        assertThat(next.rows().get(0).get("pid")).isNotEqualTo(pid);
    }

    /** The pool's worker: the child of this JVM that runs the worker module and started after {@code since} (an earlier test's may be ending). */
    private static long workerPid(Instant since) throws InterruptedException {
        long until = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < until) {
            for (ProcessHandle h : ProcessHandle.current().children().toList()) {
                if (h.info().arguments().map(a -> List.of(a).contains("engine_python.worker")).orElse(false)
                        && h.info().startInstant().map(t -> !t.isBefore(since)).orElse(false)) {
                    Thread.sleep(500);                                               // the call is in flight once the worker has said ready
                    return h.pid();
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("no worker process appeared");
    }

    /** A call after the exit: it may be told to ask again in a moment (the restart's back-off); it is served by a new process. */
    private PoolResult awaitRestart() throws Exception {
        long until = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        EngineException last = null;
        while (System.nanoTime() < until) {
            try {
                return ask(pool, SLOW, "who", "u", null, Map.of());
            } catch (EngineException e) {
                last = e;
                assertThat(e.code()).isEqualTo("ENG-7001");
                Thread.sleep(500);
            }
        }
        throw new AssertionError("no new worker served the next call: " + last);
    }

    @Test
    void onePersonsCapWaitsToTheDeadlineThenEng5001WhileAnotherPersonRunsOn() throws Exception {
        Instant since = Instant.now().minusSeconds(1);
        pool.close();
        pool = PythonPool.open(java.time.Clock.systemUTC(), "capped", settings(2, 1), seam(supervisor), work.resolve("scratch"),
                List.of(work.relativize(work.resolve("sdk")).toString() + "/" + sdkHash(), "extra"));
        CompletableFuture<PoolResult> first = CompletableFuture.supplyAsync(() -> {
            try {
                return ask(pool, SLOW, "sleep", "asha", null, Map.of("seconds", 3));
            } catch (EngineException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        workerPid(since);
        long t0 = System.nanoTime();
        assertThatThrownBy(() -> ask(pool, SLOW, "who", "asha", Instant.now().plusMillis(600), Map.of())).isInstanceOfSatisfying(EngineException.class, e -> {
            assertThat(e.code()).isEqualTo("ENG-5001");
            assertThat(e.kind()).isEqualTo(EngineException.Kind.LIMIT);
        });
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isGreaterThanOrEqualTo(Duration.ofMillis(500));   // it waited to its deadline
        assertThat(ask(pool, SLOW, "who", "bina", null, Map.of()).rows().get(0)).containsEntry("user", "bina");
        assertThat(first.join().rows().get(0)).containsEntry("user", "asha");
    }

    private String sdkHash() throws java.io.IOException {
        try (var s = Files.list(work.resolve("sdk"))) {
            return s.findFirst().orElseThrow().getFileName().toString();
        }
    }

    @Test
    void aPoolTheHostCannotOfferIsOffInWordsAndAnotherPoolRunsOn() throws Exception {
        try (Supervisor mac = new Supervisor(dir.resolve("mac-engines"), Supervisor.Os.MAC, python())) {
            Workers w = mac.workersFor("python-mac", work);
            PoolSettings strict = PoolSettings.pools(Map.of("python", Map.of("isolation", "strict")), settings(1, 1)).get("python");
            PythonPool people = PythonPool.open(java.time.Clock.systemUTC(), "python", strict, w, work.resolve("scratch"), List.of("sdk"));
            PythonPool first = PythonPool.open(java.time.Clock.systemUTC(), "default", settings(1, 1), w, work.resolve("scratch"),
                    List.of(work.relativize(work.resolve("sdk")).toString() + "/" + sdkHash(), "extra"));
            try {
                assertThat(people.status().state()).isEqualTo("off");
                assertThatThrownBy(() -> ask(people, SAMPLE, "echo", "u", null, Map.of())).isInstanceOfSatisfying(EngineException.class, e -> {
                    assertThat(e.code()).isEqualTo("ENG-7004");
                    assertThat(e.getMessage()).contains("pool python is off on this node", "Linux only");
                });
                assertThat(ask(first, SAMPLE, "echo", "u", null, Map.of()).rows()).hasSize(1);       // one pool off never turns another off
            } finally {
                people.close();
                first.close();
            }
        }
    }

    @Test
    void aRequestWithNoDeadlineRunsToThePoolsTimeoutSecondsNotForever() throws Exception {
        pool.close();
        PoolSettings one = new PoolSettings(0, 2, 0, 0, 0, 0.5, Duration.ofMinutes(1), PoolSettings.Mode.AUTO, "standard", Duration.ofSeconds(1),
                Duration.ofSeconds(30), Duration.ofSeconds(30), 4, 1 << 20, 1000, 1000, 100, List.of(), List.of(SAMPLE, SLOW));
        pool = PythonPool.open(java.time.Clock.systemUTC(), "short", one, seam(supervisor), work.resolve("scratch"),
                List.of(work.relativize(work.resolve("sdk")).toString() + "/" + sdkHash(), "extra"));
        long t0 = System.nanoTime();
        assertThatThrownBy(() -> ask(pool, SLOW, "sleep", "u", Instant.MAX, Map.of("seconds", 20))).isInstanceOfSatisfying(EngineException.class,
                e -> assertThat(e.code()).isEqualTo("ENG-5011"));
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofSeconds(15));
    }

    @Test
    void aSecondSetOfTheSameNameFailsLoudly() throws Exception {
        assertThatThrownBy(() -> PythonPool.open(java.time.Clock.systemUTC(), "default", settings(1, 1), seam(supervisor), work.resolve("scratch"), List.of("sdk")))
                .isInstanceOfSatisfying(EngineException.class, e -> assertThat(e.getMessage()).contains("running already"));
    }
}
