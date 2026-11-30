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
package com.ash.engines.capacity;

import com.ash.engine.EngineBase;
import com.ash.engine.EngineContext;
import com.ash.engine.EngineException;
import com.ash.engine.EngineException.Kind;
import com.ash.engine.Control;
import com.ash.engine.Inputs;
import com.ash.engine.Session;
import com.ash.engine.Snapshot;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The capacity planner as an engine with no inputs (a calculator over parameters). The planner's one file, {@code capacity/planner.yaml}
 * of this JAR, is read at {@link #open}; every input of it is a request parameter; one {@link Evaluator} works the figures out; the
 * explanation and the workbook are written from the same expression trees. The browser's, the command line's and the workbook's own
 * evaluators of the same file are not needed once a host runs this engine.
 */
public final class CapacityEngine extends EngineBase {

    static final String ID = "capacity";

    private volatile Planner planner;

    public CapacityEngine() {
        super(ID);
    }

    /** The planner is read here, and its inputs must be the descriptor's parameters: a mismatch fails the engine (ENG-1003), in words. */
    @Override
    protected void onInit(EngineContext context) throws EngineException {
        Planner p = Planner.builtIn(CapacityEngine.class);
        Set<String> declared = new LinkedHashSet<>(descriptor().params().keySet());
        Set<String> wanted = new LinkedHashSet<>();
        p.inputs().forEach(i -> wanted.add(i.param()));
        if (!declared.equals(wanted)) {
            throw new EngineException("ENG-1003", Kind.REFUSED,
                    "the descriptor's parameters and the planner's inputs differ; run tools/capacity_descriptor.py in the drishti-engines repository");
        }
        this.planner = p;
    }

    /** While suspended no new session opens; asks of open sessions still answer (they hold nothing that changes). */
    @Override
    public Session session(Snapshot snapshot, Inputs inputs, Control control) throws EngineException {
        requireServing();
        return new CapacitySession(context(), meter(), planner, descriptor(), snapshot);
    }

    @Override
    public List<String> notes() {
        Planner p = planner;
        return p == null ? List.of() : List.of(p.inputs().size() + " inputs, " + p.figures().size() + " figures");
    }

    @Override
    protected void onShutdown() {
        planner = null;
    }
}
