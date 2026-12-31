# The parser's lists against MediaWiki

Measured 2026-12-31 with MediaWiki 1.47 in the test container, Scala 3.9.0 and Java 21, for [the design of tables and lists](../superpowers/specs/2026-12-30-wikitext-tables-lists-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#lists-documentlists). The same was done for [tables](2026-12-30-wikitext-tables.md).

## Made-up cases

- 186 pages with lists: the lists, items, terms and words are MediaWiki's in 173. The other 13 stand in `ListsAsMediaWikiSpec` with their reasons.
- 3,000 random texts have the lists that our renderer makes, compared by the characters of each item. Left out are texts with `;:` and those with a `</div>` after a `<div>`, where the repair of the tags ends another item than the marks do.
- mwparserfromhell's 35 test cases of lists: 34 have MediaWiki's lists and items. In the other a term holds a definition (`;:#*`), a known gap. In 8 of the 34 other words stand for a template that the test wiki does not have.

An item of `*` or `#` with nothing in it is left out of all these comparisons on both sides, since MediaWiki hides it.

## Real pages

The same 225 articles of nine wikis as for tables, with their templates expanded by MediaWiki, against the HTML that it made of them. The first three columns count the lists that stand in no other one.

| Wiki | Lists | With MediaWiki's items and levels | With its words too | Items |
| --- | ---: | ---: | ---: | ---: |
| Arabic Wikipedia | 166 | 166 | 161 | 3,084 |
| German Wikipedia | 103 | 103 | 103 | 3,094 |
| English Wikipedia | 199 | 198 | 195 | 1,667 |
| English Wikivoyage | 168 | 168 | 104 | 578 |
| English Wiktionary | 82 | 79 | 77 | 126 |
| French Wikipedia | 130 | 116 | 115 | 2,955 |
| Japanese Wikipedia | 155 | 155 | 154 | 912 |
| Polish Wikipedia | 88 | 88 | 88 | 1,138 |
| Ukrainian Wikipedia | 112 | 112 | 111 | 673 |
| **all** | **1,203** | **1,185 (98.5%)** | **1,108 (92%)** | 14,227 |

- **None is lost:** with those under items the parser has 1,411 lists. MediaWiki's HTML has 1,712, and the other 301 are as many as the texts write as `<ul>`, `<ol>` or `<dl>`, on each wiki.
- **The 18 with other items or levels:** 17 have a list written as HTML in an item (14 of them one template of the French Wikipedia), and one stands in a footnote, which the HTML has in another place, so that the comparison did not find it.
- **The 77 with other words:** 64 are of Wikivoyage, whose HTML has the numbers of the map's markers. The kinds seen among the others are links to other languages that the page hides, apostrophes beside bold text, a `</ref>` without a beginning and a table or list in HTML in an item.

## Time

Processor time, the median of 15 runs after 30 others, on a computer busy with other work, so only for comparison:

| Text | Characters | Parsed, and its templates listed | Parsed, and its lists read | With every item's words |
| --- | ---: | ---: | ---: | ---: |
| the longest English article, expanded (59 lists) | 288,905 | 4 ms | 23 ms | 28 ms |
| the longest French one (12 lists) | 243,746 | 3 ms | 18 ms | 24 ms |
| the longest German one (49 lists, many links) | 206,394 | 5 ms | 74 ms | 195 ms |
| the longest Ukrainian one (78 lists) | 48,718 | 1 ms | 9 ms | 18 ms |

Lists need the page's links, which are read for them. The time grows with the text: 50,000 and 200,000 lists of one item took 31 and 95 ms, as many lines of `; a : b` 121 and 494 ms, as many categories 0.4 and 1.4 s. The hostile texts of `HostileInputSpec`, a line of 1,000,000 `*` and lines that go one deeper each up to 3,000 among them, stay under its limit of 10 seconds.
