# Packages of the metrics bot: design

Approved in conversation on 2026-12-31. Plan: [2026-12-31-metrics-packages.md](../plans/2026-12-31-metrics-packages.md).

## Why

The metrics bot's packages are big and flat: 55 files in `metrics`, 54 in `metrics.budget`, 50 in
`metrics.published` and 28 in `metrics.ui`, main code alone. A folder's list of files does not tell what
belongs together, nor where a new file goes.

## Goals and limits

- Files are grouped by their job, in packages under the present ones.
- Nothing else changes: no behaviour, no name of a type, no file of a report, a project or a cache.
- The sbt projects stay `botsMetrics`, `botsMetricsUi` and `botsMetricsCli`; `metrics.cli` (5 files) stays as it is.
- No file is split, and no cycle is taken apart. Both are changes of their own, later if at all.

## Approaches

1. **Packages by job, inside the present projects** (chosen). It is moves alone, and shows which packages
   refer to each other.
2. **Separate sbt projects** for reading, counting and reporting. The compiler would keep the layers apart, but
   `Register`, `Year`, `Report` and `Rules` refer to each other in a circle, so types would have to be redesigned first.
3. **Only taking parts out of the biggest files.** It makes the flat packages longer.

## The packages

All are under `ua.org.wikimedia.mediawiki4s.bots.metrics`.

| Package | Main files |
|---|---|
| `input` (10) | `AccountName`, `Affiliate`, `Decisions`, `Hashtag`, `InputFile`, `Metric`, `Register`, `RuleBook`, `TargetMetric`, `TypedNames` |
| `reads` (14) | `AuthorField`, `CachedReads`, `Citations`, `EditIndex`, `HashtagTool`, `HistoryReads`, `HistorySource`, `KeptEdits`, `ListedSizes`, `LiveReads`, `Reads`, `ReplicaChoice`, `ReplicaReads`, `WikiTables` |
| `count` (10) | `Collector`, `ContestPage`, `Credits`, `Finding`, `Newcomers`, `Reached`, `Retention`, `Rules`, `Totals`, `Year` |
| `report` (12) | `Labels`, `Marks`, `MetricText`, `Report`, `ReportData`, `ReportFiles`, `ReportPart`, `RetentionText`, `RuleText`, `Shown`, `WikiReport`, `YearNotes` |
| `run` (9) | `CountSoFar`, `Engine`, `Failure`, `Fingerprint`, `HeldReport`, `Options`, `Progress`, `RunControl`, `RunEvent` |
| `published` (16) | `ByOrder`, `DocumentTitle`, `KeptCell`, `NotRead`, `OfferedSheets`, `Partly`, `PlainNumber`, `PublishedForm`, `PublishedLine`, `PublishedPart`, `PublishedSource`, `PublishedTable`, `PublishedText`, `ReadReport`, `ReadingFile`, `SumText` |
| `published.workbook` (11) | `CellRef`, `CommentText`, `PartXml`, `SharedFormula`, `SheetCells`, `SheetComments`, `SheetDates`, `SheetStyles`, `SumFormula`, `Workbook`, `WorkbookParts` |
| `published.sheet` (7) | `FigureComments`, `ProgrammeSheet`, `SheetDirections`, `SheetFormulas`, `SheetHead`, `SheetLine`, `SheetView` |
| `published.fund` (5) | `FundMoney`, `FundReport`, `FundTable`, `PageTables`, `WikiTemplates` |
| `published.findings` (11) | `CoefficientFindings`, `CountFindings`, `Explained`, `Finding`, `Findings`, `OneSideFindings`, `PairedRows`, `Pairs`, `PeopleFindings`, `SumFindings`, `TargetFindings` |
| `budget` (14) | `Budget`, `BudgetExplained`, `BudgetView`, `Category`, `CellAmount`, `KeptBudget`, `KnownReading`, `LineKey`, `LineMatcher`, `LineName`, `LineNumber`, `Merge`, `Money`, `Move` |
| `budget.form` (12) | `BudgetColumns`, `BudgetForms`, `BudgetFund`, `BudgetGroups`, `BudgetHead`, `BudgetMoney`, `BudgetRow`, `BudgetSheet`, `BudgetTable`, `BudgetTables`, `BudgetTree`, `BudgetWords` |
| `budget.statement` (15) | `ExpenseFile`, `ExpenseFunds`, `ExpenseGrid`, `ExpenseHead`, `ExpenseMoney`, `ExpenseParting`, `ExpenseProposals`, `ExpenseRecords`, `ExpenseRows`, `ExpenseSeries`, `ExpenseTable`, `ExpenseTotals`, `ExpenseValues`, `ExpenseWords`, `Expenses` |
| `budget.spending` (13) | `EqualPayments`, `ExpensePlacing`, `LineFinder`, `LinePair`, `Outlay`, `Payment`, `PaymentChoice`, `PlacedExpenses`, `Replacing`, `Spending`, `SpendingChecks`, `SpendingFiles`, `Unshown` |
| `ui` (13) | `Api`, `Assets`, `DecisionsTable`, `Handlers`, `HeldWrite`, `Links`, `OneReading`, `ProjectFolder`, `PublishedFiles`, `PublishedViews`, `TableFile`, `Ui`, `WorkbookFile` |
| `ui.budget` (9) | `BudgetFiles`, `BudgetReading`, `BudgetRequests`, `BudgetViews`, `CategoryViews`, `ExpenseReads`, `ExpenseSettings`, `ExpenseViews`, `PaymentViews` |
| `ui.run` (6) | `LiveCount`, `RunProgress`, `RunReckoning`, `RunTimes`, `RunWork`, `Workspace` |

The package `metrics` itself has no main file left.

A spec goes with its class, one of whole runs to `run`. Fixtures that specs share stay where they are, in the
packages `metrics`, `published`, `budget` and `ui`. The plan has the list.

## What moves with the code

- **The report's texts.** `Messages.load` reads `i18n/` beside the class `Label`. The folder goes to `metrics/report/i18n`
  and the README's section on adding a language names the new place. Missed, this fails only when a report is written.
- **Golden files.** `report.wiki` and `totals.tsv` go with `ReportSpec`, `whole-reports/` with `WholeReportsSpec`, whose
  path for writing them changes too. `.gitattributes` matches the folder anywhere.

## What stays the same, and why

- **Kept files.** The JSON names a case by its short name (`"$type":"Account"`), not by its package, so answers and picked
  edits kept before stay readable. `CachedReadsSpec` and `KeptEditsSpec` pin the forms; neither `CachedReads.Versions` nor
  `KeptEdits.Format` changes.
- **Visibility.** `private[metrics]`, `private[published]`, `private[budget]` and `private[ui]` include the packages under
  them. A top-level `private` that another package now needs becomes `private[metrics]` (or the nearest of the others that
  is enough); none is made public.
- **Cycles.** Packages that refer to each other are allowed here, and stay.

Links in scaladoc (`[[Name]]`) keep their short names, though some no longer resolve across packages: no documentation is
generated for the bots, and an import for a comment alone is an unused one, which the build refuses.

## Pull requests

Three, one after another, each with green checks and a merge approval of its own:

1. The engine: `input`, `reads`, `count`, `report`, `run`.
2. `published` and `budget`.
3. `ui`.

Each changes only places, `package` and `import` lines, the visibility named above, the resource paths and the package map in
`bots/metrics/CLAUDE.md` or `ui/CLAUDE.md`. A script compares the rest of every file before and after.
Pull requests for the metrics bot opened meanwhile would conflict; none is open today.
