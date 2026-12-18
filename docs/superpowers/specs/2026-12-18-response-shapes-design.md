# Response shapes across MediaWiki versions: design

## Intent

The version scan (`scripts/version-scan.sh`) rates whether each typed binding still works on
MediaWiki 1.27 to 1.48. The next decision it should inform is whether to move the reference version
of `snapshots/core/` from 1.43 to 1.47, the current long-term-support release. That move would change
the generated classes and, in a second pull request, the bindings: new fields for keys that 1.47
sends, other keys becoming optional or plain.

Today the scan's response layer can't show that. It answers "does the binding still read what it
needs?", not "how has the answer changed?". It also asks only for the prop values that 1.43 knows.
This design adds a **comparison of response shapes**: for each module of a typed core read binding,
it lists the key paths the server sent on each version of the response layer, and how they differ.
That includes the keys that prop values new after 1.43 bring.

## Goals

- For each module the response oracle observes, and each version of the response layer that is
  supported (1.35, 1.39, 1.43, 1.47 and 1.48), show the key paths that differ between versions:
  - a key added or never seen;
  - a key that some seeded state leaves out (it becomes or stops being optional);
  - a change in the JSON types;
  - a change in the prop values that bring the key;
  - a change in whether 0 or `""` was seen.
- Observe the keys of the prop values a version has beyond 1.43's (on 1.47 and 1.48, for example:
  `users`' and `allusers`' `tempexpired`, `info`'s and `userinfo`'s `watchlistlabels`, and four
  of `siteinfo`'s: eight in all; `parse`'s `parseroutput` is one of its `internalvalues` there,
  which the rule below leaves out, as it leaves out 1.43's).
- Tell "this version has no such prop value" apart from "the key was not sent".
- Give a short summary of each version against 1.43, the reference, to read before the move to
  1.47.

## Non-goals

- No change to the strict oracle (`ResponseOracleSpec`) or its tables. New prop values are asked
  only in the scan's reporting mode.
- No change to the scan's ratings (`ScanTiers`, the report's grids). An answer to a prop value that
  1.43 lacks informs the shapes only, never a binding's rating.
- Modules without a typed binding (`languagesearch`, `codexicons`, `trackingcategories`, the
  writes' answers) are not covered: the oracle observes only typed read bindings.
- Versions below 1.35 are out of the supported range (`docs/compatibility.md`, "MediaWiki
  versions"). The command compares whatever versions have response-layer output, so a run of 1.27
  or 1.31 still works, but nothing is designed around them.
- No new bindings, fields or generated code. Those come with the move to 1.47, decided from this
  output.

## Anti-goals

- Nothing committed. Like the scan's report (#44, closed by the owner's decision), the output stays
  under `target/version-scan/`; only decisions drawn from it go into the repository.
- No noise from older versions' missing prop values. A key that a version could not send because it
  doesn't know the prop must not read as "dropped".

## Constraints

- `codegen` depends on no project of the build (ujson and sttp only), so `scan-shapes` reads the
  oracle's JSON files and never `core`'s types.
- Outputs are local, under `target/version-scan/`, never under `snapshots/`.
- The privacy rules of the repository hold for any file the design adds. The output contains only
  the oracle's own key paths and prop names, no account names.
- The repository's code style (CONTRIBUTING.md) applies: no tuple accessors, named constants,
  for-comprehensions, scalafix and scalafmt clean.

## Approaches

The comparison could have been built in three ways:

- **A. A codegen command `scan-shapes`** beside `scan-diff` and `scan-report`: a pure function over
  the files each response run leaves, with its own offline spec.
- **B. A section of the existing report (`scan-report`).** This mixes "how did the answer change"
  into "does the binding work", and the report is no longer committed, so it gains nothing.
- **C. A generator in core's test code** that reuses the oracle's types. It would have to run
  inside an sbt test, apart from the rest of the scan's analysis.

**The owner chose A.** The other part, observing new prop values, had one sensible way: the
scanned version's own `paraminfo`, which each scan already records, gives its prop values.

## Design

### Part 1: the scan's response run asks for the version's own prop values

**Where the values come from.** The scan's reporting mode (`oracle.scan.ScanOracle`) builds its
`Observer` with a different `propValues`:
- the values `OracleModules.propValues` gives today (1.43's, plus those the bindings send);
- then the values the scanned version lists for the module's prop parameter and 1.43's lacks.

The version's values come from `target/version-scan/{version}/paraminfo/modules/{path}.json`, the
request layer's crawl, which uses the same format as a snapshot module file. They are read the way
`OracleModules.valuesOf` reads 1.43's: the unprefixed parameter `prop` (on the wire `siprop`,
`uiprop` and so on), its values without its `internalvalues`. A module with no prop parameter
(`paraminfo`) gets no newer values. A module whose binding is a fixed row but which has a prop
parameter (`siteinfo`, `userinfo`, `categorymembers`) gets the version's values that 1.43's
snapshot lacks, since its binding names no prop values of its own (amended during execution).

**How they are asked.** Each newer value is asked alone: for a module of a selection, the module's
AllValues request with the prop parameter set to that one value, which `Observer.plan` already
makes for every value it gets; for a fixed row with a prop parameter, the module's unit request
with that parameter replaced by the one value. Each is asked for each of the three readers, like
1.43's values (an anonymous reader skips a module's `restrictedValues`).
The AllValues request itself keeps 1.43's values. A newer value that a version refuses in a
several-page request then fails alone and spoils nothing else.

