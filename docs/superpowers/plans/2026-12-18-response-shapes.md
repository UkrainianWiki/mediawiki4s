# Response shapes across MediaWiki versions: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Compare the response oracle's key facts of the scan's response versions, including the
keys that prop values newer than 1.43 bring, as `target/version-scan/shapes.md` and `shapes.json`.

**Architecture:**
- In the scan's reporting mode only, the `Observer` also asks each newer prop value of the scanned
  version alone, in a shape of its own, `Shape.NewerPropValue`. The answers feed the key facts; the
  refusals and the `Unread` findings of those answers are taken out of the rated output and written
  to `response-oracle/newer-values.json`.
- A pure codegen command, `scan-shapes`, reads every version's `response-oracle/` folder,
  `response.json` and `paraminfo/`, and writes the comparison.

**Tech Stack:** Scala 3.9.0, scalatest (FlatSpec), ujson; bash for `scripts/version-scan.sh`.

**Spec:** `docs/superpowers/specs/2026-12-18-response-shapes-design.md`

## Global Constraints

- The strict oracle (`ResponseOracleSpec`, `Observer.apply(readers)`, `OracleTable`, `OracleRefusals`)
  and the scan's ratings (`ScanTiers`, `ScanReport`, `response.json`'s findings as rated) behave
  exactly as before.
- A request of a newer prop value never produces a rated finding, and its refusal is never a
  `Finding.Refused`.
- `codegen` depends on no project of the build: `ScanShapes` reads JSON with ujson, never `core`'s
  types.
- Output only under `target/version-scan/`. Nothing in `snapshots/`, and no output committed.
- Rendering is deterministic: sorted modules, paths and versions; no times, dates or run ids. Two
  runs over the same files give identical bytes.
- The reference is 1.43 (`ScanShapes.Reference = "1.43"`).
- Code style (CONTRIBUTING.md): no tuple accessors (`_1`), named constants, for-comprehensions,
  no default arguments in new public methods. `sbt scalafmtCheckAll "scalafixAll --check"` must
  pass, and warnings are fatal (a new enum case must be handled in every `match`).
- Privacy rules of CLAUDE.md: no local paths or names in files, fixtures or commits. Fixtures use
  the oracle's own key paths and the container's `Example…` accounts only.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. The hooks
  (`.githooks`) run the private-strings check; a hit is fixed, never bypassed.

## Rulings on the spec

- **R1:** `newerValues` is written as one file per version, `response-oracle/newer-values.json`
  keyed by module, not as a field of each module file. The spec leaves the form to the builder;
  this keeps `Report.write` (shared with the strict run) unchanged. The file also carries
  `paraminfo: true|false`, standing for the spec's `paraminfo: missing` marker, so `response.json`
  and `ResponseJson` stay unchanged.
- **R2:** The header of `shapes.md` names each version's MediaWiki release (`response.json`'s
  `mediawiki`), not a date. The spec's "no times" and "identical bytes" win over its "the date".
- **R3:** The script has no trace-mode test today (`ContainerScriptSpec` reads its text,
  `version-scan.sh` at line 301). Its new parts are pinned the same way, by a text check plus
  `bash -n`.
- **R4:** The prop values a version knows come from its `paraminfo/modules/{path}.json`. For 1.43
  without its own crawl, `snapshots/core/modules/{path}.json` stands in, since it is 1.43. A version
  without either gets no `n/a` cells, and the header says so.

## Review Focus

1. A version with a blocked run (`response.json`'s `blocked` non-null, no `response-oracle/`
   folder) must read `?` in every module, not fail the command or read `—` everywhere. (Task 5)
2. A fixed-row module's keys (`presentWith` `[""]`), and keys with an empty `presentWith`, must read
   `—` when absent, never `n/a`. (Task 5)
3. A newer value that every reader is refused must still appear in "Newer prop values", with its
   codes and no keys. (Tasks 3 and 6)
4. `scan-shapes` with response output but no 1.43 folder must fail with a message naming 1.43, not
   compare against nothing. (Task 6)
5. A module file the oracle did not write on one version (module not observed) beside versions
   that have it: cells `?`, and the row is still shown when the other versions differ. (Task 5)

