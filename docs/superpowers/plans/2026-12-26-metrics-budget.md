# The Budget beside the Activities: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The metrics page shows, for internal use, each budget line's requested, granted, moved, spent, left and reported money, read from workbooks and a table of expenses.

**Architecture:** `bots.metrics.budget` in the core is pure: workbook → a budget read → merged into the lines of the project; expense rows → lines and money; both → a view with checks. The page's server keeps the tables in the project's `budget/` and answers JSON. The page has one more screen.

**Tech Stack:** as the plan of the published report; its `Workbook`, `SumFormula` and `Finding`s are reused. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-26-metrics-budget-design.md`

**State, 2026-12-27:** pull request A (Tasks 1 to 5) is built. Where its tasks below say something else, the design's section "Decided while building" holds: 412 in place of 409 for a changed file, a tolerance of 1 in place of 0.5, `currencies-differ` only as a note while reading, `PUT api/budget/explained`. Its interfaces changed too: `Merge.of` takes the `Source` of the reading and the sources kept, `Budget` has `sources`, `ReadLine.under` is a position among the lines and no row, and `LineView` and `FundView` have `atLeast`. For pull request B: a rate is read and shown but written nowhere yet, and `LineFigures.moved`, `spent` and `left` are there, always `None`.

## Global Constraints

- All of `2026-12-25-metrics-ui.md`'s Global Constraints hold, and those of `2026-12-26-metrics-published.md` on addresses, sizes and time.
- Two pull requests: Tasks 1 to 5, Tasks 6 to 9. Neither is merged without the owner's approval of it. The first starts once the second pull request of the published report is merged.
- Internal only: nothing of `budget/` in `report.wiki`, `report.json`, `totals.tsv`, `activity-figures.tsv` or `notes.txt`; no copying as a table; no amount, line's name or path in a log line or an error's text beyond the file's name and the row. The screen says "Internal: not for publishing" (`Внутрішнє: не для публікації`).
- Later the page is hosted, with a login for internal access. So: all of the budget is under `api/budget/` and in no other answer (`GET api/reports/…`, `GET api/project` and the like tell at most that a budget is there); its files are reached through `ProjectFolder` alone; the server goes on listening on `127.0.0.1` only. No login is built here.
- Money is `BigDecimal`, never `Double`, rounded (half up, two digits) only when shown. Sums of two currencies or two funds are never added, but the one line of all spent in local money.
- Fixtures: made-up lines, amounts and names. No sum, line or name of a real budget in the repository or in a report of a task.
- What is not certain is told, never guessed, and never left out in silence.

## Review Focus

- One number on two lines (`1.3.2` as a part of `1.3.1` and beside it). Pinned in Tasks 1 and 7.
- A workbook saved again by another program, whose cells have values but no formulas. Pinned in Task 1.
- The same workbook read twice, and next year's with moved numbers: nothing doubled, no pairing lost. Pinned in Task 2.
- An export opened while the accounting program or a spreadsheet writes it: half a file. Pinned in Task 6.
- An export with a total row at its end, which would double all that was spent. Pinned in Task 6.

## Files

| project | file | holds |
|---|---|---|
| core, `budget/` | `BudgetForms.scala` | a plan's and an expense report's sheet → `BudgetRead` |
| | `Budget.scala` | `Fund`, `Line`, `LineKey`, `Budget`, the tables read and written |
| | `Merge.scala` | a `BudgetRead` against the lines kept |
| | `Money.scala` | rates and conversion |
| | `Expenses.scala`, `ExpenseTable.scala` | rows, their lines, what is not used; the trait and the reader of files |
| | `BudgetView.scala` | sums and checks |
| ui | `BudgetFiles.scala`; `Api.scala`, `Handlers.scala`, `ProjectFolder.scala` changed | files and requests |
| web | `screens/BudgetScreen.vue`, `parts/{BudgetTree,BudgetPreview,ExpenseColumns,MoveForm}.vue`, `state/useBudget.ts` | the screen |

---

## Pull request A: requested, granted, reported

### Task 1: A budget's workbook

**Files:** Create `BudgetForms.scala`; modify `published/Workbook.scala` (`SheetCell` gets `date: Option[LocalDate]`, by the cell's number format); test `BudgetFormsSpec`, `WorkbookSpec`.

**Interfaces — Produces:**

```scala
final case class ReadLine(at: Int, under: Option[Int], number: Option[String], name: String, budgeted: Option[BigDecimal], spent: Option[BigDecimal], note: Option[String])  // at: the row, from 1
final case class ReadFund(name: String, currency: Option[String], local: Option[String], rate: Option[BigDecimal], revenues: Vector[ReadLine], lines: Vector[ReadLine], budgeted: Option[BigDecimal], spent: Option[BigDecimal])
final case class BudgetRead(form: BudgetForm, funds: Vector[ReadFund], notRead: Vector[NotRead], notes: Vector[String])
enum BudgetForm: case Plan, ExpenseReport, FundTemplate
object BudgetForms:
  def read(sheets: Vector[Sheet], year: Int): Either[FormProblem, BudgetRead]
