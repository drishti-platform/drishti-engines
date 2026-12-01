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
package com.ash.engines.guards;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * One home for the workbook's names: no engine source holds the literal {@code "OUT_} or {@code "KEY_}; the names come from
 * {@code Cell.outName} and {@code Cell.keyName} of the engine API.
 */
class WorkbookNamesOneHomeTest {

    @Test
    void noSourceBuildsAWorkbookNameByHand() {
        List<String> out = new ArrayList<>();
        List<Path> files = new ArrayList<>(Repo.files(Repo.JAVA, ".java"));
        files.addAll(Repo.files(Repo.ROOT.resolve("python"), ".java"));
        for (Path p : files) {
            String text = Repo.read(p);
            if (!p.toString().contains("/src/test/") && (text.contains("\"OUT_") || text.contains("\"KEY_"))) {
                out.add(Repo.rel(p));
            }
        }
        assertEquals(List.of(), out, "sources that build an OUT_ or KEY_ name by hand");
    }
}
