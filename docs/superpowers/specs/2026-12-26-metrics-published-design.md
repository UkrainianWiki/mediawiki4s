# Metrics bot: comparing a count with the published report

Status: approved by the owner on 2026-12-26; the workbook given as a file, and its comments, were added the same day. Built: the reading and the checks (#150), then the project's files, the page's tab and the matching of names. The text below is as built; what became otherwise than designed is [at the end](#built-otherwise-than-designed).

## Why

An affiliate publishes its year's metrics in a report, often from a spreadsheet. Published totals can leave out a whole programme: when a sum's range ends a row too early, or when a programme is subtracted so that its photos do not count twice, and its articles go
with them. The owner wants the tool to find omissions and inconsistencies like these.

## Goals

- Read the published figures of a year from the report's page, without typing them.
- Tell what does not add up inside what was published, what differs from the count, and what is on one side only, the largest first, each with what it is made of.
- Read years whose reports have different forms, each by an adapter of its own.
- Let a person say that a difference is explained, with a reason, so that it stands aside from then on.

Not goals: changing a figure of the count or of the published report; writing to a wiki or a spreadsheet; guessing a figure from running text; reading files that are not public; a general reader of any table.

It must never happen that a figure read wrongly looks like an inconsistency: what is not certain is told as not read.

## What is published (looked at on 2026-12-26)

- **The yearly report of a Community Fund grant on Meta** (years 2024 and 2025, one form): three tables with captions or headings. "Participants, editors, organizers": a row for each metric, with target, result and comment. "Contributions to
  Wikimedia Projects": a row for each project, with targets and results for pages created and improved. "Other Metrics": rows named by the affiliate (partnerships). Targets are written as `{{#switch:Year 2|Year 1 = …|Year 2 = …}}`; the
  headings say "(Year 2)". Only the year's totals are there.
- **A public spreadsheet that the page links to**, a tab for each year's plan and results: a row for each programme under headings of directions, a "Preliminary total" of each direction (the sum of its rows), a "Total" (that sum times the direction's coefficient, rounded to tens, for people, organisers and partnerships; the same number for pages and files), and a "Grand total" of the Totals; a
  programme's people are given after its own `overlap`; a column for each metric, and a
  comment. The columns stand elsewhere in other tabs, the plans have one column for a project's pages, created and improved together. A single tab can be had with its formulas, without signing in. The page's tables link to two tabs of its year: the plan's and the results'.
- Reports of earlier years have other forms, of which none is read at first.

## Approaches

1. **The report's page, and the table that it links to, read by adapters** (chosen by the owner). Nothing to type; needs an adapter when a form changes.
2. A table of published figures in the project's folder, filled by a person. Works for any form, but is work each year, and copies the mistakes of copying.
3. The spreadsheet alone. Would miss what the page itself says wrongly.

What 1 reads is saved as a table of the form of 2, so a year that no adapter knows can still be filled by hand.

## Design

### Reading

A **published source** is an address in the project's settings: the report of a year, which `Links.reports` of the page's project has already; it is handed to the engine, and only a page of a Wikimedia wiki is read. Reading begins only when a person presses "Read the published report"; no count and no check does it.

A page is read through the library's bindings (its wikitext, with its revision and time). A linked spreadsheet is fetched as one tab by the document's and the tab's id taken from the link, over https, without cookies or credentials, from the
spreadsheet service's own hosts alone, redirects included. Limits: 10 MB, 30 s, a workbook's XML read without DTDs or outside entities. Nothing of the project is sent, and the operator's own contact is not either: the User-Agent for the spreadsheet service names the project's page. A person sees the page's address before it is asked; the sheets are known only once the page is read, so the page says beforehand that it opens those too.

