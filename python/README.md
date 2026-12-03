---
# Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>. All rights reserved. Proprietary: see LICENSE.
name: python
summary: The platform python engine (EN-54): one engine on one process pool for every approved Python (measures, columns, transforms, visuals, notebook cells, custom aggregates); replaces Drishti's python, pivot-fn and reactive pools.
status: 0.1.0, built in the Java reactor; passes its kit and the repository guards
modules: [engine (ONE JAR: descriptor, worker package, pool and binding, registered PythonEngine), worker (Python package engine_python, tests)]
lifecycle: init(EngineContext), start() pool up, suspend() no new work, resume() cheap, shutdown() idempotent, no process left
---

# python engine

* Approved code is an INPUT (`code`, contract `platform/code-item@1`: name, version, hash, text, interface, entry, packages); only approved
  code is a row, the text is held to its SHA-384, the hash is in every row (`CODE`) and note. Frames are an OPEN input read as the caller.
* Outputs: `measure`, `column`, `transform`, `visual`, `cell`, `function` (start/add/merge/finish, shards proven equal to one pass), `check`.
* Explain: one `opaque` step per measure cell naming the code and its hash and the workbook cell holding the value (counted by the kit).
* Pools: one supervised set of worker processes a pool, on the host's worker seam (`EngineContext.workers()`, engine API 0.1.3): the
  engine holds a `Worker`, never a process, thread or interpreter path. The unnamed pool `default` is the engine's own options (standard
  sandbox); each entry of the option `pools` is a named pool (`workers {min,max}`, `memory-mb`, `cpu-seconds`, `mode`, `isolation`,
  `timeout-seconds` (the budget of a request that names no deadline; its own deadline replaces it), `batch-share`, `engines`, ...; an unknown key is refused in words). The pool `python` runs the code people write: strict
  and fork on Linux, **off in words** (`ENG-7004`) where the host does not offer the strict sandbox (Windows, macOS); one pool off never
  turns another off. `auto` and the isolation default are resolved from what the host offers, not from the operating system.
* The engine keeps one person's cap (`max-inflight-per-user`: a request over it waits to its deadline, then `ENG-5001`); the supervisor
  orders the rest (interactive before event before batch, batch at most its share), enforces wall time and cancel (fork: the child only),
  and answers a worker's exit as `ENG-7001` with a retry time (the next call starts a new one). Round robin among waiting people is not kept.
* Wire: the worker speaks the supervisor's frames (`channel.py`): the op is the output's kind, the body the request as JSON, the answer
  a result (rows, tables, meta, files as JSON) or an error (`PYT-4002` a refusal in words, `PYT-2072` a limit, `ENG-9000` the code failed).
  `boot.py`, `channel.py` and `guard.py` (the sandbox) are the supervisor's, first on the worker's path; this repository has no copy.
  The worker's tests find them in `DRISHTI_WORKER_LIB` (a folder) or `DRISHTI_ENGINE_HOST_JAR` (the engine-host JAR), else a drishti-engine checkout beside this one.
* Hand-over: table files (the host's Arrow IPC streams, `EngineContext.tableFiles()`) in a per-request private scratch folder, in and out; the engine links no Arrow class. The worker reads and writes them with **pyarrow, which it requires**: a worker on an interpreter without it stops in words naming the install command; setup only checks, nothing is installed automatically. On a host that writes no table files the engine is off in words (`ENG-7006`).
* Kit cases recorded from Drishti's tests: `engine/tck/cases/python/items.yaml`; worker tests in `worker/tests`.
* One JAR, no third-party code inside it (the kit's scan reads every class): the pool starts no process (the host's worker seam does); no Arrow in it either. The kit runs on the packaged JAR; `DRISHTI_PYTHON` names the interpreter the kit's host uses (it needs pyarrow).
