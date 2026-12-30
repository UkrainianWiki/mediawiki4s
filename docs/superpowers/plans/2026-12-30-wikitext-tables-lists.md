# Tables and Lists in the Parser Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Document.tables` and `Document.lists` give the tables and lists that a page writes, cut where MediaWiki cuts them, and the metrics bot reads its tables by them.

**Architecture:** two readers walk the source once, line by line, when first asked. The nodes that the document has (calls, parameters, comments, tags) are pieces that no line or `|` cuts. `Node` stays as it is. The layout of merged cells moves from the metrics bot into the library.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [tables and lists in the parser](../specs/2026-12-30-wikitext-tables-lists-design.md), approved 2026-12-30.

**When:** any time; it shares only documents with the work on the renderer. Two pull requests: tasks 1–4, then 5–6.

## Global Constraints

- MediaWiki 1.47's classic parser decides: `Parser::handleTables` and `BlockLevelPass`. Each case is saved from the container; made-up texts only.
- Nothing is given in a wrong place silently: what is in no cell is in `Table.loose`, and a grid that is not laid out has `isWhole = false`.
- A document that nobody asks for tables does no work for them.
- One walk without recursion; time grows with the page only. Bounds of a grid: 65,534 rows, 1,000 columns, 100,000 covered places a table.
- `text` is the source without comments and without blanks at its ends; nothing is decoded or expanded.
- The metrics bot's figures do not change.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in `wikitext/core/DECISIONS.md`.

## The public face