---

### Task 1: `Shape.NewerPropValue` and the observer's newer values

**Files:**
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Answer.scala`, the `Shape` enum
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Observer.scala`: constructor,
  `plan`, a new factory
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Observed.scala`, line 102: the
  shapes whose paths are `own`, and the presence rule documented at line 57
- Modify: every other `match` on `Shape` that the compiler flags
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ObserverSpec.scala`,
  `ObservedSpec.scala`

**Interfaces:**
- Produces:
  - `Shape.NewerPropValue(value: String)`.
  - `final class Observer(readers, propValues, newerValues: OracleModule => Vector[String], examples)`.
  - `Observer.apply(readers)` unchanged, passing `_ => Vector.empty`.
  - `Observer.forScan(readers: Map[Reader, Wiki[Identity]], newerValues: OracleModule => Vector[String]): Observer`.
  - `Observer.plan(module, seeded, reader, values, newer: Vector[String], examples): Vector[Planned]`.

- [ ] **Step 1: Write the failing tests** in `ObserverSpec`, beside the existing `plan` tests, on the
  spec's existing fixture module:
  - `"plan" should "ask each newer value alone, in its own shape, after 1.43's values"`: given
    `newer = Vector("tempexpired")`, the planned shapes contain
    `Shape.NewerPropValue("tempexpired")` once per call. Its request equals the AllValues request
    with the prop parameter set to `tempexpired` alone. Its `props` are `Set("tempexpired")`.
  - `it should "leave the AllValues request without the newer values"`: the `Shape.AllValues`
    request's prop parameter is the same with and without `newer`.
  - `it should "not ask a newer value that is restricted, as the anonymous reader"`: a value in
    `restrictedValues` gets no `NewerPropValue` request for `Reader.Anonymous`.

  In `ObservedSpec`:
  - `"Observed" should "count a newer value's answer as the module's own and as presence evidence"`:
    an answer of shape `NewerPropValue("x")` holding path `a.b` puts `a.b` in `own`, with
    `presentWith` `Set("x")`.

- [ ] **Step 2: Run** `sbt "core/testOnly *ObserverSpec *ObservedSpec"`. Expected: compile errors
  (no `NewerPropValue`, wrong `plan` arity).

- [ ] **Step 3: Implement.**
  - Add the enum case, documented as "a prop value the scanned version lists and 1.43 lacks, asked
    alone; its answers inform the shapes, never a rating".
  - `plan` yields the newer values after the existing `alone` ones, on the same AllValues request
    and with the same `restricted` filter.
  - `observe` passes `newerValues(module)`.
  - `Observed` treats `NewerPropValue` as it treats `PropValue`.
  - Fix every non-exhaustive `match` the compiler reports, giving the new case `PropValue`'s
    meaning.

- [ ] **Step 4: Run** `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.oracle.*" "core/Test/scalafix --check"`.
  Expected: all pass (the Container-tagged specs cancel without `MEDIAWIKI4S_CONTAINER`).

- [ ] **Step 5: Commit** `oracle: a shape for a prop value newer than 1.43, asked alone`.

