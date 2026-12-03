---
# Copyright (c) 2026 Ashutosh Sinha <ajsinha@gmail.com>. All rights reserved. Drishti Engines. Proprietary: see LICENSE.
name: Drishti Engines
summary: >-
  The first-party platform engines of the Drishti family, one Maven module and one JAR each: capacity (the capacity planner, no inputs),
  genomics-workbench (the genomics showcase's computations), indicators (derived economic figures), query (the pivot and BI query engine)
  and python (approved Python on one process pool). Each is a function from contract tables to tables with its descriptor (and the product
  id a licence grants) and its kit cases, and each rides on the engine API's `EngineBase`.
status: 0.1.0 on engine-api 0.1.3 (host and kit 0.1.3); all five engines are built and pass their unit tests and the whole kit (laws, recorded cases, explanations, workbooks, gates); python is in the Java reactor under the guards
coordinates: {groupId: com.ash.engines, artifacts: [engine-capacity, engine-genomics-workbench, engine-indicators, engine-query, engines-python]}
java: 21
modules: [engine-capacity, engine-genomics-workbench, engine-indicators, engine-query, python (engine, pool), engines-guards]
depends-on: [engine-api 0.1.3 (provided: drishti-engine 0.1.3), pyarrow (the python engine's worker interpreter; checked, never installed), tools-xlsx 1.1.0 (provided: the workbook writer), engine-tck and engine-cli (test: the kit)]
commands: {build: "cd java && ./mvnw clean verify", kit: "java -jar engine-tck-<v>-cli.jar tck run --engine <jar> --cases <dir> --out <dir>"}
consumers: [Drishti (the host, from H2): the base distribution includes these JARs in <home>/lib/engines]
design: docs/plans/ENGINE_INTEGRATION_DESIGN.md in the Drishti repository (sections 2, 14 and the owner direction of 2026-11-22)
licence: proprietary (LICENSE)
---

# Drishti Engines

First-party **platform engines**, one module and one JAR each, built on the
[drishti-engine](https://github.com/drishti-platform/drishti-engine) API and proven by its kit. None is compiled into a host: a host loads
each JAR from its lib folder, checks the versions it was built against and the licence's product id, and binds it by configuration.

| Engine | JAR | Product id | Inputs | Outputs | What it replaces |
|---|---|---|---|---|---|
| `capacity` | `engine-capacity` | `drishti-platform` | none (a calculator over parameters) | `figures`, `lines`, `catalogue` | the planner's three evaluators of one file (browser, `tools/sizing_planner.py`, the workbook template): one evaluator of `capacity/planner.yaml`, the explanation and the workbook generated from its steps (EN-55) |
| `genomics-workbench` | `engine-genomics-workbench` | `drishti-genomics` | nine contracts of the genomics and protein packs | `summary`, `matrix-genes`, `matrix-cells`, `rounds`, `leaderboard` | `GenomicsBoard` and `ProteinBench` figures (summary, cohort matrix, activity by round, leaderboard) |
| `indicators` | `engine-indicators` | `drishti-economy` | rows with `ECONOMY`, `INDICATOR`, `YEAR` (integer), `VALUE`, `UNIT`; Drishti binds the `macro-indicator` kind (`HISTORY` items) | `series`, `ranks` | nothing: the economy module computes no derived series today, so this is born as an engine |
| `python` | `python/engine` (one JAR: descriptor, worker package, pool and binding) | `drishti-platform` | approved code (`code`, `platform/code-item@1`) and open frames | `measure`, `column`, `transform`, `visual`, `cell`, `function`, `check` | Drishti's python, pivot-function and reactive pools: named pools of workers on the host's worker seam (the supervisor starts them), strict sandbox for the code people write. The pool is host-side code (a JAR's kit scan forbids starting a process); see [python/README.md](python/README.md) |
| `query` | `engine-query` | `drishti-platform` | one open input, `tables`: any table the request's document names, read as the caller | `cells`, `members`, `changes` | Drishti's two query stacks, the pivot core and the BI query engine (each with its own DuckDB), and derived kinds: one planner, one executor path through the host's grouped scan (EN-51). Design and E0 open points: [docs/QUERY_ENGINE.md](docs/QUERY_ENGINE.md) |

## Parity data

Each engine's kit cases carry answers recorded from the code it replaces, so parity can be proven later by running the kit against the host.

* `capacity`: `tools/capacity_cases.py --drishti <checkout>` records the figures of Drishti's own browser evaluator
  (`drishti_capacity.js` under Node) over `capacity/planner.yaml` at the three shapes of Drishti's committed test vectors (production, benchmark,
  large Java 25 with exposure) and two collector shapes, at full precision. The planner file is a verbatim copy; this repository becomes its home.
* `genomics-workbench`: `tools/genomics_cases.py --drishti <checkout>` copies the inputs of Drishti's `ShowcaseTest` fixture (60 samples, 300
  variants, a 40-residue protein, three design rounds) into the cases and the expected tables from Drishti's committed `answers.json`.
* `query`: `tools/query_cases.py [--drishti <checkout>]` copies Drishti's pivot formula-parity corpus and `answers.json` (76 formulas over
  regions by desks with every total) under `java/engine-query/tck/parity/`, writes `PivotFixture`'s 3,000 seeded rows with a port of
  `java.util.Random`, and one case per formula; `tck/cases/query/pivot.yaml` holds the hand cases.
* `indicators`: `tools/indicators_cases.py` writes cases from an independent Python oracle over nine series (no Drishti code to record).

`tools/capacity_descriptor.py` writes the capacity descriptor from the planner file (every planner input is a parameter), so the two cannot drift.

## Build and run in the IDE

JDK 21. Build the engine API first (`drishti-engine`, `engine-api`, host and kit `0.1.3`) so `engine-api`, `engine-tck` and `engine-cli` are in the local repository, then
`cd java && ./mvnw clean verify`. The python engine's worker needs **pyarrow** in its interpreter (`DRISHTI_PYTHON` names the one the integration tests use): this build only checks for it; if it is missing, install it yourself, e.g. `<python> -m pip install pyarrow`. IntelliJ launchers are in `run-configs/`, VS Code tasks of the same names in `drishti-engines.code-workspace`.

## Binding the two small engines

* `genomics-workbench` (product `drishti-genomics`): bind the nine contracts of `genomics/*@1` and `protein/*@1` (`study-sample`,
  `variant-call`, `study-variant`, `study-gene`, `cnv-segment`, `protein`, `design`, `design-mutation`, `design-round`) as inputs of one
  session (`mode: session`, no snapshot dimensions). The visibility is a row rule on `study-sample` and `variant-call` and
  `cnv-segment` by `SAMPLE_ID`, so one shared session serves every viewer. Outputs: `summary`, `matrix-genes`, `matrix-cells`, `rounds`,
  `leaderboard`; parameters `cohort`, `cluster`, `box`, `samples`, `gene`, `genes-wanted`, `protein`, `round`, `n`. A missing table is a
  `NOT_FOUND` answer naming it. Rounding is the expression language's (15 significant digits, half away from zero).
* `indicators` (product `drishti-economy`): bind any rows with `ECONOMY`, `INDICATOR`, `YEAR` (integer), `VALUE`, `UNIT` (one row per
  observation) as the one input (Drishti binds its `macro-indicator` kind, `HISTORY` items); row rule by `ECONOMY`. Outputs: `series` (latest, change, percentage change, compound growth, mean,
  standard deviation, z-score) and `ranks`; parameters `years`, `indicator`. The request must carry the row rule on `observation`.

## Engine obligations

Every engine here extends `com.ash.engine.EngineBase`, which writes once what an engine shares (specification 7.1, 7.4, 7.5):

- the five lifecycle methods `init`, `start`, `suspend`, `resume`, `shutdown`, with their transition rules (a call in a state that does not
  allow it is `ENG-5020` and changes nothing; a hook that throws leaves the engine FAILED with its words);
- `Health health()`: UP, DEGRADED, DOWN or SUSPENDED, always in agreement with the lifecycle state, one reason line per failed check;
  an engine that can be impaired while running names why in `healthReasons()` (the python engine: its worker pool is not running);
- `EngineStats stats()` from the one meter (requests asked/answered/refused/failed/cancelled, latency, rows and bytes, cache, sessions,
  queue depth, last activity), and `requireServing()` for a session that is refused while suspended (`ENG-5023`) or not running.

An engine writes only its own work: the hooks `onInit`, `onStart`, `onSuspend`, `onResume`, `onShutdown`, and its sessions. `health()` and
`stats()` are cheap, never block and never do I/O. The kit's lifecycle and observability laws prove them; an engine that fails them is not
released. The python binding takes its descriptor from the host (one class serves every engine written in Python), so it holds a base by
composition; the registered `PythonEngine` extends it through the binding. The same holds for every engine in drishti-risk.

Author: Ashutosh Sinha. Proprietary. All rights reserved (see [LICENSE](LICENSE)).
