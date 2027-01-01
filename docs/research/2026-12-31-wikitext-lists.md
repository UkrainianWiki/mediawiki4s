# The parser's lists against MediaWiki

Measured 2026-12-31 with MediaWiki 1.47 in the test container, Scala 3.9.0 and Java 21, for [the design of tables and lists](../superpowers/specs/2026-12-30-wikitext-tables-lists-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#lists-documentlists). The same was done for [tables](2026-12-30-wikitext-tables.md).

## Made-up cases

- 238 pages with lists, 23 of them with poems: the lists, items, terms and words are MediaWiki's in 215. The other 23 stand in `ListsAsMediaWikiSpec` with their reasons; 5 of them have the text of a poem that MediaWiki puts behind the list.
- In all of them `text` and the places agree with the words: an item begins with its mark and ends with its last character that the page shows, never with a blank or a category, and a list goes from its first item to its last. Where an item has nothing but text, links and bold or italic text, its `text` without these marks is its words.
- 3,000 random texts have the lists that our renderer makes, compared by the characters of each item. Their places are checked in the same way. Left out are texts with `;:` and those with a `</div>` after a `<div>`, where the repair of the tags ends another item than the marks do.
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
| Ukrainian Wikipedia | 112 | 112 | 112 | 673 |
| **all** | **1,203** | **1,185 (98.5%)** | **1,109 (92%)** | 14,227 |

- **None is lost:** with those under items the parser has 1,411 lists. MediaWiki's HTML has 1,712, and the other 301 are as many as the texts write as `<ul>`, `<ol>` or `<dl>`, on each wiki.
- **The 18 with other items or levels:** 17 have a list written as HTML in an item (14 of them one template of the French Wikipedia), and one stands in a footnote, which the HTML has in another place, so that the comparison did not find it.
- **The 76 with other words:** 64 are of Wikivoyage, whose HTML has the numbers of the map's markers. Of the other 12, 5 have the name of a language behind a link, which the Arabic page hides; 4 stand beside or around tables and lists in HTML, whose words the two count apart (French and Japanese Wikipedia, 2 of Wiktionary); and 3 of the English Wikipedia have an apostrophe beside italic text, a `</ref>` without a beginning, and a link between `{{` and `}}`. An address was shown as a word where the label of its link is only a picture: that was a fault of `words`, in cells of tables too, and is mended.
- **Texts and places:** no fault in the 14,227 items. The `text` could be compared with the words in 10,129 items, those with nothing but text, links and bold or italic text. The first comparison looked at words only, and so did not see that the last item before the categories of a page had them in its text, on 24 of 200 articles.

## Time

Processor time, the median of 15 runs after 30 others, on a computer busy with other work, so only for comparison:

| Text | Characters | Parsed, and its templates listed | Parsed, and its lists read | With every item's words |
| --- | ---: | ---: | ---: | ---: |
| the longest English article, expanded (59 lists) | 288,905 | 4 ms | 23 ms | 28 ms |
| the longest French one (12 lists) | 243,746 | 3 ms | 18 ms | 24 ms |
| the longest German one (49 lists, many links) | 206,394 | 5 ms | 74 ms | 195 ms |
| the longest Ukrainian one (78 lists) | 48,718 | 1 ms | 9 ms | 18 ms |

Lists need the page's links, which are read for them. The time grows with the text: 50,000 and 200,000 lists of one item took 31 and 95 ms, as many lines of `; a : b` 121 and 494 ms, as many categories 0.4 and 1.4 s. The hostile texts of `HostileInputSpec`, a line of 1,000,000 `*` and lines that go one deeper each up to 3,000 among them, stay under its limit of 10 seconds.

## Lists in HTML

Measured 2027-01-01 with the same MediaWiki, for [the design of links, lists, tags and bold text](../superpowers/specs/2027-01-01-wikitext-inline-design.md). The sections above are of the day before, when only marks were read.

- **Made-up cases:** 116 pages more with `<ul>`, `<ol>` and `<dl>`, recorded twice with the same answers. All but one have MediaWiki's lists and items, that one by a function that makes the list. In 6 the words differ, for reasons given in `ListsAsMediaWikiSpec`.
- **Random texts:** 3,000 of marks, tags of lists, tables, `<div>`s, `<blockquote>`s and headings have the lists and items of our renderer. Left out are those with a text in a table outside of its cells. Of texts of marks none is left out any more: those with `;:` and with a `</div>` behind its `<div>` agree since marks and tags are one sequence.
- **Real pages:** the 225 articles have 1,460 lists that stand in no item of another one. 1,459 have MediaWiki's items and levels (99.9%), and 1,385 its words too (95%). With those under items there are 1,712, as many as in MediaWiki's HTML: none is lost, and there is none too many. The one that differs stands in a footnote, which the HTML has in another place. Of the 75 without the same words 64 are of Wikivoyage, with the numbers of the map's markers.
- **Texts and places:** no fault in the 15,067 items.

Processor time of reading the lists, the old reader and the new one in turn, the median of 15 runs after 30 others, on a busy computer:

| Text | Before | Now |
| --- | ---: | ---: |
| the longest English article, expanded | 75 ms | 97 ms |
| the longest French one | 57 ms | 119 ms |
| the longest German one | 82 ms | 93 ms |
| the longest Ukrainian one | 8 ms | 12 ms |
| 200,000 lists of one item | 185 ms | 370 ms |
| a line of 1,000,000 `*` | 0.6 s | 1.4 s |

Where a page has tags of HTML its tables are read for the lists too, and kept for who asks for `tables`. That seems to be most of the difference for the articles; it was not measured apart. The last two texts have no tags: there it is the tags that are now made of the marks first.
