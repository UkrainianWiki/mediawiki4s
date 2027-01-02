# One way to make a binding: implementation plan, up to the decision

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Facts of a module's answer come from MediaWiki's own code by program, and the six new list modules get bindings generated from them.

**Architecture:** A PHP tool feeds made-up rows to MediaWiki in a container and writes facts as JSON under `target/`. `codegen` merges them, then the oracle's recording, into the metadata file, and generates the binding from it. A thin public file by hand exports the generated object.

**Tech stack:** PHP 8.3 in `mediawiki:1.47`, bash, Scala 3.9.0, ujson, scalatest FlatSpec.

**Spec:** [the design](../specs/2027-01-02-uniform-bindings-design.md), after [the first one](../specs/2027-01-02-binding-metadata-design.md) and [its plan](2027-01-02-binding-metadata.md).

## Left for after the decision

None of the six needs them, so they get their own plan if the existing bindings move:

- generated `prop` modules, and records whose keys lie flat in a row (`UserBlock`);
- `--compare` with another MediaWiki version;
- `id-keys.tsv`, `apidocs` and the oracle reading the files;
- joined groups (`# group`): no new module has one to keep.

## Global constraints

- No names of people, accounts, addresses or local paths in files and commits; made-up rows and fixtures (`ExampleUser`, `example.org`). A hit of the private-strings hook is fixed, never bypassed.
- Facts hold key names, JSON types, states, counts and column names, never a value. They stay under `target/`.
- The rows' container has a name of its own, `--network none` and no port; its passwords are made in it and never printed. Other containers and Docker's context are not touched.
- CI needs no container.
- An open cell begins with `?`; the generator refuses a file that has one. No run changes a settled cell.
- No binding of `main` changes. The four modules of the trial get no file under `codegen/src/main/resources/bindings/`.
- `sbt scalafmtCheckAll scalafmtSbtCheck` and `sbt "scalafixAll --check --no-cache"` with `SBT_OPTS=-Xmx5g` pass before each pull request: the lint's cache does not notice a changed rule.
- No `DocumentsSpec` limit is raised.
- Pushing and opening a pull request are for the session that dispatched the work. Each merge needs the owner's approval of that pull request.

## Review focus

1. A selection of one flag alone (`hidden`) on a row that is hidden: it must read as hidden (Tasks 1, 4).
2. A file whose groups or `prop` were edited after the check: the generator refuses it, in CI too (Task 4).
3. A rule for impossible rows that is too wide hides a real state: each rule has a reason and is listed in the facts with how many rows it took out (Task 1).
4. An older wiki that lacks a key: none, never `false` and never a failed row, for a key with a `since` (Task 4).
5. A `querypage` page that is switched off or cached: an error, or its age, and never just an empty or fresh-looking list (Task 7).

## Files

| File | Responsibility |
|---|---|
| `docker/mediawiki/rows/*.php`, `columns.tsv` (new) | rows, requests, counters, facts; what each column of the schema holds |
| `docker/mediawiki/rows/modules/{module}.php` (new) | by hand for a module: columns, impossible rows, scenarios, row code |
| `scripts/binding-rows.sh` (new) | `facts {module}…` and `check {module}…`, each in a container of its own |
| `codegen/…/RowFacts.scala` (new) | the tool's JSON as facts |
| `codegen/…/RowMerge.scala` (new) | those facts into a file |
| `codegen/…/BindingFile.scala` | the new columns, heads and types |
| `codegen/…/BindingCode.scala` | the generator, from the trial's branch |
| `codegen/src/main/resources/bindings/` (new) | `shared.tsv`, `core/query+{module}.tsv` |
| `api/core/…/modules/{Blocks,Watchlist,AllImages,FileArchive,ProtectedTitles,QueryPage}.scala` (new) | the public objects |

---

# Pull request 1: rows through MediaWiki's code (branch `binding-rows`, from `binding-metadata`)

It also brings the design, this plan and the trial's note, reworded where it names files that are not in the repository.

### Task 1: The tool, for the four modules of the experiment

**Files:** create `docker/mediawiki/rows/`, `scripts/binding-rows.sh`, `docs/research/2027-01-02-binding-rows.md`; modify `docker/README.md`, `codegen/CONTRIBUTING.md`.

