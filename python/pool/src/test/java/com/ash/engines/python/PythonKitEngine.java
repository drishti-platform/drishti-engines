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
import com.ash.engine.EngineBase;
import com.ash.engine.EngineContext;
import com.ash.engine.EngineException;
import com.ash.engine.Inputs;
import com.ash.engine.Session;
import com.ash.engine.Snapshot;
import java.util.List;

/**
 * The python engine as the kit meets it: the descriptor read from the engine JAR's resource, the binding that owns its own pool. A host
 * does this itself (it reads the descriptor, finds the {@code worker:} line and makes a binding); the kit needs a class with no arguments.
 * The lifecycle, the meter and the health are {@link EngineBase}'s; the work of each step is the binding's.
 */
public final class PythonKitEngine extends EngineBase {

    private final PythonBinding binding;

    public PythonKitEngine() {
        super("python");
        this.binding = PythonBinding.owning(descriptor(), "kit", PythonKitEngine.class.getClassLoader());
    }

    @Override
    protected void onInit(EngineContext ctx) throws EngineException {
        binding.onInit(ctx);
    }

    @Override
    protected void onStart() throws EngineException {
        binding.onStart();
    }

    @Override
    protected void onSuspend() {
        binding.onSuspend();
    }

    @Override
    protected void onResume() {
        binding.onResume();
    }

    @Override
    protected void onShutdown() {
        binding.onShutdown(context());
    }

    @Override
    protected List<String> healthReasons() {
        return binding.reasons();
    }

    @Override
    public Session session(Snapshot snapshot, Inputs inputs, Control control) throws EngineException {
        requireServing();
        return binding.open(context(), meter(), snapshot, inputs, control);
    }

    @Override
    public List<String> notes() {
        return binding.notes();
    }
}
