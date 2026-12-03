<!-- Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>. All rights reserved. Drishti Engines. Proprietary: see LICENSE. -->
# Changelog

## 0.1.0 (2026-12-03)

First release: five engines (capacity, indicators, genomics-workbench, query, python) on drishti-engine 0.1.3. Proven on the final pins: whole reactor `clean install` green with `PythonKitIT` passing, worker pytest green, repository guards green, and the engine-tck 0.1.3 CLI kit on the packaged python JAR (27 cases, 0 Arrow entries).

* **Final fixes before the tag (Fable gate):** a request with no deadline (`Instant.MAX` or none) runs to the pool's `timeout-seconds` budget (it ran with none); the worker cuts record batches by bytes as well as rows (at most about 8 MB), so a wide frame never builds a batch over the host's limit; a transform result the host refuses (`ENG-7008` too big, `ENG-7007` memory busy) is explained in the python engine's words with the host's code.

* **ONE self-contained python engine JAR (lane W2b):** a Drishti host could not host the python engine (the descriptor's `worker:` line is never
  paired with a Java class, so "python" read as not installed; the pool JAR had no registration). Now `python/engine` (artifact
  `engines-python`) is the one JAR: descriptor, worker package, the pool and binding, and `PythonEngine` (no-arg, registered in
  `META-INF/services/com.ash.engine.Engine` like every engine). The `worker:` line is gone from the descriptor, the separate `python/pool`
  module and the kit stand-in `PythonKitEngine` are deleted (one way). The kit runs on the packaged JAR (`KitRun.jar`, as `engine tck run`
  does).
* **Engine 0.1.3 (lane W2c): the python engine on the host's table files, pyarrow in the worker.** Pinned to engine API/host/kit 0.1.3
  (descriptors `api: "0.1.3"`, `Engine-Api: 0.1.3`). `FrameFiles` shrinks to one call, `EngineContext.tableFiles().write(...)`: no `org.apache.arrow`
  import, no allocator, no engine reserve, no provided Arrow dependency, no surefire `--add-opens`. `init` refuses in words (`ENG-7006`) on
  `TableFiles.NONE`, so the engine is off on a host that writes no table files. A result table the worker writes under `out/<output>.arrows`
  (a transform's rows: `ITEM`, `ROW`, `CELLS`) is read by `tableFiles().read(...)`, in place in the host's memory, up to `max-rows`, instead of JSON rows
  capped at 100,000 with a "cut" note (that note is gone). **Owner decision 2026-12-03:** the worker REQUIRES pyarrow. The hand-written
  `arrow.py` (677 lines) is deleted; `frames.py` (read, write, bytes) is the worker's one Arrow place and `Inputs.table(name)` / `Result.tables` are
  `pyarrow.Table`s. A worker whose interpreter lacks pyarrow stops with a sentence that names the install command (nothing is installed for it).
  The sample engines' vector columns are fixed-size lists in pyarrow (the host's table files carry no lists). `PythonKitIT` passes with no
  set-aside (the 0.1.3 kit boots its sibling on a context of its own).
* The pool reads its time from the engine context's clock (the kit's JAR scan rejects `Instant.now`). **Behaviour that changes:** a request's own
  deadline (the host's) is the one the supervisor holds a call to and now stands in for the pool's `timeout-seconds` budget; the budget applies when the request names no deadline (a budget counted on the context clock is a point on a clock that need not be
  the host's wall clock, as the kit's fixed one).
* The python engine on the worker seam (lane W2; engine API 0.1.2, host and kit 0.1.2.1): `PythonPool` is a pool of one `Worker` the host's
  supervisor starts; `WorkerProcess` and `FairQueue` are deleted; the pool makes no process, thread or executor and reads no system
  property or environment variable (`NamesNoHostTest` guards it; the engine-host is a test dependency of the pool only). The worker
  speaks the supervisor's frames (`channel.py`); its `guard.py` is the supervisor's, so the engine's copy is deleted.
* Named pools: the option `pools` (a map of pool name to settings; the unnamed pool is the engine's own options, now `standard` by
  default). `auto` and `strict` resolve from `Workers.offers()`: strict where the host does not offer it, or strict with warm, is a pool
  state `off` with its sentence (`ENG-7004`), never an exception, and one pool off never turns another off. The option `interpreter` is
  removed (the host's one rule finds Python), and so are `queue-interactive`, `queue-event` and `queue-batch` (the supervisor's set queues
  by class). The descriptor's `version` is the pom's (rule V4: 0.1.0) and its `api` is 0.1.2.
* **Behaviour that changes (decision W-1):** the pool's own fair queue gave each person at most `max-inflight-per-user` running requests with
  round robin among people. Kept: the cap, as one counter a person inside the engine (a request over it waits to its deadline, then
  `ENG-5001`). Dropped: round robin among waiting people (the supervisor's set orders by class and knows no user); if round robin is
  wanted it is a fairness key on `Worker.call`, a later engine release. Also not relayed: a worker's progress (the seam carries no progress
  frame to the engine); the answer is the same.
* The worker: a forked request child dies with its worker on Linux (`PR_SET_PDEATHSIG`; a worker killed by the host no longer leaves its
  request running to answer no one); a cancel kills only that child. A warm worker that serves the python engine is replaced after every
  call (`recycle-after` 1 unless the pool says otherwise): the wire has no way for a worker to retire itself, and the code people write
  installs an audit hook that cannot be taken off. The code `PYT-3001` is retired (an unusable Python or sandbox is the supervisor's
  `ENG-7001` and `ENG-7004`); the pool that is off answers `ENG-7004` in its sentence. A second worker set of one name fails loudly (`ENG-5020`). The code people write never runs weaker than strict by default: the
  `python` pool is strict unless its entry names another isolation, and without one an implicit strict pool is made on first use with the
  unnamed pool's sizes. (Engine 0.1.3's kit boots its sibling on its own context: nothing is set aside.)
