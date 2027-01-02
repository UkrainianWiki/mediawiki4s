# Editing tables: design

A program sets the text of a cell, adds a row and removes one, and nothing else of the page changes. Today `Document.tables` only reads; the calls of templates alone can be edited.

## Goals

- `cell.set`, `table.addRow`, `row.remove`, as edits for `Document.edited`, together with those of calls.
- The promise of `TemplateCall.set`: the page read again has this cell with this text, and **every other cell, row, table, call and link as before**. Where that cannot be promised the edit is refused.
- Tables written with marks and as `<table>`.

Not goals: columns (a column is an edit of each row; it can come later out of these), merging cells, attributes, sorting, a table made anew, and rows that are calls of templates.

## The calls

```scala
// TableCell
def set(text: String): Edit
// TableRow
def remove: Edit
// Table
def addRow(cells: Vector[String]): Edit                  // at the end
def addRow(cells: Vector[String], after: TableRow): Edit // below one
```

**Blanks** around a cell's text stay, as with a parameter. An empty cell gets one blank after its mark when its neighbour has one.

**A new row is laid out as the row above it:** a line for each cell or `||`, the blanks after the marks, `<td>` where that row has it. It has no attributes, and a header (`!`) where every row between has one in this column. The number of cells has to be the table's columns.

