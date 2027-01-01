# Packages of the Metrics Bot Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The metrics bot's flat packages become packages by job, with nothing else changed.

**Architecture:** Files move with `git mv` by a table; a throwaway script rewrites `package` and `import` lines, and a second one proves that nothing else in a file changed. The compiler and the present specs, golden files among them, are the tests.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalafmt, scalafix, scalatest; Python 3 for the scripts.

**Spec:** [2026-12-31-metrics-packages-design.md](../specs/2026-12-31-metrics-packages-design.md)

## Global Constraints

- The table of the spec says where each main file goes; this plan says where each spec goes. Move nothing else.
- Only these change in a Scala file: its place, `package` and `import` lines, a top-level `private` widened to `private[metrics]`, `private[published]`, `private[budget]` or `private[ui]`, and the one path in `WholeReportsSpec`. No body, no name, and no comment but a full name in a scaladoc link (`[[ua.org…Fingerprint Fingerprint]]`), which follows its class.
- `CachedReads.Versions` and `KeptEdits.Format` do not change. No golden file and no sample of the page's API changes in content.
- One `package` clause a file, with the full name, as now. Imports are as scalafix's `OrganizeImports` writes them (`sbt scalafixAll`), which folds five names or more of a package into `*`; a spec may use `*` too.
- A `*` import wins over a name that another file of the same package defines, and no compiler tells: `Finding` (`count`, `published.findings`), `Told` and `Part` (`budget`, `published`), `Reading` (`input`, `published`), `Refusal` (`published`, `ui`), `Source` (`budget`, `input`), `Counting` (`cli`, `count`). So the compiled classes are compared too.
- `-Werror` with `-Wunused:all` stays; no warning is silenced.
- `P` below is `ua/org/wikimedia/mediawiki4s/bots/metrics`.
- The scripts and logs live in `${XDG_CACHE_HOME:-~/.cache}/mediawiki4s/perf/2026-12-31-metrics-packages/`, with a README, and are not committed.
- Never push to `main`; a pull request is merged only when the owner approves that one. Commit messages end with the attribution line of the session.

## Review Focus

