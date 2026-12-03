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

import com.ash.engine.Workers;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * T-D8-1: how each pool runs on a host is decided from what the host offers ({@link Workers#offers()}), given here by the test, never
 * from the operating system the test runs on. A pool the host cannot offer is a pool state {@code off} with its sentence: nothing throws.
 */
class PoolDefaultsTest {

    private static final Set<String> WINDOWS = Set.of(Workers.PYTHON, Workers.WARM, Workers.STANDARD);
    private static final Set<String> LINUX = Set.of(Workers.PYTHON, Workers.FORK, Workers.WARM, Workers.STANDARD, Workers.STRICT);
    private static final Set<String> MAC = Set.of(Workers.PYTHON, Workers.FORK, Workers.WARM, Workers.STANDARD);

    /** The shipped pools: the unnamed first-party pool, a named first-party pool with engines, and the people pool (strict). */
    private static Map<String, PoolSettings> shipped() {
        PoolSettings base = PoolSettings.defaults();
        Map<String, PoolSettings> all = new java.util.LinkedHashMap<>();
        all.put("default", base);
        all.putAll(PoolSettings.pools(Map.of("pivot-fn", Map.of("engines", List.of("engine_python.pivot_fn:Functions")), "python", Map.of("isolation", "strict")),
                base));
        return all;
    }

    @Test
    void windowsRunsEveryFirstPartyPoolStandardAndWarmAndTheirPeoplePoolIsOffWithItsSentence() {
        Map<String, PoolSettings> pools = shipped();
        for (String first : List.of("default", "pivot-fn")) {
            PoolSettings.Plan p = pools.get(first).resolve(first, WINDOWS);
            assertThat(p.isOff()).as(first).isFalse();
            assertThat(p.isolation()).isEqualTo("standard");
            assertThat(p.mode()).isEqualTo(Workers.WARM);
        }
        PoolSettings.Plan people = pools.get("python").resolve("python", WINDOWS);
        assertThat(people.isOff()).isTrue();
        assertThat(people.off()).contains("pool python is off on this node", "strict sandbox", "Linux only");
    }

    @Test
    void linuxRunsThePeoplePoolStrictAndForkedAndFirstPartyPoolsStandardAndForked() {
        Map<String, PoolSettings> pools = shipped();
        PoolSettings.Plan people = pools.get("python").resolve("python", LINUX);
        assertThat(people.isOff()).isFalse();
        assertThat(people.isolation()).isEqualTo("strict");
        assertThat(people.mode()).isEqualTo(Workers.FORK);
        PoolSettings.Plan first = pools.get("default").resolve("default", LINUX);
        assertThat(first.isolation()).isEqualTo("standard");
        assertThat(first.mode()).isEqualTo(Workers.FORK);
    }

    @Test
    void macRunsFirstPartyPoolsStandardAndForkedAndThePeoplePoolIsOff() {
        Map<String, PoolSettings> pools = shipped();
        for (String first : List.of("default", "pivot-fn")) {
            PoolSettings.Plan p = pools.get(first).resolve(first, MAC);
            assertThat(p.isOff()).isFalse();
            assertThat(p.mode()).isEqualTo(Workers.FORK);
            assertThat(p.isolation()).isEqualTo("standard");
        }
        assertThat(pools.get("python").resolve("python", MAC).off()).contains("Linux only");
    }

    @Test
    void strictWithWarmIsAPoolStateOffNotAnException() {
        PoolSettings strictWarm = PoolSettings.pools(Map.of("x", Map.of("isolation", "strict", "mode", "warm")), PoolSettings.defaults()).get("x");
        PoolSettings.Plan p = strictWarm.resolve("x", LINUX);
        assertThat(p.isOff()).isTrue();
        assertThat(p.off()).contains("fresh child", "mode fork");
    }

    @Test
    void aHostWithoutPythonTurnsEveryPoolOffInWords() {
        PoolSettings.Plan p = PoolSettings.defaults().resolve("default", Set.of(Workers.WARM, Workers.STANDARD));
        assertThat(p.off()).contains("no Python interpreter");
    }

    @Test
    void theUnnamedPoolDefaultsToStandardAndThePoolsDocumentRefusesWhatItDoesNotKnow() {
        assertThat(PoolSettings.defaults().isolation()).isEqualTo("standard");
        assertThatThrownBy(() -> PoolSettings.pools(Map.of("p", Map.of("interpreter", "/usr/bin/python3")), PoolSettings.defaults()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("pool p").hasMessageContaining("'interpreter' is not a pool setting");
        assertThatThrownBy(() -> PoolSettings.pools(Map.of("Bad Name", Map.of()), PoolSettings.defaults())).hasMessageContaining("lower case");
        assertThatThrownBy(() -> PoolSettings.pools(Map.of("p", Map.of("mode", "sideways")), PoolSettings.defaults())).hasMessageContaining("auto, fork or warm");
        PoolSettings p = PoolSettings.pools(Map.of("p", Map.of("workers", Map.of("min", 1, "max", 3), "memory-mb", 512)), PoolSettings.defaults()).get("p");
        assertThat(p.workersMin()).isEqualTo(1);
        assertThat(p.workersMax()).isEqualTo(3);
        assertThat(p.memoryBytes()).isEqualTo(512L << 20);
    }

    @Test
    void theSpecIsAPlainValueTheSupervisorStarts() {
        PoolSettings s = PoolSettings.defaults();
        var spec = s.spec("default", s.resolve("default", LINUX), List.of("sdk/abc"));
        assertThat(spec.entry()).isEqualTo("engine_python.worker");
        assertThat(spec.args()).containsExactly("--engines", PoolSettings.PYTHON_ENGINE);
        assertThat(spec.mode()).isEqualTo("fork");
        assertThat(spec.codePath()).containsExactly("sdk/abc");
        assertThat(spec.recycleAfter()).isEqualTo(200);
        assertThat(s.spec("default", s.resolve("default", WINDOWS), List.of("sdk/abc")).recycleAfter()).as("warm worker of code people write: retired after each call").isEqualTo(1);
        PoolSettings other = PoolSettings.pools(Map.of("pivot-fn", Map.of("engines", List.of("engine_python.pivot_fn:Functions"))), s).get("pivot-fn");
        assertThat(other.spec("pivot-fn", other.resolve("pivot-fn", WINDOWS), List.of("sdk/abc")).recycleAfter()).isEqualTo(50);
    }

    @Test
    void aConfiguredPythonPoolIsStrictUnlessItSaysOtherwiseExplicitly() {
        PoolSettings base = PoolSettings.defaults();
        assertThat(PoolSettings.pools(List.of(Map.of("name", "python")), base).get("python").isolation()).isEqualTo("strict");
        assertThat(PoolSettings.pools(Map.of("python", Map.of("workers", Map.of("max", 2))), base).get("python").isolation()).isEqualTo("strict");
        assertThat(PoolSettings.pools(List.of(Map.of("name", "python", "isolation", "standard")), base).get("python").isolation()).isEqualTo("standard");
        assertThat(PoolSettings.pools(List.of(Map.of("name", "other")), base).get("other").isolation()).isEqualTo("standard");
        PoolSettings implicit = PoolSettings.strictCopy(base);
        assertThat(implicit.isolation()).isEqualTo("strict");
        assertThat(implicit.workersMax()).isEqualTo(base.workersMax());
    }
}
