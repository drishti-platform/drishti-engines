<!-- Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>. All rights reserved. Drishti Engines. Proprietary: see LICENSE. -->
# Changelog

## 0.1.1-SNAPSHOT (unreleased)

* Workbooks name their row by key (engine kit 0.1.1, laws K1): every engine's book defines `KEY_<OUTPUT>_<KEYCOLUMN>` beside the
  `OUT_<OUTPUT>_<COLUMN>` of the row it names, and builds both names with `Cell.keyName` / `Cell.outName` (no `"OUT_` literal remains;
  `WorkbookNamesOneHomeTest` guards it). The query workbook names the first row that has a number, not `$D$2` by assumption. No engine
  has an optional input, so there is no `optional` declaration and no note.

## 0.1.0-SNAPSHOT (unreleased)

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
