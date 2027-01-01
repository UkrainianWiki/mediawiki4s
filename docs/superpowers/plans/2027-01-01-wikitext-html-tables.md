# Tables in HTML: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (or superpowers:subagent-driven-development) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Document.tables` gives the tables written as `<table>` and the rows, cells and captions in HTML inside a `{| … |}`, as MediaWiki makes them.

**Architecture:** `TableReader` is split in two. `TableLines` goes over the lines and turns the marks of `{| … |}` into tags, as `Parser::handleTables` does; the page's own tags of HTML are put between them in the order of the text. `TableReader` makes the tables of that one sequence by HTML's rules for tables.

**Tech Stack:** Scala 3.9.0, ScalaTest; Java 21 with JUnit for the one member in `wikitext/java`; MediaWiki 1.47 in the test container for the recorded answers.

**Spec:** [the design](../specs/2027-01-01-wikitext-html-tables-design.md)

## Global constraints

- One pull request, on top of the Java tables (`Table` of `wikitext/java`): `FacesSpec` needs the new member in both.
- MediaWiki 1.47's classic parser decides. Its answers are written by `scripts/wikitext-truth.sh` only, never by hand.
- No depth of tables takes stack of the thread; the time grows with the text.
- A text with neither a possible `{|` nor a `<table` is not made into a tree.
- Texts of real pages and the metrics bot's kept texts stay outside the repository, in `~/.cache/mediawiki4s/perf/2027-01-01-html-tables/`.
- Nothing public but `Table.isHtml` is added, and nothing is removed.

## Review focus

1. **A `<table>` that is never closed in a cell of a `{|`:** the next cells of the `{|` go into it, as in MediaWiki, and no table is lost.
2. **A list of monuments or a report with one stray `</table>` or `</td>`:** the rows after it are those that MediaWiki shows.
3. **Code that took `tables.head` for the first `{|`:** a `<table>` before it is now the first. The documents say so, and how to leave them out (`filterNot(_.isHtml)`).
4. **`words` and `records` of a cell with a layout table in it:** its words are gone from the cell and are in the cell's `tables`.
5. **A call in an HTML table between two rows:** it is in `loose`; one in a `<td>` is not, and the grid stays whole.

---

### Task 1: The cases and MediaWiki's answers

**Files:** modify `wikitext/html/src/test/resources/html/tables.jsonl`; test `TablesAsMediaWikiSpec`

- [ ] Add about 70 pages with ids `html-1…`, by hand: each rule of the design's step 2; omitted `</td>`, `</th>`, `</tr>`, `</caption>`, `</table>`; stray end tags before, in and after a table; `<td>` without `<tr>`; `<table>` in a cell, in a row without a cell and right in a table; rows in HTML after `|-`, after a cell, before any mark; `{|` in `<td>` and in a `<table>` without a cell; `|}` in an open `<table>`, `</table>` in an open `{|`; `|`, `!` and `|-` at the beginning of a line in a `<table>` with and without a `{|` around it; `<tbody>`, `<thead>`; `<td/>`, `<TD>`, `<td >`, a tag over two lines, `colspan` with and without quotes, `|` in an attribute; tags in `<!-- -->`, `<nowiki>`, `<pre>`, `<ref>`, in a call; two captions of both kinds; a list and a heading in a `<td>`.
- [ ] Record: `scripts/wikitext-truth.sh html …/tables.jsonl`, twice, equal; the answers of the old 151 cases must not change.
- [ ] Run `TablesAsMediaWikiSpec`: FAIL for most of the new cases and no old one. Commit the cases with the code of task 3, so that no commit has a red test.

### Task 2: The reader in two steps, with nothing changed

**Files:** create `wikitext/core/src/main/scala/…/wikitext/TableLines.scala`, `TableTag.scala`; modify `TableReader.scala`; test: the specs that are there

**Interfaces, all `private[wikitext]`:**
- `TableTag(part: TablePart, isEnd: Boolean, isHtml: Boolean, start: Int, end: Int, attributes: Span, covered: Covered)`: positions of `SourceLines.text`; the mark or the tag goes from `start` until `end`, and its part's content begins at `end`.
- `enum TablePart { Table, Caption, Row, Header, Cell }`
- `TableLines(lines: SourceLines).tags: Vector[TableTag]`: what `handleTables` writes, and the lines that begin with a call as `callLines: Vector[Span]`.
- `TableReader.read(document): Vector[Table]` as now.

- [ ] Move the reading of lines into `TableLines`, the building of tables stays; the tags of HTML are still only told in `loose`.
- [ ] `wikitextCore/test`, `wikitextHtml/testOnly *Tables* *Lists*`, `botsMetrics/testOnly *published*`: PASS, no test changed. Commit.

### Task 3: The tags of HTML

