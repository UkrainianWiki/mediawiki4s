# Tables written in HTML

Approved 2027-01-01.

`Document.tables` reads `{| … |}` only. This design adds `<table>`, and `<tr>`, `<td>`, `<th>` and `<caption>` inside a `{| … |}`. It continues [the design of tables and lists](2026-12-30-wikitext-tables-lists-design.md), which left them for later.

## Why

Of the 669 tables that MediaWiki made of 225 articles of nine wikis, with their templates expanded, 352 are written as `<table>`: infoboxes, navigation boxes and the like, which templates make. None is read today. Another 44 are a `{| … |}` with rows in HTML, mostly infoboxes of the Arabic and the French Wikipedia; those are read wrong, and told to be (`loose`, a grid that is not whole).

Pages as people write them hardly have such tables: 0.3% of 2,608 Turkish articles, none on the other wikis counted. So this is for the expanded text of a page.

**Not goals:** lists in HTML (`<ul>`, `<ol>`, `<dl>`), other tags as nodes of the tree, changing cells, parameters of an infobox by name.

## What was tried

A throwaway script of about 60 lines read the marks of both kinds in the order of the text, by the rules below. For all 396 tables with HTML in them, some table of the same page in MediaWiki's answer has the same rows with the same number of cells. Words, merged cells and places were not compared, and nothing hostile was tried. Four tables leave out a `</td>` or a `</tr>`, 69 `<table>`s stand in another one, 10 in a `{|`, and 7 `{|` in a `<table>`.

## Approaches

| | For | Against |
| --- | --- | --- |
| **1. One reader for both kinds of marks** (proposed) | the two mix in one table, and MediaWiki makes one table of them; places in the source; small | the rules of HTML for tables are written a second time, beside those of `Tidy` |
| 2. All HTML tags in the tree first, tables from them | tags for other uses too | much larger, and the marks `{\|` and `\|-` still have to be joined with them |
| 3. Out of the finished HTML, by `Tidy` | the rules are there already | no places in the source; needs the renderer, which stands on the parser |

`Tidy` cannot be shared: it makes a whole tree of elements, in `wikitext-expand`, which depends on the parser.

## How it reads

MediaWiki works in two steps, and so will the reader:

1. **The lines**, as now: inside an open `{|`, the marks `|-`, `|`, `!`, `|+` and `|}` become the tags that `Parser::handleTables` writes. It knows nothing of tags in HTML.
2. **The tags**, those of step 1 and the page's own in one sequence, by the rules of HTML for tables:
   - `<td>` or `<th>` ends the open cell, and begins a row where none is open; `<tr>` ends the open row; `<caption>` ends both.
   - An end tag ends its part and what is open in it. One without a beginning does nothing.
   - `<table>` in a cell begins a table in it. In a table but in no cell, it ends that table, as in a browser.
   - What is open at the end of the text ends there.

So a `|` at the beginning of a line in a `<table>` is text, unless a `{|` is open around it: then it begins a cell of the innermost table, as in MediaWiki. `<tbody>`, `<thead>` and `<tfoot>` are text, since MediaWiki allows none of them.

## What a caller sees

- **`tables` gives both kinds,** in the order of the text, and a cell's `tables` too. `Table.isHtml` tells a `<table>` from a `{|`. A list of its own for HTML would leave the nested ones without a place.
- **`TableRow`, `TableCell`, `grid`, `column` and `records`** are the same for both. `<th>` is a header; `attributes` is what the tag has behind its name.
- **Places:** the `span` of a table, a row, a cell or a caption in HTML goes from its tag through its end tag, where there is one; `content` is what stands between.
- **`loose`** keeps its meaning, what is in no cell, and lines in a `{|` that begin with a call. Tags of HTML are no longer in it, and no longer make the grid `Unknown`; a call among a cell's attributes still does.
- **`words` of a cell** leave out a `<table>` in it, as they do a `{|` today. This changes the words of cells that hold one.
- **Java** gets `Table.isHtml()`; the rest comes by itself.

The metrics bot is the only caller of `tables` here. On a page that has a `<table>` it would now be given that too.

## How it is checked

- **Made-up cases** whose answers MediaWiki 1.47 gives (`scripts/wikitext-truth.sh`): each rule above, omitted and stray end tags, both kinds in each other in both directions, tags over several lines, `<td/>`, tags in comments, `<nowiki>` and `<ref>`, `</table>` in a `{|` and `|}` in a `<table>`.
- **The 225 articles:** rows, cells, headers and words against MediaWiki's HTML. To reach: all 669 tables with its rows and cells. Any that differs is mended or listed with its reason.
- **3,000 random texts** of both kinds of marks against our own renderer, and the places of every part.
- **The metrics bot** before and after, on its kept texts and the 338 pages of the last check: no figure changes, or each change is looked at.
- **Hostile texts:** 100,000 tables in each other, and as many cells without an end; time beside that of today. A text with neither `{|` nor `<table` is still not made into a tree.

## Size

One pull request, in `wikitext/core` with the one member in `wikitext/java`. `TableReader` is split in two, the lines and the tags. The gap in [the parser's list](../../../wikitext/core/DECISIONS.md#tables-documenttables) is replaced by the decisions above, and the numbers go into [the research note](../../research/2026-12-30-wikitext-tables.md).