**A workbook as a file.** The same spreadsheet downloaded as `.xlsx` holds the comments of its cells, which the public link leaves out, and they often explain a figure ("without the workshops, see the row below", "rounded"). So a person may put the file into the project's folder and choose it there (`workbooks`
in `project.json`, by year: `{"2025": "example.xlsx"}`); it is then read in place of the sheet that the page links to. A comment is kept as its text alone, without who wrote it, with `…` in place of the whole name of a person whom the file lists, and without what the program that saved it added; it is shown beside every finding on its cell, its row's name or its column's heading, and explains nothing by itself.

**An adapter** is a value with a name and a reading, `None` for a document that is not of its form or not of the year:

```scala
trait PublishedForm:
  def name: String
  def read(document: Document, year: Int): Option[Reading]
```

`Document` is a wiki page or a sheet (cells by row and column, each with its value, its formula if any). `Reading` has the figures, the links to follow (a sheet that the page names) and what was not read, each with its place. The forms are
all tried, and the only one that fits reads. None fits: "This report has a form that the bot does not know", with the forms it knows, and nothing is saved. A form that fits two ways or lacks a table that it must have does not fit.

First two forms: `FundReport` (the page above) and `ProgrammeSheet` (the sheet above). Both find tables, rows and columns by their headings and names, never by position, and take the year from the page's own title
or the sheet's tab, refusing when it is not the year asked; another year in a heading decides nothing, since a report is often copied from the year before, and is told. A page is refused when the title asked for or the title that came names another year, and that is what is told, not an unknown form. Every link to a tab in the page's tables is followed once; a tab is the results' or the plan's by its name, and where that says neither, the results' when its pages have columns for created and for improved, the plan's when they have one for both. Of several tabs for one part the linked one is read, else none; a linked one that gives no figure, or could not be had, is not replaced by another document's. A direction without a heading is called "direction 1" and so on by its order, told once a sheet, and paired by a person. If only one of the two is linked, the other's
checks say that it is missing. A number is digits with spaces or commas as separators; an empty cell, "N/A" and "-" are no figure and not 0; anything else is told as not read.

### What was read

`published-{year}.tsv` in the project's folder, readable and editable:

| Column | |
|---|---|
| `part` | `result` or `target` |
| `level` | `year`, `direction`, `programme`; `rows` for the sum of a direction's rows before its coefficient |
| `name` | the name as published; empty for the year |
| `direction` | the published name of the direction that it stands in, since one programme's name may stand in two; empty where that is not known, and for the year; a direction's own rows have its name |
| `metric` | the bot's id of a metric, or `pages:{project}` for created and improved together |
| `figure` | the number |
| `place` | where it was read: the table and row, or the cell |
| `comment` | the comments of the cell, its row's name and its column's heading, and the row's cell in the sheet's own column "Comment", joined on one line |
| `sums` | for a total, the names of the rows that its formula takes, separated by `;`, `-` before one it takes away; empty when unknown. In a name, `;`, `\` and a `-` that begins it stand after a `\` |
| `times` | the coefficient and rounding that the formula has, `0.9 to 10` |

Beside it `published-{year}.json`: the text of the table as the bot wrote it, the sources with revision or time of reading, the form's name, and what was not read: each with its place, the id of its reason and the values of the reason's text, so that no sentence is compared. A tab has one name in all of them, on one line and cut, as it stands in `place`. Reading again tells what changed, and asks before it replaces a table that a person edited, before figures by programme that were there go, and when the file of the names would have to be changed and cannot be; otherwise it saves at once.

**Names of programmes** differ between the report and the programmes of the project. `published-names.tsv` (`name`, `direction`, `programme`) pairs them: equal names, case and spaces aside, pair by themselves; for the others the page offers a choice once, with "none of ours" among the answers. Directions are paired in the same way, in rows of their own. The file is one for all years, and "direction 1" of two years is not one direction, so a direction that is called by its order is paired once a year and stands there with it, `direction 1 (2025)`; its pair is dropped, and told, when a new reading has other rows under it. A row that a person typed without the year holds for any, and is dropped or taken back for all of them: the page tells the other years. Several names may go to one programme, and one name to several: their pages and files are then added before they are compared, their people are not compared, since one person may be in several. An unpaired name is told, and its figures are in no comparison by programme.

In the file `programme` holds a programme's id, or `-` for none of ours; in the row of a direction it is `direction:{id}`, or `direction:-` for none of ours, so a programme and a direction of one name are paired apart. `direction` is the published direction in which a programme's name stands; empty, the row holds for any, and a row for the direction itself comes first. The header must have all three columns, so that a misspelt `direction` does not make its rows hold for any. An equal name does not pair by itself with a programme of another direction than the published one, where that is paired; nor in a direction that is none of ours or is paired with an id that the project has no more; nor where the name stands in two published directions and its own is not paired; nor where two rows of one sheet have it in one direction. Such a name is told among the unpaired, once for each direction.

Both files are read as a spreadsheet program saves them: a line that begins with `#` is a row and no comment, quotation marks around a cell are taken away, and a row with a filled cell beyond the header is told.

