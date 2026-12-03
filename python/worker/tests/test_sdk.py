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

"""The compute worker SDK (the python engine specification): the pure-Python Arrow codec (and its agreement with pyarrow when
pyarrow is installed), the sample engine, and the worker's protocol, sandbox and isolation in both modes. Warm mode runs everywhere,
Windows included; fork mode skips on Windows (there is no fork). Nothing here needs a native binary."""
from __future__ import annotations

import array
import os
import signal
import sys
import time

import pytest

import wire
from engine_python import arrow as A
from engine_python.contract import Inputs, Progress, Request
from engine_python.samples.vectors import VectorEngine

HERE = os.path.dirname(os.path.abspath(__file__))
SDK = os.path.normpath(os.path.join(HERE, "..", "src"))
ENGINES = "engine_python.samples.vectors:VectorEngine,fault_engines.faults:FaultEngine"
FAULTS = "fault_engines.faults:FaultEngine"


def sample_table() -> A.Table:
    return A.Table([A.int64("I", [1, None, 3]), A.float64("F", [1.5, 2.5, None]), A.boolean("B", [True, False, None]),
                    A.utf8("S", ["a", None, "héllo"]), A.vectors("V", 2, [1, 2, 3, 4, 5, 6])])


def test_the_codec_round_trips_every_column_type_with_nulls():
    back = A.read(A.to_bytes(sample_table()))
    assert back.to_rows() == [{"I": 1, "F": 1.5, "B": True, "S": "a", "V": [1.0, 2.0]},
                              {"I": None, "F": 2.5, "B": False, "S": None, "V": [3.0, 4.0]},
                              {"I": 3, "F": None, "B": None, "S": "héllo", "V": [5.0, 6.0]}]


def test_a_million_doubles_are_read_without_copying(tmp_path):
    n = 1_000_000
    p = tmp_path / "x.arrows"
    A.write_file(A.Table([A.float64("X", array.array("d", range(n)))]), p)
    t = A.read(str(p))
    col = t.column("X")
    assert isinstance(col.data, memoryview) and len(col) == n
    assert sum(col.data) == n * (n - 1) / 2
    del col
    t.close()


def test_the_codec_agrees_with_pyarrow_both_ways():
    pa = pytest.importorskip("pyarrow")
    pt = pa.ipc.open_stream(A.to_bytes(sample_table())).read_all()
    assert pt.column("S").to_pylist() == ["a", None, "héllo"]
    assert str(pt.schema.field("V").type) == "fixed_size_list<item: double>[2]"
    src = pa.table({"x": pa.array([1, None, 3], pa.int32()), "s": pa.array(["q", None, "r"], pa.large_string()),
                    "v": pa.FixedSizeListArray.from_arrays(pa.array([1.0, 2, 3, 4, 5, 6]), 2)})
    sink = pa.BufferOutputStream()
    with pa.ipc.new_stream(sink, src.schema) as w:
        w.write_table(src, max_chunksize=2)
    back = A.read(sink.getvalue().to_pybytes())
    assert back.to_rows() == [{"x": 1, "s": "q", "v": [1.0, 2.0]}, {"x": None, "s": None, "v": [3.0, 4.0]},
                              {"x": 3, "s": "r", "v": [5.0, 6.0]}]


def test_unsupported_columns_are_refused_in_words():
    pa = pytest.importorskip("pyarrow")
    sink = pa.BufferOutputStream()
    t = pa.table({"d": pa.array([1, 2], pa.date32())})
    with pa.ipc.new_stream(sink, t.schema) as w:
        w.write_table(t)
    with pytest.raises(A.ArrowError, match="column d has Arrow type"):
        A.read(sink.getvalue().to_pybytes())


def _req(kind, scratch, **params):
    return Request(id="r1", kind=kind, params=params, user="asha", roles=(), view_signature="", cls="interactive", seed=0, scratch=str(scratch))


def test_the_sample_engine_sums_columns_and_vectors(tmp_path):
    os.makedirs(tmp_path / "in")
    A.write_file(A.Table([A.float64("X", [1.5, 2.5]), A.int64("K", [2, 3]), A.vectors("PNL", 3, [1, 2, 3, 10, 20, 30])]),
                 tmp_path / "in" / "values.arrows")
    seen = []
    eng = VectorEngine()
    r = eng.compute(_req("sum", tmp_path), Inputs(str(tmp_path), {"values": "in/values.arrows"}), Progress(seen.append))
    assert r.rows == [{"column": "X", "sum": 4.0, "count": 2}, {"column": "K", "sum": 5, "count": 2}]
    assert seen[-1] == {"done": 2, "of": 2}
    r = eng.compute(_req("sum-vectors", tmp_path), Inputs(str(tmp_path), {"values": "in/values.arrows"}), Progress(seen.append))
    assert list(r.tables["total"].column("PNL").vector(0)) == [11.0, 22.0, 33.0]
    assert r.rows[0]["sum"] == 66.0