**A row's end:** removing takes it from its `|-` up to the next one or to the `|}`. The first row may have no `|-`: then the next one's goes too. (Built otherwise: that one stays, as [the decisions](../../../wikitext/core/DECISIONS.md#rows-of-tables-tableaddrow-and-tablerowremove) tell.)

## What is refused

By `EditRefusedException`, with the message naming the place by row and column and never the text. `EditRefusal` gets no new case: `Value`, `Page` and `Overlap` say what can be done.

| Refused | Why |
|---|---|
| a text with a `\|`, a `{{!}}` or `!!` outside links and calls, with a line that begins with `\|` or `!`, or with a bracket, tag or comment that is not closed | it would be read as more cells. `{{!}}` is the `\|` that it gives: it is refused where a `\|` is and allowed where that is, as behind attributes that the cell has, in a link and in a cell in HTML. Nothing is escaped for the caller, who writes `<nowiki>\|</nowiki>` |
| `set` of a cell with a line that begins with a call, and `remove` of a row with one or with a call between its `\|-` and its cells | the call may give rows or cells, and they would go with the text. `Swallowed.Drop` allows it, as for a parameter |
| `addRow` in a table with a call between its rows, or after a row whose last cell has such a line | nobody knows where the new row stands, nor whether a merged cell from the call covers it. `Swallowed.Drop` has no meaning here: see the next part |
| `addRow` and `remove` where a merged cell covers the row, and where `grid` is not whole | the cells of other rows would move |
| a cell in a call's argument, or cut by a link (`[[a\|\|b]]`) | it is not in `tables`, or ends where nothing in the text ends |
| a table that is not closed, for `addRow` at its end | the row would take in what follows |
| a page read as it is transcluded | as for calls |

## Calls that may give rows

A line of a table that begins with a call may give cells, rows or nothing, and only the wiki knows. The first draft refused every edit of such a table. **Measured on 2027-01-01**, in the articles that 75 seconds read of one part of each dump of 20261201:

| | Ukrainian | English | German |
|---|---|---|---|
| articles with a table, and tables | 2,123 and 2,241 | 1,005 and 2,702 | 1,218 and 2,798 |
| tables with such a call | 5 (0.2%) | 122 (4.5%) | 41 (1.5%) |
| cells in these, without such a line of their own | 87% | 96% | 96% |

So few tables have one, but there the whole refusal would lock nearly every cell for the sake of a few. Most calls between rows are of templates for charts (`{{Single chart}}`) and party colours; most in cells are notes, flags and line numbers, which give no row.

**MediaWiki was asked** about 58 made-up tables with calls of 11 kinds: a row, cells, half a row, a merged cell, the end of the table, a table inside, attributes, an open `<div>`, a `|-`, a word, nothing.

| Edit | The rest of the page as before |
|---|---|
| a cell's text | 58 of 58 |
| a row after another | 54 of 58 |
| a row at the end | 51 of 58 |

In the 11 others a call between two rows begins a new table, which ends the page's own: its rows are text already, and so is the new one. No edit changed another cell. **What the comparison does not see:** a merged cell from a call (`rowspan=3`) may cover the new row, whose cells then stand one column too far.

| Way | For | Against |
|---|---|---|
| Refuse every edit of such a table | one rule | locks nearly all the cells for nothing |
| **Refuse only what touches the call** (chosen) | `set` works in 99.9% and more of all cells; what is lost is what the caller sees in `cell.text` | `addRow` stays refused in up to 4.5% of tables |
| Never refuse | the simplest to call | takes rows away without a word |
| The caller names templates that give no rows | `addRow` works for who knows the wiki | one more parameter; wrong when the template changes |
| Expand the page and look | exact | needs the wiki's templates, which `core` has not; a program can do it by `wikitext-expand` and then name them |

The fourth way is added to `addRow` when somebody needs it: `addRow(cells, after, givesNoRows: Set[String])`.

**A cell's number is the caller's risk:** where `loose` is not empty the third row of `rows` may be the fifth on the page, and `grid` may be off. So a program should find its cell by its text or its header, and `README.md` says so.

## Approaches

1. *Spans and a reading again* (recommended): the edit replaces the span of a cell's content, as an `ArgumentEdit` does with a value, and the finished text is read again to hold the promise. Every table is compared, by its cells' spans shifted. This costs a second reading of the page for each `edited`, about as much as the first; an edit of calls alone does not pay it.
2. *Rules alone, no reading again,* as calls have. Faster, but the rules for tables are many (tags of HTML 5, links over cells), and each one forgotten is a broken page.
3. *Write the table anew from a model.* Simple to use, and every table would change its layout: what rule 1 of [the note on editing](../../research/2026-12-26-editing-broken-wikitext.md) forbids.

**What changes inside:** `Edit.addTwice` takes two texts added at one place for parameters of a call. Changes get a kind, so that two rows added at one place are allowed, in the order given.

The editor of the monument lists has the same guard before a save, which compares the page outside the change exactly and is written apart from the code that makes changes. The comparison of approach 1 is that guard here.

## How it is checked

- Made-up cases with MediaWiki's HTML of the page before and after: only the cell meant differs.
- **Edits on ordinary pages,** as was done with 260,804 edits of calls: one edit by chance on each table of a sample of five wikis; MediaWiki reads both. The bar is the same, none that changes something else. The note tells the share refused and why.
- Every refused case of the table above, and a text with each mark at each place of the cell.

## Steps, each a pull request

1. `cell.set`, with the comparison, on tables with marks and in HTML; the trial.
2. `addRow` and `remove`; the trial again.
3. Java (`javaapi`), and the row `tables changed` in the comparison of parsers, counted in the second table alone. Whether it counts there is asked before, as it was for the three features of this day.

**Before the faults or after?** After their step 1: a table in a page with an open tag is where an edit goes wrong, and a caller should be able to see that.

## Later: a table edited as readers see it

A second layer, in `wikitext-expand`, for rows that templates make. It expands the page, knows of each cell what it came from, and makes the edit at that place of the source: a cell of the page by `cell.set`, a parameter of a call by `TemplateCall.set`; what a template writes itself or calculates is refused. Then it expands the page again and compares: only the cell meant may differ. The expanded text is never saved.

**[Parsoid](https://www.mediawiki.org/wiki/Parsoid) does the first half.** Asked of the one in MediaWiki 1.47.1 (2027-01-01, eight small tables): it marks what a call has made, with its parameters as they are written, and nothing tells which parameter a cell shows. A row, cells or an attribute from a call are marked alone. Where a call begins the table or breaks it, the whole table is the template's, the page's own rows too. Saving copies what is unchanged from the source, as our edits do.

- **Taken over:** its rules for what belongs to a call (`DOMRangeBuilder`), by our own expander and without a wiki; its GPL 2 or later allows it with the notices. Parsoid is the judge of the marks.
- **Not taken over:** its HTML as a whole, a project of its own, and the HTML of a wiki's Parsoid as the source, which needs the wiki for every page.
- **Which parameter a cell shows** is found by changing one parameter at a time and expanding again.

**It begins with a trial,** which gets its own plan: tables with calls of three wikis and the monument lists. How often are our marks Parsoid's, and how many cells come from one place that can be edited? If few, it ends there.

## Decided by the owner (2027-01-01)

Only what touches a call is refused; the second layer is a later step that begins with the trial.
