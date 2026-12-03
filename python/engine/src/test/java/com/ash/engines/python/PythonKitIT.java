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

import com.ash.engine.tck.KitRun;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/** The kit on the packaged python JAR, as a host (or the engine-tck CLI) meets it: its cases recorded from Drishti's tests, over a real worker on the Python the operator provides. */
class PythonKitIT {

    @Test
    void theEnginePassesTheKit() throws Exception {
        java.util.List<KitRun.Report> reports = KitRun.jar(Path.of(System.getProperty("engine.jar")),
                new KitRun.Settings(Path.of(System.getProperty("engine.cases")), Path.of(System.getProperty("engine.kit.out")), null, null));
        assertThat(reports).extracting(KitRun.Report::engine).containsExactly("python");
        KitRun.Report report = reports.get(0);
        assertThat(report.failures()).isEmpty();
    }

    @AfterAll
    static void reopenWhatTheWorkerPackageClosed() {
        Writable.tree(Path.of(System.getProperty("engine.kit.out")));
        Writable.tree(Path.of(System.getProperty("java.io.tmpdir")));
    }
}