- A report written in Ukrainian from the assembled jar: its texts are found at their new place (Task 2, step 6).
- A folder of answers and picked edits kept by the version before: read as before, with no wiki asked again (Task 2, step 5: the pinned forms are unchanged).
- `WholeReportsSpec` told to write its files: it writes where it reads (Task 2, step 4).
- A name that two packages have (`Finding` in `count` and in `published.findings`): each file still means the one it meant (the compiler, and Task 1's check that bodies are equal).

---

### Task 1: The scripts and the state before

**Files:**
- Create (not committed): `README.md`, `move.py`, `same.py`, `map-1.tsv`, `map-2.tsv`, `map-3.tsv` in the folder above

**Interfaces:**
- Produces: `python3 -I move.py {map} {repository}` and `python3 -I same.py {map} {repository} {base commit}`. A map has a line for each file: its path now and its path after, both from the root of the repository, with a tab between.

- [ ] **Step 1: Write the maps.** Map 1 has the main files of `input`, `reads`, `count`, `report` and `run` and the specs of Task 2; map 2 those of `published.*` and `budget.*` and the specs of Task 3; map 3 those of `ui.*` and the specs of Task 4. Files that stay are not in a map. Expected numbers of lines: main 55, 74 and 15; specs 46, 18 and 10; so 101, 92 and 25.

- [ ] **Step 2: Write `move.py`.** It refuses a map with a missing source, an existing target or a file named twice. Then, in this order:
  1. index the top-level definitions (class, trait, object, enum, type, def, val) of all Scala files under `bots/metrics/*/src` by package, before the move;
  2. `git mv` each file and set its `package` line from its new folder;
  3. in every Scala file under `bots/metrics/*/src`, moved or not, replace the old package in imports of moved names by the new one, splitting an import whose names now have different packages, and keeping renames (`Collected as Facts`), nested imports (`InputFile.{filled, problem}`) and `ReportCodecs.given`;
  4. add an import for each name that the file uses (outside comments and strings), that was in its own package before and is in another now.

  A `*` import of a package whose files moved becomes the `*` imports of those new packages that the file uses. A name with two possible packages is printed and left to a person.

- [ ] **Step 3: Write `same.py`.** For each Scala file under `bots/metrics/*/src` at the base commit it finds the file now (by the map, else the same path), drops `package` and `import` statements (also those over several lines) and blank lines from both, reads a top-level `private[…]` in the new one as `private` where the old one has `private`, and prints each other difference with its path; spaces and line ends do not count, since a longer `private[…]` may wrap a line. Exit status 1 when there is one, or when a file is gone or new.

- [ ] **Step 4: Try `same.py` on no change.** Run it with an empty map on a clean checkout. Expected: no output, status 0. Then change one word in a body: it is printed, status 1. Undo the change.

- [ ] **Step 5: Record the state before.** Run `sbt botsMetrics/test botsMetricsUi/test botsMetricsCli/test` and write the three numbers of tests into the README. Expected: all pass.

---

### Task 2: The engine (pull request 1)

**Files:**
- Move: the 55 main files of `input`, `reads`, `count`, `report` and `run`, in `bots/metrics/core/src/main/scala/P/`
- Move: `bots/metrics/core/src/main/resources/P/i18n/` to `…/P/report/i18n/`
- Move: in `bots/metrics/core/src/test/resources/P/`, `report.wiki` and `totals.tsv` to `report/`, `whole-reports/` to `run/whole-reports/`
- Modify: imports in `published`, `budget`, `ui` and `cli`, main and test; `bots/metrics/README.md` ("Adding a language"); `bots/metrics/CLAUDE.md`
- Test: the specs, moved within `bots/metrics/core/src/test/scala/P/`:

| Package | Specs |
|---|---|
| `input` (7) | `AccountNameSpec`, `AffiliateSpec`, `DecisionsSpec`, `InputFileSpec`, `MetricSpec`, `RegisterSpec`, `RuleBookSpec` |
| `reads` (13) | `AuthorFieldSpec`, `CachedReadsSpec`, `CitationsSpec`, `EditIndexSpec`, `HashtagToolSpec`, `HistoryFolderSpec`, `HistoryReadsSpec`, `HistorySourceSpec`, `KeptEditsSpec`, `LiveReadsSpec`, `LiveTablesContainerSpec`, `ReplicaChoiceSpec`, `ReplicaReadsSpec` |
| `count` (8) | `CollectorSpec`, `ContestPageSpec`, `FindingSpec`, `ReachedSpec`, `RetentionSpec`, `RulesSpec`, `SourcesSpec`, `YearSpec` |
| `report` (6) | `LabelsSpec`, `MarksSoFarSpec`, `ReportDataSpec`, `ReportFilesSpec`, `ReportPartSpec`, `ReportSpec` |
| `run` (12) | `AcrossYearsSpec`, `EngineControlSpec`, `EngineGroupsSpec`, `EngineHistorySpec`, `EngineSpec`, `FailureSpec`, `FingerprintSpec`, `RetentionRunSpec`, `RunEventSpec`, `SizeQuestionsSpec`, `StepCounterSpec`, `WholeReportsSpec` |

These 13 stay in `metrics`: `ControlledRun`, `Example`, `FakeReads`, `FakeTables`, `HeldReads`, `HeldTables`, `HistoryLines`, `InputFiles`, `MadeUpYear`, `NamedPipes`, `SeveralWikis`, `YearEvents`, `YearSoFar`.

**Interfaces:**
- Consumes: `move.py`, `same.py` and `map-1.tsv` of Task 1.
- Produces: the packages `input`, `reads`, `count`, `report` and `run`, which Tasks 3 and 4 import from.

- [ ] **Step 1: Move.** On the branch `metrics-packages`, which has the design and this plan (its last commit is the base), run `move.py` with `map-1.tsv`, then `git mv` the resources.

- [ ] **Step 2: Compile main code.** Run `sbt botsMetrics/compile botsMetricsUi/compile botsMetricsCli/compile`. Fix only imports and, where a top-level `private` is not seen from another package, its visibility. The candidates are in `RuleBook`, `Collector`, `Progress`, `HashtagTool`, `WikiReport`, `Rules`, `RunControl`, `LiveReads`, `Retention` and `Year`; widen only those the compiler names. Expected: success, no warning.

- [ ] **Step 3: Compile the tests.** Run `sbt botsMetrics/Test/compile botsMetricsUi/Test/compile botsMetricsCli/Test/compile` and fix imports alike. Expected: success.

- [ ] **Step 4: The paths.** In `WholeReportsSpec` the folder that it writes to ends in `bots/metrics/run`; in the README the texts are in `bots/metrics/core/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/metrics/report/i18n/`. Run `METRICS_REPORTS_WRITE=1 sbt "botsMetrics/testOnly *WholeReportsSpec"`, with which it writes its files. Expected: `git status` shows the golden files as moved and none as changed or new.

- [ ] **Step 5: Test.** Run `sbt scalafmtAll botsMetrics/test botsMetricsUi/test botsMetricsCli/test`. Expected: all pass, with the numbers of Task 1, step 5. Run `git diff -M100% --stat {base} -- 'bots/metrics/**/resources/**' bots/metrics/web`: only renames.

- [ ] **Step 6: The jar.** Run `sbt botsMetricsCli/assembly`, then list the jar. Expected: `en.json`, `uk.json` and `qqq.json` under `bots/metrics/report/i18n/`, and none under `bots/metrics/i18n/`. `LabelsSpec` covers that they are read.

- [ ] **Step 7: Nothing else changed.** Run `same.py` with `map-1.tsv` and the base commit. Expected: only the path in `WholeReportsSpec`.

- [ ] **Step 8: The package map.** In `bots/metrics/CLAUDE.md`, in the first list, the entry of `botsMetrics` says "packages under `bots.metrics`". After the list comes a section `## The packages` with one line each: `input` (what staff edit, and the names in it), `reads` (what a wiki, a file or a replica is asked, and what is kept), `count` (from facts to an activity, a year and who still edits), `report` (the files of a report, and `i18n/`), `run` (one run from options to outcome), and the rule: a new file goes in the package of its job, never in `metrics` itself, where only the fixtures of specs are; packages may refer to each other. Run `sbt "examples/testOnly *DocumentsSpec"`. Expected: pass.

- [ ] **Step 9: The build's checks.** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"`. Expected: success.

- [ ] **Step 10: Commit and open the pull request.** One commit, "The metrics bot's engine in packages by job (1 of 3)"; the description says that only places, imports and the named visibilities changed, lists the visibilities, and tells how to read the diff (`git diff -M`). Report when the checks are green, and wait for the owner's approval to merge.

---

### Task 3: `published` and `budget` (pull request 2)

**Files:**
- Move: the 34 main files of `published.workbook`, `.sheet`, `.fund` and `.findings`, and the 40 of `budget.form`, `.statement` and `.spending`: 74 in all
- Modify: imports in the files that stay, in `ui` and in `cli`; `bots/metrics/CLAUDE.md`
- Test: the specs, moved within `bots/metrics/core/src/test/scala/P/`:

| Package | Specs |
|---|---|
| `published.workbook` (2) | `SumFormulaSpec`, `WorkbookSpec` |
| `published.sheet` (1) | `ProgrammeSheetSpec` |
| `published.fund` (2) | `FundReportSpec`, `PageTablesSpec` |
| `published.findings` (3) | `ExplainedSpec`, `FindingsSpec`, `PairsSpec` |
| `budget.form` (2) | `BudgetFormsSpec`, `BudgetMoneySpec` |
| `budget.statement` (2) | `ExpenseFilesSpec`, `ExpenseTableSpec` |
| `budget.spending` (6) | `BudgetSpendingSpec`, `EqualPaymentsSpec`, `PaymentChoiceSpec`, `PlacedExpensesSpec`, `ReplacingSpec`, `SpendingDaysSpec` |

These stay: in `published` `DocumentTitleSpec`, `KeptCellSpec`, `KeptReadingSpec`, `NotReadSpec`, `PublishedSourceSpec`, `PublishedTableSpec`, `ReadingFileSpec`, `LargeTable` and `TestWorkbook`; in `budget` `BudgetExplainedSpec`, `BudgetSpec`, `BudgetViewSpec`, `CategorySpec`, `MergeSpec` and `PaymentTables`.

**Interfaces:**
- Consumes: the packages of Task 2; `move.py`, `same.py`, `map-2.tsv`.
- Produces: the packages under `published` and `budget`, which Task 4 imports from.

- [ ] **Step 1: Begin.** After pull request 1 is merged, branch `metrics-packages-2` from `origin/main`. Its last commit there is the base.
- [ ] **Step 2: Move and compile.** Run `move.py` with `map-2.tsv`, then Task 2's compile commands for main code and tests. The one candidate for a wider visibility is `Merge`'s class, which stays in `budget`. Expected: success, no warning.
- [ ] **Step 3: Test.** Run `sbt scalafmtAll botsMetrics/test botsMetricsUi/test botsMetricsCli/test`. Expected: the same numbers as in Task 1, step 5, or as on the base commit if `main` has changed the bot since.
- [ ] **Step 4: Nothing else changed.** Run `same.py` with `map-2.tsv` and the base. Expected: no output. Then compare `javap -p -c` of all classes of the three projects with those of the base, the package names made equal: only the order of methods, line numbers and names of packages may differ.
- [ ] **Step 5: The package map.** In `bots/metrics/CLAUDE.md`, the sections "The published report" and "The budget" each get one line that names their packages: `workbook` (an .xlsx file's cells), `sheet` (a programme's sheet), `fund` (the tables of a wiki page), `findings` (the pairs and the checks); `form` (a workbook that is a budget), `statement` (tables of payments), `spending` (payments put on lines, and what is left). Run `sbt "examples/testOnly *DocumentsSpec"`. Expected: pass.
- [ ] **Step 6: The build's checks.** As Task 2, step 9.
- [ ] **Step 7: Commit and open the pull request.** "The published report and the budget in packages by job (2 of 3)", described and reported as in Task 2, step 10.

---

### Task 4: The page's server (pull request 3)

**Files:**
- Move: the 15 main files of `ui.budget` and `ui.run`, in `bots/metrics/ui/src/main/scala/P/ui/`
- Modify: imports in the files that stay and in `cli`; `bots/metrics/ui/CLAUDE.md`
- Test: within `bots/metrics/ui/src/test/scala/P/ui/`, to `budget` (4) `BudgetCategoriesSpec`, `BudgetExpensesSpec`, `BudgetFilesSpec`, `BudgetPaymentsSpec`; to `run` (6) `LiveCountSpec`, `RunProgressSpec`, `RunTimesSpec`, `WorkspaceControlSpec`, `WorkspaceLiveSpec`, `WorkspaceSpec`. The other 15 stay.

**Interfaces:**
- Consumes: the packages of Tasks 2 and 3; `move.py`, `same.py`, `map-3.tsv`.

- [ ] **Step 1: Begin.** After pull request 2 is merged, branch `metrics-packages-3` from `origin/main`; its last commit there is the base.
- [ ] **Step 2: Move and compile.** Run `move.py` with `map-3.tsv`, then `sbt botsMetricsUi/Test/compile botsMetricsCli/Test/compile`. The candidate for a wider visibility is the object `ExpenseReads`; `Cents` stays private. Expected: success, no warning.
- [ ] **Step 3: Test.** Run `sbt scalafmtAll botsMetricsUi/test botsMetricsCli/test`. Expected: the numbers of the base commit; `git status` shows no change under `bots/metrics/web`, whose samples `ApiSamplesSpec` compares.
- [ ] **Step 4: Nothing else changed.** Run `same.py` with `map-3.tsv` and the base. Expected: no output. Then compare `javap -p -c` of all classes of the three projects with those of the base, the package names made equal: only the order of methods, line numbers and names of packages may differ.
- [ ] **Step 5: The package map.** `bots/metrics/ui/CLAUDE.md` gets one line for each of `ui` (the server, its answers, the project's folder and the published report's files), `ui.budget` (the budget's requests, files and answers) and `ui.run` (the count in progress). Run `sbt "examples/testOnly *DocumentsSpec"`. Expected: pass.
- [ ] **Step 6: The build's checks.** As Task 2, step 9.
- [ ] **Step 7: Commit and open the pull request.** "The metrics page's server in packages by job (3 of 3)", described and reported as in Task 2, step 10.