### Task 2: the scanned version's newer prop values

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/ScanPropValues.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/ScanPropValuesSpec.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleModules.scala`, only to
  expose `PropName` and the `internalvalues` filter to the package if they are private (no change of
  behaviour)

**Interfaces:**
- Consumes: `OracleModules.propValues(module)`, `ScanTarget.directory(version)`.
- Produces:
  - `object ScanPropValues`.
  - `def available(directory: Path): Boolean`: the file `paraminfo/scan.json` exists.
  - `def newer(directory: Path)(module: OracleModule): Vector[String]`: the values of the module's
    unprefixed parameter `prop` in `{directory}/paraminfo/modules/{path}.json`, without its
    `internalvalues`, minus `OracleModules.propValues(module)`, in the file's order. It is empty
    when the file is missing, has no `prop`, or the module has no binding.

- [ ] **Step 1: Write the failing tests**, each on a temporary directory with a hand-written module
  file in the snapshot's format:
  - `"newer" should "give the version's values that 1.43's lack, in the file's order"`: for
    `query+users`, a file whose `prop` values are 1.43's plus `tempexpired`, then `zz` (both new),
    gives `Vector("tempexpired", "zz")`.
  - `it should "leave out internal values"`: a new value also listed in `internalvalues` is not
    given.
  - `it should "give nothing for a missing file, or for a module without a prop parameter"`:
    `paraminfo` (a fixed row) gives `Vector.empty`, and so does a module whose file is absent.
  - `"available" should "be true only when the crawl's manifest exists"`.

- [ ] **Step 2: Run** `sbt "core/testOnly *ScanPropValuesSpec"`. Expected: compile error.

- [ ] **Step 3: Implement** with ujson and `java.nio.file.Files`, reading the parameter exactly as
  `OracleModules.valuesOf` reads the snapshot's.

- [ ] **Step 4: Run** the spec. Expected: PASS.

- [ ] **Step 5: Commit** `oracle.scan: the scanned version's prop values beyond 1.43's`.

### Task 3: the reporting mode asks them and writes `newer-values.json`

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/NewerValues.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/NewerValuesSpec.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/scan/ScanOracle.scala`, around
  `scan` (line 195) and `judged` (line 231)

**Interfaces:**
- Consumes: `Observer.forScan`, `ScanPropValues.newer` and `available`, `Shape.NewerPropValue`,
  `Observation`, `Refusal`, `Observed`, `Finding.Unread`.
- Produces:
  - `object NewerValues`.
  - `final case class NewerValue(value: String, refused: Map[Reader, String], keys: Vector[String])`.
  - `def split(observation: Observation): (rated: Observation, newerRefusals: Vector[Refusal])`, a
    named tuple: `rated` is the observation without the answers and refusals whose shape is
    `NewerPropValue`; `newerRefusals` are those refusals.
  - `def of(newer: Vector[String], newerRefusals: Seq[Refusal], observed: Observed): Vector[NewerValue]`.
    `keys` are the shown paths whose `presentWith` contains the value, sorted.
  - `def write(file: Path, paraminfo: Boolean, modules: Map[String, Vector[NewerValue]]): Unit`.
    The layout is `{"paraminfo": bool, "modules": {path: [{"value", "refused": {reader: code}, "keys": [...]}]}}`,
    modules and values sorted, through `ScanJson.write`'s formatting.
  - `NewerValues.FileName = "newer-values.json"`.

- [ ] **Step 1: Write the failing tests** in `NewerValuesSpec`:
  - `"split" should "take out only the newer values' refusals"`: of a `Refused` with
    `PropValue("a")` and one with `NewerPropValue("b")`, `rated` keeps the first and
    `newerRefusals` the second.
  - `"of" should "give each value's refusal codes by reader and the keys it brought"`, including a
    value refused for all three readers: `refused` has three entries and `keys` is empty.
  - `"split" should "take out the newer values' answers too, so the rated observation is what it was without them"`.
  - `"write" should "write sorted modules and values, and the paraminfo flag"`: the exact JSON text
    for two modules, the second given first.

- [ ] **Step 2: Run** `sbt "core/testOnly *NewerValuesSpec"`. Expected: compile error.

- [ ] **Step 3: Implement `NewerValues`.** Then wire `ScanOracle`:
  - `scan` builds `Observer.forScan(readers, ScanPropValues.newer(directory))`; pass `directory`
    in.
  - `judged` splits the observation and gives `OracleRun.judge` the `rated` one, so the module's
    verdict is exactly what it would be without the newer values (ruling of the pre-flight scan).
    It then replaces the run's `observed` with `Observed(module.path, module.rows, all answers,
    seeded, module.maps)`, so the module files and schemas carry the newer values' keys, and keeps
    the module's `NewerValue`s (from that `Observed`) in the `Judged`.
  - After `OracleRun.report` (which clears `response-oracle/`), `NewerValues.write` writes
    `response-oracle/newer-values.json`, with `paraminfo = ScanPropValues.available(directory)`.
  - A blocked run writes no file, since the folder is removed.

- [ ] **Step 4: Run** `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.oracle.*" "core/Test/scalafix --check"`.
  Expected: all pass, `ResponseJsonSpec` and the strict specs unchanged.

