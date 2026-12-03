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

import com.ash.engine.EngineException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** G-M1 and the table-file refusals in words: a request with no deadline gets the pool's budget; the host's limit refusals are explained. */
class PoolDeadlineTest {

    private static final Clock CLOCK = new Clock() {            // a running clock: reads differ, so it is not a fixed one
        private final Instant at = Instant.parse("2026-12-03T10:00:00Z");
        private final java.util.concurrent.atomic.AtomicLong n = new java.util.concurrent.atomic.AtomicLong();

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return at.plusNanos(n.incrementAndGet()); }
    };

    @Test
    void aRequestWithNoDeadlineGetsThePoolsBudgetNotInstantMax() {
        Duration budget = Duration.ofSeconds(1);
        assertThat(PythonPool.deadlineFor(Instant.MAX, CLOCK, budget)).isBetween(CLOCK.instant().plusSeconds(1).minusMillis(1), CLOCK.instant().plusSeconds(1).plusMillis(1));
        assertThat(PythonPool.deadlineFor(null, CLOCK, budget)).isBetween(CLOCK.instant().plusSeconds(1).minusMillis(1), CLOCK.instant().plusSeconds(1).plusMillis(1));
    }

    @Test
    void onAFixedClockNoBudgetCanBeCountedSoTheRequestStaysAsItCame() {
        Clock fixed = Clock.fixed(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC);
        assertThat(PythonPool.deadlineFor(Instant.MAX, fixed, Duration.ofSeconds(1))).isEqualTo(Instant.MAX);
        assertThat(PythonPool.deadlineFor(null, fixed, Duration.ofSeconds(1))).isEqualTo(Instant.MAX);
    }

    @Test
    void aRequestsOwnDeadlineReplacesTheBudget() {
        Instant own = CLOCK.instant().plusSeconds(300);
        assertThat(PythonPool.deadlineFor(own, CLOCK, Duration.ofSeconds(1))).isEqualTo(own);
    }

    @Test
    void aBatchOverTheLimitIsSaidInWordsWithTheHostsCodeAndKind() {
        EngineException host = new EngineException("ENG-7008", EngineException.Kind.LIMIT, "a record batch needs more than 16 MB");
        EngineException e = PythonSession.readFailure("transform", host);
        assertThat(e.code()).isEqualTo("ENG-7008");
        assertThat(e.kind()).isEqualTo(EngineException.Kind.LIMIT);
        assertThat(e.getMessage()).contains("the transform the code returned is too big", "return fewer rows or columns", "16 MB");
        EngineException busy = PythonSession.readFailure("transform", new EngineException("ENG-7007", EngineException.Kind.UNAVAILABLE, "memory full"));
        assertThat(busy.getMessage()).contains("ask again");
        EngineException other = new EngineException("ENG-7009", EngineException.Kind.FAILED, "x");
        assertThat(PythonSession.readFailure("transform", other)).isSameAs(other);
    }
}