The experiment's scripts are in the perf folder `2027-01-02-row-combinations`; take them over, as PHP that a reader can follow (its `summary.py` becomes PHP, so that one language is enough).

**Produces:** `target/binding-rows/{path}.json`:

```json
{ "path": "query+logevents", "rows": "query.logevents[]", "mediawiki": "1.47.1",
  "counts": { "possible": 1, "impossible": { "{reason}": 1 } },
  "coverage": { "statements": [60, 60], "outcomes": [52, 52], "never": ["{file}:{line}"],
    "unreachable": { "{file}:{line}": "{reason}" } },
  "readers": ["anonymous", "sysop", "suppressor"], "onlyImpossible": ["{path}"],
  "keys": [ { "path": "logpage", "types": ["integer"], "missing": true, "zero": true, "empty": false,
      "null": false, "falseSeen": false, "onlyImpossible": ["missing"],
      "parts": [["ids"]], "partly": { "{prop}": [676, 877] }, "with": ["{parameter}"],
      "kinds": ["PageId"], "columns": ["logging.log_page"] } ] }
```

`parts` is the design's `prop`: each inner array is a part's alternatives. `kinds` comes from `columns.tsv` (`table.column`, kind), with every kind that fits.

`modules/{module}.php` returns `rowMethod` (or null), `rowCode` (the functions, or two marker lines, whose statements must all run), `columns`, `never` (reason => predicate), `scenarios`.

- [x] **Step 1: The layout and the check of the facts.** `scripts/binding-rows.sh facts logevents` writes the JSON, and fails when a key has a value-like string in any member but the ones above, when a scenario gave no row, or when MediaWiki answered an error that the module's file does not name.
- [x] **Step 2: Known answers.** A self-test `scripts/binding-rows.sh self-test` runs against the four modules and asserts, from the experiment's results: `logevents.logpage` is `PageId`; `actionhidden` has the parts `[["ids","title"]]` with `details` in `partly`; `suppressed` has three parts; `usercontribs.suppressed` has the parts `[["always"],["comment","parsedcomment"]]`; `logid` is never missing; statements 60 of 60 in `logevents`. Run it: it fails on what is not built.
- [x] **Step 3: The parts.** Ask for each prop value alone and for all. A value that gives the key in every row that has it is an alternative. Without one, take the smallest set of values that together do (by size, then by name); values that give it in the same rows are alternatives of one part. `always` stands for no value asked.
- [x] **Step 4: Ranges and the central id.** Ids of each kind have a range of their own (pages from 1,000,000, revisions from 2,000,000 and so on). The central id provider returns the local id plus an offset, so `centralids.local` no longer equals a user id by chance. Self-test: its kinds are empty.
- [x] **Step 5: The check.** `scripts/binding-rows.sh check {module}` reads the metadata file, asks for each field and group with only its own prop values and for all, compares over the possible rows, and prints each difference as `{group}.{key}: {state} as {state}`. Self-test with a made-up file whose group `hidden` asks for `details` only: it must report `userhidden`.
- [x] **Step 6: Time and load.** One module at a time, its readers side by side; `--cpus 6`. Print the seconds of each part. Where a module takes more than three minutes, take fewer pairs and say so in the note, never fewer single changes.
- [x] **Step 7:** the self-test passes from nothing (no container left from before), and no container is left after it, a failed run included. Write the note: the experiment's figures, the five wikis' counts, versions and conditions, what was not reached. `docker/README.md`: the two commands. Commit `Facts of an answer from rows through MediaWiki's code`.

Changed while it was built (the figures are in [the note](../../research/2027-01-02-binding-rows.md)):

