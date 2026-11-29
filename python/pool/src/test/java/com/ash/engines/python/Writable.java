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

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/** Test clean-up: the worker package a pool extracts is read-only by design; make a tree writable again so {@code mvn clean} can remove it. */
final class Writable {

    private Writable() {
    }

    static void tree(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> s = Files.walk(root)) {
            s.filter(p -> !Files.isSymbolicLink(p)).forEach(p -> {
                File f = p.toFile();
                f.setWritable(true, true);
                if (f.isDirectory()) {
                    f.setExecutable(true, true);
                }
            });
        } catch (java.io.IOException | java.io.UncheckedIOException e) {
            // best effort: what cannot be walked cannot be reopened either
        }
    }
}
