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

import com.ash.engine.Descriptors;

/**
 * The python engine as the kit meets it: the descriptor read from the engine JAR's resource, the binding that owns its own pool. A host
 * does this itself (it reads the descriptor, finds the {@code worker:} line and makes a binding); the kit needs a class with no arguments.
 * The binding is an engine on {@code EngineBase}; this class only names the descriptor and the pool it owns.
 */
public final class PythonKitEngine extends PythonBinding {

    public PythonKitEngine() {
        super(Descriptors.of(PythonKitEngine.class, "python"), null, "kit", PythonKitEngine.class.getClassLoader());
    }
}
