# Comparing with the Published Report: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The metrics page reads a year's published report, with the spreadsheet behind it, and tells what does not add up in it, what differs from the count and what is on one side only.

**Architecture:** `bots.metrics.published` in the core project is pure: documents (a wiki page's tables, a workbook's sheet) → an adapter for their form → figures → findings. A port fetches; the command line's project implements it. The page's server keeps what was read as TSV files in the project's folder and answers findings as JSON; the
page lays them out in a tab of Results.

**Tech Stack:** Scala 3.9.0, the JDK's `ZipInputStream` and StAX for `.xlsx`, sttp client4, upickle, `tablesCore`; Vue and Codex as in `bots/metrics/web`. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-26-metrics-published-design.md`

## Global Constraints

- All of `2026-12-25-metrics-ui.md`'s Global Constraints hold.
- Two pull requests: Tasks 1 to 6, Tasks 7 to 10. Neither is merged without the owner's approval of it. The first starts once the screen "Decisions" is merged.
- What is not certain is told as not read, never guessed, and gives no finding.
- The bot changes no figure of the count or of the report, and writes to no wiki or spreadsheet.
- Nothing published is asked for but at a person's press of the button. Hosts: Wikimedia's wikis; `docs.google.com` and hosts ending in `.googleusercontent.com`; https alone, no cookies, no credentials, at most 5 redirects, 10 MB (10,485,760 bytes; unpacked at most 50 MB a part and 100 MB together), 30 s.
- No name of who wrote a comment is kept, shown or logged. No affiliate is named in the repository, its programmes neither.

## Review Focus

- A workbook whose figures came through a spreadsheet's shared formulas (`t="shared"`, the text only in the first cell). Pinned in Task 1.
- A page edited so that a table has one column more, or a year's page copied for the next year with the old year in its headings. Pinned in Task 2.
- A sheet copied from the year before whose title cell still names the old year (it happens). The year is that of the report the person chose, checked against the page's title and the tab's name; a year in a title cell, a caption or a heading decides nothing, refuses nothing and asks nothing: it is told once as a small note ("the title still says 2024"). Pinned in Tasks 2 and 3.
- A person edits `published-2025.tsv` in a spreadsheet, which saves a BOM and CRLF. Pinned in Task 4.
- A count that is partial or has "at least" figures: no finding may call the published figure wrong for it. Pinned in Task 5.
- The spreadsheet is not public any more: the page's sign-in page comes with status 200 and is HTML, not a workbook. Pinned in Task 6.

## Files

| project | file | holds |
|---|---|---|
| core, `published/` | `Workbook.scala` | `.xlsx` → `Sheet`s with values, formulas and comments |
| | `SumFormula.scala` | what a formula adds and takes away |
| | `WikiTables.scala` | a page's tables; `ContestPage` reads through it too |
| | `PublishedForm.scala` | `Document`, `PublishedForm`, `Reading`, the list of the forms |
| | `FundReport.scala`, `ProgrammeSheet.scala` | the two forms |
| | `PublishedTable.scala`, `Pairs.scala` | the TSV files |
| | `Findings.scala` | the checks |
| | `PublishedSource.scala` | the port, addresses, the reading of a year |
| cli | `PublishedFetch.scala` | the port over the network |
| ui | `PublishedFiles.scala`; `Api.scala`, `Handlers.scala`, `ProjectFolder.scala` changed | the project's files, the requests |
| web | `parts/{PublishedTab,FindingCard,PairNames,PublishedTable}.vue`, `state/usePublished.ts` | the tab |

---

## Pull request A: reading and checks

### Task 1: A workbook's sheets, formulas and comments

**Files:** Create `published/Workbook.scala`, `published/SumFormula.scala`; test `WorkbookSpec`, `SumFormulaSpec` (the workbooks are written by a helper `TestWorkbook` with `ZipOutputStream`; no binary in the repository).

**Interfaces — Produces:**