def test_the_path_sum_engine_adds_paths_day_by_day_in_the_shape_of_its_java_twin(tmp_path):
    from engine_python.contract import ComputeError
    from engine_python.samples.paths import PathSumEngine
    os.makedirs(tmp_path / "in")
    A.write_file(A.Table([A.utf8("BOOK", ["B1", "B1"]), A.vectors("PNL", 3, [1, -2, 3, 10, 20, -30])]), tmp_path / "in" / "values.arrows")
    seen = []
    r = PathSumEngine().compute(_req("sum-vectors", tmp_path), Inputs(str(tmp_path), {"values": "in/values.arrows"}), Progress(seen.append))
    assert r.rows == [{"ROWS": 2, "WIDTH": 3, "SUM": 2.0, "WORST": -27.0, "BEST": 18.0}]
    assert r.tables["total"].column("DAY").to_list() == [1, 2, 3] and r.tables["total"].column("PNL").to_list() == [11.0, 18.0, -27.0]
    assert seen and seen[-1]["done"] == 2
    A.write_file(A.Table([A.utf8("BOOK", ["B1"])]), tmp_path / "in" / "none.arrows")
    with pytest.raises(ComputeError, match="no record of values has a PNL path"):
        PathSumEngine().compute(_req("sum-vectors", tmp_path), Inputs(str(tmp_path), {"values": "in/none.arrows"}), Progress(seen.append))


def Worker(mode, tmp_path):
    """A worker process driven over the supervisor's frames, as the server's supervisor drives it."""
    return wire.Host(tmp_path, ENGINES, mode=mode)


MODES = ["warm"] + ([] if os.name == "nt" else ["fork"])


@pytest.mark.parametrize("mode", MODES)
def test_the_worker_answers_isolates_and_refuses(mode, tmp_path):
    w = Worker(mode, tmp_path)
    try:
        words = w.ready_words()
        assert words["wire"] == "1" and words["mode"] == mode and words["runtime"].startswith("python ")
        assert "sum-vectors" in words["engines"]
        files = {"values": A.to_bytes(A.Table([A.float64("X", [1.0, 2.0])]))}
        out = w.run("echo", "engine_python.samples.vectors:VectorEngine", files=files, a=1)
        assert out["result"]["rows"][0]["params"] == {"a": 1}
        assert A.read(str(tmp_path / "r1" / out["result"]["tables"]["values"])).to_rows() == [{"X": 1.0}, {"X": 2.0}]
        w.run("leak", FAULTS, files=files, value="secret")
        who = w.run("who", FAULTS, files=files)["result"]["rows"][0]
        assert who["leak"] is None                                       # fork: a fresh child; warm: the registered cache cleared
        code, words_ = w.run("socket", FAULTS, files=files)["error"]
        assert code == "PYT-2072" and "network" in words_
        outside = tmp_path / "escaped.txt"
        code, words_ = w.run("write-outside", FAULTS, files=files, path=str(outside))["error"]
        assert code == "PYT-2072" and not outside.exists()
        code, words_ = w.run("boom", FAULTS, files=files)["error"]
        assert code == "ENG-9000" and "secret" not in words_
        assert w.run("progress", FAULTS, files=files)["progress"] == pytest.approx([1 / 3, 2 / 3, 1.0])
        code, words_ = w.run("nonsense", FAULTS, files=files)["error"]
        assert code == "PYT-4002" and "nonsense" in words_                  # a typed refusal in words
    finally:
        w.close()


@pytest.mark.skipif(os.name == "nt", reason="fork mode: there is no fork on Windows")
def test_a_crash_in_fork_mode_kills_only_the_request(tmp_path):
    w = Worker("fork", tmp_path)
    try:
        code, words_ = w.run("crash", FAULTS)["error"]
        assert code == "ENG-7001" and "exit code 9" in words_
        assert w.run("who", FAULTS)["result"]                              # the worker carries on
    finally:
        w.close()


@pytest.mark.skipif(os.name == "nt", reason="fork mode: there is no fork on Windows")
def test_a_cancel_in_fork_mode_kills_the_child_and_the_worker_carries_on(tmp_path):
    w = Worker("fork", tmp_path)
    try:
        os.makedirs(tmp_path / "c1" / "in")
        cid = w.start_call("sleep", {"id": "c1", "engine": FAULTS, "kind": "sleep", "params": {"seconds": 30}, "scratch": str(tmp_path / "c1"), "inputs": {}})
        out = {}
        while not out.get("started"):
            f = w.read()
            if f.type == wire.STARTED:
                out["started"] = int(f.text())
        w.cancel(cid)
        assert w.await_answer()["error"][0] == "ENG-5010"
        assert w.run("who", FAULTS)["result"]
    finally:
        w.close()


@pytest.mark.skipif(not sys.platform.startswith("linux"), reason="the child's death with its worker is Linux's parent-death signal")
def test_a_forked_child_dies_with_its_worker(tmp_path):
    """A worker killed by the host (or by the machine's memory killer) must not leave its request running on: the child answers no one."""
    w = Worker("fork", tmp_path)
    try:
        os.makedirs(tmp_path / "d1" / "in")
        w.start_call("sleep", {"id": "d1", "engine": FAULTS, "kind": "sleep", "params": {"seconds": 30}, "scratch": str(tmp_path / "d1"), "inputs": {}})
        f = w.read()
        while f.type != wire.STARTED:
            f = w.read()
        child = int(f.text())
        time.sleep(0.5)                                     # the child is past its start-up and into its call
        w.p.kill()
        w.p.wait(timeout=10)
        deadline = time.monotonic() + 5
        while time.monotonic() < deadline:
            try:
                os.kill(child, 0)
            except ProcessLookupError:
                return
            time.sleep(0.05)
        os.kill(child, signal.SIGKILL)
        pytest.fail("the request's child outlived its worker")
    finally:
        w.close()
