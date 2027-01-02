# Editing tables Implementation Plan

> **For agentic workers:** use superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** A program sets the text of a table's cell, adds a row and removes one, and nothing else of the page changes.

**Architecture:** Each edit is a `Change` of a span, as those of calls are, made by small objects beside `ArgumentEdit`. `Document.edited` puts them in; when a table was edited it reads the finished text again and `TableGuard` compares the page outside the edits. The guard knows nothing of the code that makes edits, so it finds that code's mistakes.

**Tech Stack:** Scala 3, ScalaTest; nothing new.

**Spec:** [the design](../specs/2027-01-01-editing-tables-design.md), its steps 1 and 2. Java and the comparison of parsers (step 3) and the table as readers see it get plans of their own.

**Begins when** step 1 of the report of broken markup is on `main`: both change `Document` and its lists of decisions.

## Global Constraints

- After an edit every other cell, row, table, call and link reads as before, or the edit is refused with an `EditRefusedException`. Its message names table, row and column and never a text of the page.
- An edit of calls alone costs no second reading and gives byte for byte what it gives today.
- `EditRefusal` gets no new case.
- Nothing is escaped and nothing mended for the caller.
- MediaWiki 1.47.1 is the judge. Pages of wikis stay in the cache folder.

## Review Focus

- A value that is right alone and wrong in its place: `-1` behind a `|` on a new line (`|-1` is a row), `+1` (`|+1` is a caption), `}` (`|}` ends the table), and `a | b` (attributes).
- `|| ||` and `|` with nothing behind: an empty cell that is set, and a cell that is set to nothing.
- A table in a cell of a table: the inner cell and the outer one set at once.
- A table with an indent (`:{|`), one that `</table>` ends, one whose page has `\r\n`.
- An edit of a cell and one of a call in the same cell: overlap; in another cell of the same row: both are made.

## Pull request 1: the text of a cell

### Task 1: the guard

**Files:** create `TableGuard.scala` and `TableGuardSpec.scala` in `wikitext/core`.

**Produces:**

```scala
private[wikitext] object TableGuard:
  /** What of `before` reads otherwise in `after`, outside of `changes`; the first is enough. */
  def damage(before: Document, changes: Vector[Edit.Change], after: Document): Option[String]
```

It compares, each by its span moved by the changes before it: tables (`attributes`, `caption`, `loose`, `isHtml`), their rows and cells (`content`, `attributes`, `isHeader`, `rowspan`, `colspan`), calls, links, tags of extensions and headings. What lies in the text of a change is left out on both sides; a cell or row that holds a change has to be there, with its borders moved.

- [ ] Failing tests with texts changed by hand, as a wrong edit would change them: another cell split by a `|`; a row lost; a cell taken over by an open `<ref>`; a header that became a cell; a link cut; a call that lost its end; a table that ends early. Each is told. A right change, one in a nested table, and two at once give `None`.
- [ ] Time by the page's length: a table of 20,000 rows, in `HostileInputSpec`'s limit.
- [ ] `sbt wikitextCore/test`; commit.

### Task 2: `cell.set`

**Files:** create `CellEdit.scala`; modify `Table.scala`, `Edit.scala`, `Document.scala`; test `TableEditSpec.scala`.

**Produces:**

```scala
// TableCell
/** The cell with `text` in the place of its own. */
def set(text: String): Edit = set(text, Swallowed.Refuse)
def set(text: String, swallowed: Swallowed): Edit

// Edit: whether the finished text has to be read again
private[wikitext] val isOfTable: Boolean
```

- [ ] Failing tests, page before → after:
  `{|⏎| a || b⏎|}`, second cell `c` → `{|⏎| a || c⏎|}`; blanks and breaks around the text stay; the caption is set as a cell; `<td class="x">a</td>` keeps its tag; `| class="x" | a` keeps its attributes; `| a || || c`, the second → `| a || b || c`; `|a||b` stays without blanks; a cell of several lines, a list or a nested table is replaced whole; `""` leaves the cell with its blanks.