```scala
final case class CellRef(column: Int, row: Int):   // from 0; text "B19"
  def text: String
final case class SheetCell(value: String, formula: Option[String], comment: Option[String])
final case class Sheet(name: String, cells: Map[CellRef, SheetCell])
enum WorkbookError(val text: String):
  case NotWorkbook, TooBig, Damaged
object Workbook:
  def read(bytes: Array[Byte]): Either[WorkbookError, Vector[Sheet]]

/** What a formula adds up, `minus` taken away; `None` for any formula that it cannot say for certain. */
final case class SumFormula(plus: Vector[CellRef], minus: Vector[CellRef], times: Option[BigDecimal], roundedTo: Option[Int])
object SumFormula:
  def read(formula: String): Option[SumFormula]
```

- [ ] **Step 1: failing tests.** `WorkbookSpec`: shared and inline strings, a number, a cached formula value, a cell with an error (`#REF!`, kept as its text); a shared formula given to each cell of its `ref` with relative references moved and `$` ones kept (`SUM(B4:B17)-B14` at `B19` is `SUM(C4:C17)-C14` at `C19`); a comment's text without the sentence that begins `[Threaded comment]` up to `Comment:`, and its author nowhere in the result; bytes of an HTML page → `NotWorkbook`; an entry unpacking to over 50 MB → `TooBig`; a `DOCTYPE` with an outside entity → `Damaged`, nothing opened. `SumFormulaSpec`: `SUM(B4:B18)`, `SUM(G4:G17)-G14`, `SUM(B20+B32+B45)`, `B4+C4`, `G19`, `ROUND(B19*0.9, -1)` (times 0.9, rounded to 10), `ROUND(T31*0.6;-1)`; `None` for `Round((16+18)/2-10,0)`, `AVERAGE(B1:B2)`, another sheet's cell, `1269+147`.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *WorkbookSpec *SumFormulaSpec"` fails to compile.
- [ ] **Step 3:** implement; StAX with `SUPPORT_DTD` false and `IS_SUPPORTING_EXTERNAL_ENTITIES` false; the formula by a small recursive reader, names in any case, `,` or `;` between arguments.
- [ ] **Step 4:** the specs pass. **Step 5:** commit `Metrics bot: a workbook's cells, formulas and comments`.

### Task 2: The report's page

**Files:** Create `published/WikiTables.scala` (the reader moved out of `ContestPage.scala`, which then uses it), `published/PublishedForm.scala`, `published/FundReport.scala`; tests `WikiTablesSpec`, `FundReportSpec`; `ContestPageSpec` stays as it is and passes.

**Interfaces — Produces:**

```scala
enum Document:
  case Page(title: String, text: String)
  case Grid(sheet: Sheet)
enum Part: case Result, Target
enum Level: case Year, Direction, Programme, Rows
final case class PublishedFigure(part: Part, level: Level, name: String, direction: Option[String], metric: String, figure: Long, place: String, comment: Option[String], sum: Option[PublishedSum])
final case class PublishedSum(rows: Vector[String], without: Vector[String], times: Option[BigDecimal], roundedTo: Option[Int])
final case class NotRead(place: String, reason: Reason, values: Vector[String])  // Reason: an enum with ids, `why` its English text
final case class Reading(form: String, figures: Vector[PublishedFigure], sheets: Vector[SheetAddress], notRead: Vector[NotRead])
trait PublishedForm:
  def name: String
  def read(document: Document, year: Int): Option[Reading]   // None: not of this form or this year
object PublishedForm:
  val All: Vector[PublishedForm]
  def read(document: Document, year: Int): Either[FormProblem, Reading]   // FormProblem: Unknown(known names), Several(names)
final case class SheetAddress(document: String, tab: Option[Long])
```

`WikiTables.read(text): Vector[WikiTable]`, a `WikiTable(caption: Option[String], rows: Vector[WikiRow])`, now with `rowspan` and `colspan` laid out as a grid, cell attributes dropped, bold marks dropped and `{{#switch:v|v = a|w = b}}` read as `a`; any other template in a cell leaves the cell as it stands (then it is no number, and is told).

