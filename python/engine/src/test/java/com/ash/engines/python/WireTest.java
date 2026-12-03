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

import com.ash.engine.Descriptor;
import com.ash.engine.Descriptors;
import com.ash.engine.EngineException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The worker that breaks the wire protocol is the host's {@code ENG-7002}, never a figure. The kit cannot author one (the worker checks
 * what approved code returns before it answers), so it is shown here at the two places the host refuses: a row that does not fit the
 * output's schema, and a pool failure of the kind {@code INVALID} (a result file outside the request's folder, one over the size limit).
 */
class WireTest {

    private static Descriptor descriptor() throws Exception {
        try (InputStream in = WireTest.class.getClassLoader().getResourceAsStream("META-INF/drishti-engine/python.engine.yaml")) {
            return Descriptors.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test
    void aRowThatDoesNotFitTheOutputIsRefusedInWords() throws Exception {
        List<Map<String, Object>> rows = List.of(Map.of("ITEM", "f", "GROUP", "[\"A\"]", "VALUE", "not a number", "CODE", "h"));
        assertThatThrownBy(() -> Outputs.table(descriptor(), "function", rows)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("function.VALUE").hasMessageContaining("not a number");
    }

    @Test
    void aRowThatFitsIsATableRow() throws Exception {
        List<Map<String, Object>> rows = List.of(Map.of("ITEM", "f", "GROUP", "[\"A\"]", "VALUE", 3.0, "CODE", "h"));
        assertThat(Outputs.table(descriptor(), "function", rows).rows()).isEqualTo(1);
    }

    @Test
    void aBrokenTransportIsEng7002() {
        EngineException e = new PoolException(PoolException.Code.INVALID, "the worker named a result file outside its out folder: ../x").toEngine();
        assertThat(e.code()).isEqualTo("ENG-7002");
        assertThat(e.kind()).isEqualTo(EngineException.Kind.FAILED);
        assertThat(e.getMessage()).contains("outside its out folder");
    }
}
