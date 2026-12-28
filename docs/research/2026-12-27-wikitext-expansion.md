# Expanding templates: the module against MediaWiki

2026-12-27. How `mediawiki4s-wikitext-expand` ([plan](../superpowers/plans/2026-12-27-wikitext-expansion.md), step 2 of [the renderer's
design](../superpowers/specs/2026-12-26-wikitext-html-design.md)) was compared with MediaWiki 1.47 in a container of its own, without network
(`mediawiki:1.47`, PHP 8.3, ParserFunctions, no Scribunto, no Wikibase). What it does otherwise on purpose is in
[its list of decisions](../../wikitext/expand/DECISIONS.md).

## Made-up pages

- 1,270 saved pages, 270 of them written by hand for one rule each: the module's tests, all the same.
- 90,000 random pages from three seeds: all the same. The second seed had found one fault, an address with an empty section, mended before this count.
- The 2,342 texts of MediaWiki's own parser tests in the image, with the articles of their files: 2,240 need nothing that the module lacks. 2,226 of these are
  the same. In the other 14 a call is left as it is written and a problem tells why: a message or a file that nobody told it about, or a special page.

## Real pages

All 186,617 templates of the Ukrainian Wikipedia of 2026-12-01 were the wiki's pages, with 21,913 of its articles, taken by a hash of the page's number, and
the 1,650 lists of monuments of 2026-12-26: 23,563 pages to expand. Without Scribunto both sides leave `{{#invoke:…}}` as it is written, its parameters
expanded, so the templates around the Lua modules are compared and the modules are not.

What the module lacks was cut out of a page first; then both sides expanded the rest.

| | pages with nothing cut out | outermost calls cut out, of 416,871 | pages that differ |
| --- | ---: | ---: | ---: |
| as they are | 17,604 | 129,357 | 1 |
| with a stand-in for `plural`, `formatnum`, `#time` and four more | 23,437 | 141 | 1 |

The stand-in is an ordinary template that shows its parameters, put in place of the function on both sides, so that what stands around and inside such calls is
compared too.

- It is the same page both times, with the control character U+007F, which the module writes as `?` (a decision).
- In the first comparison a second page differed with the stand-ins. It passed the limit of 2 MiB for templates, and one template more was put in than MediaWiki puts in. Its marks for left-out templates have a running
  number, ours had always `0`, and their length counts. Mended; the table is of the comparison after that.

MediaWiki's own counters were compared after that, on 3,151 of the pages: the bytes of templates and of parameters, the nodes and the questions of `#ifexist`.
This found one fault more, that a page's question about itself was counted. With both mended all four are the same on every page. MediaWiki does not set the running
number back between the pages of one process, so a page past the limit can differ by a few bytes there from one time to the next.

## What real pages need that is not here

Pages of the 23,563 with at least one call that the module could not expand then, Lua and Wikidata aside:

| | pages | times |
| --- | ---: | ---: |
| `formatnum` | 3,493 | 9,939 |
| `plural` | 2,468 | 118,201 |
| `#time` | 780 | 993 |
| `pagesize` | 64 | 64 |
| `{{REVISIONSIZE}}` | 61 | 61 |
| `{{REVISIONID}}` | 46 | 61 |
| `pagesincategory` | 13 | 13 |
| `{{DISPLAYTITLE:}}` with markup | 11 | 11 |
| `filepath`, `#language`, the month's name in the genitive, a message | 14 | 14 |

`plural` stands in the row of every list of monuments, so the functions of a language matter most for them.

## With the functions of the language

The same day the module got `formatnum`, `plural`, `grammar` and `#time` for Ukrainian and English ([plan](../superpowers/plans/2026-12-27-wikitext-language.md)),
and the 23,563 pages were compared again as they are, without a stand-in. The clock of the container stood still, so that `now` was the same on both sides.

| | pages with nothing cut out | outermost calls cut out, of 416,871 | pages that differ |
| --- | ---: | ---: | ---: |
| before | 17,604 | 129,357 | 1 |
| with these functions | 23,360 | 225 | 1 |

- The page that differs is the one with U+007F.
- What is left are the rows of the table above from `pagesize` on, and one page each with `#time` in German, Belarusian and Russian (one of them by the code `ru-old`).
- The dates that `#time` reads were compared with PHP 8.3 by themselves too: 1.2 million random ones, no difference. Of the functions 60,000 random calls of
  `formatnum`, 30,000 of `plural` and `grammar` and 90,000 of `#time` in each language: no difference. In 269 of the last 90,000 the call was left as it is written: a
  name of a zone in old years, or another calendar.
- Time: the 23,563 pages take 90 to 110 s of our work. The longest list, now with its `plural`, takes a new `Expander` 223 to 353 ms and one that has its
  templates 221 to 233 ms (medians of 15, five runs), on a computer that was less busy than for the numbers below.

## Time

Core i7-8700K, Java 21, one thread, a computer with much else to do. The 23,563 pages with the stand-ins take 91 to 183 s of our work, by how busy the computer is, and about 2,400 s of MediaWiki's (its
process has no opcode cache).
The longest list has 282,000 characters. Without its calls of `plural` and Lua it has 554 outermost calls, for which a new `Expander` takes 300 to 490 ms, and
one that has its templates 240 to 410 ms (medians of 15, five runs). This is the number that the next step starts from.

## Doing it again

The programs are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-27-expansion/`, with a README. The texts name accounts and stay there.
