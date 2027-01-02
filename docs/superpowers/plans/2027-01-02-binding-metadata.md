# Bindings generated from metadata: implementation plan, pull requests 1 to 3

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** record a read module that has no binding, keep the facts of its answer in a metadata file, generate a binding from that file, and measure this on four modules whose bindings exist.

**Architecture:** the response oracle (`api/core`, test package `oracle`) observes modules without a binding too and writes its facts as JSON under `target/response-oracle/`. `codegen` merges that JSON into `codegen/src/main/resources/bindings/{set}/{path}.tsv` and renders `generated/{Module}Binding.scala` from it. The two meet only in the JSON.

**Tech stack:** Scala 3.9.0, sbt 1.13.1, ujson, scalatest (FlatSpec), the container of `docker/README.md`.

**Spec:** [the design](../specs/2027-01-02-binding-metadata-design.md). Pull requests 4 to 6 of its order get a plan after the decision.

**What came of it:** pull requests 1 and 2 are in the repository. The generator and the trial of pull request 3 were built and measured, and only the trial's [note](../../research/2027-01-02-binding-metadata-trial.md) was kept: no generator, no golden files, no metadata of the four modules and no spec of them is in the repository. What tasks 4 to 6 name was made for the trial. [The next plan](2027-01-02-uniform-bindings.md) brings a generator.

## Corrections to the design

Found while reading the code; the design holds them already.

1. **`usercontribs` takes the place of `categorymembers` in the trial.** `CategoryMembers` is a fixed row with a model written by hand, so a generated selection could not run its spec unchanged. `UserContribs` is a selection, and its user is read in a way of its own (`requiredActorById`), which tests the line between regular and irregular.
2. **A `group` column.** A binding's value often holds several fields (`RecentChanges.ids`), sometimes of several prop values (`visibility`).
3. **`querypage` is recorded with live rows only.** Rows from the cache need `$wgMiserMode`; the keys they add are settled from the source. It has no prop parameter, so its binding is written by hand.
4. **A `*` line of `id-keys.tsv` settles a kind** (basis `table`): a person decided it for every module. Any other kind is a suggestion.

Found while building pull request 1:

5. **More files than Task 1 named.** The account needs `docker/mediawiki/setup.sh`, its trace and `ContainerWiki`; the facts `Seeded` and `Observed`; the run `OracleRun`, `OracleRefusals`, `OracleModules`, `Observer` and `scan/ScanOracle`.
6. **The container has `$wgWatchlistExpiry` on** (stock: off), or `expiry` of `action=watch` would not exist, and the bot password of `Reader.Sysop` has the grants `viewmywatchlist` and `editmywatchlist`.
7. **`EndlessBlock` is the state `Blocked`** under a second name: that block has no end. So nine states are new; the review added two, `DeletedFilePartsSuppressed` and `WatchedSuppressed`, without which keys that a reader may be denied looked always sent.
8. **The bound modules ask for none of the new states' pages, revisions and accounts** (`Catalogue.Recorded`): one request names at most 50, and they were near it. A version scan looks for `Catalogue.bound` only, as it does not observe the recorded modules.
9. **An anonymous reader has no watchlist**, and MediaWiki's seventh example of `watchlist` names an account that the container lacks: both are expected refusals (`OracleRefusals.recorded`, apart from `entries` because a scan would find them stale).
10. **A block with an end adds `blockexpiryformatted` and `blockexpiryrelative` to `allusers`**: two accepted entries of `OracleTable`.

## Global constraints

- Starts from a `main` that has #312 and the kinds `UserName` and `Actor` (pull request 1 of [the user links](2027-01-01-user-links.md)).
- No names of people, accounts, addresses or local paths in files and commits; made-up fixtures (`ExampleUser`, `example.org`). A hit of the private-strings hook is fixed, never bypassed.
- What a server answered is never committed or printed. Recordings stay under `target/`.
- Only the disposable container is written to. Its passwords are never printed or saved.
- An open cell begins with `?`. The generator refuses a file that has one.
- `recordBinding` never changes a settled cell.
- "Always" is never filled in from a recording, only suggested (`?always`).
- No binding of `main` changes, and no metadata file is under `codegen/src/main/resources/bindings/` when pull request 3 ends.
- Code style of `CONTRIBUTING.md`; `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"` passes before each pull request.
- Pushing and opening a pull request are for the session that dispatched the work; merging needs the owner's approval of that pull request.