- **A share that comes unasked is a part of its own,** `always`, and the smallest set is sought for the other rows. By step 3's rule alone `comment` would be the one part of `usercontribs.suppressed`, since it gives the key in every row; step 2 and the design have `always & comment|parsedcomment`.
- **A prop value gives a key when its value is the same too,** not only when it is there.
- **A row may need two values at once:** `params` of `logevents` comes with `details` and one of `ids` and `title` where an entry has no parameters. So sets of up to three values are asked for.
- **`never` in the coverage** has the outcomes too: `{file}:{line} false`.
- **A module's file returns more:** `prepare`, `errors`, `opaque`, `refused` and `params` ([docker/README.md](../../../docker/README.md#made-up-rows-through-mediawikis-code)).
- **`columns.tsv` has `Instant` as a kind,** so a time has its kind as an id has.
- **The rules about impossible rows are written once** for both ways, over the columns of the tables. A rule about a column that the rows lack says nothing, which mends the experiment's fault with a change without a revision.
- **`check` prints a field alone without a group** (`userhidden: true as absent`), and takes another folder with `--files`. It uses 600 possible rows and the single changes of each scenario, not the pairs. It refuses a file with an open group or `prop`.
- **The parameters of log entries have no part in the tool:** the design keeps them as one line of `Json`.
- **No pair had to be left out:** the slowest module takes 150 seconds, or up to 250 when the computer has other work.
- **Lines that no row can reach** are named in the module's file, each with its reason (`unreachable`): in `allusers` a block by the system, which is never in the database. The JSON lists them apart (`coverage.unreachable`), they do not count as not run, and a named line that did run is an error. So the rule for `always` in Task 3 holds for `allusers` too.
- **Keys that need a parameter** (`recentactions`, `attachedwiki.local`) name it in `with`. A path seen only in impossible rows is in the list `onlyImpossible` of the whole file.
- **`check` refuses what it can't check whole:** a key in no row (unless the module's file names it in `unseen` with a reason), a name in `default` that is no group, a nested key without the line of its parent. It leaves out the selections that a reader may not ask for, and takes other random rows than `facts`.
- **A rule about impossible rows has to hold for imports and maintenance scripts too.** Several did not, and an empty `type` and `action` of a log entry are now possible.
- **The trial's older plan** was reworded as the note was.

---

# Pull request 2: the format and the generator (branch `binding-format`, from `binding-rows`)

### Task 2: The format

**Files:** modify `BindingFile.scala`, `BindingFileSpec.scala`, `BindingMerge.scala`, `BindingMergeSpec.scala`, `example.tsv`; create `codegen/src/main/resources/bindings/shared.tsv`.

**Produces:**

```scala
enum Basis: case Rows, Recorded, Table, Source

/** `ids|title&user`: every part is asked for, and one alternative of each. */
final case class Props(parts: Vector[Vector[String]])

final case class BindingLine(
    key: String, group: Cell, field: Option[String], prop: Cell, tpe: Cell, presence: Cell,
    since: Option[String], columns: Vector[String],
    propBasis: Option[Basis], typeBasis: Option[Basis], presenceBasis: Option[Basis],
    doc: String, note: String):
  def props: Option[Props]                  // None while open

final case class BindingFile(…, model: Option[String], lists: Vector[ClosedList],
    checked: Option[Checked], lines: Vector[BindingLine]):
  def fingerprint: String                   // of every line's key, group, prop and type, and of `default`

final case class ClosedList(name: String, values: Vector[String])
enum Checked: case By(fingerprint: String); case Unchecked(reason: String)
```

Columns, in order: `key group field prop type presence since column basis doc note`. Heads added: `model`, `checked`, and one line a closed list (`# one-of ChangeType: edit, new`). `basis` is `{prop}/{type}/{presence}`. `fingerprint` is the first 16 hex digits of a SHA-256. `shared.tsv` has the types that a file may name though they are not its own: name and Scala path (`ChangeType`, `ua.org.wikimedia.mediawiki4s.modules.RecentChanges.ChangeType`).

One fingerprint for the file does what the design asks for each group: any change of a group changes it.

- [x] **Step 1: Failing spec.** The round trip with every new column and head; lines keep the file's order, and an unsorted file is no error any more; refused with the line number: a `doc` with `::`, `()`, `*/` or a tab; `since` that is not `1.{number}`; a `column` that is not `table.column`; `always` as an alternative beside another; an unknown `one-of`; a closed list nobody uses or named twice; a `basis` of two parts. The fingerprint changes with a key's group, its `prop`, its type (an `actor` is read with its flags) and `default`, and not with `doc`, `note` or the order.
- [x] **Step 2:** `sbt "codegen/testOnly *BindingFileSpec *BindingMergeSpec"` fails. **Step 3:** implement; `BindingMerge` adds new keys after the file's own, those among themselves by name. **Step 4:** it passes.
- [x] **Step 5:** commit `codegen: descriptions, versions, columns and closed lists in the metadata file`.

