# Drishti Engines · first-party engines by contract.
#
# Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>.
# All rights reserved.
#
# PROPRIETARY AND CONFIDENTIAL.
#
# This file is the confidential and proprietary property of Ashutosh Sinha.
# Unauthorised copying, use, modification, distribution or disclosure of this
# file, via any medium, is strictly prohibited except with the express prior
# written permission of the copyright holder.
#
# See the LICENSE file in the root of this repository for the full terms.

"""The sample engine of the sample reactive connector: ``sum-vectors`` over P&L paths, in the same shape as its Java twin, so the
connector can switch engine type without its screen changing. It needs pyarrow (the worker's one Arrow library).

Parameters: ``input`` (default ``values``), ``column`` (default ``PNL``, a fixed-size list of float64), ``delay-ms`` (a pause per tenth of
the rows, to show progress on a screen). Result: one row (``ROWS``, ``WIDTH``, ``SUM``, ``WORST``, ``BEST``) and the table ``total``: one
row per scenario day (``DAY``, ``PNL``). With the connector's ``engine.split`` the rows are cut over every worker of the pool;
``engine.reduce`` adds the chunks' answers up (``ROWS``, ``SUM`` and the ``PNL`` of each day).
"""
from __future__ import annotations

import math
import time

from .. import frames
from ..contract import ComputeError, Engine, Inputs, Progress, Request, Result


class PathSumEngine(Engine):
    kinds = ("sum-vectors",)
    version = "1.0"

    def compute(self, req: Request, inputs: Inputs, progress: Progress) -> Result:
        pa = frames.pa
        name = req.param("input", "values")
        column = req.param("column", "PNL")
        delay = float(req.param("delay-ms", 0) or 0) / 1000.0
        t = inputs.table(name)
        if column not in t.column_names:
            raise ComputeError(f"no record of {name} has a {column} path to add up")
        c = t.column(column)
        if not pa.types.is_fixed_size_list(c.type):
            raise ComputeError(f"column {column} is {c.type}, not a path (a list of numbers of one length)")
        w = c.type.list_size
        paths = c.to_pylist()
        total = [0.0] * w
        used = 0
        step = max(1, len(paths) // 10)
        for r, v in enumerate(paths):
            if v is not None:
                for k in range(w):
                    total[k] += v[k]
                used += 1
            if (r + 1) % step == 0:
                progress.partial({"done": r + 1, "of": len(paths), "estimate": {"SUM": math.fsum(total)}})
                if delay:
                    time.sleep(delay)
        if used == 0:
            raise ComputeError(f"no record of {name} has a {column} path to add up")
        out = pa.table({"DAY": pa.array(range(1, w + 1), pa.int64()), "PNL": pa.array(total, pa.float64())})
        row = {"ROWS": used, "WIDTH": w, "SUM": math.fsum(total), "WORST": min(total), "BEST": max(total)}
        return Result(rows=[row], tables={"total": out}, meta={"engine": "path-sum", "version": self.version})