## Review focus

1. A key that came with several prop values only in the request of all values: its `prop` is open, never a guess (Task 3).
2. A module recorded with no kept row: the command fails and says so, instead of writing an empty file (Task 3).
3. A key whose Scala name is a member of a named tuple (`size`, `map`) or a keyword (`new`, `type`): refused with the line, unless `field` gives another (Task 5).
4. A tab, a line break or a comment end (`*/`) in a note: refused when read, as it would break the file or the scaladoc (Tasks 2 and 5).
5. A second recording with fewer rows, on which a key does not appear: the line stays and is reported as not seen (Task 3).

## Files

| File | Responsibility |
|---|---|
| `api/core/src/test/…/oracle/RecordedModules.scala` (new) | the modules observed without a binding, and what each needs by hand |
| `…/oracle/{Catalogue,Seeder,Seeded,Observed,Report,OracleRun,ResponseOracleSpec}.scala` | the new states, their seeding, the facts, the JSON, the run |
| `codegen/src/main/…/codegen/BindingFile.scala` (new) | the format: read, check, write |
| `codegen/src/main/…/codegen/Recording.scala` (new) | the oracle's JSON as facts |
| `codegen/src/main/…/codegen/BindingMerge.scala` (new) | facts into a file |
| `codegen/src/main/…/codegen/BindingCode.scala` (for the trial, not kept) | a file as Scala |
| `codegen/src/main/…/codegen/Main.scala` | the command |
| `codegen/src/test/resources/bindings/` (new) | made-up files |

---

# Pull request 1: recording without a binding (branch `binding-recording`)

### Task 1: The states and the recorded modules

**Files:** create `RecordedModules.scala`, `RecordedModulesSpec.scala`; modify `Catalogue.scala`, `Seeder.scala`, `SeederSpec.scala`, `SeedContainerSpec.scala`, `Report.scala`, `ReportSpec.scala`, `ResponseOracleSpec.scala`.

**Interfaces — produces:**

```scala
object Catalogue:
  val PartialBlock, RangeBlock, EndlessBlock: StateId
  val Watched, WatchedUntil, WatchedChanged: StateId
  val TitleProtected, TitleProtectedUntil: StateId
  val DeletedFile, DeletedFilePartsHidden, DeletedFilePartsSuppressed: StateId
  val WatchedSuppressed: StateId

object RecordedModules:
  val all: Vector[OracleModule]           // units empty; requests built from ModuleMeta
  val shownBy: Map[StateId, String]       // the module that must show each state
  def of(meta: ModuleMeta, byHand: ByHand): OracleModule
  final case class ByHand(
      rows: KeyPath,
      identityValues: Set[String],        // bkprop=user for blocks
      excludedValues: Set[String],
      restrictedValues: Set[String],
      maps: Set[KeyPath],                 // objects keyed by data: extmetadata, thumburls
      params: Seeded => Vector[(String, ParamValue)]
  )
```

