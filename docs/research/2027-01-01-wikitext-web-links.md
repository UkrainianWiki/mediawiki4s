# The parser's links to the web against MediaWiki

Measured 2027-01-01 with MediaWiki 1.47 in the test container, Scala 3.9.0 and Java 21, for [the design of what stands inside a line](../superpowers/specs/2027-01-01-wikitext-inline-design.md). What was decided is in [the parser's list of decisions](../../wikitext/core/DECISIONS.md#links-to-the-web-documentweblinks).

## Made-up cases

- 154 texts with addresses: `webLinks` has MediaWiki's links, by address and words, in all but six, which stand in `WebLinksAsMediaWikiSpec` with their reasons.
- 3,000 random texts have the links that our renderer makes. Left out are lines with an uneven number of both `''` and `'''` and headings with braces or brackets that never close, known gaps, and a footnote in a footnote, for which MediaWiki shows an error.
- The cases of mwparserfromhell and Sweble with links to the web: where we give other links than they, the suites name the case and the reason.

## Real pages

The same 225 articles of nine wikis as for [tables](2026-12-30-wikitext-tables.md) and [lists](2026-12-31-wikitext-lists.md), with their templates expanded by MediaWiki, against the HTML that it made of them, each read with its own wiki's names. Calls inside footnotes are not expanded in these texts, and ours that touch a call are not counted, so the HTML has more links, 3,303 in all. The table tells how many of ours are right, and not how many of MediaWiki's are found.

| Wiki | Ours | In MediaWiki's HTML | With its words too |
| --- | ---: | ---: | ---: |
| Arabic Wikipedia | 327 | 312 | 311 |
| German Wikipedia | 172 | 170 | 170 |
| English Wikipedia | 140 | 134 | 134 |
| English Wikivoyage | 507 | 507 | 505 |
| English Wiktionary | 22 | 22 | 22 |
| French Wikipedia | 274 | 274 | 274 |
| Japanese Wikipedia | 230 | 228 | 228 |
| Polish Wikipedia | 134 | 127 | 127 |
| Ukrainian Wikipedia | 205 | 175 | 175 |
| **all** | **2,011** | **1,949 (97%)** | **1,946** |

Ours that differ are 65: 43 stand in an `<indicator>`, which MediaWiki puts above the page and the saved HTML lacks; 20 stand in footnotes, which were not looked at one by one; 2 have the words but for the style sheet of a template that the HTML shows inside them.

## The metrics bot's pattern

1,563 kept pages of the metrics bot, as they are written, have 8,502 links. The bot finds named ones with a regular expression of its own. Both find 2,516 of them.

- **The pattern's only:** 11. 8 stand in the `<includeonly>` of a template and one in a comment, which the page does not show; 2 have only a no-break blank for words.
- **Ours only:** 18. 9 are text in the code of Lua modules, 3 have a no-break blank between the address and the words, and 6 have a parameter or a `|` in the address, over 300 characters of words, or another `[` before them.

Nothing was changed in the bot.

## Time

Processor time of reading a text and asking once, the median of 15 runs after 30, on a computer that did other work too, so runs differed by up to 1.7 times.

| Text | Characters | `nodes` | `tables` | `webLinks` | Links |
| --- | ---: | ---: | ---: | ---: | ---: |
| a monument list | 281,909 | 11–19 ms | 2–4 ms | 27–33 ms | 0 |
| a long article | 288,905 | 12–16 ms | 8–13 ms | 39–66 ms | 181 |
| a page of tables | 243,746 | 5–10 ms | 8–14 ms | 29–52 ms | 16 |

`webLinks` reads the nodes and the tables first, so its time has theirs in it. Values of calls with no `:` and no address in brackets are passed over.
