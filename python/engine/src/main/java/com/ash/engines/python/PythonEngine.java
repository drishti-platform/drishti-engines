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
 * The python engine as a host loads it from its JAR: registered in {@code META-INF/services/com.ash.engine.Engine} like every other
 * engine, with no arguments. It reads its descriptor from this JAR and its worker package from this JAR's loader; the processes are the
 * host's (its worker seam), never this class's.
 */
public final class PythonEngine extends PythonBinding {

    public PythonEngine() {
        super(Descriptors.of(PythonEngine.class, "python"), "host", PythonEngine.class.getClassLoader());
    }
}