- [ ] **Step 5: Commit** `oracle.scan: ask the version's newer prop values, outside the ratings`.

### Task 4: the script, `response`'s crawl and `shapes`

**Files:**
- Modify: `scripts/version-scan.sh`: `response_version` (line 208), a new `shapes`, `all`
  (line 304), `usage`, and the header comment's command list
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/container/ContainerScriptSpec.scala`,
  beside the check at line 301

**Interfaces:**
- Consumes: `codegen/run scan-crawl {v} {endpoint}` (exists) and `codegen/run scan-shapes`
  (Task 6).
- Produces:
  - `scripts/version-scan.sh shapes`, which takes no versions (exit 2 with any) and runs
    `sbt "codegen/run scan-shapes"`.
  - `all` runs `"$self" shapes` after `report`; its failure sets `status=1` like the others.

- [ ] **Step 1: Write the failing test** in `ContainerScriptSpec`:
  - `it should "crawl a response version without its paraminfo, and offer shapes"`: the script's
    text contains `paraminfo/scan.json`, `scan-crawl` inside `response_version`, the command line
    `sbt "codegen/run scan-shapes"`, and `"$self" shapes` after `"$self" report`.
  - `bash -n scripts/version-scan.sh` exits 0, run through the spec's existing process helper.

- [ ] **Step 2: Run** `sbt "core/testOnly *ContainerScriptSpec"`. Expected: the new case fails.

- [ ] **Step 3: Implement.** In `response_version`, after `start_version` and before the oracle:
  - when `$ROOT/target/version-scan/$v/paraminfo/scan.json` is missing, run
    `sbt "codegen/run scan-crawl $v $URL"`;
  - its failure prints `version-scan: $v: the crawl failed; the oracle asks 1.43's prop values only`
    to stderr and goes on.

  Keep the exit-status contract (0, 1, 2, 3) as documented at the top of the script.

- [ ] **Step 4: Run** the spec, and `bash -n scripts/version-scan.sh`. Expected: PASS.

- [ ] **Step 5: Commit** `version-scan: crawl a response version's paraminfo when missing; shapes`.

### Task 5: `ScanShapes`, reading and comparing

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanShapes.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanPaths.scala`: add
  `ResponseOracle = "response-oracle"`, `NewerValues = "newer-values.json"`,
  `Shapes = "shapes.md"`, `ShapesJson = "shapes.json"`
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanShapesSpec.scala`, with
  fixtures under `codegen/src/test/resources/scan-shapes/{case}/{version}/…`

**Interfaces:**
- Produces, in `object ScanShapes`:
  - `val Reference = "1.43"`.
  - `final case class Facts(types: Vector[String], presentWith: Vector[String], optional: Boolean, zeroOrEmpty: Boolean, examplesOnly: Boolean)`.
    `optional` is a non-empty `absentIn`; the vectors are sorted.
  - `enum Cell { case Present(facts: Facts); case UnknownProp; case Absent(gap: Boolean); case NotObserved }`.
  - `final case class VersionInput(version: String, mediawiki: Option[String], blocked: Option[String], gaps: Int, propValues: Option[Map[String, Set[String]]], modules: Map[String, Map[String, Facts]], newer: Map[String, Vector[NewerValueIn]])`.
    `propValues` is by module; None without `paraminfo` (and for 1.43 without either source, R4).
    `modules` holds the module files that exist.
  - `final case class NewerValueIn(value: String, refused: Map[String, String], keys: Vector[String])`.
  - `final case class Row(module: String, path: String, cells: Vector[VersionCell])` and
    `final case class VersionCell(version: String, cell: Cell)`.
  - `def read(scanRoot: Path, snapshotRoot: Path): Either[String, Vector[VersionInput]]`: the
    versions with a `response.json`, in version order. It is a `Left` naming the folder when there
    are none, and a `Left` naming 1.43 when 1.43 is not among them.
  - `def rows(inputs: Vector[VersionInput]): Vector[Row]`: every key path of every module, sorted by
    module then path, a cell per version, by the spec's table and the bringing-props rule. A
    version with `blocked`, or without the module's file, gives `NotObserved`. An absent cell is
    `Absent(gap = gaps > 0)`.
  - `def shown(row: Row): Boolean`: the cells, ignoring `NotObserved`, are not all equal.
    `Present` cells compare by their `Facts`.

