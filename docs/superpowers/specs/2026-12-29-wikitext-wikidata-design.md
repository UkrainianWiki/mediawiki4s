# Wikidata in our wikitext renderer

<<<<<<< HEAD
Status: approved by the owner, 2026-12-29, with [the decisions](#decided) at the end. Step 1 is done by [its plan](../plans/2026-12-29-wikitext-wikidata-judge.md); step 2 by [its plan](../plans/2026-12-29-wikitext-wikidata-reading.md); step 3 by [its plan](../plans/2026-12-29-wikitext-wikidata-values.md). It is the rest of step 6 of [the renderer's design](2026-12-26-wikitext-html-design.md).
=======
Status: approved by the owner, 2026-12-29, with [the decisions](#decided) at the end. Step 1 is done by [its plan](../plans/2026-12-29-wikitext-wikidata-judge.md); step 2 by [its plan](../plans/2026-12-29-wikitext-wikidata-reading.md); of values as text (step 3, [its plan](../plans/2026-12-29-wikitext-wikidata-values.md)) the plain form is done, the rich one is not built yet. It is the rest of step 6 of [the renderer's design](2026-12-26-wikitext-html-design.md).
>>>>>>> origin/main

## Why

Of the features that our renderer lacks, Wikidata is used the most. Wikimedia's wikis write down what each page takes from it (the table `wbc_entity_usage` of
[the dumps](https://dumps.wikimedia.org/), run of 2026-12-01). Articles, without redirects:

| | Ukrainian Wikipedia | Crimean Tatar Wikipedia |
| --- | --- | --- |
| articles counted | 28,911, a sample of 2% by the page's number | all 29,975 |
| take statements | 78% | 87% |
| take labels of items | 57% | 48% |
| ask for a statement's qualifiers or references | 51% | 87% |
| take descriptions | 1 page | none |
| different items for the whole wiki | 2,675,471 (all namespaces) | 57,873 |

The table tells what templates **asked for**, not what a reader sees: a module may ask and show nothing. Step 1 measured what is seen, on 200 articles of Ukrainian Wikipedia ([the note](../../research/2026-12-29-wikitext-wikidata.md)):
without Wikidata the words of 139 of them (70%) change, and in nearly all of these it is statements that are missing.

Without Wikidata the infoboxes of these pages lack values, the monument lists' preview lacks `Commonscat-inline`, and an export for mwoffliner would not be worth making.

## Goals

- `mw.wikibase`, `#property` and `#statements` answer as Wikibase does, for the same items.
- The renderer still asks nobody by itself: the items come through a port, from the network, a file or a test.
- A page whose items are not known is told as a `Problem`, never rendered with silent gaps.
- One way of getting the items for a few pages, another for a whole wiki, with the same rendering.

**Not goals:** writing to Wikidata; queries (SPARQL); lexemes, which 3 of the 28,911 articles took; Wikidata's own pages; the links to other languages in the sidebar, which are no part of a page's text; the
"edit on Wikidata" tools.

## What pages need

Values by type, in pages that take a statement of a property of that type (one page may count in several):

| Type | Ukrainian (of 28,911) | Crimean Tatar (of 29,975) |
| --- | --- | --- |
| another item | 16,641 | 26,216 |
| text | 15,010 | 26,126 |
| text in a named language | 13,430 | 13,840 |
| file of Commons | 12,877 | 25,969 |
| external identifier | 12,499 | 5,540 |
| quantity | 11,015 | 25,669 |
| time | 10,811 | 25,718 |
| address on the web | 8,027 | 24,264 |
| coordinates | 5,317 | 20,069 |
| property | 677 | 2,204 |
| table, map shape | 131, 92 | none seen |
| lexeme, formula | 3, 3 | none seen |

So the first nine types come together: any one or two of them would mend few pages. The last two rows can wait and are told as problems. Step 1 confirmed it: each of the nine shows in at least 4% of the articles, external
identifiers in the most (48%). A property as a value showed in none of the 200.

- **Functions:** 126 modules of Ukrainian Wikipedia name `mw.wikibase`, with 28 functions between them. Most named: `getEntity` (64 modules), `getEntityIdForCurrentPage` (44), `getEntityObject` (34), `getBestStatements` (30),
  `getSitelink` (27).
- **Many items a page:** the median article has 22 rows of use, one in ten over 771, the most 2,357. So items are asked for in batches where that can be foreseen, and labels must not need the whole item.
- **Languages of labels:** the page's language, then `mul` and English; others are rare.

## How it works

**1. Wikibase's Lua files, unchanged.** `mw.wikibase.lua` and `mw.wikibase.entity.lua` (1,119 lines, GPL-2.0-or-later, REL1_47) run on our Lua as Scribunto's files do. Under them are 24 functions that Wikibase has in PHP;
those we write. So the shape of an answer, the counting from 1 and the error texts of the Lua side are the original's.

**2. The values as text.** Our own code, from Wikibase's formatters: dates by precision and calendar, quantities with bounds and units, coordinates, labels with the fallback of languages, links. There are two forms: plain, for
`#property` and `renderSnak`, and rich, for `#statements` and `formatValue`, with its `<span>` elements. We have the language rules for numbers and dates; the messages of Wikibase in each language are added to them. This is the largest part.

**3. The parser functions** `#property` and `#statements`, over the same code.

**4. The port.** What the renderer asks:

- which item a page of this wiki belongs to;
- items by number: labels, descriptions, aliases, statements, sitelinks; a redirect tells the item it leads to;
- labels alone, for many items at once and some languages;
- a property's type, its number by its label, and the order of properties that the wiki keeps in a page.

Each answer is *found*, *missing* or *not known*, as those of `PageSource` are. The renderer keeps to the wiki's limit of items a page (Wikimedia's wikis allow
[500, Commons 400](https://noc.wikimedia.org/conf/InitialiseSettings.php.txt)) and tells which items a page used.

**5. Where the items come from.**

| Source | For | How |
| --- | --- | --- |
| **the API** | the lists' preview, a page or a few hundred | `wbgetentities` through the binding we have, 50 items a request (500 with the right for it), kept in `AnswerCache` |
| **a local extract** | a whole wiki, offline | the items that `wbc_entity_usage` names, cut to what the wiki takes, from Wikidata's weekly dump, read once |
| **a map in memory** | tests | |

The extract is possible: 50 items drawn from the Ukrainian table took 6.9 KB each on average, packed, with four languages and two sitelinks, so all 2.7 million come to **about 20 GB at most**. It is likely less, since the draw favours
much-used, large items. Wikidata's dump is 105 GB packed ([list](https://dumps.wikimedia.org/wikidatawiki/entities/)) and is only streamed. How long that takes is not measured.

A page's item comes from the wiki's `page_props` dump, which `dumps` reads already, or from the API.

**6. Module.** `mediawiki4s-wikitext-wikidata` (`wikitext/wikidata`), so that a program without Wikidata does not carry it. It plugs into `Expander` and `LuaModules` through a port of each. The two sources stay outside it, so
that it asks nobody: the one of the API on `ext-wikibase`, which has the binding, and the extract in the group `dumps`. Their places are fixed by the plans of steps 4 and 5.

## Approaches

| | For | Against |
| --- | --- | --- |
| **A. Wikibase's Lua over our own functions (proposed)** | the Lua side is the original; 24 functions to compare | two more files of others in the repository; the formatters are still ours |
| B. all of it our own, the Lua side too | no files of others | 40 more functions whose small differences we would have to find |
| C. ask the wiki to expand what needs Wikidata | almost no work | needs the network for each page, slow, impossible for a whole wiki; the text differs from what we expand |

For the items: only the API is too slow for 2.7 million of them, and only the dump is too heavy for one list. So both, behind one port.

## How it is checked

- **The judge is Wikibase itself.** Tried on 2026-12-29: Wikibase REL1_47 as repository and client in one MediaWiki 1.47 without a network, ready in 2 seconds. Items are saved there under numbers of our choice, so real items can be put in,
  and a date, a quantity and a linked item came back through `#property`, `#statements` and Lua.
- **Saved answers**, as for Lua and citations: made-up items for each type, precision, rank, unit and language gap, written by a script and compared in the tests.
- **Wikibase's own Lua tests** (about 1,200 lines) run on our Lua.
- **Real pages:** the 200 random Ukrainian articles we compare now, with their items as they were on one day, against the same local wiki. Items stay out of the repository: they name people.

## Steps

Each is a pull request of its own, after a plan that the owner reviews.

1. **What is seen, and the judge.** The script for the local wiki; the 200 articles rendered there with and without Wikidata. The result orders what follows. Done: the order stays.
2. **Reading:** the port, the Lua files, the functions that give data (`getEntity`, statements, labels, sitelinks). Modules that format by themselves then work.
3. **Showing:** the nine types, plain and rich, `#property`, `#statements`. A property as a value comes last.
4. **The API as a source**, and with it the lists' preview.
5. **The local extract**, with its size and time measured on Crimean Tatar Wikipedia first (57,873 items).

Page indicators, the second gap, are small and apart from this.

## Risks

- **An item changes after the page was made.** Against the live wiki pages will differ for that reason; so the local wiki is the judge, with the same items on both sides.
- **The messages of dates and units** in many languages: Ukrainian and English first, others told as `NoLanguage`, as now.
- **Many labels a page:** one article in ten has hundreds of rows. Without batches the API as a source would be slow. Which labels are needed is not known before the module runs, so a page may be rendered again with what the first run missed.
- **Coordinates** in the rich form are a `<maplink>` on Wikimedia's wikis, and Commons' tables and maps need other extensions: told as problems until those exist.

## Decided

By the owner, 2026-12-29:

1. **Wikibase's two Lua files go in the repository**, unchanged and with their notices of authorship. The exception of the privacy rule in `CLAUDE.md`, until now for Scribunto's files alone, is extended to these two in the pull request
   that adds them (step 2).
2. **The API comes before the extract** (steps 4 and 5): the monument lists' preview needs it first, and the extract is for mwoffliner.
