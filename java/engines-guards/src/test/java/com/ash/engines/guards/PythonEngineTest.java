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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The python engine's own shape: ONE JAR with a descriptor paired with the registered engine, a registered no-arg engine, kit cases, a worker package with tests. */
class PythonEngineTest {

    private static final Path PYTHON = Repo.ROOT.resolve("python");

    @Test
    void theDescriptorNamesItsWorkerProductAndApi() {
        Path d = PYTHON.resolve("engine/src/main/resources/META-INF/drishti-engine/python.engine.yaml");
        String text = Repo.read(d);
        assertTrue(text.contains("id: python"), "the descriptor is named after its id");
        assertTrue(!text.contains("\nworker:"), "no worker line: a host pairs a descriptor with a Java class only when it names none; the registered PythonEngine binds the worker");
        assertTrue(text.contains("product: "), "the licence grants a product");
        assertTrue(text.contains("api: \"0.1.3\""), "the engine API it was built against");
    }

    @Test
    void theJarRegistersItsEngineLikeEveryOther() {
        assertEquals("com.ash.engines.python.PythonEngine", Repo.read(PYTHON.resolve("engine/src/main/resources/META-INF/services/com.ash.engine.Engine")).trim(),
                "a host finds the python engine in META-INF/services");
        assertTrue(!Repo.ROOT.resolve("python/pool").toFile().exists(), "one JAR: there is no separate pool module");
    }

    @Test
    void itHasKitCasesAndATestOfTheWireRefusalAndWorkerTests() {
        assertEquals(List.of(), Repo.files(PYTHON.resolve("engine/tck/cases"), ".yaml").isEmpty() ? List.of("no kit cases") : List.of());
        assertTrue(Repo.read(PYTHON.resolve("engine/src/test/java/com/ash/engines/python/WireTest.java")).contains("ENG-7002"), "a test of the worker that breaks the wire");
        assertTrue(!Repo.files(PYTHON.resolve("worker/tests"), ".py").isEmpty(), "worker tests");
        assertTrue(!Repo.files(PYTHON.resolve("engine/src/test"), "IT.java").isEmpty(), "the engine's integration tests");
    }

    @Test
    void theDescriptorVersionIsThePomsAndTheShippedOptionsHaveNoInterpreter() {
        String text = Repo.read(PYTHON.resolve("engine/src/main/resources/META-INF/drishti-engine/python.engine.yaml"));
        String pom = Repo.read(PYTHON.resolve("engine/pom.xml"));
        String version = pom.replaceAll("(?s).*<artifactId>engines-python-parent</artifactId><version>([0-9.]+)(-SNAPSHOT)?</version>.*", "$1");
        assertTrue(text.contains("\nversion: " + version + "\n"), "rule V4: the descriptor's version is the pom's (" + version + ")");
        assertTrue(!text.contains("interpreter:"), "the interpreter is the host's: the engine has no option for it");
        assertTrue(text.contains("\n  pools:\n"), "the named pools are an option");
        String settings = Repo.read(PYTHON.resolve("engine/src/main/java/com/ash/engines/python/PoolSettings.java"));
        assertTrue(!settings.contains("String interpreter") && !settings.contains("command()"), "no interpreter or command in the pool's settings: the host's one rule finds Python");
    }
}