Metric ids: all participants `participants`; all editors `editors`; new editors `new_editors`; retained editors `returning_editors`; all organizers `organisers`; new organizers left out and told as a figure that the bot does not count; Partnerships `partnerships`; a project's created and improved pages `pages_created:{p}` and `pages_improved:{p}`, Wikimedia Commons' created `files`, its improved `pages_improved:commons`.

- [ ] **Step 1: failing tests** on made-up pages in the two real years' form. `FundReportSpec`: every figure above with its place (`Participants, editors, organizers: Number of all editors`); columns in another order; a comments column with `rowspan`; `N/A` and empty give nothing and are not told; `~120`, `6 330`, `6,330` → told, 6330, 6330; a page whose title names another year → `None`; the title of the year asked for, with the old year or `Year 1` left in a caption or heading → read, with one note; a title without a year → read as the year asked for; the first table missing → `None`; the last missing → read, and told; both sheet links found, each once, `gid` from `#gid=` or `?gid=`. `WikiTablesSpec`: nested tables, `||` and `!!`, a cell over several lines, comments, `rowspan`.
- [ ] **Step 2:** they fail. **Step 3:** implement. **Step 4:** they pass, with `ContestPageSpec`. **Step 5:** commit `Metrics bot: the figures of a published report's page`.

### Task 3: The spreadsheet by programme

**Files:** Create `published/ProgrammeSheet.scala`; test `ProgrammeSheetSpec`.

**Interfaces — Consumes:** Task 1's `Sheet`, `SumFormula`; Task 2's `PublishedForm`. **Produces:** `object ProgrammeSheet extends PublishedForm`.

The heading row is the first with "Editors (total)" and "Participants (total…"; the year and the part from the tab's name (`{year} Plan`, `{year} Results`). A column "{Project}: created", "{Project}: improved" or "Content pages ({Project})" (`pages:{project}`; Commons `files`). "Content pages (total)" is read by no metric. The names' column is the first text column left of the figures whose rows include "Grand total" or "Total"; rows of a direction are those between its heading (a row with a name and no figure) and its "Preliminary total" (`Level.Rows`) and "Total" (`Level.Direction`); "Grand total" is `Level.Year`. A direction's name is its heading.

- [ ] **Step 1: failing tests:** a results and a plan sheet; the names in column A and in column B, where A holds changes since the last plan; `sum` of "Preliminary total" by names, rows left out seen from the rows between; a total typed as a number (`sum` `None`); a comment of the figure, of the row's name and of the heading, joined in this order; a tab whose name has another year → `None`; a tab of the right name whose title cell has the old year → read, with one note; a tab's name without a year → read as the year asked for; no "Total" row → the direction's rows read and told; one name on two rows of a direction → both told, neither read; a fraction → told.
- [ ] **Steps 2 to 4** as above. **Step 5:** commit `Metrics bot: published figures by programme`.

### Task 4: What was read, and the names, as files

**Files:** Create `published/PublishedTable.scala`, `published/Pairs.scala`; tests beside.

**Interfaces — Produces:**

```scala
object PublishedTable:
  def write(figures: Vector[PublishedFigure]): String
  def read(file: Path): Checked[Vector[PublishedFigure]]
enum PairedWith: case Programmes(ids: Vector[String]); case Direction(id: String); case NoneOfOurs
final case class Pairs(byName: Map[String, PairedWith]):
  def of(name: String, level: Level, affiliate: Affiliate): Option[PairedWith]  // what the file says, else an equal name
  def unpaired(figures: Vector[PublishedFigure], affiliate: Affiliate): Vector[String]
```

Files: `published-{year}.tsv` with the design's columns, `published-names.tsv` (`name`, `programme`; a direction as `direction:{id}`, none of ours as `-`, several rows for several programmes).