**How their answers are marked.** These requests carry a shape of their own, so later steps can
tell them apart. Proposed: `Shape.NewerPropValue(value)` beside `Shape.PropValue`; the builder may
pick another form that keeps the distinction.
- Their answers feed the key facts (`KeyFacts`) like any prop value's answer.
- They never produce a finding that `ScanTiers` rates, and a refusal of one is not a refusal
  finding: these are values no binding sends.
- Their refusals, and the keys they brought, are recorded for Part 2 in the module's file under
  `response-oracle/`, in a new field `newerValues`. For each value, it gives `refused` (the error
  code per reader that was refused; empty when every reader got an answer) and the paths whose
  `presentWith` holds the value. A value that comes back as an `unrecognizedvalues` warning is
  recorded with the code `unrecognizedvalues`, though it should not happen for a value the
  version's own `paraminfo` lists.

**When the version's `paraminfo` is missing.** `scripts/version-scan.sh response {v}` on a version
without `target/version-scan/{v}/paraminfo/scan.json` runs the tolerant crawl
(`codegen/run scan-crawl {v} {endpoint}`) on the response run's own container, before the oracle.
`all` runs the request layer first, so it never needs this. If the crawl fails, the run goes on
with 1.43's values, and the module files say so (`newerValues` absent and `paraminfo: missing` in
`response.json`).

**What doesn't change.** The strict run (`ResponseOracleSpec`, `Observer.apply` with
`OracleModules.propValues`) and its tables (`OracleTable`, `OracleRefusals`) are unchanged.

### Part 2: `scan-shapes`