### The checks

Pure, over the published figures, the pairs and `report.json` of the year (the saved one, complete or not). Each gives findings with a kind, a metric, the names involved, both figures and a weight. A check is silent where a row, a column or a direction that it needs was told as not read. A table that a person corrected keeps the findings that it gave as it was read and still gives with the same figures and names; a finding on a corrected cell of a sheet goes, and one that only the correction makes there is not certain and is not told before a new reading, while the page's own figures are compared as they are corrected. Where it is not known what was not read, since `published-{year}.json` is missing, nothing is found of what stands in the cells of a sheet, nor that the report lacks a metric. What does not add up inside the report comes first, then the differences from the count and what is on one side only, then targets that differ, and last those that `targets.tsv` lacks, since a line missing in the project's own file is no fault of the report; within each the largest share of the figure first, the small ones after them. Findings with one cause are grouped on the page, not here.

1. **A total and its rows.** The sum of a direction's rows against those rows; a direction's total against that sum with the coefficient and rounding of its formula; the year against the directions. When a formula is known, the finding names the rows that it leaves out or takes away, and whether the total
   of another metric of the same line takes them. When it is not, the finding names a row, or the only pair of rows, that makes exactly the difference; if several could, it says so and names none. A coefficient that is not the one of `directions.tsv` is a finding of its own.
2. **The page and the sheet**: the same metric with two figures.
3. **Within people**: new and returning editors make all editors; editors and others make all participants; no part larger than its whole. A programme's row is not held against itself where the formula of one of these cells is one that the bot does not follow, or has a coefficient or rounds to more than units: that is told as a reason of its own, and the figure is read. On a page without a sheet each direction may have been rounded by itself, five for each figure; only with one direction does rounding keep the order.
4. **Published and counted**, shown by the difference and as a share. People, organisers and partnerships by the affiliate's method (`method`), never by the exact count: for the year, each direction and each programme (its row's `figures`; when `inAll` is what was published, the finding says that
   the difference is in activities that count under other programmes). Pages and files for the year and each programme only, since the count has none for a direction. The bot counts a page once in a year, and one created in one activity and improved in another only as created, so the year may rightly be less
   than its programmes together: the finding gives how much of the difference that explains. A bound ("at least") that the published figure satisfies is no difference; a figure that the count marks incomplete is told as such.
5. **On one side only**: published programmes with figures and no activity in the register; programmes counted and not published; metrics likewise.
6. **Targets**: the published targets against `targets.tsv`, and totals of targets against their rows.

A small finding is folded under "small differences", never left out. It is measured by the share of the difference in the larger figure, not by its number (the owner, 27 December: 1 beside 9 is nine times as much, while 101 beside 109 is less than 10 %): small below 10 % against the count and the targets, below 1 % inside the report itself, whose sums ought to match exactly. What only one side has is never small, but for a figure of 0. Rounding to tens by the affiliate's method is no difference.

