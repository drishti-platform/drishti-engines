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
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Every platform engine is on the engine API's {@code EngineBase}: it extends it, and it keeps none of what the base replaces (a
 * lifecycle field, an unstarted meter, a health built from the lifecycle by hand, its own health or stats). The python binding is the one
 * engine whose descriptor is handed in, not read beside its class, so it holds a base by composition (see its class comment).
 */
class EnginesOnTheBaseTest {

    private static final Pattern EXTENDS = Pattern.compile("class\\s+\\w+\\s+extends\\s+EngineBase\\b");
    private static final Pattern REPLACED = Pattern.compile("LifecycleState\\s+lifecycle\\s*=|EngineMeter\\.unstarted\\(\\)|Health\\.of\\(");
    /** The binding is an {@code Engine} that hands health and stats on to its base, so only the engine classes may not declare them. */
    private static final Pattern OWN_HEALTH = Pattern.compile("public\\s+(Health|EngineStats)\\s+(health|stats)\\(");

    private static List<Path> engines() {
        List<Path> out = new ArrayList<>();
        out.add(Repo.JAVA.resolve("engine-capacity/src/main/java/com/ash/engines/capacity/CapacityEngine.java"));
        out.add(Repo.JAVA.resolve("engine-genomics-workbench/src/main/java/com/ash/engines/genomics/GenomicsEngine.java"));
        out.add(Repo.JAVA.resolve("engine-indicators/src/main/java/com/ash/engines/indicators/IndicatorsEngine.java"));
        out.add(Repo.JAVA.resolve("engine-query/src/main/java/com/ash/engines/query/QueryEngine.java"));
        out.add(Repo.ROOT.resolve("python/pool/src/test/java/com/ash/engines/python/PythonKitEngine.java"));
        return out;
    }

    @Test
    void everyEngineExtendsTheBase() {
        List<String> out = new ArrayList<>();
        engines().forEach(p -> {
            if (!EXTENDS.matcher(Repo.read(p)).find()) {
                out.add(Repo.rel(p));
            }
        });
        assertEquals(List.of(), out, "engines that do not extend EngineBase");
    }

    @Test
    void noEngineKeepsWhatTheBaseReplaces() {
        List<String> out = new ArrayList<>();
        engines().forEach(p -> {
            if (REPLACED.matcher(Repo.read(p)).find() || OWN_HEALTH.matcher(Repo.read(p)).find()) {
                out.add(Repo.rel(p));
            }
        });
        Path binding = Repo.ROOT.resolve("python/pool/src/main/java/com/ash/engines/python/PythonBinding.java");
        if (REPLACED.matcher(Repo.read(binding)).find()) {
            out.add(Repo.rel(binding));
        }
        assertEquals(List.of(), out, "engines that carry their own lifecycle, meter or health");
    }
}