**Command.** `sbt "codegen/run scan-shapes"`, run by a new `scripts/version-scan.sh shapes` and at
the end of `all`, after `report`. It reads every `target/version-scan/{version}/response-oracle/`
that exists, for versions that match `ScanPaths.Version`, plus each version's
`paraminfo/modules/` when present. It writes `target/version-scan/shapes.md` and
`target/version-scan/shapes.json`. With no response output it fails with a message naming the
folder. The reference is 1.43 (`ScanReport`'s control); without 1.43 output it fails.

**Inputs per version and module.** The module file's `keys` (path, types, presentWith, absentIn,
zeroOrEmptySeen, fromExamplesOnly), `own` and the new `newerValues`. Also the prop values the
version knows for the module, from its `paraminfo`. A module that a version did not observe
(`response.json`'s `observed: false`) is **not observed** there: every cell of that version reads
`?` for the module. A version whose run was blocked (`blocked` non-null) reads `?` in every module,
and the header names it with the step it stopped at.

**Comparing one key path across versions.** For each version, a key path's state is one of:

| State | Meaning | Cell |
|---|---|---|
| present | in `keys` | `✓`, plus marks for what differs from 1.43 |
| unknown prop | not in `keys`; its bringing props (below) are real values of the module's prop parameter, and the version knows none of them | `n/a` |
| absent | not in `keys`, in every other case | `—` |
| not observed | the module was not observed on the version | `?` |

A key's **bringing props** are its 1.43 `presentWith`. For a key that 1.43 lacks, they are the
union of its `presentWith` on the versions that have it. `n/a` applies only when that set is
non-empty and every member is a value of the module's prop parameter. A fixed row's `""`, and an
empty set (a key seen only through units, the baseline or examples), never give `n/a`: those keys
read `—` when absent, so a real drop in a fixed-row module such as `paraminfo` or `siteinfo`
shows.

**Marks on a present cell.**
- `opt`: `absentIn` is non-empty.
- `0`: `zeroOrEmptySeen`.
- `ex`: seen in MediaWiki's examples only.
- `t:{types}`: the types, when they differ from the reference's.
- `g:{props}`: the props that bring it, when they differ from the reference's.
- For a key that 1.43 lacks, there is no reference: its present cells always carry `g:{props}`
  (which new prop brings it) and the types (`t:{types}`).

**Which rows are shown.** A row is shown when its cells are not all the same, ignoring `?` cells.
`shapes.json` keeps every row, its full facts for each version included, so a reader can check a
cell without the module files.

**Layout of `shapes.md`.**
1. A header: the versions compared, the reference, the date, and the command that produced the
   file.
2. **Against 1.43:** one table, a row per version and a column per count. The counts are keys
   added, keys dropped (`—`, never `n/a`), became optional, no longer optional, type changed, gate
   changed, newer prop values asked, and newer values refused.
3. **Newer prop values:** for each module and value, the versions that have it, whether it was
   refused, and the key paths it brought.
4. **By module:** for each module with a differing row, a table of key path × version, with rows in
   path order.
5. The legend.

The rendering is deterministic: sorted modules, paths and versions, no times or run ids. Two runs
over the same input files give identical bytes.

**Reproducibility caveat.** The keys depend on the seeded states, which the catalogue makes the same
way on every version. A seeding gap on a version can hide keys. `response.json` records them per
seeding step (`gaps`) and per state (`stateGaps`, "no kept row of '{state}'"), not per module, so
the rule is per version: on a version with any entry in either, every absent cell reads `—*`, and
the header lists that version's gaps. On the supported versions of the 2026-12-18 run, both lists
were empty.

### Tests

**Part 1, in core's tests, offline:**
- The scan's prop values: 1.43's, then the newer ones from a fixture `paraminfo` module, internal
  values left out, nothing added when the file is missing.
- `Observer.plan` with newer values: one request per value, in the new shape, with the AllValues
  request unchanged.
- A refusal of a newer value gives no rated finding, and it is recorded in `newerValues`.
- `ResponseJson` writes `newerValues` and `paraminfo: missing`.

**Part 2, in codegen, `ScanShapesSpec`, on small fixture folders of two or three versions:**
- Each cell state and mark.
- `n/a` against `—`.
- `?` for a module that was not observed.
- Rows hidden when equal.
- The counts against 1.43.
- Newer values, both refused and answered.
- Byte-identical output on a rerun.
- The failures: no output at all, and no 1.43.

**The script:**
- `ContainerScriptSpec`'s trace-mode coverage extends to `shapes`, and to the crawl that
  `response` runs when `paraminfo` is missing.
- The pinned version lists stay in step.

### Documentation

- `CLAUDE.md` and `CONTRIBUTING.md` ("The version scan"): `scripts/version-scan.sh shapes`, the
  two output files, and that the response run also asks the version's newer prop values, which
  inform the shapes and not the ratings.
- `docs/compatibility.md` is not touched until the move to 1.47 is decided.

## Done when

- `scripts/version-scan.sh response 1.35 1.39 1.43 1.47 1.48` and `shapes` write `shapes.md`, and
  its "Newer prop values" section lists each of the eight values of 1.47 above with its keys or its
  refusal.
- A second `shapes` over the same files is byte-identical.
- The offline suite, scalafix and scalafmt pass.
- The strict oracle on the everyday container still passes unchanged
  (`ResponseOracleSpec`, 36/36 as before).

## Left to the builder

- The exact name and form of the new shape case, and of the `newerValues` field, as long as the
  rules above hold.
- Where in `ScanOracle` the version's values are read and handed to the `Observer`.
- The Markdown table formatting details and the JSON layout of `shapes.json`, within the content
  above.
- How `version-scan.sh` detects the missing `paraminfo`, within its existing exit-status contract.
