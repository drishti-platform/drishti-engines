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

"""Table files, the host's one hand-over format (engine specification 5.4): an Arrow IPC *stream* file, uncompressed, text utf8, integers int64,
numbers float64, flags bool, every field nullable. The worker reads and writes them with pyarrow, its one Arrow library: there is no
Arrow code of its own here. pyarrow is REQUIRED; a worker started without it says so in words and stops (nothing is installed for it)."""
from __future__ import annotations

import importlib.util

NEED = ("the python engine's worker needs pyarrow and the interpreter it runs on does not have it: install it with "
        "'<that python> -m pip install pyarrow' (the engine never installs anything itself)")


def need() -> str | None:
    """The words to say when pyarrow is missing, else None. Looks only: importing pyarrow starts threads, and the strict sandbox must be
    made before any exists."""
    return None if importlib.util.find_spec("pyarrow") is not None else NEED


def load() -> str | None:
    """Imports pyarrow now (the worker does it once the sandbox is made); the words when it cannot be imported, else None."""
    try:
        __getattr__("pa")
    except ImportError as e:
        return f"{NEED} (it is present but does not import: {e})"
    return None


def __getattr__(name):
    """``frames.pa`` is pyarrow, imported on first use."""
    if name == "pa":
        import pyarrow  # noqa: WPS433
        globals()["pa"] = pyarrow
        return pyarrow
    raise AttributeError(name)


def read(source) -> "pyarrow.Table":
    """A table file (a path) or Arrow stream bytes as a ``pyarrow.Table``; a path is memory-mapped, so the numbers are not copied."""
    pa = __getattr__("pa")
    if isinstance(source, (bytes, bytearray, memoryview)):
        return pa.ipc.open_stream(pa.py_buffer(source)).read_all()
    return pa.ipc.open_stream(pa.memory_map(str(source))).read_all()


MAX_ROWS = 65_536
MAX_BATCH_BYTES = 8 << 20


def chunk_rows(table: "pyarrow.Table") -> int:
    """Rows per record batch: at most 65,536 and at most about 8 MB, so a wide frame (long texts, many columns) never builds a batch over the
    host's per-batch limit."""
    if table.num_rows == 0:
        return MAX_ROWS
    return max(1, min(MAX_ROWS, MAX_BATCH_BYTES * table.num_rows // max(1, table.nbytes)))


def write_file(table: "pyarrow.Table", path) -> None:
    """``table`` as a table file at ``path``."""
    pa = __getattr__("pa")
    with pa.OSFile(str(path), "wb") as sink, pa.ipc.new_stream(sink, table.schema) as w:
        w.write_table(table, max_chunksize=chunk_rows(table))


def to_bytes(table: "pyarrow.Table") -> bytes:
    """``table`` as Arrow stream bytes."""
    pa = __getattr__("pa")
    sink = pa.BufferOutputStream()
    with pa.ipc.new_stream(sink, table.schema) as w:
        w.write_table(table, max_chunksize=chunk_rows(table))
    return sink.getvalue().to_pybytes()