**Files:** modify `SourceLines.scala` (tags with their attributes), `TableReader.scala`, `Table.scala` (`isHtml`, its scaladoc, `TableGrid.Lack.Unknown`), `TableMarks.scala` if needed; `wikitext/java/…/Table.java`, `TableGrid.java` (Javadoc of `UNKNOWN`), `Faces.scala`; tests `TableReaderSpec`, `TableGridSpec`, `caller/ReadTablesSpec`, `TablesTest` (Java), `TableShape` (reads `<table>` of ours now)

**Interfaces:** `Table.isHtml: Boolean`, in Java `boolean isHtml()`.

- [ ] Write in `TableReaderSpec`, and watch each fail:

```scala
texts("<table><tr><th>a<td>b<tr><td>c</table>") shouldBe Vector(Vector(Vector("a", "b"), Vector("c")))
texts("{|\n|-\n<tr><td>a</td><td>b</td></tr>\n|-\n| c\n|}") shouldBe Vector(Vector(Vector("a", "b"), Vector("c")))
texts("<table>\n| a\n</table>") shouldBe Vector(Vector.empty)
only("{|\n| a <table><tr><td>b</td></tr></table> c\n|}") // the cell's words are "a c", its one table has "b"
page(text).text(cell.span) shouldBe "<td class=\"x\">b</td>"; page(text).text(cell.attributes) shouldBe "class=\"x\""
```

- [ ] Implement by the design's step 2. The state is a stack of open tables, each with its open caption or its open row and cell; an end tag looks only into the innermost table, `</table>` ends it.
- [ ] `loose` has no tags of HTML any more; the grid is `Unknown` only for a call among a cell's attributes. Rewrite the tests of `TableReaderSpec` and `TableGridSpec` that held the old rule, and name each in the commit message.
- [ ] `TablesAsMediaWikiSpec`: PASS for all cases, new ones too. `nested-5` leaves the exceptions. A case that cannot be right is added there with its reason.
- [ ] Java: `isHtml()` in `Table`, `TablesTest` for a `<table>`, `SameAsScalaSpec` over the new cases. All tests of the three modules: PASS. Commit.

### Task 4: Random and hostile texts

**Files:** test `TablesAsMediaWikiSpec`, `RandomMarkup` (html), `HostileInputSpec` (core)

- [ ] 3,000 random texts of both kinds of marks against the renderer, with a fixed seed. The comparison has to go through `Tidy`, since `TableMarkup` alone leaves the tags as they are. Put one wrong rule into the reader and see the test fail; take it out.
- [ ] For each of these texts: every part stands in the one around it, parts beside each other do not overlap, and `text` of a part begins and ends with its marks.
- [ ] `HostileInputSpec`, each under its limit, on a thread with a small stack: 100,000 `<table>` in each other, closed and not; 100,000 `<table><tr><td>` in each other; 200,000 `<td>` without an end; `{|` and `<table>` in turn; 200,000 `</table>` and nothing else; 200,000 `<table` without a `>`. Commit.

### Task 5: Real pages, the metrics bot, time

**Files:** scripts and results in `~/.cache/mediawiki4s/perf/2027-01-01-html-tables/`; `docs/research/2026-12-30-wikitext-tables.md`

- [ ] `compare.sh`: the tables of the 225 articles, by rows, cells, headers, what they cover and words, against MediaWiki's HTML. To reach: all 669 by rows and cells. Each table that differs is looked at: mended, or listed with its reason.
- [ ] The metrics bot, before and after, on its kept texts and the 338 pages: the figures of `ReadFigures` and the refused tables. Every difference is looked at. If a layout table in HTML makes the bot say something new of a report, it leaves tables with `isHtml` out, as it does now.
- [ ] Processor time as in the note, before and after, for the same three texts and for the longest article without a table.
- [ ] `OurAnswersSpec` and `OfficialAnswersSpec` (tools): if an answer changes, make the page again as `parser-features/README.md` says.
- [ ] The numbers go into the research note, with the date. Commit.

### Task 6: Documents, review, pull request

**Files:** `wikitext/core/README.md`, `DECISIONS.md`, `CLAUDE.md`; `wikitext/java/README.md`

- [ ] README: both kinds in "tables", `filterNot(_.isHtml)`, and that templates make most tables in HTML, so they are in the expanded text. DECISIONS: the gap on `<tr>`, `<td>`, `<th>` and the one on an inner table in a row without a cell go; the rules and what is left out (`<tbody>` as text, lists in HTML) come in.
- [ ] `scalafmtCheckAll`, `scalafixAll --check`, `compatCheck`, `DocumentsSpec`, `DocSnippetsSpec`, all wikitext modules' and the metrics bot's tests, private strings.
- [ ] One fresh reviewer over the whole branch, with "Review focus"; correct what it finds, each with a test that failed first.
- [ ] Open the pull request. It is merged only when the owner approves that.
