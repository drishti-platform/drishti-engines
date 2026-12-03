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

"""The sample engine: echo and sum vectors. It needs pyarrow (the worker's one Arrow library) and nothing else. It is what the load test
and Admin → Compute's "Test the pool" run.

Kinds:

- ``echo``: the parameters back as one row, and every input table back unchanged (a round trip through the transport).
- ``sum``: per numeric column of the input ``values`` (or ``params.input``): the sum and the row count, with progress every tenth.
- ``sum-vectors``: the element-wise sum of a vector column (a fixed-size list of float64; ``params.column``, default ``PNL``) over every
  row: how a scope's P&L path is the sum of its positions' paths. The total path is the table ``total``; its sum, rows and width are the row.
  (A vector column is the worker's own: the host's table files carry no list columns.)
"""
from __future__ import annotations

import math

from .. import frames
from ..contract import ComputeError, Engine, Inputs, Progress, Request, Result


class VectorEngine(Engine):
    kinds = ("echo", "sum", "sum-vectors")
    version = "0.1.0"

    def compute(self, req: Request, inputs: Inputs, progress: Progress) -> Result:
        if req.kind == "echo":
            return Result(rows=[{"kind": "echo", "params": req.params, "user": req.user, "inputs": inputs.names()}],
                          tables={n: inputs.table(n) for n in inputs.names()}, meta={"engine": "vectors", "version": self.version})
        name = req.param("input", "values")
        t = inputs.table(name)
        if req.kind == "sum":
            return self._sum(t, progress)
        return self._sum_vectors(t, req.param("column", "PNL"), progress)

    def _sum(self, t, progress: Progress) -> Result:
        pa = frames.pa
        rows = []
        numeric = [f for f in t.schema if pa.types.is_integer(f.type) or pa.types.is_floating(f.type)]
        if not numeric:
            raise ComputeError("the input has no numeric column to sum")
        for i, f in enumerate(numeric, 1):
            values = [v for v in t.column(f.name).to_pylist() if v is not None]
            total = math.fsum(values) if pa.types.is_floating(f.type) else sum(values)
            rows.append({"column": f.name, "sum": total, "count": len(values)})
            progress.fraction(i, len(numeric))
        return Result(rows=rows, meta={"rows": t.num_rows})

    def _sum_vectors(self, t, column: str, progress: Progress) -> Result:
        pa = frames.pa
        if column not in t.column_names:
            raise ComputeError(f"the input has no column {column}")
        c = t.column(column)
        if not pa.types.is_fixed_size_list(c.type):
            raise ComputeError(f"column {column} is {c.type}, not a vector column")
        w = c.type.list_size
        rows = [v for v in c.to_pylist()]
        total = [0.0] * w
        step = max(1, len(rows) // 10)
        for r, v in enumerate(rows):
            if v is not None:
                for k in range(w):
                    total[k] += v[k]
            if (r + 1) % step == 0:
                progress.fraction(r + 1, len(rows))
        out = pa.table({column: pa.array([total], pa.list_(pa.float64(), w))})
        return Result(rows=[{"rows": len(rows), "width": w, "sum": math.fsum(total)}], tables={"total": out}, meta={"rows": len(rows)})