- [ ] **Step 1: Write the failing tests** on fixture folders of 1.35, 1.43 and 1.47:
  - `"rows" should "mark a key the version sends as Present with its facts"`.
  - `it should "read a key whose bringing props the version lacks as UnknownProp"`: path `p` with a
    1.43 `presentWith` of `["tocdata"]`, on 1.35 whose `parse` values lack `tocdata`.
  - `it should "read a fixed row's or an empty-presentWith key as Absent, never UnknownProp"` (Review
    Focus 2).
  - `it should "take the newer versions' presentWith as the bringing props of a key 1.43 lacks"`.
  - `it should "read every cell of a blocked version as NotObserved"` (Review Focus 1).
  - `it should "read a module without its file on a version as NotObserved"` (Review Focus 5).
  - `it should "mark absences on a version with a seeding gap"`: `Absent(true)`.
  - `"shown" should "hide a row equal on every observed version"`.
  - `"read" should "fail naming the folder without any response output, and naming 1.43 without it"`
    (Review Focus 4).
  - `it should "stand snapshots/core in for 1.43's prop values without its paraminfo"` (R4).

- [ ] **Step 2: Run** `sbt "codegen/testOnly *ScanShapesSpec"`. Expected: compile error.

- [ ] **Step 3: Implement** with ujson. A module file's `keys` give `path`, `types`, `presentWith`,
  `absentIn`, `zeroOrEmptySeen` and `fromExamplesOnly`. `response.json` gives `mediawiki`, `blocked`
  (its `step` when non-null) and the sizes of `gaps` and `stateGaps`. A prop parameter's values are
  read as `ScanDiff` reads a module file.

- [ ] **Step 4: Run** the spec. Expected: PASS.

- [ ] **Step 5: Commit** `codegen: read and compare the response shapes of the scanned versions`.

### Task 6: rendering, the `scan-shapes` command and the docs

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScanShapes.scala`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala`: usage (line 20),
  dispatch (line 68) and the scaladoc (line 15)
- Modify: `CLAUDE.md`, `CONTRIBUTING.md` ("The version scan")
- Test: `ScanShapesSpec`, plus a golden file
  `codegen/src/test/resources/scan-shapes/golden/shapes.md`

**Interfaces:**
- Consumes: Task 5.
- Produces:
  - `final case class Summary(version: String, added: Int, dropped: Int, becameOptional: Int, noLongerOptional: Int, typeChanged: Int, gateChanged: Int, newerAsked: Int, newerRefused: Int)`.
  - `def summaries(inputs: Vector[VersionInput], rows: Vector[Row]): Vector[Summary]`: one per
    version but 1.43, counted against 1.43 over all rows (shown or not). `dropped` counts `Absent`
    cells only, never `UnknownProp`.
  - `def markdown(inputs: Vector[VersionInput], rows: Vector[Row]): String`.
  - `def json(inputs: Vector[VersionInput], rows: Vector[Row]): ujson.Obj`.
  - `def run(scanRoot: Path, snapshotRoot: Path): Either[String, String]`: writes `shapes.md` and
    `shapes.json` under `scanRoot` and gives the line `target/version-scan/shapes.md: {n} modules,
    {m} rows shown, {k} newer values` (as the other scan commands give theirs).
  - `codegen/run scan-shapes` calls it with the repository root's `target/version-scan` and
    `snapshots/core`.