* Frame hand-over to a worker is bounded by the host's table-file service, which reserves on the instance's budget.

* Workbooks name their row by key (engine kit 0.1.1, laws K1): every engine's book defines `KEY_<OUTPUT>_<KEYCOLUMN>` beside the
  `OUT_<OUTPUT>_<COLUMN>` of the row it names, and builds both names with `Cell.keyName` / `Cell.outName` (no `"OUT_` literal remains;
  `WorkbookNamesOneHomeTest` guards it). The query workbook names the first row that has a number, not `$D$2` by assumption. No engine
  has an optional input, so there is no `optional` declaration and no note.

* `engine-capacity`: the capacity planner as an engine with no inputs; one evaluator of `capacity/planner.yaml`; explanation and workbook
  generated from the expression trees; kit cases recorded from Drishti's browser evaluator.
* `engine-genomics-workbench`: the genomics showcase's cohort figures, cohort matrix, activity by round and leaderboard; kit cases recorded
  from Drishti's showcase fixture and answers. Built and kit-green: the descriptor is read once per class, the meter starts on the kit's
  fixed clock (no system clock), answers round as the expression language and a spreadsheet do (15 significant digits, half away from zero),
  and every required input has its `NOT_FOUND` case. One recorded cell is corrected with its evidence in the case's `source`: the round 3
  median of the showcase protein is 6.888 (the midpoint of 6.739 and 7.036 is exactly 6.8875; Drishti's double arithmetic gives
  6.887499999999999 and so 6.887).
* `engine-indicators`: derived economic figures (change, percentage change, compound growth, mean, spread, z-score, rank); kit cases from an
  independent oracle. Built and kit-green: the standard deviation of the generated workbook sums written-out squared deviations (sheet
  `Deviations`), which every spreadsheet engine evaluates alike.
* `engine-query` (EN-51, the E0 paper-review object of EN-53): pivot views, model queries and derived-kind declarations read into one
  plan; mergeable aggregates as push-down parts (grouped scan when offered, else an exact scan), holistic ones from a scan; totals and
  subtotals as their own units, top N with Others, `calc`, `share_of`, time windows, calculation groups, show-as, money at given rates;
  tidy `cells` and `members`, `changes` through `peer`; explanations and a formula workbook; `exact-path`; kit cases recorded from
  Drishti's formula-parity answers and hand cases. Design: `docs/QUERY_ENGINE.md`.
* The python engine (`python/`) is a module of the `java/` reactor, under the same guards; the pool's kit work folders are made writable
  after the run so `mvn clean` works; the worker that breaks the wire protocol (`ENG-7002`) is shown in `WireTest`.
* `engine-capacity` and `engine-query` built and kit-green: the meter starts unstarted (no system clock); the query kit's formula-parity
  cases are split by topic (four files under the line cap, the 76 cases kept; `tools/query_cases.py` writes them); `not` of a comparison
  with a missing value is unknown, `%` takes the divisor's sign, `avg_once` is the once-summed total per parent (the recorded answers); a
  plan holding `not` or `%` is answered here, not pushed to the host; workbook formulas use only the writer's common set; `changes`
  refuses (`QRY-3004`) when the host offers no answer at the other date; `query.codes.yaml` lists the own codes.
* Every engine implements the lifecycle (`init`, `start`, `suspend`, `resume`, `shutdown`), `health()` and `stats()`.
* Guards: header and file cap, launchers, names no host, no mutable statics, the shape of an engine module.
