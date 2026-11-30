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
package com.ash.engines.python;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ash.engine.EngineBase;
import com.ash.engine.EngineException;
import com.ash.engine.Health;
import org.junit.jupiter.api.Test;

/** i9b: the python engine's lifecycle and health are the base's, written once; a call out of order is ENG-5020 and changes nothing. */
class PythonBindingLifecycleTest {

    @Test
    void theKitEngineIsOnTheBase() {
        assertThat(new PythonKitEngine()).isInstanceOf(EngineBase.class);
    }

    @Test
    void aCallOutOfOrderIsEng5020AndChangesNothing() {
        PythonKitEngine e = new PythonKitEngine();
        assertThatThrownBy(e::suspend).isInstanceOfSatisfying(EngineException.class, x -> assertThat(x.code()).isEqualTo("ENG-5020"));
        assertThatThrownBy(e::resume).isInstanceOfSatisfying(EngineException.class, x -> assertThat(x.code()).isEqualTo("ENG-5020"));
        assertThat(e.health().state()).isEqualTo(Health.State.DOWN);
        e.shutdown();
        e.shutdown();
        assertThat(e.health().state()).isEqualTo(Health.State.DOWN);
    }
}
