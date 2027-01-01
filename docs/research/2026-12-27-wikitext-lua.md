# Running Lua modules: the module against MediaWiki

2026-12-28. How `mediawiki4s-wikitext-lua` ([plan](../superpowers/plans/2026-12-27-wikitext-lua.md), step 3 of [the renderer's
design](../superpowers/specs/2026-12-26-wikitext-html-design.md)) was compared with MediaWiki 1.47 in a container of its own, without network
(`mediawiki:1.47`, PHP 8.3, LuaSandbox 4.1.4 with Lua 5.1.5, ParserFunctions, Scribunto and cldr as `scripts/extension-source.sh` pins them). What it
does otherwise on purpose is in [its list of decisions](../../wikitext/lua/DECISIONS.md).

## Real pages

The wiki had all templates and all 3,492 pages of the namespace of modules (1,964 of them Lua) of the Ukrainian Wikipedia of 2026-12-01. The pages to
expand are [those of the step before](2026-12-27-wikitext-expansion.md): 21,913 articles, taken by a hash of the page's number, and the 1,650 lists of
monuments of 2026-12-26. The clock of the container stood still. Neither side had Wikidata: its modules ran on both and ended in the same errors.

What the module lacks was cut out of a page first; then both sides expanded the rest.

| | |
| --- | ---: |
| pages with nothing cut out | 18,380 of 23,563 |
| outermost calls cut out | 8,511 of 416,871 |
| pages that differ | 52 |

- 45 of the 52 compare two notices of errors in a template (`{{#ifeq:}}` around two questions to Wikidata, 40 of them in `Шаблон:Страва`). MediaWiki
  numbers a notice by the whole trace of the error, the module by its text, so two that are equal here are not there (a decision). With Wikidata these
  calls give no error.
- 6 show a random number that `Модуль:Sports table` begins by the processor time used. MediaWiki gives another at each view.
- 1 is the page with the control character U+007F, known from the step before.

The number in a notice's class was left out of the comparison for the same reason as the first group.

A process of PHP that expands many pages gets slower with each: 0.4 s a page at first, 1.8 s after 2,000. So the last 8,937 pages were asked of processes
with 500 pages each, which took a third of the time.

## What real pages need that is not here

The same pages as on the real wiki, where Wikidata is there:

| | pages | times |
| --- | ---: | ---: |
| `mw.wikibase` | 17,484 | 25,038 |
| `mw.site.interwikiMap` | 1,369 | 4,083 |
| the address of a page of another wiki (Commons, Wikispecies) | 778 | 785 |
| `{{DISPLAYTITLE:}}` with markup | 712 | 731 |
| `{{REVISIONID}}` | 136 | 225 |
| `mw.ext.data` | 4 | 15 |
| `pagesize`, `pagesincategory`, `filepath`, `#language`, a message, a date in another language | 39 | 41 |

So 5,612 pages are whole, and in three of four a call waits for Wikidata, which is a step of its own in the design. A call that waits hides what else it
would have needed: without Wikidata on both sides `{{REVISIONID}}` is missing in 2,522 pages. That and `interwikiMap` are cheap to add, since a caller
knows the number of the page's revision and `meta=siteinfo` tells the interwiki map.

79 pages ask more expensive questions than MediaWiki allows and 6 pass its size of templates. Both sides stop them alike.

## Time

Core i7-8700K, Java 21, one thread, a computer in use.

| | a new `Expander` | one that has the templates and modules (median of 11) |
| --- | ---: | ---: |
| the longest list, 281,909 characters | 613 ms | 296 ms |
| the second | 270 ms | 236 ms |
| the third | 229 ms | 214 ms |

957 articles, every 23rd: 62 ms at the median, 175 ms for the 99th of 100, 277 ms at most. Together the 23,563 pages take 2,000 s of our work with 8 at
once, and took 13,300 s of MediaWiki's with 7 (its process has no opcode cache). The first list alone also reads the program in: Java was just started.

The first measurement of the longest list was 573 ms, over the 350 ms of the plan. Nearly half of it went into copying the global tables, which Scribunto
does for each of a page's `{{#invoke}}`s (3,500 in this list, with 80 tables each). What changed:

- A table remembers the layout that its copy gets, and the copies share its keys until one of them gets a new one: 573 to 415 ms.
- `#switch` read the text sought anew for each case, and asked by a regular expression whether a case is a number: to 361 ms.
- An address was written through `java.util.Formatter`, byte by byte: to 306 ms.

## Work and memory

The 23,563 pages were expanded with a part of the limits (1,000,000,000 steps and 50 MiB a page) to see which pass it:

| with this part of both limits | pages over the work | pages over the memory |
| --- | ---: | ---: |
| a third | 0 | 0 |
| a fifth | 0 | 13,517 |
| a tenth | 1 | 13,516 |
| a thirtieth | 41 | 13,516 |
| a hundredth | 6,040 | 18,520 |

The plan expected under a tenth. The work is, but for one page; the memory is not. Most articles load one large module of data and hold 11 to 14 MB. That is
no fault of the counting: on 43 of the pages MediaWiki's own peak was 14 to 24 MB where the module needs a limit of 11 to 14 MB, and 0.5 to 4.4 MB where it
needs 0.4 to 1.2 MB. C counts also what its garbage collector has not taken away yet (a decision). So a page near the limit passes here sooner than there.

## Doing it again

The programs are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-28-lua-pages/`, with a README. The texts and modules name accounts and stay there.
