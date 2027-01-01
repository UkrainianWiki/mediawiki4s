# The parser's tags of HTML against MediaWiki

Measured 2027-01-01 with MediaWiki 1.47 in the test container, Scala 3.9.0 and Java 21, for [the design of what stands inside a line](../superpowers/specs/2027-01-01-wikitext-inline-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#tags-of-html-documenttags).

## Made-up cases

- 146 texts with tags: each of ours that begins something is in MediaWiki's HTML, in the same order and with the attributes that it passes on, in all but eight, which stand in `TagsAsMediaWikiSpec` with their reasons. The other way, the HTML has no element beyond ours but what MediaWiki makes itself.
- 3,000 random texts have the tags and values that our renderer's filter lets through.
- The cases of mwparserfromhell and Sweble with tags: where we give others than they, the suites name the case and the reason. MediaWiki was asked about each of these. Most often they give a tag that MediaWiki does not allow, or Sweble gives an element that it begins again where tags cross.

## Real pages

The same 225 articles of nine wikis as for [links to the web](2027-01-01-wikitext-web-links.md), with their templates expanded by MediaWiki, against the HTML that it made of them. Counted are our tags that begin something, with the attributes that MediaWiki lets through; MediaWiki makes many more itself. Left out are those in calls, which footnotes have unexpanded in these texts, and those in an `<indicator>`, which the saved HTML lacks.

| Wiki | Ours | In MediaWiki's HTML with the same attributes |
| --- | ---: | ---: |
| Arabic Wikipedia | 3,910 | 3,823 |
| German Wikipedia | 599 | 598 |
| English Wikipedia | 3,112 | 3,112 |
| English Wikivoyage | 4,881 | 4,881 |
| English Wiktionary | 1,081 | 1,081 |
| French Wikipedia | 5,960 | 5,957 |
| Japanese Wikipedia | 2,523 | 2,523 |
| Polish Wikipedia | 1,070 | 1,069 |
| Ukrainian Wikipedia | 3,435 | 3,435 |
| **all** | **26,571** | **26,479 (99.7%)** |

Of the 92 others 88 stand in footnotes; the pages looked at write a footnote of one name several times, and the HTML shows it once. Four stand in captions that MediaWiki shows only as the picture's alternative text.

The first comparison found a fault that the made-up cases had not: 96 tags had `<nowiki>` in a value as it is written, where MediaWiki gives what it holds.

Which end belongs to a tag the HTML does not tell. In a trial over the same articles all but 291 of the 26,244 tags that can have an end got one; 279 of the 291 are `<tr>`.

## Time

Processor time of reading once on a page just parsed, for `nodes` with the parsing, the median of 15 runs after 30. `tables` and `lists` before this change are in brackets: they are no slower, and neither are `templates` and `webLinks`.

| Text | Characters | `nodes` | `tables` | `lists` | `tags` | `tags` with all attributes | Tags |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| English Wikipedia | 288,905 | 10 ms | 9 ms (11) | 23 ms (24) | 10 ms | 11 ms | 1,018 |
| French Wikipedia | 243,746 | 6 ms | 7 ms (7) | 18 ms (20) | 10 ms | 15 ms | 3,500 |
| German Wikipedia | 206,394 | 24 ms | 5 ms (4) | 47 ms (46) | 5 ms | 6 ms | 22 |
| Ukrainian Wikipedia | 48,718 | 2 ms | 1 ms (1) | 7 ms (6) | 2 ms | 3 ms | 1,140 |

`tags` reads the tables first when a page has tags that may pair, so its time has theirs in it. The attributes of a tag are read when they are asked for.
