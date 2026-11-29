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

import com.ash.engine.Control;
import com.ash.engine.Descriptor;
import com.ash.engine.Descriptors;
import com.ash.engine.Engine;
import com.ash.engine.EngineContext;
import com.ash.engine.EngineException;
import com.ash.engine.EngineStats;
import com.ash.engine.Health;
import com.ash.engine.Inputs;
import com.ash.engine.Session;
import com.ash.engine.Snapshot;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The python engine as the kit meets it: the descriptor read from the engine JAR's resource, the binding that owns its own pool. A host
 * does this itself (it reads the descriptor, finds the {@code worker:} line and makes a binding); the kit needs a class with no arguments.
 */
public final class PythonKitEngine implements Engine {

    private static final String RESOURCE = "META-INF/drishti-engine/python.engine.yaml";
    private final Descriptor descriptor;
    private final PythonBinding binding;

    public PythonKitEngine() {
        try (InputStream in = PythonKitEngine.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("the descriptor is not on the class path: " + RESOURCE);
            }
            this.descriptor = Descriptors.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        this.binding = PythonBinding.owning(descriptor, "kit", PythonKitEngine.class.getClassLoader());
    }

    @Override public Descriptor descriptor() { return descriptor; }
    @Override public void init(EngineContext ctx) throws EngineException { binding.init(ctx); }
    @Override public void start() throws EngineException { binding.start(); }
    @Override public void suspend() throws EngineException { binding.suspend(); }
    @Override public void resume() throws EngineException { binding.resume(); }
    @Override public Session session(Snapshot snapshot, Inputs inputs, Control control) throws EngineException { return binding.session(snapshot, inputs, control); }
    @Override public List<String> notes() { return binding.notes(); }
    @Override public Health health() { return binding.health(); }
    @Override public EngineStats stats() { return binding.stats(); }
    @Override public void shutdown() { binding.shutdown(); }
}