Changed while it was built:

- The head of a file whose groups can't be checked is `# checked: no, {reason}`; several columns in `column` are joined by `|`.
- A settled `prop` needs a basis, as a type and a presence do, and `rows` is no basis for a `Long`, a closed list or a shared type.
- A `prop` of several parts is not contradicted by a recording in which one of its values did not bring the key: a part alone may give it or not.

### Task 3: Rows into a file

**Files:** create `RowFacts.scala`, `RowMerge.scala`, `RowMergeSpec.scala`, `codegen/src/test/resources/rows/*.json` (made up); modify `Main.scala`, `MainSpec.scala`, `codegen/CONTRIBUTING.md`.

**Produces:** `RowFacts.parse(json: String): RowFacts` and `RowMerge(facts: RowFacts, asked: BindingMerge.Asked, before: Option[BindingFile]): BindingMerge.Merged`. `recordBinding {set} {path}` merges the rows first, then the recording; either may be missing, both may not.

| Cell | Rule |
|---|---|
| `prop` | the parts, settled |
| type | one JSON type: with one kind that kind, with none `String`, `Boolean`, `Json` settled and a number `?Long`; more kinds or types: open, named in the note |
| presence, boolean | null in some row: `optional`; never missing: `always`; missing and never false: `flag`; else `optional` |
| presence, others | id, time, user or title seen as 0, empty or null: `none-if-empty`; missing or null: `optional`; else `always` |
| `always` | settled only when every statement and outcome of the row code ran, those in `coverage.unreachable` left aside; else `?always` |
| `with` | the key needs a parameter of the request beside its prop values: never `always`, and the parameter is named in the note |
| `onlyImpossible` | not used for the cell; told in the note |
| `columns` | as they are; written anew by each run |

A `Namespace` is never `none-if-empty`. A nested key's presence is that in its parent. A closed list is never guessed.

- [x] **Step 1: Failing spec,** a made-up file for each rule, and: a cell settled before by another basis that the rows contradict is reported and stays; the same facts twice change nothing; a recording afterwards in which an `always` key is missing is a contradiction that names both.
- [x] **Step 2:** `sbt "codegen/testOnly *RowMergeSpec *MainSpec"` fails. **Step 3:** implement. **Step 4:** it passes.
- [x] **Step 5: On the four modules,** into a folder under `target/`: compare with the trial's settled files. The differences must be those of the experiment (`logpage`, `centralids.local`, `sha1`) and those that the new rules explain (`title`, whose empty text means none); any other is a fault of the tool or of the merge. The figures go in the note.
- [x] **Step 6:** commit `codegen: facts from rows merged into the metadata`.

Changed while it was built (the figures are in [the note](../../research/2027-01-02-binding-rows.md)):

- **Null alone is read as missing,** so a key that is null in some row and never 0 or empty is `optional`, an id too.
- **A number of which 0 was seen** has an open presence as long as its type is open: 0 means none for an id and nothing of the kind for a `Long`.
- **A suggested type that the recording agrees with is settled,** as `recorded`.
- **The rows are merged once more after the recording,** since a type that the recording settled may settle a presence.
- **A cell that a person settled against the rows** has the basis `source` and `against the rows: presence` in the note; without the note it is reported each time.
- **The keys inside a value settled as `Json`** by the rows or a person get no lines: the parameters of log entries have any shape.
- **A key of a module without prop values** has no group, settled as `-`.
- **Only `anon` and `temp` are read with a user.** `userhidden` has a line of its own; no reader of a user tells it.
- **`recordBinding` names each key that gets no line,** with the reason.

### Task 4: The generator

**Files:** `BindingCode.scala`, `BindingCodeSpec.scala`, the golden files and `BindingSupport` readers of commit `1231a74fe`, with the changes that `binding-trial` made to `codegen/src/main/scala` (both branches are local, not pushed; without them the generator is built from Task 5 of [the earlier plan](2027-01-02-binding-metadata.md) and the table below); modify `api/core/…/modules/BindingSupport.scala` and its spec.

