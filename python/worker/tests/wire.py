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
"""The host's end of the supervisor's channel, for the worker's tests: it starts the worker as the supervisor does
(``<python> -I -B boot.py engine_python.worker --engines ..``, the mode, isolation and limits in the environment) and speaks frames.

The supervisor's three Python files (``boot.py``, ``channel.py``, ``guard.py``) are the engine-host's, not this repository's: they are
read from the folder named by ``DRISHTI_WORKER_LIB``, else from the engine-host JAR named by ``DRISHTI_ENGINE_HOST_JAR``, else from a
checkout of drishti-engine beside this repository. Nothing is installed; none of them is found: the tests fail in words."""
from __future__ import annotations

import atexit
import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
SDK = os.path.normpath(os.path.join(HERE, "..", "src"))
FILES = ("boot.py", "channel.py", "guard.py")
RESOURCE = "com/ash/engine/host/process/"
CHECKOUT = os.path.join("java", "engine-host", "src", "main", "resources", RESOURCE)

READY, CALL, RESULT, ERROR, CANCEL, PROGRESS, SHUTDOWN, STARTED = 1, 2, 3, 4, 5, 6, 7, 8


def supervisor_lib() -> str:
    named = os.environ.get("DRISHTI_WORKER_LIB")
    if named:
        return named
    jar = os.environ.get("DRISHTI_ENGINE_HOST_JAR")
    if jar:
        out = tempfile.mkdtemp(prefix="engine-host-lib-")
        atexit.register(shutil.rmtree, out, True)
        with zipfile.ZipFile(jar) as z:
            for f in FILES:
                with open(os.path.join(out, f), "wb") as o:
                    o.write(z.read(RESOURCE + f))
        return out
    for up in range(2, 6):
        base = os.path.abspath(os.path.join(HERE, *([".."] * up)))
        for sibling in ("drishti-engine", os.path.join("..", "drishti-engine")):
            c = os.path.join(base, sibling, CHECKOUT)
            if os.path.isfile(os.path.join(c, "guard.py")):
                return c
    raise RuntimeError("the supervisor's boot.py, channel.py and guard.py were not found: set DRISHTI_WORKER_LIB to their folder, or "
                       "DRISHTI_ENGINE_HOST_JAR to the engine-host JAR (drishti-engine 0.1.2.1 or later)")


LIB = supervisor_lib()
if LIB not in sys.path:
    sys.path.insert(0, LIB)                      # guard and channel, as the supervisor's boot.py puts them first

_HEAD = struct.Struct(">BqqH")
_LEN = struct.Struct(">i")


class Frame:
    def __init__(self, type_, id_, op, body):
        self.type, self.id, self.op, self.body = type_, id_, op, body

    def json(self):
        return json.loads(self.body.decode("utf-8"))

    def text(self):
        return self.body.decode("utf-8")


class Host:
    """One worker process and its channel, driven one call at a time."""

    def __init__(self, tmp_path, engines, mode="warm", isolation="standard", memory=0, cpu_seconds=0, extra_path=()):
        env = {"PATH": os.environ.get("PATH", ""), "PYTHONHASHSEED": "0", "SYSTEMROOT": os.environ.get("SYSTEMROOT", ""),
               "ARROW_DEFAULT_MEMORY_POOL": "system",
               "DRISHTI_WORKER_PATH": os.pathsep.join([SDK, HERE, *extra_path]), "DRISHTI_WORKER_MODE": mode,
               "DRISHTI_WORKER_ISOLATION": isolation, "DRISHTI_WORKER_MEMORY": str(memory), "DRISHTI_WORKER_CPU_SECONDS": str(cpu_seconds),
               "DRISHTI_WORKER_NAME": "test/worker", "DRISHTI_WORKER_WIRE": "1"}
        self.tmp = tmp_path
        self.p = subprocess.Popen([sys.executable, "-I", "-B", os.path.join(LIB, "boot.py"), "engine_python.worker", "--engines", engines],
                                  stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=(None if os.environ.get("WIRE_STDERR") else subprocess.DEVNULL), env=env, cwd=str(tmp_path))
        self.ready = self.read()
        self.n = 0
        self.call_id = 0

    # ---- frames ------------------------------------------------------------------------------------------------------------------
    def read(self):
        head = self.p.stdout.read(_HEAD.size)
        if len(head) < _HEAD.size:
            return None
        t, i, _deadline, ol = _HEAD.unpack(head)
        op = self.p.stdout.read(ol).decode("utf-8") if ol else ""
        (bl,) = _LEN.unpack(self.p.stdout.read(_LEN.size))
        return Frame(t, i, op, self.p.stdout.read(bl) if bl else b"")

    def send(self, type_, id_, op="", body=b"", deadline=0):
        o = op.encode("utf-8")
        self.p.stdin.write(_HEAD.pack(type_, id_, deadline, len(o)) + o + _LEN.pack(len(body)) + body)
        self.p.stdin.flush()

    def ready_words(self):
        return dict(part.partition("=")[::2] for part in self.ready.op.split(";"))

    # ---- calls -------------------------------------------------------------------------------------------------------------------
    def start_call(self, op, body, deadline=0):
        self.call_id += 1
        self.send(CALL, self.call_id, op, json.dumps(body).encode("utf-8"), deadline)
        return self.call_id

    def await_answer(self):
        """The frames until the answer: {"result": dict} or {"error": (code, words)}, plus "progress" (fractions), "started" (pids) and
        "eof" when the process ended before answering."""
        out = {"progress": [], "started": []}
        while True:
            f = self.read()
            if f is None:
                out["eof"] = True
                return out
            if f.type == RESULT:
                out["result"] = f.json()
                return out
            if f.type == ERROR:
                out["error"] = (f.op, f.text())
                return out
            if f.type == PROGRESS:
                out["progress"].append(float(f.text()))
            elif f.type == STARTED:
                out["started"].append(int(f.text()))

    def run(self, kind, engine, scratch_name=None, files=None, **params):
        """One call of the engine with the standard frame `values` (two doubles) unless `files` says otherwise."""
        self.n += 1
        rid = scratch_name or f"r{self.n}"
        scratch = self.tmp / rid
        os.makedirs(scratch / "in", exist_ok=True)
        rel = {}
        for name, blob in (files or {}).items():
            (scratch / "in" / name).write_bytes(blob)
            rel[name] = "in/" + name
        self.start_call(kind, {"id": rid, "engine": engine, "kind": kind, "params": params, "user": "asha", "scratch": str(scratch), "inputs": rel})
        out = self.await_answer()
        out["scratch"] = scratch
        return out

    def cancel(self, call_id):
        self.send(CANCEL, call_id)

    def close(self):
        try:
            self.send(SHUTDOWN, 0)
        except (BrokenPipeError, OSError):
            pass
        try:
            self.p.wait(timeout=10)
        except subprocess.TimeoutExpired:
            self.p.kill()
            self.p.wait()