```scala
final class Document:                                        // beside what it has
  def tables: Vector[Table]                                  // all, in the order of their `{|`
  def lists: Vector[WikiList]                                // those that stand in no other list

final class Table:
  def span: Span; def attributes: Span; def section: Option[Node.Heading]
  def caption: Option[TableCell]; def rows: Vector[TableRow]
  def loose: Vector[Span]
  def grid: TableGrid
  def column(heading: String): Option[Vector[TableCell]]
  def records: Option[Vector[Map[String, TableCell]]]
final class TableRow:   def span: Span; def attributes: Span; def cells: Vector[TableCell]
final class TableCell:
  def span: Span; def content: Span; def attributes: Span
  def isHeader: Boolean; def rowspan: Int; def colspan: Int
  def text: String; def words: String; def contains(node: Node): Boolean; def tables: Vector[Table]
final case class TableGrid(rows: Vector[Vector[GridPlace]], isWhole: Boolean)
final case class GridPlace(cell: TableCell, isCovered: Boolean)

enum ListKind: case Bullets, Numbers, Definitions
final class WikiList:   def span: Span; def kind: ListKind; def items: Vector[ListItem]
final class ListItem:
  def span: Span; def content: Span; def text: String; def words: String; def isTerm: Boolean; def lists: Vector[WikiList]
```

`attributes` is an empty span where there are none. `rowspan="0"` is 65,534, as in a browser. `column` compares the `words` of the first row's header cells; it takes the cells by the grid, those of the rows after, each merged cell once for each row it covers, and is `None` when the grid is not whole or no heading, or more than one, is so named. `records` has the same rows with the `words` of the headings as keys, by the same rules; a row that ends early lacks the keys. `words`: a link's label, or its target without one; no file, footnote, comment, HTML tag or `''` marks; `<br>` as a blank; codes of characters decoded; a call as written.

## Review Focus

- A `|` in a link, a file's caption, a call, `{{!}}`, a parameter's default, `<nowiki>`, `<math>`, `<ref>`: the cell is not cut where MediaWiki does not, and is where it does (`[[a||b]]`).
- Tables that begin after `:`, blanks or a tag; `|}` with text behind it; `|}` and `|-` without a table; `{|` in the last line; Windows' line ends.
- A call alone on a line after a header's line (the commonest table with rows made by a template): in `loose`? MediaWiki sees text of the last header cell until the call gives `|-`. The plan's ruling: it is that cell's text **and** in `loose`, since only the expanded page can tell.
- A list in a cell, a table in a list's item, a heading between two items, a call or a comment alone on a line between items (a comment's line vanishes with its line end; a call's does not).
- `document.tables` for a page of 10 MB without a table, and from several threads at once.

---

### Task 1: What MediaWiki makes of them

**Files:**
- Create: `wikitext/html/src/test/resources/…/html/{tables,lists}.jsonl`; `wikitext/html/src/test/scala/…/html/{Outline,OutlineSpec}.scala`

**Interfaces:**
- Produces: `Outline.ofHtml(html: String): Vector[Outline.Block]` with `Block(kind, words, children)` for `table`, `caption`, `tr`, `td`, `th`, `ul`, `ol`, `dl`, `li`, `dt`, `dd`; a test helper, read by tasks 3 and 5

- [ ] 120 cases for tables and 80 for lists, by hand from the review focus and the two PHP files; saved by `scripts/wikitext-truth.sh` for `html`, twice, equal
- [ ] `OutlineSpec`: rows and items of five saved pages as written by hand; commit

### Task 2: Tables

**Files:**
- Create: `wikitext/core/src/main/scala/…/wikitext/{TableReader,Table,TableGrid}.scala`
- Modify: `Document.scala`
- Test: `TableReaderSpec`, `TableGridSpec`, `caller/ReadTablesSpec`, `HostileInputSpec`

**Interfaces:**
- Consumes: `Document.nodesWithoutLinks`, `Span`, `Blanks`
- Produces: `Document.tables` and the types of tables above; `private[wikitext] SourceLines`: the lines of a span with the pieces that are not cut, used by task 5

- [ ] The cases of the bot's `PageTablesSpec` that are of tables first, written for the new types; see them fail
- [ ] Write; the layout is the bot's `Grid`, with its tests
- [ ] `words` and `records`: cases by hand, among them `[[A|B]]`, `[[A]]s`, `'''''x'''''`, a footnote in a heading, `&nbsp;`, `{{t|a}}`, two headings alike, headings in two rows (`None`)
- [ ] Hostile: 100,000 `{|` in each other, 2 MB of `||` in one line, `rowspan=99999999999 colspan=99999999999`, 100,000 rows each with a covered cell: each under a second on a small stack (`SmallStack`)
- [ ] Commit

### Task 3: Against MediaWiki, the suites and real pages

**Files:**
- Create: `wikitext/html/src/test/scala/…/html/TablesAsMediaWikiSpec.scala`
- Modify: `suites/{Constructs,TokenSuiteSpec}.scala`, `suites/mwparserfromhell.tsv`

- [ ] Every saved case of tables: our tables and the outline of the HTML have as many rows and cells, headers alike, the same words; a case that differs is fixed or stands in a list with its reason
- [ ] The 61 cases of `tables.mwtest` run and leave "not yet"; those where mwparserfromhell differs from MediaWiki go into the exceptions with MediaWiki's answer
- [ ] The expanded texts of the nine wikis' articles, read and compared likewise, with a script in the cache; every difference explained; the counts into `docs/research/{date}-wikitext-tables.md`, with those of the design
- [ ] 3,000 random texts of table marks: ours against `TableMarkup`'s HTML through `Outline`; commit

### Task 4: The metrics bot on it; documents; first pull request

**Files:**
- Modify: `bots/metrics/core/…/published/{PageTables,FundReport,FundMoney,WikiTemplates}.scala`, `ContestPage.scala`, `PageTablesSpec.scala`
- Modify: `wikitext/core/{README,DECISIONS}.md`, `bots/metrics/DECISIONS.md` if it tells of the reader, the parser design's stage 3 (a line that leads to this design), `parser-features` rows for reading tables

**Interfaces:**
- `PageTables.read(text: String): Vector[PageTable]` stays as the bot's face and becomes a translation of `Document.tables`: a cell's text without bold marks (links stay as written, so not `words`), a `#switch` as what it gives, no empty lines. The cutting, `RawTable`, `Tables` and `Grid` go

- [ ] `PageTablesSpec` passes unchanged; a case that cannot is one where the bot read otherwise than MediaWiki, and is told in the pull request
- [ ] The pages of contests and funds that the cache has are read by the old and the new code, and the results are equal; any difference is told to the owner before the change
- [ ] README: the third row, a column, a merged cell, an expanded page, each compiled in `examples`
- [ ] Time of `tables` for the longest monument list and the longest article, beside `templates`
- [ ] All tests of `wikitext/`, the metrics bot and `examples`, scalafmt, scalafix, `compatCheck`, `make.py --check`, private strings; independent review; pull request

### Task 5: Lists

**Files:**
- Create: `wikitext/core/src/main/scala/…/wikitext/{ListReader,WikiList}.scala`
- Modify: `Document.scala`
- Test: `ListReaderSpec`, `caller/ReadListsSpec`, `HostileInputSpec`, `ListsAsMediaWikiSpec` (in `html`)

**Interfaces:**
- Consumes: `SourceLines`, `Outline`
- Produces: `Document.lists` and its types

- [ ] Cases by hand first: `*`, `**` after `*`, `**` alone, `*#`, `*` after `#`, `;a:b`, `; a [[b:c]] : d`, `:;`, an item with a call over several lines
- [ ] A list that begins with `**` has an item without text that holds the inner list, as MediaWiki's HTML
- [ ] Lists in cells are among `lists`, in the order of the text; those in calls' arguments are not (a gap in `DECISIONS.md`)
- [ ] The 80 saved cases, mwparserfromhell's cases of lists, the nine wikis' expanded articles, 3,000 random texts against `Blocks`, as in task 3
- [ ] Hostile: one line of 1,000,000 `*`; lines whose depth grows by one to 3,000; commit

### Task 6: Documents; second pull request

- [ ] README with a list and a definition, `DECISIONS.md`, `parser-features`, a sentence for each in the design of the Java module if that is not built yet
- [ ] The checks of task 4; independent review; pull request