- [ ] Failing tests of refusals: each row of the design's table for `set`, and the Review Focus, with the reason (`Value` or `Page`): `a | b`, `a || b`, `a⏎| b`, `a⏎! b`, `a !! b` in a header, `a{{!}}b`, `a⏎|-`, `[[a`, `{{a`, `<ref>a`, `<!-- a`, `</td>` and `<tr>`. Allowed: `[[a|b]]`, `{{a|b}}`, `<nowiki>|</nowiki>`, `{{a|{{!}}}}`, `a!!b` in a cell, `a⏎* b`, a whole nested table on lines of its own; and a `|` or `{{!}}` where no mark is looked for: behind attributes that the cell has, in a link, in a cell in HTML.
- [ ] A text that would be read otherwise behind its mark (`-1`) gets a blank before it where the cell has none; a test for each of `-`, `+`, `}`.
- [ ] A cell with a line that begins with a call is refused and `Swallowed.Drop` allows it; a cell beside it is set.
- [ ] Two threads, edits of calls and cells together, one cell set twice (`Overlap`), an edit of another document (`IllegalArgumentException`).
- [ ] Implement: the value is looked at alone first, for a good message; the guard has the last word in `edited`, whose refusal is `Page`. Commit.

### Task 3: values by chance, and real pages

- [ ] `TableEditPropertySpec`: 5,000 made-up pages of pieces of tables, calls, tags and brackets, one cell set to a made-up value: what `edited` gives, read again, has that cell with that text and passes a comparison written in the spec itself; or it is refused. The seed is fixed.
- [ ] In `~/.cache/mediawiki4s/perf/{date}-table-edits/`, after the scripts of `2026-12-26-edits-on-whole-wikis`: one edit by chance (set, emptied, a link, a call) on each table of 20,000 articles with tables from ukwiki, enwiki, dewiki, jawiki and crhwiki. MediaWiki's HTML of the page before and after, with its templates left unexpanded as on a wiki without them, differs in that cell alone. **None wrong is the bar.**
- [ ] The same judge for the 58 made-up tables with calls (`2027-01-01-table-calls/judge.py`), by our edits now.
- [ ] The research note `docs/research/{date}-table-edits.md`: edits, refused by reason in percent, wrong; the time of `edited` with and without the guard on 1,000 articles.
- [ ] `README.md` with a compiled example (a cell found by `records`, and a word on `loose`), `DECISIONS.md`, and the Java module's `left-out.txt`. All suites of the wikitext modules, `DocSnippetsSpec`, `DocumentsSpec`, scalafmt, scalafix; commit.

## Pull request 2: rows

### Task 4: `row.remove`

**Produces:** `def remove: Edit` and `def remove(swallowed: Swallowed): Edit` on `TableRow`.

- [ ] Failing tests: a row in the middle, the last and the first, with and without its `|-`; the row after a first one without a `|-` keeps reading as the first; several `|-` in a row; `<tr>` with and without `</tr>`; the only row leaves a table without one; comments between rows stay with the row after them.
- [ ] Refused: a cell with `rowspan` above that covers the row, or one in it that covers others; a `grid` that is not whole; a call between its mark and its cells or at the beginning of a line (`Swallowed.Drop` allows the call alone).
- [ ] The guard is told that a row goes: `changes` with an empty text over a whole row count it on neither side. Commit.

### Task 5: `table.addRow`

**Produces:** `def addRow(cells: Vector[String]): Edit`, `def addRow(cells: Vector[String], after: TableRow): Edit` on `Table`.

- [ ] Failing tests: the layout of the row above for `| a || b`, a line for each cell, `|a||b`, `<td>`, a header as the first cell; after the first, a middle and the last row; into a table that has headers only; `|}` with blanks before it; two rows added at one place come in the order of the edits; a row added after one that another edit removes.
- [ ] Refused: another number of cells than the table has columns, each wrong value of task 2 in each place of the row, a merged cell that reaches over the place, a `grid` that is not whole, a table that is not closed, a call between rows or at the beginning of a line in the last cell of the row above, and a row of another table (`IllegalArgumentException`).
- [ ] `Edit.Change` stays as it is; what two additions at one place mean is told by their edits, so the rule for two parameters of one name does not change. Commit.

### Task 6: the trial again

- [ ] The pages of task 3: one row added and one removed by chance in each table; MediaWiki's tables before and after differ in that row alone. The numbers go into the note; the three columns "allowed, refused, why" for `addRow` tell whether `givesNoRows` is worth building.
- [ ] Documents and all suites as in task 3; commit.

Each pull request is reviewed by a fresh reader.