**Pages created and improved in one target** become a metric of the targets, `pages:{project}`: compared with created and improved together, in `targets.tsv`, the results' tree and `report.wiki`. Without it a plan that sets one number for both cannot be compared at all. It is a thing of targets alone: no register row can type it, and no case of `Metric` is added. Where a year has it beside a target of created or of improved pages, both are compared. A target of created pages alone is no target of `pages:`.

### Explained

`published-explained.tsv` (`year`, `finding`, `published`, `counted`, `reason`): a finding explained stands in a folded list with its reason. It comes back when either figure changes. The finding's key is made of its kind, part, level, name, direction and metric, and the sheet's tab, since the page and a sheet may both have it.

### On the page

A tab of the screen "Results", there for every year: **Compared with the report**. Before a reading: the address and the button. After it: the source and its day; what was not read; the names that are not matched; the findings as cards, first those in the report itself, then those against the count, then the targets that `targets.tsv` lacks, each a sentence with the two
figures and what it is made of ("The total leaves out the rows {names}"), the comments, links to the place and to its row in the table; "Explain…"; then the table of the results, published beside counted, by direction and programme. Findings whose figures show one cause are one card, explained as one. Texts in both languages.

Example (made up): "**Pages improved, Wikipedia: the published total is less than its rows.** Published 400, the rows make 900. The formula leaves out Example libraries (300) and takes away Example photos (200)."

### Failing

No connection, a page that is gone, a sheet that is not public, a form unknown: each a sentence of its own, the earlier reading stays. A page read whose sheet cannot be had gives the year's totals alone, and says that figures by programme are missing. A published file broken by hand is told with its line, as the other tables are; it never stops a count.

### Where it is

`bots/metrics/core`, package `metrics.published`: `Document`, `PublishedForm`, the two forms, `Reading`, `PublishedTable`, `Pairs`, `Findings`, `Explained`, `ReadingFile` (pure). The project's files are read and written by `PublishedFiles` in `bots/metrics/ui`. Fetching beside the live reads in the command line's project, behind a port that specs replace. The page's requests go through `Handlers`, with no names of accounts in any answer.

## Tests

Documents made up after the real forms, without any affiliate's names or figures. Each form: whole, columns moved, a table missing, a year other than asked, cells that do not read, merged cells, a heading in other case. The checks: each kind, and for each the case in which it must be silent. A formula's reading: `SUM` of ranges and cells, `+`, `-`, a cell alone, and `ROUND` of one of these times a number, formulas shared between cells included; any other formula is "not known". Outside the suite, by hand: both real years, compared with what was found by hand on 2026-12-26, all of which it must find: that list, with the addresses, is kept outside the repository, beside the copies of the documents, and is given to the builder.

## In what order

A pull request of its own after the screen "Decisions", before the editing of the register: 1. the forms, the table, the checks and `pages:{project}`; 2. the page. In two if the first grows large.

## Left to the builder

Names of classes and keys, the weights' exact order, the look within Codex.

## Built otherwise than designed

- **A tab of its own, for every year**, not a part after the targets of a year with a report: what the report shows by itself can be looked at before the year is counted, and a real year has about a hundred findings. For the same number, findings of one cause are joined into a card.
- **A finding links to its row in the table, not to the programme's activities**: the row has both figures beside each other; the activities are in the other tabs.
- **The table has the results alone**: the findings tell of the published targets.
- **One form's `read` with an `Option`** in place of `reads` and `read`, which would do the work twice.
- **Directions by their order are kept with their year** (`direction 1 (2025)`), and a new reading with other rows drops their pairs: the file is one for all years, and an old pair over new rows would accuse the report falsely.
- **A corrected table keeps only what is certain** (see "The checks"): to silence all of it would lose every finding for a corrected comment, and comparing all of it would take what was not read for a mistake of the report.
- **The operator's contact does not go to the spreadsheet service**: nobody asked to give it there.
- **`published-{year}.json` holds the table's text**, by which an edited table is held against the one that was read.