- [ ] **Step 1: failing tests:** written and read back the same, with a tab and a line break in a comment; BOM and CRLF read; an unknown metric, level or part, a figure that is no whole number, and two lines for one figure each a problem with its line; equal names pair in any case and with other spaces; an equal name in two directions pairs with neither unless the direction is equal too; a name paired with `-` is not unpaired.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics bot: published figures and names as tables`.

### Task 5: The findings

**Files:** Create `published/Findings.scala`; modify `Affiliate.scala` (the target metric `pages:{project}`), `Reached.scala`, `ReportData.scala`, `WikiReport.scala`, `Totals.scala` where targets are read, counted and shown; tests `FindingsSpec`, and the targets' own specs.

**Interfaces — Produces:**

```scala
enum FindingKind(val id: String):  // ids: rows-left-out, rows-taken-away, sum-differs, coefficient, page-and-sheet, people-parts, counted, only-published, only-counted, target-differs, target-sum
final case class Finding(kind: FindingKind, level: Level, name: Option[String], metric: Option[String], published: Option[Long], other: Option[Long], names: Vector[(String, Long)], place: Option[String], comments: Vector[String], isSmall: Boolean):
  def key: String      // kind, level, name and metric; without figures
object Findings:
  def of(year: Int, figures: Vector[PublishedFigure], notRead: Option[Vector[NotRead]], pairs: Pairs, affiliate: Affiliate, report: Option[ReportData], targets: Vector[Target]): Vector[Finding]  // the largest share first; `notRead` `None` when not known
```

`TargetMetric` is `Counted(metric: Metric)` or `Pages(project: String)`, in place of `Metric` in `Target`; its id for the second `pages:{project}`. Reached is created and improved together; its mark is the weaker of the two.

- [ ] **Step 1: failing tests,** one for each kind and one for its silence:
  - `the total leaves out a row`: rows 100, 200, 300 under `SUM` of the first two → `rows-left-out`, names `Example libraries` 300, published 300, other 600; the same rows with a total typed as 300 → the same name by the difference; with rows 100, 200, 300, 300 and a total typed as 600 → `sum-differs`, no names.
  - `a row taken away`, with the comment of its name in `comments`.
  - `a total with its coefficient`: 505 × 0.9 to 10 is 450: no finding (rounded half up, as `Year` does it); 0.8 where `directions.tsv` has 0.9 → `coefficient`.
  - `people's parts`: editors 5000, new 5000, returning 5000 → `people-parts`; 5000, 4000, 1000 → none; one of the three missing → none.
  - `counted`: the year by `method`, never `exact`; at least 1,000 against 990 → a finding, against 1,100 → none; `waiting` or `incomplete` figure → none for it, and once `counted` told as not compared; a direction only for people, organisers and partnerships; a programme paired with two → pages added, people not compared; what the bot counts in `inAll` alone named so.
  - `the bot counts a page once`: created and improved in two programmes: the finding's `names` give the part explained by it.
  - `one side only`; `none of ours` in neither.
  - `targets`: `pages:wikipedia` 1,000 published and none in `targets.tsv` → `target-differs` with other `None`; reached 600 + 500 of 1,000 is 110 %.
  - `small` (changed on 27 December, see the design): by the share of the larger figure; against the count and the targets below 10 % `isSmall` (101 and 109), 1 and 9 or 90 and 100 not; inside the report below 1 %; what one side alone has never, but for 0.
- [ ] **Steps 2 to 4.** **Step 5:** two commits: `Metrics bot: a target of created and improved pages together`, `Metrics bot: what a published report does not add up to`.

### Task 6: Fetching

**Files:** Create `published/PublishedSource.scala` (core), `PublishedFetch.scala` (cli); tests `PublishedSourceSpec`, `PublishedFetchSpec`.

**Interfaces — Produces:**

```scala
trait PublishedSource:
  def page(address: PageAddress): Either[FetchProblem, PageText]
  def sheet(address: SheetAddress): Either[FetchProblem, Vector[Sheet]]
enum FetchProblem: case NoAnswer, Gone, NotPublic, TooBig, NotWorkbook, OtherHost
final case class PageAddress(wiki: String, title: String)
object PageAddress:
  def of(address: String): Option[PageAddress]     // /wiki/{title} and ?title=, fragment dropped, a Wikimedia wiki alone
final case class ReadReport(figures: Vector[PublishedFigure], sources: Vector[SourceRead], notRead: Vector[NotRead])
object ReadReport:
  def of(source: PublishedSource, page: PageAddress, year: Int, workbook: Option[Vector[Sheet]]): Either[ReadProblem, ReadReport]
```