- [ ] **Step 1: Write the failing tests:**
  - `"summaries" should "count each change against 1.43"`: one fixture row per counter, the exact
    `Summary`.
  - `"markdown" should "render the sections in order"`: the header, "Against 1.43", "Newer prop
    values", "By module" and the legend. The exact output equals the golden file.
  - A present cell is `✓` with its marks, joined by spaces: `opt`, `0`, `ex`, `t:{types joined by
    ,}`, `g:{props joined by ,}`. The type and gate marks appear only when they differ from 1.43's,
    and always for a key 1.43 lacks. The other cells are `n/a`, `—`, `—*` and `?`.
  - The header names each version as `{version} ({mediawiki})`, the blocked ones with their step,
    and those without `paraminfo`.
  - `it should "render identical bytes twice"`.
  - `"json" should "keep every row, shown or not, with each version's facts"`.
  - `"run" should "write both files and give the summary line"`, on a temporary copy of a fixture.

- [ ] **Step 2: Run** `sbt "codegen/testOnly *ScanShapesSpec"`. Expected: FAIL.

- [ ] **Step 3: Implement**, then document:
  - **CLAUDE.md:** the version-scan command block gains
    `scripts/version-scan.sh shapes   # target/version-scan/shapes.md and shapes.json: each response version's key facts against 1.43's`.
    The codegen module line gains `scan-shapes`. One sentence says that the response run also asks
    the version's own prop values beyond 1.43's (`Shape.NewerPropValue`, `newer-values.json`),
    which inform the shapes and never the ratings, and that `response` crawls a version's
    `paraminfo` when it is missing.
  - **CONTRIBUTING.md:** the same, in "The version scan".

- [ ] **Step 4: Run** `sbt "codegen/test" scalafmtCheckAll "scalafixAll --check"`. Expected: all
  pass.

- [ ] **Step 5: Commit** `codegen: scan-shapes, the response shapes of the scanned versions`.

### Task 7: the live run (verification, nothing committed)

**Files:** none changed. If the run shows a defect, fix it in the task that owns the code, with a
test, and commit there.

- [ ] **Step 1:** Note `docker ps --format '{{.Names}}'`. The same containers must run at the end.
  Start Docker only if it is off, and note that this step started it.
- [ ] **Step 2: Run** `scripts/version-scan.sh response 1.35 1.39 1.43 1.47 1.48`, then
  `scripts/version-scan.sh shapes`. Expected: both exit 0. Each version's
  `response-oracle/newer-values.json` exists, with `paraminfo: true` (the 2026-12-18 crawls are
  still under `target/`).
- [ ] **Step 3: Check** `shapes.md`:
  - "Newer prop values" lists, for 1.47 and 1.48, exactly the nine values: `parse` `parseroutput`;
    `query+users` and `query+allusers` `tempexpired`; `query+info` and `query+userinfo`
    `watchlistlabels`; `query+siteinfo` `copyuploaddomains`, `crosssiteajaxdomains`,
    `doubleunderscores`, `sbom`. Each has its keys or its refusal codes.
  - The 1.43 control is in no `Summary`.
  - The scan's ratings are unchanged: `scripts/version-scan.sh report` and a `diff` of the report's
    grids against the 2026-12-18 render in the scratchpad show no change to the five versions'
    columns.
- [ ] **Step 4: Run** `scripts/version-scan.sh shapes` again and `cmp` the two `shapes.md`.
  Expected: identical.
- [ ] **Step 5: Strict oracle unchanged:** only while the everyday project
  (`docker compose -p mediawiki4s-mediawiki ps -a`) has no container, since `down` removes its volumes too;
  if it has one, skip this step and say so. `scripts/mediawiki-container.sh up`,
  `eval "$(scripts/mediawiki-container.sh env)"` (its output holds passwords: never print it),
  `sbt "core/testOnly *ResponseOracleSpec *SeedContainerSpec *ObserverContainerSpec"`. Expected: as
  before (36/36), then `scripts/mediawiki-container.sh down`.
- [ ] **Step 6: Clean up:** `docker compose -p mediawiki4s-version-scan ps -a` is empty, the
  containers of Step 1 run, and the engine is stopped only if Step 1 started it.

## Pull request

- **One pull request,** `response-shapes`, against `main`: Tasks 1 to 6 with the design and this
  plan. Its description carries Task 7's outcome: the nine values and what they brought, and the
  1.43-to-1.47 summary line.
- No generated code is touched, so there is no second pull request.
- It merges only on the owner's explicit approval.