What changes against it:

| Fact | Code |
|---|---|
| parts of `prop` | a gate that asks for one alternative of each part, one that the selection asks for anyway before the first |
| a boolean `always` without `since` | read as false where it is missing |
| any presence with a `since` | `Option`, a boolean too |
| `one-of:Name` | an enum in the binding's object, whose reader names an unknown value, as `RecentChanges.ChangeType`'s does |
| a name of `shared.tsv` | that type, by its given reader |
| `doc` | the scaladoc: `doc`, the prop values, then `None where the wiki has none or does not show it.` for an optional one. `note` is never written |
| no `prop` parameter | a case class named by `# model`, its reader and `keys`, and the entry points of a fixed row (as `AllPages`) |
| rows at a nested path | the path of the head |
| `checked` | refused when it is missing or is not the file's fingerprint; `Unchecked` needs a reason |

- [x] **Step 1: Failing spec.** Golden files for a module with a closed list, a shared type, a `since` and a part joined by `&`; one with a fixed row at a nested path; refusals: a field without `doc`, a stale and a missing `checked`, an unknown shared name. In `core`, `EntriesBindingSpec`: a selection of `suppressed` alone sends one value of each part; a selection that has `title` already sends no second alternative of `ids|title`; a missing boolean reads as false, one with a `since` as `None`.
- [x] **Step 2:** `sbt "codegen/testOnly *BindingCodeSpec *GeneratorSpec" "core/testOnly *EntriesBindingSpec *BindingSupportSpec"` fails. **Step 3:** implement. If `Gate` cannot hold parts, add the case to it in `query`, with its own spec; existing gates keep their meaning. **Step 4:** it passes, and `sbt generateModules coverageReport` leaves no change in git.
- [x] **Step 5:** `codegen/CONTRIBUTING.md`: the whole way, from `binding-rows.sh facts` to the generated file, and who settles what. Full checks of `codegen` and `core` side by side, lint, format, `sbt compatCheck`. Commit `codegen: bindings generated from rows, with descriptions and checked groups`.

Changed while it was built:

- **`Gate` has a new case, `Parts`,** with the constructor `Gate.parts`. A part that is `always` asks for nothing, so `always&comment|parsedcomment` is a plain `Gate.anyOf`.
- **Several fields in a group** have a line each in the scaladoc, with what brings each where that differs. With a `since`, it says which version first sent the value.
- **A closed list fails at a value that is not in it** and names the value.
- **`checked` is asked for of a module without `prop` too.** Whether `check` can ask for its one selection is for Task 5 to see, with `querypage`.
- **A failed `check` takes an old fingerprint out of the file,** and keeps a `no, {reason}`. With a difference that goes too. It writes nothing into a file that was edited while it ran.
- **A line inside a key that `check` does not open** (log parameters) is refused.
- **Alternatives in the scaladoc** are written one by one (`` `leprop=ids` or `leprop=title` ``), since `leprop=ids|title` asks for both.
- **A key that needs a parameter** is refused when its `doc` does not name it.
- **The type `Object`** (JSON that is an object) came with the trial's generator.

---

# Pull request 3: the six modules' files (branch `binding-six-files`, from `main` after 2)

### Task 5: Facts of the six

**Files:** create `docker/mediawiki/rows/modules/{blocks,watchlist,allimages,filearchive,protectedtitles,querypage}.php`, and the six files under `codegen/src/main/resources/bindings/core/`; the generated bindings.

