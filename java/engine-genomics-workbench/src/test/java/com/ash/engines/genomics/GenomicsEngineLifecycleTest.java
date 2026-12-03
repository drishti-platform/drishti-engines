/*
 * Drishti Engines · the first-party platform engines.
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
package com.ash.engines.genomics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ash.engine.EngineBase;
import com.ash.engine.EngineContext;
import com.ash.engine.EngineException;
import com.ash.engine.Health;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** i9b: the genomics-workbench engine rides on {@link EngineBase}: the lifecycle rules, the failure words and the health are the base's, written once. */
class GenomicsEngineLifecycleTest {

    private static final Instant AT = Instant.parse("2026-11-30T09:00:00Z");

    private static EngineContext context() {
        Clock clock = Clock.fixed(AT, ZoneOffset.UTC);
        return (EngineContext) Proxy.newProxyInstance(GenomicsEngineLifecycleTest.class.getClassLoader(), new Class<?>[] {EngineContext.class},
                (p, m, a) -> "clock".equals(m.getName()) ? clock : null);
    }

    @Test
    void theEngineIsOnTheBase() {
        assertThat(new GenomicsEngine()).isInstanceOf(EngineBase.class);
    }

    @Test
    void aCallOutOfOrderIsEng5020AndChangesNothing() {
        GenomicsEngine e = new GenomicsEngine();
        assertThatThrownBy(e::start).isInstanceOfSatisfying(EngineException.class, x -> assertThat(x.code()).isEqualTo("ENG-5020"));
        assertThatThrownBy(e::suspend).isInstanceOfSatisfying(EngineException.class, x -> assertThat(x.code()).isEqualTo("ENG-5020"));
        assertThat(e.health().state()).isEqualTo(Health.State.DOWN);
    }

    @Test
    void theLegalPathIsUpThenSuspendedThenUpThenDownAndHealthIsOnTheContextsClock() throws Exception {
        GenomicsEngine e = new GenomicsEngine();
        e.init(context());
        e.start();
        assertThat(e.health()).isEqualTo(Health.up(AT));
        e.suspend();
        assertThat(e.health().state()).isEqualTo(Health.State.SUSPENDED);
        e.resume();
        assertThat(e.health()).isEqualTo(Health.up(AT));
        e.shutdown();
        e.shutdown();
        assertThat(e.health().state()).isEqualTo(Health.State.DOWN);
    }
}
