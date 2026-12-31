# The parser's tables against MediaWiki

Measured 2026-12-30 with MediaWiki 1.47 in the test container, Scala 3.9.0 and Java 21, for [the design of tables and lists](../superpowers/specs/2026-12-30-wikitext-tables-lists-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#tables-documenttables).

## Made-up cases

- 150 pages with tables: the rows, cells, captions and words are MediaWiki's in 147. The other three stand in `TablesAsMediaWikiSpec` with their reasons: the default of a parameter, a table in a row without a cell, and a behaviour switch.
- 3,000 random texts are cut as our renderer cuts them, which gives MediaWiki's HTML for all 150 pages. Each has a `|}` for every `{|`, since MediaWiki gives a caption that nobody closes an empty cell.
- mwparserfromhell's file of 61 table cases: 43 read the same. In 18 it makes no table where MediaWiki does: 15 have a table that is never closed, 3 a `|}` on the line of the `{|`.

## Real pages

225 articles of nine wikis, 25 each, with their templates expanded by MediaWiki, against the HTML that it made of them (the pages of [the trial on other wikis](2026-12-29-other-wikis-trial.md)).

| Wiki | Tables `{\| … \|}` | With MediaWiki's rows and cells | With its words too | Rows | Cells |
| --- | ---: | ---: | ---: | ---: | ---: |
| Arabic Wikipedia | 26 | 5 | 5 | 251 | 746 |
| German Wikipedia | 57 | 57 | 55 | 264 | 671 |
| English Wikipedia | 14 | 14 | 14 | 207 | 1,892 |
| English Wikivoyage | 72 | 72 | 72 | 98 | 193 |
| English Wiktionary | 5 | 4 | 3 | 32 | 88 |
| French Wikipedia | 47 | 27 | 27 | 256 | 2,008 |
| Japanese Wikipedia | 1 | 1 | 1 | 16 | 23 |
| Polish Wikipedia | 43 | 43 | 41 | 328 | 1,075 |
| Ukrainian Wikipedia | 52 | 51 | 51 | 226 | 846 |
| **all** | **317** | **274 (86%)** | **269 (85%)** | 1,678 | 7,542 |

Another 352 tables of these articles are written as `<table>`, more than with `{|`: they come from templates, and the parser does not read them.

- **All 43 tables with other rows or cells** have rows or cells written as `<tr>`, `<td>` or `<th>` in a `{| … |}`. They are infoboxes (21 of the 25 Arabic articles have one), brackets of tournaments and tables of results.
- **The five with other words:** two have a list made by `{{#tag:references}}` in a cell, two a `<table>` in a cell, whose words are the cell's here, and in one the comparison leaves the number of a footnote out of MediaWiki's words.

What the parser says of these 317 tables. A table is told when its grid is not whole, so `column` and `records` give nothing, or when it has loose text:

| | Tables |
| --- | ---: |
| right, nothing told | 259 |
| right, with loose text alone | 14 |
| right, but the grid is not whole | 1 |
| wrong, and the grid is not whole | 43 |
| wrong, and nothing told | 0 |

The tables of the pages as they are written, with their templates not expanded, have more calls. Of the 245 on the articles of the nine wikis 62 have something loose: 48 have it in no cell, 15 have a line in a cell that begins with a call. Of the 2,710 on the metrics bot's pages (below) 6 have it, all in no cell. So the lines that begin with a call make little noise.

## Time

Processor time, the median of 15 runs after 30 others, on a computer busy with other work, so only for comparison:

| Text | Characters | Parsed, and its templates listed | Parsed, and its tables read | With every cell's place and words |
| --- | ---: | ---: | ---: | ---: |
| the longest list of monuments (988 calls, no table of its own) | 281,909 | 46 ms | 0.5 ms | 0.5 ms |
| the longest of the 225 articles, expanded (1 table) | 288,905 | 16 ms | 24 ms | 66 ms |
| a long article with 11 tables, expanded | 243,746 | 12 ms | 25 ms | 72 ms |

A text without a `{|` is not even made into a tree for its tables.

Hostile texts (`HostileInputSpec`), each with all its cells' words and places: 100,000 tables in each other took 1.6 s, a line of 2 MB of `||` 1.7 s, and a cell that covers everything 0.5 s.

## The metrics bot

Its own reader was held against the new one before it was replaced, on 1,225 kept texts (885 answers of the wikis, 83 files of its research, 257 pages of the nine wikis) and 338 pages read for this: reports of funds on Meta and pages of contests on Commons.

- **On the kept answers and the research files** nothing differs, but for blanks at the ends of a cell's source, which are trimmed where it is read.
- **On the 338 pages** every figure is the same, for each year from 2012 to 2026. One report has a cell that begins with `+` (`|+100`), which MediaWiki takes for a second caption, so its HTML has two and the row lacks a cell: the bot now says that the table has text in no cell, where it was silent. In another report a table that nobody closed hides no heading any more, so four tables have their right section, which changes no figure.
- **On the pages of the nine wikis**, which the bot does not read, 70 differ: nearly all are templates, whose `<noinclude>` and `<includeonly>` the old reader took for text.
- **Refused tables:** the bot reads nothing of a table whose columns are not known, and says why. None of the 2,710 tables on the pages above that it could read is one. On the pages of the nine wikis there are 13: 12 have a call among a cell's attributes, one has cells in HTML.