- [ ] **Step 1: The modules' rules.** `watchlist` has a row method (`extractOutputData`); the others get real requests. Each impossible row cites the writer. `querypage` runs one page of each form of row that its special pages have (read `ApiQueryQueryPage` and `QueryPage::getCachedResult` for the forms), live and cached, `$wgMiserMode` on and off.
- [ ] **Step 2: Record.** `binding-rows.sh facts` for the six, the oracle's recording with the container, then `recordBinding` for each. Count the cells settled by `rows`, `recorded` and `table`, and the open ones, before a person touches them.
- [ ] **Step 3: Settle.** Open cells from the PHP, the place in the note. `since` from MediaWiki's release branches: a key that REL1_35 does not write has one. `doc`, field names, groups and order: as `RecentChanges`, `LogEvents` and `ImageInfo` have them where the key means the same. `watchlist`'s kind of change is the shared `ChangeType`; `allimages` uses the types of `ImageInfo`.
- [ ] **Step 4: Check.** `binding-rows.sh check` for the six reports no difference; it writes `checked`. `sbt generateModules coverageReport`, then `core/compile`.
- [ ] **Step 5:** commit `The metadata and the generated bindings of six list modules`. The report lists for each module: the cells by basis, the lines of rules, what had to be settled and why.

---

# Pull request 4: the public bindings (branch `binding-six`, from `main` after 3)

### Task 6: Five regular modules

**Files:** create `Blocks.scala`, `Watchlist.scala`, `AllImages.scala`, `FileArchive.scala`, `ProtectedTitles.scala` in `api/core/…/modules/`, their specs and fixtures; modify what core's `CLAUDE.md` lists for a new binding (`OracleModules`, `RecordedModules` minus them, `TypedBindings`, `id-keys.tsv`, `BindingsOracleSpec`, `BindingStyleSpec`, `docs/coverage.md`); create `BindingLayerSpec.scala`.

- [ ] **Step 1: Failing specs.** For each module: `apply()` sends its default prop values and the limit `max`; a row with everything and a row with everything hidden decode to written-out values (fixtures made up from the facts' states); each flag alone on a hidden row reads true, where that flag can be there. `BindingLayerSpec`: a public file whose module has a metadata file holds only the design's five parts in their order, and those with parts 3 to 5 are in a list with their reasons.
- [ ] **Step 2:** they fail to compile. **Step 3:** write the public files: scaladoc, tier line, export. **Step 4:** the specs pass; then the response oracle with the container, which now probes the five as bound modules.
- [ ] **Step 5:** commit `Typed bindings of blocks, watchlist, allimages, filearchive and protectedtitles`.

### Task 7: `querypage`

**Produces:** `QueryPage(page)` and `QueryPage(params)`, a list of `QueryPage.Row`; `QueryPage.cached(page)`, an `ApiCall` of the first rows with `Option[Instant]` for when they were cached and the page's most results.

- [ ] **Step 1: Failing spec.** A page switched off fails with an error that names it; cached results give their time, live ones `None`; a row of each form decodes; continuation works.
- [ ] **Step 2:** it fails. **Step 3:** implement. **Step 4:** it passes, with the oracle too. **Step 5:** commit `A typed binding of querypage`.

### Task 8: The independent reading and the figures

- [ ] **Step 1:** A fresh agent that built none of it gets the PHP and the finished bindings without the notes. It reads every cell that the rows settled as `always` or as a plain `Long` or `String`, and a random third of the rest (the seed in the note), and reads the six bindings as their user would.
- [ ] **Step 2:** every point is fixed in the tool, the file or the text, or told with the reason. A wrong cell leads back to the rule that made it, with a case in its spec.
- [ ] **Step 3:** `docs/research/2027-01-{day}-six-generated-bindings.md`: the table of the design's decision, filled in, and the hand work of each module. The note gives no recommendation.
- [ ] **Step 4:** full `core/test`, packs, `apidocs`, `examples`, `cli`, the bots' compile, lint without cache, `compatCheck`, and the container's specs, independent parts side by side. Commit.

The owner then decides whether the 34 existing bindings move.

---

## Self-review

- Design 1 is Tasks 1 and 3; 2 is Task 1; 3 is Task 2; 4 is Tasks 1 (steps 3 and 5) and 4; 5 is Tasks 4, 6 and 7; the decision is Task 8. 6, 7 and 8 of the design wait for the decision, as do the parts listed at the top.
- `Checked` is written by Task 1's `check`, in the format of Task 2. In pull request 1 `check` reads and reports only; Task 4 adds the writing, when the format has the head.
- Counts of the experiment in Task 1's self-test are those of 1.47.1; another version changes them, and the self-test says which version it expects.
