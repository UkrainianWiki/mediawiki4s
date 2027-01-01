# The parser's bold and italic against MediaWiki

Measured 2027-01-01 with MediaWiki 1.47 in the test container, Scala 3.9.0 and Java 21, for [the design of what stands inside a line](../superpowers/specs/2027-01-01-wikitext-inline-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#bold-and-italic-documentemphasis).

## How it is compared

The HTML has no marks, and the repair of a page ends and begins `<b>` and `<i>` where texts cross. So the marks of a page are replaced by `<b>` and `<i>` around each text that the parser gives, our renderer makes HTML of it, and each character is compared: is it bold, is it italic? Apostrophes that were not read as marks go in as codes, so a mark that the parser misses shows too.

## Made-up cases

- 126 texts: each character as in MediaWiki's HTML, in all but two, which stand in `EmphasisAsMediaWikiSpec` with their reasons. Found by asking: MediaWiki reads the marks of a file's caption before the links in it, and chooses an uneven `'''` in a cell without the blanks before its text.
- 3,000 random texts: as our renderer has them, whose own HTML of the 126 texts is MediaWiki's. Left out are texts that may have one of two known gaps.
- The cases of mwparserfromhell and Sweble with bold and italic: where we give others than they, the suites name the case and the reason, and MediaWiki was asked about each. Most often mwparserfromhell takes a mark without an end for text, or lets a text go over several lines.

## Real pages

The same 225 articles of nine wikis as for [tags of HTML](2027-01-01-wikitext-html-tags.md), with their templates expanded by MediaWiki. A text here is as many characters as follow one another and are all bold, or all italic.

| Wiki | Ours | Not in MediaWiki's HTML | Read otherwise than by our renderer |
| --- | ---: | ---: | ---: |
| Arabic Wikipedia | 310 | 14 | 0 |
| German Wikipedia | 383 | 2 | 9 |
| English Wikipedia | 1,414 | 1 | 0 |
| English Wikivoyage | 516 | 87 | 0 |
| English Wiktionary | 155 | 0 | 0 |
| French Wikipedia | 602 | 93 | 5 |
| Japanese Wikipedia | 539 | 0 | 0 |
| Polish Wikipedia | 227 | 0 | 0 |
| Ukrainian Wikipedia | 316 | 13 | 0 |
| **all** | **4,462** | **210** | **14** |

The 210 (4.7%) are not read wrongly: our renderer shows the page as it is written in the same way. In those looked at it knows nothing of a picture and shows its name, which joins or parts the texts beside it, or a call is not expanded. The 14 stand in captions of `<gallery>`, a known gap. MediaWiki's HTML has 868 texts more, for the most part in footnotes, whose templates are not expanded in these texts.

## Time

Processor time of reading once on a page just parsed, the median of 15 runs after 30. The times before this change are in brackets: `webLinks` reads the marks of the whole page only when a `'''` or `''''` stands in the word of an address, as in the English text, and the renderer's step that writes the marks as HTML is no slower. Neither are `tables`, `lists` and `tags`.

| Text | Characters | `webLinks` | Marks as HTML | `emphasis` | Texts |
| --- | ---: | ---: | ---: | ---: | ---: |
| English Wikipedia | 288,905 | 45 ms (37) | 2.2 ms (2.4) | 26 ms | 768 |
| French Wikipedia | 243,746 | 26 ms (27) | 1.3 ms (1.3) | 20 ms | 472 |
| German Wikipedia | 206,394 | 44 ms (46) | 0.4 ms (0.4) | 57 ms | 15 |
| Ukrainian Wikipedia | 48,718 | 7 ms (7) | 0.6 ms (0.8) | 7 ms | 548 |

`emphasis` reads the links and the tables of a page first, so its time has theirs in it.