and in `{path}.json` of `Report`: each key gets `"singleValued"` (`KeyFacts.singleValued`) and `"matches"`, the kinds whose seeded ids or names every non-zero value of the key was among (`["PageId"]`, never a value); the module gets `"rows"` (the path), `"keptRows"` (a count), `"keptByReader"` (that count by reader, 0 for one that kept nothing) and `"notAnswered"` (by reader, the prop values no answer of it had although another reader's did: not asked of it, or refused; "never absent" says nothing of that reader and value).

- [x] **Step 1: Failing unit specs.** `RecordedModulesSpec`: the paths are exactly `query+allimages`, `query+blocks`, `query+filearchive`, `query+protectedtitles`, `query+querypage`, `query+watchlist`; none is in `OracleModules.all` (this fails when a module gets its binding and keeps its entry here); `plan` of `query+blocks` has one `PropValue` request for each of the 12 values of its snapshot, and one of all. `SeederSpec`: a seeding makes each new state once, in the scripted wiki. `ReportSpec`: the four new JSON members, and that no value of an answer is in the file.
- [x] **Step 2:** `sbt "core/testOnly *RecordedModulesSpec *SeederSpec *ReportSpec"`; expected: fails to compile, then fails on the new cases.
- [x] **Step 3: Seeding.** All under the run's own titles and the oracle's own accounts.
  - Blocks: the blocked account of each run stays as it is. `PartialBlock` is on a further container account (added to the container's setup beside `ExampleOracleBlocked`, as the other oracle accounts are), for one page and one namespace; `RangeBlock` on `198.51.100.0/24`, an address range for documentation that no spec edits from; `EndlessBlock` is the existing blocked account if its block has no end, else a label on a block that has none. Blocking again uses `reblock`, so a reused container does not fail.
  - Watchlist: `action=watch` by `wiki.request` as the account of `Reader.Sysop`, with and without `expiry`; `WatchedChanged` is edited afterwards by the editor. If that account is one another spec reads the watchlist of, say so in the report and take a new one.
  - `TitleProtected` and `TitleProtectedUntil`: `Protect` with `create=sysop` on titles that do not exist. `DeletedFile`: an upload, then `Delete`; `DeletedFilePartsHidden`: as `OldVersionHidden` hides its parts.
  - Each step goes through the tolerant seeding too (`scan/SeedAttempts`), so an older MediaWiki that lacks one (watchlist expiry) records a gap.
- [x] **Step 4: The run.** `ResponseOracleSpec` observes `RecordedModules.all` after the bound ones, writes their JSON and judges nothing of them, but fails when a module kept no row, when a request was refused that `OracleRefusals` does not expect, or when a new state labels no kept row.
- [x] **Step 5:** the same command passes; then with the container up (`docker/README.md`; do not change Docker's global context) `MEDIAWIKI4S_CONTAINER=1 sbt "core/testOnly *ResponseOracleSpec *SeedContainerSpec"`; expected: all pass, and six new files in `target/response-oracle/`. Then the whole `core/test` with the container, twice on the same one: the new states disturb no other spec, and a reused container works.
- [x] **Step 6:** `api/core/DECISIONS.md`: a line on the cached rows of `querypage`. Commit `The response oracle records modules without a binding`.

---

# Pull request 2: the metadata file (branch `binding-metadata`)

### Task 2: The format

**Files:** create `BindingFile.scala`, `BindingFileSpec.scala`, `codegen/src/test/resources/bindings/example.tsv`.

**Interfaces — produces:**

```scala
enum Cell:
  case Settled(value: String)
  case Open(suggestion: Option[String])   // "?" or "?PageId"

enum Basis: case Recorded, Table, Source

final case class BindingLine(
    key: String, group: Cell, field: Option[String], prop: Cell,
    tpe: Cell, presence: Cell,
    typeBasis: Option[Basis], presenceBasis: Option[Basis], note: String)

final case class BindingFile(
    path: String, rows: String, generator: Boolean,
    default: Option[Vector[String]], unanswered: Vector[String], lines: Vector[BindingLine]):
  def open: Vector[(String, String)]      // key and column of each open cell
  def render: String

object BindingFile:
  def parse(path: String, text: String): BindingFile   // GenerationError with file and line
  val Types: Set[String]
  val Presences: Set[String] = Set("always", "optional", "flag", "none-if-empty")
```

The file begins with `# {head}: {value}` lines (`rows`, `generator`, `default`, `unanswered`), then the header `key group field prop type presence basis note`, then the lines sorted by key. `prop` is `always`, or values joined by `|` (any of them brings the key). `basis` is `{type}/{presence}`, `-` for an open cell. An empty column is written `-`, since an editor that trims lines would cut an empty last one; `-` as `group` is the prop value's name. `Types` holds `ValueKind.Names` without a copy (a spec in `core` or the loader of `NameFiles` compares, as for `id-keys.tsv`), and `String`, `Long`, `Boolean`, `Instant`, `Json`, `actor`, and each in `Vector[…]`.

- [x] **Step 1: Failing spec.** `parse(render(f)) == f` for a file with settled, open and suggested cells; `example.tsv` renders to itself; refused, each with its line number: an unknown type, presence or basis; a line with 7 columns; a key twice; an unsorted line; a settled type without a basis; an open cell with one; a note with `*/`; `flag` with a type other than `Boolean`; `none-if-empty` with a type that is neither an id nor a text.
- [x] **Step 2:** `sbt "codegen/testOnly *BindingFileSpec"` fails to compile. **Step 3:** implement. **Step 4:** it passes.
- [x] **Step 5:** commit `codegen: the metadata file of a module's answer`.

### Task 3: Recording into a file

**The oracle's JSON changes in this pull request too:** each key gets four facts, never with a value: `"falseSeen"`, whether any answer had it as `false`, a baseline's and an example's too, as for the types; and of the answers that are neither: `"timesSeen"` and `"timesOnly"`, whether some or all of its values were times as the API writes them; `"someMatches"`, the kinds of a name that some of its texts were of, and others not. Pull request 1 did not have them. Without them a `flag` cannot be told from a boolean that is written as `false`, nor a time or a name from a text. A recording made before is refused, and the modules are recorded again. Files: `Observed.scala`, `Seeded.scala`, `Report.scala` and their specs in core's tests.

**Files:** create `Recording.scala`, `BindingMerge.scala`, `BindingMergeSpec.scala`, `codegen/src/test/resources/recordings/*.json` (made up); modify `Main.scala`, `MainSpec.scala`, `build.sbt` (alias `recordBinding`), `codegen/CONTRIBUTING.md`, `codegen/CLAUDE.md`.

**Interfaces:**

- Consumes: the JSON of Task 1, `BindingFile`, the `*` lines of `IdKeys`.
- Produces:

```scala
final case class KeyFact(path: String, types: Set[String], presentWith: Set[String],
    singleValued: Boolean, absentIn: Vector[(String, String)], examplesOnly: Boolean,
    zeroOrEmptySeen: Boolean, falseSeen: Boolean, timesSeen: Boolean,
    timesOnly: Boolean, matches: Set[String], someMatches: Set[String])
final case class Recording(path: String, rows: String, keptRows: Int,
    notAnswered: Map[String, Set[String]], keys: Vector[KeyFact], outside: Vector[String])
object Recording:
  def parse(json: String): Recording

object BindingMerge:
  final case class Asked(propValues: Set[String], generator: Boolean)   // from the snapshot
  final case class Merged(file: BindingFile, contradictions: Vector[String], notSeen: Vector[String])
  def apply(recording: Recording, asked: Asked,
      everywhere: Map[String, String], before: Option[BindingFile]): Merged
```

Command: `record-binding {set} {path}`. It writes the file, prints what is open, the keys that the recording lacks and the module's keys outside the rows, and ends with status 1 when there are contradictions (the file keeps its settled cells).

Rules for a fact, the first that fits:

| Column | Rule |
|---|---|
| `prop` | not `singleValued`: `?`; every prop value of the snapshot brought it, and there is none or more than one: `always`; every value that brought any key: `?always`; a boolean never seen `false`, or a module in which some value brought no key at all: `?{values}`; else those values, settled |
| `type` | two JSON types: `?`; `actor` when `user` comes with `anon` or `temp`; a `*` line: that kind, `table`; all its values were times, or the name ends in `timestamp` or `expiry`: `?Instant`; the name suggests a kind: `?{kind}`, with `matches` named in the note when it agrees; all or some texts match one kind of name: `?{kind}`, more kinds: `?`; some values were times: `?`; `matches` of a number alone suggests nothing; else `String`, `Long`, `Boolean` or `Json`, `recorded`, but only suggested under a value of two JSON types or in a nested object whose keys differ between rows |
| `presence` | by the type of the line, settled or suggested: boolean, absent somewhere and never seen `false`: `flag`, in a nested object `?flag`; 0 or `""` seen and the type can be none by it: `?none-if-empty`; absent in some state: `optional`, `recorded`, with the state in the note, but `?optional` for an id, a text, a time or an open type, whose 0 or `""` may mean none too; never absent: `?always` |

These rules hold beside the table:

- A `*` line of `id-keys.tsv` wins over everything recorded, for a key of the row itself whose JSON type it fits; a nested key of that name gets a suggestion, and one that was seen with two JSON types stays open.
- `matches` of a number only supports a kind that the key's name suggests. On every fresh container the ids are small, so `ns` matches `BlockId` and `bitdepth` matches `UserId`.
- A missing or changed match is no evidence against a kind, and never a contradiction: which ids the seeding knows changes with it.
- A boolean that was seen `false` and is absent in some state is `optional`: a missing key is no `false` there. A settled `flag` that was seen `false` is a contradiction.
- A cell is not settled on less than what had left it open. The note holds that (`brought by`, `missing in`, `seen`, `recorded as`, `elements recorded as`, `values match`, `some values match`, `shape`), and a later recording adds to it; each label is in a note once. An open `prop` keeps every value that was seen to bring the key, in the cell or, for `?always`, in the note (`brought by`), and is settled only by a recording that shows all of them and in which every prop value brought some key.
- The same recording reports the same contradictions each time. A type settled by a person (`source`) is excused by a `recorded as`, or for an array's elements an `elements recorded as`, that its note names, and no other; the merge writes that remark only beside an open type.
- Contradictions too: 0 or `""` beside a settled `optional` of an id, a name or a time; a settled prop value that the module does not have; `anon` or `temp` beside a settled `user` of another type than `actor`; another `generator` than the snapshot's; what would not fit a settled cell. A settled prop value that brought no key at all, as a refused one, is none.
- Known limits, all settled as plain types: another JSON type in a state that was not seeded (`sha1`, `false` in an old row without a hash); a number with a fraction that was seen whole only, and an id or a name that neither its key nor a seeded value tells (`associatedpage`, a talk page's title, where no talk page is seeded).
- A reader that got no answer with any value that brought a key is named once, in the head (`# unanswered: Anonymous`), which each recording writes anew, and not in the notes.
- Only keys under `rows` are taken. The others (`query.pages[]` of MediaWiki's generator examples, `limits`) belong to other modules.

- [x] **Step 1: Failing spec,** one made-up recording for each rule above, and: a key seen only in MediaWiki's examples is open in every column; the keys of a folded user (`anon`, `temp`, `userhidden`) have no line of their own; a nested key gets its path; merging the same recording twice changes nothing; a settled cell survives any recording; `always` settled and a state without the key is a contradiction naming key, state and reader; a settled `Long` and a recorded text is one; a settled prop value that did not bring the key is one, but for a flag never seen `false`; a key not seen stays and is in `notSeen`; `keptRows` 0 throws `GenerationError`.
- [x] **Step 2:** `sbt "codegen/testOnly *BindingMergeSpec *MainSpec"` fails. **Step 3:** implement. **Step 4:** it passes.
- [x] **Step 5: On the real recordings.** `sbt "recordBinding core query+protectedtitles"`, and the other five; read each file against the PHP of the module for a rule that wrote something wrong. Fix the rule, with a made-up case in the spec. The six files are not committed. Done: of 612 cells the rules as first written settled 432, 14 of them wrong by the PHP of 1.47: `name` twice, `by`, two keys each under two `metadata[].value`, the prop values of `suppressed`, `logparams.cascade` as a flag, and three keys as `optional` that are none by 0 or `""` too (`userid` twice, `archivename`), found after the first review, and `sha1` as a text twice, found by the second, for which there is no rule. With the rules as they are in the tables now: 367 settled, 2 of them wrong (`sha1`), 245 open. The counts by column after each correction are in [the note](../../research/2027-01-02-binding-metadata-recordings.md).
- [x] **Step 6:** document the command and the format in `codegen/CONTRIBUTING.md`, in `codegen/CLAUDE.md` one sentence and a link (`DocumentsSpec` holds its size). Commit `codegen: recordBinding, a recording merged into the metadata`.

---

# Pull request 3: the generator and the trial (built and measured, not kept but for the note)

The ticked steps were done; their files are not in the repository.

### Task 4: The blind recordings

Done **before** Task 5, so that the generator cannot shape them.

- [x] **Step 1:** a folder `{date}-binding-trial` under `$XDG_CACHE_HOME/mediawiki4s/perf/` (else `~/.cache/mediawiki4s/perf/`) with a README and a script that runs the trial again.
- [x] **Step 2:** with the own lines of `query+allusers`, `query+recentchanges`, `query+logevents` and `query+usercontribs` left out of the table (the `*` lines stay), record the four into the trial's folder and keep them as they are: this is what is measured.
- [x] **Step 3: Settling.** A fresh agent settles each open cell of a copy from MediaWiki 1.47's source, the place in the note. It is told not to open the four binding files, their specs and fixtures, `id-keys.tsv`, `docs.json` or the oracle's tables, and to report if it did.

### Task 5: The generator

**Files** (none of them kept): create `BindingCode.scala`, `BindingCodeSpec.scala`, golden files; modify `Generator.scala`, `GeneratorSpec.scala`, `Main.scala`.

**Interfaces — produces:**

```scala
object BindingCode:
  /** generated/{Module}Binding.scala; GenerationError lists every open cell. */
  def render(config: SetConfig, model: ApiModule, file: BindingFile, params: Rendered): String
```

`Rendered` is what the renderer wrote of the module's parameters: the class, and whether it needs an argument.

The output is `object {Module}Binding` in the set's generated package: one `val` for each group, its `Fields[…, …]` type written out and its scaladoc from the notes; `default`; `apply()`, `apply(fields)`, `apply(fields, params)` by `BindingSupport.selectedList`, or `selectedGenerator` when the head says generator. How a line becomes a field:

| Type and presence | Code |
|---|---|
| `always` | `required[A]("field", gate, "key")` |
| `optional` | `optional[A](…)` |
| `flag` | `flag(…)` |
| `none-if-empty` | `optionalId[A]` for an id, `BindingSupport.optionalText` for a text, `BindingSupport.optionalFilled[A]` for a title, a user or a time |
| `actor` | `BindingSupport.actorByFlags`, for an `always` `requiredActorByFlags` |
| a nested object or array | a case class `{Module}{Key}`, whose reader decodes a selection of the same fields; `BindingSupport.mapOf` for an object keyed by data |

The gate is `Gate.Always` or `Gate.anyOf(…)`. `default` is the head's list, else the groups of the prop parameter's default values. `Generator` renders a binding for each module that has a file; with none, its output is the same as today.

- [x] **Step 1: Failing spec.** `example.tsv` and a made-up module with a nested array render to their golden files; refused: each open cell, all in one message; a field named `size` or `new`; a group whose fields name one label twice; a module whose snapshot has no prop parameter; a prop value the snapshot lacks; a `default` with an unknown group. `generate` without files gives the same map as before.
- [x] **Step 2:** `sbt "codegen/testOnly *BindingCodeSpec *GeneratorSpec"` fails. **Step 3:** implement. **Step 4:** it passes, and `sbt generateModules coverageReport` leaves no change in git.
- [x] **Step 5:** commit `codegen: a binding generated from its metadata`.

Changed while it was built:

- **Nested keys are read by `Fields` too,** not by `requiredKey` and `optionalKey`: each presence then has one form of code, and null means none in both places.
- **Three small readers in `BindingSupport`:** `requiredActorByFlags`, `optionalFilled` and `mapOf`. Without them a user that is always there would be an `Option`, and an empty title or time could not be read as none.
- **The golden files were in core's tests,** not in `codegen`: there they compile, and a spec read made-up answers with them. `example.tsv` has open cells, so it was the case of the refusal, and another made-up file the whole one.
- **The classes are in the binding's object.** `{Module}{Key}` gets `Value` after it where it would be `{Module}Params`, as an enumeration's name does.
- **Only lists.** A `prop` module needs a name for the query engine and a continuation; none of the modules planned is one.
- **Without required arguments only** are there `apply()` and `apply(fields)`.

### Task 6: The trial

- [x] **Step 1: Cells.** A spec in `core`'s tests reads the recorded files and compares `prop`, `type` and `presence` of each line with the existing binding's `Fields` (gate, kind, decoding with and without the key), and prints for each module: settled and right, settled and wrong, open, in the binding and not in the file. It is kept only if it stays useful after the decision.
- [x] **Step 2: Code.** On a branch of its own, never pushed: the four settled files are put where the generator reads them, and each public object becomes an export of the generated one plus what cannot be generated. The existing specs are not changed. Run `core/test`, `extWikimedia/test`, `apidocs/test`, `examples/test` and the bots' `compile`, then the response oracle with the container.
- [x] **Step 3: Figures,** in `docs/research/2027-01-{day}-binding-metadata-trial.md` with versions and conditions: for each module the cells of step 1, the lines written by hand before and after, which specs failed and why, each rule that was written to fit one of the four, and whether the settling agent read something it was told not to.
- [x] **Step 4: The limits,** as the design has them: no settled cell wrong; at least three quarters of the cells not open; the existing specs pass with only the irregular parts by hand. A limit missed is reported as missed. No rule is added after the first count without a second count beside the first.
- [x] **Step 5:** commit the note. The owner decides what follows.

Done: the figures are in [the note](../../research/2027-01-02-binding-metadata-trial.md). The spec of step 1 held only for the trial's files, so it was not kept.

---

## Self-review

- Spec coverage: design 1 is Task 1; 2 is Tasks 2 and 3; 3 is Task 5; 5 is Tasks 4 and 6. Design 4, 6 and 7 wait for the decision.
- The design's "existing specs run unchanged" is why `categorymembers` was replaced (corrections, 1).