The page's and the sheets' figures stand side by side, told apart by `place`. With `workbook` no sheet is fetched. A sheet that cannot be had leaves the page's figures and is told in `notRead`.

- [ ] **Step 1: failing tests:** `PageAddress.of` for Meta's address with percent escapes and `#`; `example.org` → `None`; `ReadReport` with a scripted source: page and two sheets, one sheet refused, a workbook given, an unknown form. `PublishedFetchSpec` on a scripted backend: a redirect to `doc-0-sheets.googleusercontent.com` followed, to another host `OtherHost`, a sixth redirect `NoAnswer`; HTML with status 200 → `NotPublic`; a body of over 10,485,760 bytes cut off → `TooBig`; no `Cookie`, and the User-Agent `BotConfig.userAgent`'s.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics bot: a published report read from its page and sheet`.
- [ ] **Step 6: by hand, outside the repository:** read both real years with the builder's list `MUST-FIND.md` (given with the task); each of its lines must be found, and each finding beyond the list explained in the report.

**End of pull request A:** README and CLAUDE.md for what the core reads; the whole suite; final review.

---

## Pull request B: the page

### Task 7: The project's files and the requests

**Files:** Create `PublishedFiles.scala`; modify `ProjectFolder.scala`, `Api.scala`, `Handlers.scala`, `Links.scala`; samples and specs.

**Interfaces — Produces:** `GET api/reports/{year}/published` (`PublishedView`: address, workbook, sources, figures, findings, explained, unpaired names, not read, problems); `POST …/published/read` (`{}`; answers `ReadAnswer`: the changes against the file, `saved` or `asks` when the file was edited by a person since); `POST …/published/keep` (`{read: string}`, the id of that reading); `PUT …/published/names` (`{name, programmes}`); `PUT …/published/explained` (`{key, published, counted, reason}`, an empty reason takes it back); `PUT …/published/workbook` (`{file: string | null}`, a `.xlsx` of the project's folder).

- [ ] **Step 1: failing tests:** each request; a reading while another runs → 409; a workbook's name with `/` or a link out of the folder → 404; `published-explained.tsv` read back; a finding explained returns when a figure changed; a broken file told with its line while the count's check stays clean; no answer holds a path or who wrote a comment; samples `published`, `published-read`.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics page: what was published, read, kept and explained`.

### Task 8: The tab "Compared with the report"

**Files:** Create the web parts and `usePublished.ts` with their tests; modify `ResultsScreen.vue` (a tab after "Pages and files"), `client.ts`, `types.ts`, `i18n/{en,uk,qqq}.json`.

Order from the top: source and day with "Read again"; what was not read; findings, each a card: a sentence with both figures, what it is made of, the comments as quotations ("In the spreadsheet: …"), links to the place and to the programme in the tree, "Explain…"; small ones folded; explained ones folded with reasons; the table published beside counted, grouped by direction and programme as the tree is. Before a reading: the address, what will be asked and from where, the button. No address: how to add one.

- [ ] **Step 1: failing tests:** each state above from the samples; a finding's sentence for every kind in both languages, singular and plural; explaining moves a card and keeps the focus; a year without a count shows what the report alone tells; axe finds nothing.
- [ ] **Steps 2 to 4,** and by eye at 1000 and 400 px, light and dark. **Step 5:** commit `Metrics page: a count beside its published report`.

### Task 9: Pairing names

**Files:** `PairNames.vue`, its test.

- [ ] **Step 1: failing tests:** the names without a pair, each with a choice of the programmes grouped by direction, several allowed, and "None of ours"; the likeliest first by common words and never chosen by itself; saved one by one; none left → the part is gone.
- [ ] **Steps 2 to 4.** **Step 5:** commit `Metrics page: published names and the project's programmes`.

### Task 10: The documents

- [ ] `bots/metrics/README.md` (what is read and from where, the files, how to download the workbook with its comments, what a finding means), `bots/metrics/web/README.md`, `CLAUDE.md`, the design's status. The whole suite; a run by hand on the real years; final review.