```

- [ ] **Step 1: failing tests.** Plan: revenues apart; lines under headings; `1.X`; notes; the sheet with prices chosen over one with sums alone that repeats it. Expense report: `Budgeted (USD)`, `Spent (XYZ)`, `Spent (USD, 12,5 XYZ per 1 USD)` → currency, local, rate 12.5, comma or point; two languages in one heading (`…/Budgeted (USD)`); three funds one below another, of two currencies, each with its own total; budgeted differing between the two currencies by the rate → a note with both. Tree: from `SUM(B6:B11)`, `B17+B25`; `1.3.1` holding rows numbered `1.3.1` to
`1.3.7` with another `1.3.2` beside it; a row misnumbered stands where the formula puts it; without formulas by numbers part by part, `2.10` not under `2.1`, and a repeated number → told. Template: the expense type in its first row alone or in each; lines without a type but under a total of staff costs; the row of explanations under the headings, the lists of choices at the side and the empty rows with `0` no lines; the total beside the first line; a report's tab with lines that the application has not, and without some that it has; two tabs of one workbook read each by itself. An old year in the title → one note; remarks in the first cell → none. A sum that is no number → told, the line kept without it.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *BudgetFormsSpec *WorkbookSpec"` fails to compile. **Step 3:** implement. **Step 4:** passes. **Step 5:** commit `Metrics bot: a budget's lines from a workbook`.

### Task 2: The project's lines

**Files:** Create `Budget.scala`, `Merge.scala`; tests beside.

**Interfaces — Produces:**

```scala
opaque type LineKey = String                       // letters, digits and "-", from the name, "-2" when taken
final case class Fund(id: String, name: String, currency: String, first: LocalDate, last: LocalDate, byYear: Boolean)
enum LineOf: case Programmes(ids: Vector[String]); case Direction(id: String); case Nothing
final case class Line(fund: String, year: Option[Int], key: LineKey, under: Option[LineKey], number: Option[String], name: String, requested: Option[BigDecimal], granted: Option[BigDecimal], reported: Option[BigDecimal], of: LineOf, activity: Option[String], note: Option[String], from: Origins)
final case class Origins(name: SourceId, requested: Option[SourceId], granted: Option[SourceId], reported: Option[SourceId])
final case class Source(id: SourceId, of: SourceOf, sheet: Option[String], readOn: LocalDate)   // SourceOf: Address(url), File(name), Typed
final case class Budget(funds: Vector[Fund], lines: Vector[Line]):
  def tree(fund: String, year: Option[Int]): Vector[LineNode]
object Budget:
  def read(folder: Path, affiliate: Affiliate, register: Register): Checked[Budget]
  def write(lines: Vector[Line]): String
enum Fills: case Requested, Granted, Reported
final case class Merged(lines: Vector[Line], added: Vector[Line], changed: Vector[(Line, Line)], gone: Vector[Line])
object Merge:
  def of(kept: Vector[Line], read: ReadFund, fund: Fund, year: Option[Int], fills: Fills, named: Set[LineKey]): Merged   // named: by a move or a pair
```

- [ ] **Step 1: failing tests:** written and read back the same; a parent that is not there, a circle, two equal keys, an unknown programme, an unknown activity, a sum with a decimal comma: each a problem with its row, the comma read; the same workbook twice → nothing added, changed or gone; the year after with other numbers → `of` and `activity` taken over by name and parent's name, never by number; two lines of one name under one parent → told apart by their order; requested, then granted, then reported fill one line; reported's
budgeted fills `granted` only where empty; a line gone and `named` stays; `total` from the workbook's own; each name and sum with its source, kept when a later reading does not change it; a sum made of parts is published when all its parts are.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics bot: a project's budget lines`.

### Task 3: Sums and checks

**Files:** Create `BudgetView.scala`; modify `published/FundReport.scala` (the page's table of money: rows and `Total`, USD as its heading says); test `BudgetViewSpec`, `FundReportSpec`.

**Interfaces — Produces:**

```scala
final case class LineFigures(requested: Option[BigDecimal], granted: Option[BigDecimal], moved: Option[BigDecimal], spent: Option[BigDecimal], left: Option[BigDecimal], reported: Option[BigDecimal])
final case class LineView(line: Line, figures: LineFigures, under: Vector[LineView], isOver: Boolean)
enum BudgetCheck(val id: String):  // parts-differ, total-differs, currencies-differ, published-differs; Task 8: spent-differs, over-budget
final case class FundView(fund: Fund, year: Option[Int], lines: Vector[LineView], total: LineFigures, checks: Vector[BudgetFinding])
object BudgetView:
  def of(budget: Budget, year: Int, published: Option[PublishedMoney]): Vector[FundView]
