# Tables and lists in the parser

Status: approved 2026-12-30; [the plan](../plans/2026-12-30-wikitext-tables-lists.md). It takes the place of stage 3 of [the parser's design](2026-12-26-wikitext-parser-design.md#stages) and needs nothing of its stage 2.

## Why

The parser gives a page's templates, links and headings, and a table is text to it. So whoever wants the third row of a table has to cut it out alone, and we did so ourselves: the metrics bot has a reader of its own (`PageTables`, for results of contests and reports of funds), and scalawiki has one for its monument lists (`WlxTableParser`). JWPL, Sweble and mwparserfromhell read tables.

Pages are shown right without this: the HTML module makes tables and lists of the expanded text by itself.

**How often there is something to read**, in every 23rd article at the beginning of a file of the dump of 2026-12-01 (`dewiki` and `zhwiki` have their oldest and longest articles there):

| | German | Chinese | Turkish |
| --- | ---: | ---: | ---: |
| articles read | 521 | 521 | 1,086 |
| with a table | 42% | 26% | 22% |
| with merged cells | 25% | 13% | 13% |
| with a list | 99% | 93% | 65% |
| with a list in a list | 26% | 28% | 4% |
| **tables in which templates may stand for rows** | 0.7% | 4.1% | 1.1% |

The last line is an upper bound, of the tables that the article itself begins; a table that a template makes as a whole, such as an infobox, is not in it. The `<table>` of HTML stands in 0.3% of 2,608 Turkish articles and in none of the others.

**Goals:** the tables and lists that a page writes, cut where MediaWiki cuts them, each piece with its place in the source; one reader in place of the metrics bot's own, and one that scalawiki can take; the same in Java.

**Not goals:** tables written as HTML, changing a table's rows, sorting, numbers and dates read from cells, tables that a template makes (but see below).

**What would make it a failure:** a cell given in the wrong column with nothing said.

## Approaches

| | For | Against |
| --- | --- | --- |
| 1. Tables and lists as cases of `Node` | one tree with everything, as the first design has it | a cell's text, its links and calls change their parents; every user of the tree meets new cases; every page pays for it; pages whose table and list marks cross have no tree |
| **2. A reading of its own, asked for (recommended)** | the tree stays as it is; costs nothing until asked; the bot's reader is nearly this | a table's cells and the tree's nodes are joined by their places only |
| 3. Out of the finished HTML | has the rows that templates make | needs all templates; no places in the source, so nothing can be edited; most tables do not need it |

What 3 would add comes with 2 as well: the text that `Expander` gives is wikitext, so its tables are read by the same call.

## How others do it

Read in their sources and, for the first two, tried with one table and one list (2026-12-30).

| Parser | Our way 1, 2 or 3 | A table | Merged cells | A list | A template that makes a row |
| --- | --- | --- | --- | --- | --- |
| [mwparserfromhell](https://github.com/earwig/mwparserfromhell) 0.7.3 | 1 | tags `table`, `tr`, `td` in the tree, looked for by filters | left to the caller | only its marks: no items, no levels | lost: an empty row |
| [wikitextparser](https://github.com/5j9/wikitextparser) 4.0.4 | 2 | `tables[0].data()`, texts by row and column; `cells()` | filled in, or not if asked | `items`, `sublists()` | lost, no word of it |
| [wtf_wikipedia](https://github.com/spencermountain/wtf_wikipedia) | 2 | rows with the headings as keys | filled in | texts | its own versions of some templates; [the others break columns](https://github.com/spencermountain/wtf_wikipedia/issues/599) |
| [wikitextprocessor](https://github.com/tatuylonen/wikitextprocessor) | 1 | nodes in the tree | left to the caller | nodes, one in another | made first: templates that it finds to change tables are expanded before |
| [wikiparser-node](https://github.com/bhsd-harry/wikiparser-node) | 1, with a layout asked for apart | tokens; much for editing (rows, columns, merging) | from the layout | marks | not read |
| Sweble | 1 | nodes in the tree | left to the caller | nodes | its engine can expand first |
| JWPL's old parser | 1 | elements with a row and a column number | not read | nested lists | not read |

**What their users write.** 24 programs from GitHub's code search, so examples and no measure:

| They | For instance | We need |
| --- | --- | --- |
| take the first table and go by the number of the column | [LokasBot](https://github.com/LokasWiki/LokasBot), [Osmose](https://github.com/osmose-qa/osmose-backend) | `rows`, `grid` |
| make rows with the headings as keys, by hand | [indiastats](https://github.com/dculussoftwares/indiastats-cms) | **`records`, added** |
| clean each cell of links and bold marks | Wiktextract, WikiTabLLM and most others | **`words`, added** |
| throw all tables away to have the text | [Citation Detective](https://github.com/AikoChou/citationdetective), a program of Google Research | the plain text of an article, planned apart |
| sort or move rows and save the page | [wiki-scripts](https://github.com/lahwaacz/wiki-scripts) | places in the source; edits later |
| read tables that templates and modules make, after expanding | [Wiktextract](https://github.com/tatuylonen/wiktextract) | `Expander`, then `tables` |

So those with a tree make their users write the same loop again: find rows, find cells, count merged ones, clean. Those with a table of its own (2) give rows at once, and one line is enough. **This speaks for way 2.** What none of the first three does is tell of a row that it could not read; `loose` does. The first two also keep `[[a||b]]` in one cell, where MediaWiki cuts.

## What it looks like

```scala
val page = Wikitext.parse(text, syntax)

for table <- page.tables; row <- table.rows do println(row.cells.map(_.text))

val results = page.tables.head
results.grid                    // rows of equal columns, a merged cell in each place that it covers
results.column("Name")          // the cells under a heading, None without such a heading
results.records                 // rows with the headings as keys, None where headings repeat
results.caption; results.section

for list <- page.lists; item <- list.items do println(item.text)
```

| Type | Has |
| --- | --- |
| `Table` | `span`, `attributes`, `caption`, `rows`, `section` (the heading above it), `grid`, `column`, `records`, `loose` |
| `TableRow` | `span`, `attributes`, `cells` |
| `TableCell` | `span`, `isHeader`, `attributes`, `content` (its place without them), `text`, `words`, `rowspan`, `colspan`, `tables` (those in it) |
| `TableGrid` | `rows` of places: the cell, and whether it is only covered here; `isWhole` |
| `WikiList` | `span`, `kind` (`Bullets`, `Numbers`, `Definitions`), `items` |
| `ListItem` | `span`, `content`, `text`, `words`, `isTerm`, `lists` (those under it) |

`text` is the source of the piece without comments and blanks at its ends: `[[A|B]]` stays, as `value` of a template's parameter does. `words` is what it says: a link by its label, no bold or italic marks, no footnotes, comments or tags; a call stays as written, since only the expanded page knows its words. Links and calls of a cell are those of the page whose place is in it: `page.links.filter(cell.contains)`.

**What cannot be known is told.** `loose` has the pieces of a table that are in no cell, above all a call where a row is expected. With such a piece the rows are those that the page writes, and the caller expands the page to have the others.

## How it is cut

- Line by line as `Parser::handleTables` does: `{|`, `|-`, `|+`, `|`, `!`, `|}`; `||` everywhere and `!!` in a line of `!`; attributes up to the first `|`, unless `[[` or `-{` stands before it. A `||` cuts in a link too, since MediaWiki does it.
- A call, a parameter, a comment and an extension's tag are one piece: no `|` and no end of line in them counts. The places come from the tree that is there already.
- A table that nobody closes ends with the page. A `|}` without a table is text.
- Merged cells are laid out with the bounds that the bot's reader has: 65,534 rows, 1,000 columns, 100,000 places a table. Beyond them `isWhole` is false and each cell stands in its own row alone.
- Lists as `BlockLevelPass` has them: a line's marks `*#:;` beside those of the line before; `; term : text` makes two items; a line without marks ends the list. The lines of a cell are read as those of a page.
- One walk, no recursion, time that grows with the page only.

**Gaps, listed in `DECISIONS.md`:** a table in the argument of a call, or written with `{{!}}` for `|`, is found in the expanded text only; HTML's own tables and lists are not read; a table that begins in a list (`:{|`) is given, but in none of the list's items.

## Parts

| Part | What it does |
| --- | --- |
| `TableReader` | cuts the lines, gives `Table` |
| `TableGrid` | lays merged cells out; the bot's `Grid`, moved |
| `ListReader` | the lists |
| `Document.tables`, `Document.lists` | read once, when first asked |
| the metrics bot | `PageTables` goes; what is its own stays there: a cell's words without bold marks, and `#switch` read as what it gives |

## How we know it is right

- **MediaWiki's own answer:** for each made-up case the container gives its HTML; its `<tr>`, `<td>`, `<th>`, `<li>`, `<dt>` and `<dd>` have to be as many, as deep and with the same words as ours.
- **Real pages:** the articles of the nine wikis that we have expanded are read from the expanded text and compared likewise with MediaWiki's saved HTML.
- **mwparserfromhell's cases** for tables (61) and those of its 77 for markup that are of lists. It differs from MediaWiki in places; those are listed with what MediaWiki gives, as before.
- **The bot:** all its tests, and its figures for the pages that it has read, stay the same.
- Time for the longest list, and for hostile texts: 100,000 tables in each other, a line of 2 MB, a cell that covers all.

## In what order

1. **Tables**, with the metrics bot on them: one pull request, then usable by scalawiki after a release.
2. **Lists**: one pull request.
3. In Java with its parser module, if that is built later, else as an addition to it.

It depends on nothing that is being built now, since only `wikitext/core` and the bot change.

Later, if someone asks: writing a cell or adding a row as an `Edit`; HTML's tables with stage 2; a table's rows into the `tables` module, for CSV and the like.