```

- [ ] **Step 1: failing tests:** a line's own sum shown and checked against its parts; no own sum → the parts'; one part not known → the parent's sum is told as "at least"; a line of two programmes once in every sum; `total` 161 against lines of 160 → `total-differs`; a fund that is not `by_year` in each year it touches, whole; differences below 0.5 of the currency are none (rounding of workbooks).
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics bot: a budget's sums and what they do not add up to`.

### Task 4: Files and requests

**Files:** Create `BudgetFiles.scala`; modify `ProjectFolder.scala`, `Api.scala`, `Handlers.scala`; samples and specs.

**Interfaces — Produces:** `GET api/budget/{year}` (`BudgetAnswer`: funds, problems, files); `POST api/budget/read` (`{file | address, sheet?, year, fund, fills}` → `BudgetPreviewAnswer` with an id: added, changed, gone, not read, notes); `POST api/budget/offered` (`{year}` → the spreadsheets that the settings' grant and report pages link to, with their names and tabs, by `PublishedSource`); `POST api/budget/keep` (`{read, fund?}`); `PUT api/budget/lines/{fund}/{key}` (`{year, programmes | direction, activity, note}`); `PUT api/budget/funds`. A sheet by address goes through `PublishedSource`.

- [ ] **Step 1: failing tests:** each request; keep after the file changed on disk → 409 and nothing written; whole files or none; a file outside the folder, a link → 404; no answer outside `api/budget/` holds an amount or a line's name; a broken table told with its row while a count's check stays clean; **a count of a project with `budget/` gives, byte for byte, the report of one without**; no log line with an amount or a line's name.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics page: the budget's files and requests`.

### Task 5: The screen

**Files:** Create `BudgetScreen.vue`, `BudgetTree.vue`, `BudgetPreview.vue`, `useBudget.ts`, tests; modify the page's navigation, `client.ts`, `types.ts`, `i18n/{en,uk,qqq}.json`, `ResultsScreen`'s rows (a link to the lines).

- [ ] **Step 1: failing tests:** the empty screen begins with the spreadsheets offered from the grant's and the report's page, an address and a file after them; the preview by new, changed (old and new sum) and gone, nothing kept before "Keep"; the tree of each fund in its currency with only the columns that some line has; a zero with a note shows the note, "not known" for an empty sum; a line's programmes and activity with their results of the year's report, and none when there is no report; pairing a line; an open line tells where each sum came from ("Published: …, read on …", "From your file"); "Internal: not for publishing" always there; findings with "Explain…"; keyboard, focus and axe as the tree of Results.
- [ ] **Steps 2 to 4,** and by eye at 1000 and 400 px, both languages, light and dark. **Step 5:** commit `Metrics page: the budget`.
- [ ] **Step 6: by hand, outside the repository:** the real workbooks of three years by the builder's list (given with the task): every line read, every sum equal, what must be found found.

**End of pull request A:** READMEs, CLAUDE.md; whole suite; final review.

---

## Pull request B: spending during the year

Tasks 10 to 13 were added while it was built, and what they decided is in [the design](../specs/2026-12-26-metrics-budget-design.md); signatures below that differ from the code are those of the first plan.

### Task 6: A table of expenses

**Files:** Create `ExpenseTable.scala`, `Expenses.scala`; tests beside.

**Interfaces — Produces:**

```scala
final case class ExpenseRow(at: Int, date: Option[LocalDate], amount: Option[BigDecimal], currency: Option[String], inFund: Option[BigDecimal], fund: Option[String], written: String, year: Option[Int])
trait ExpenseSource:
  def rows(): Either[ExpenseProblem, Vector[ExpenseRow]]
final case class Columns(date: String, amount: String, line: String, currency: Option[String], inFund: Option[String], fund: Option[String], year: Option[String], dates: Option[DateOrder], decimal: Option[Char])
object ExpenseTable:
  def headings(file: Path, sheet: Option[String]): Either[ExpenseProblem, Vector[Heading]]   // with a proposal and up to three values
  def source(file: Path, sheet: Option[String], columns: Columns): ExpenseSource
```

- [ ] **Step 1: failing tests:** `.tsv`, `.csv` with `;` and Windows-1251, `.xlsx`; the heading not in the first row; dates as the design says, `03/04/2026` with a `25/04/2026` in the column → day first, without → asked; `1 234,56`, `1,234.56`, `(12.00)` and `-12` as refunds, `1.234` alone → asked; rows without a date and line whose amount is the sum of the rows above → a total, told, not a row; a file that changes while it is read → `ExpenseProblem.Changing`; other columns' values in no result and no message.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics bot: a table of expenses`.

### Task 7: Lines and money of the expenses

**Files:** Create `Money.scala`; modify `Expenses.scala`, `Budget.scala` (`rates.tsv`, `expense-lines.tsv`, `moves.tsv`); tests.

**Interfaces — Produces:** `Rates.convert(amount, currency, fund, day): Option[BigDecimal]`; `Move(date, fund, year, from, to, amount, reason)`; `Expenses.placed(tables, budget, pairs, choices, rates, today): PlacedExpenses`, with `Unused` for a reason of `NoLine`, `NoDate`, `NoAmount`, `OutsideFund`, `NoRate`.

- [ ] **Step 1: failing tests:** 1250 XYZ at 12.5 → 100 USD; the row's own amount wins, then the month, then the year, else `NoRate`; a number that two lines have → asked, not placed; a pair of one year not used in another; the year of the date, and of the budget year's column; outside the fund's days → unused with its sum; two tables with equal rows → counted, told; one said to take the other's place → not.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics bot: expenses by budget line`.

### Task 8: Moved, spent and left

**Files:** modify `BudgetView.scala`, `BudgetFiles.scala`, `Api.scala`, `Handlers.scala`; specs, samples.

**Interfaces — Produces:** requests `GET api/budget/expenses/headings?file=…&sheet=…`, `PUT api/budget/expenses` (the tables with their columns), `PUT api/budget/expense-lines`, `PUT api/budget/rates`, `POST api/budget/moves`, `DELETE`'s part as `POST api/budget/moves/remove` (the server takes `GET`, `POST` and `PUT`); `LineView` gains `months` and `moves`; `BudgetAnswer` gains `unused`, `ways`, `until`, `allSpent` (local money, all funds).

- [ ] **Step 1: failing tests:** granted 4000, moved −500, spent 1900 → left 1600; a move within one parent leaves the parent as it is; between two years or funds refused; one that leaves a line below zero kept with a warning; `spent-differs` against reported, `over-budget`; `allSpent` only of rows in local money, with the number of the others; removing a move that is not there any more → 409.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics page: moved, spent and left`.

### Task 9: The screen of a running year, and the documents

**Files:** Create `ExpenseColumns.vue`, `MoveForm.vue`; modify `BudgetScreen.vue`, `BudgetTree.vue`, texts; READMEs, `CLAUDE.md`, the design's status.

- [ ] **Step 1: failing tests:** choosing a table and its columns with the proposals and examples; ways to write a line paired one by one, the likeliest first, none chosen by itself; the day that spent reaches beside the column always; unused rows by reason with number and sum; months and moves of an open line; a move entered and taken back, the focus kept; over budget in words and an icon; a year over with reported, and spent by a switch.
- [ ] **Steps 2 to 4,** by eye as in Task 5. **Step 5:** commit `Metrics page: a year's spending`. **Step 6:** the documents; the whole suite; final review.

### Task 10: Single payments, core and server

A statement names no budget line, so a person puts each payment on one, once. `payments.tsv` keeps the choices by day, sum, currency, number of the document and order, never by the payee, the purpose or an account; a choice comes before what the table says; `GET api/budget/payments/{year}` is the one answer with single payments; a suggestion is that of the last payments to the same payee and never counts by itself.

- [x] Tests first for newer and overlapping exports, equal payments, parts that do not add up, refunds, a payment without a rate, an older version of the file and a count that runs.

### Task 11: Single payments, the screen

`PaymentList.vue` in the place of the budget: lines and categories for one payment or many, divided payments, suggestions looked at before they are taken, undo of the last save, choices that count nowhere; by keyboard, at 400 px, with 1,500 payments.

- [x] Tests first; then by eye, and with a mouse that is pressed and held.

### Task 12: Categories, and a payment of two statements

`categories.tsv`, the project's own list, and a category for each part, with totals that make exactly what was spent. A payment that is equal in both statements in day, sum, currency, number of the document and both accounts is counted once; where one of them is missing it is told and counted until one table takes the other's place.

- [x] Tests first for categories in use, unknown keys, sums in cents, and equal rows within one table and over two.

### Task 13: Both together

Tasks 9 and 12 joined: the page asks for the two accounts, tells joined payments apart from those that may be the same, and names the funds of whose spending nothing is known.

- [x] The whole suites, and the walk with two overlapping statements.
