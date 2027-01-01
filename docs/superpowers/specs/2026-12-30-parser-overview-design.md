# Parsers at a glance: a short table before the long ones

Status: written for the owner's review, 2026-12-30. The groups and the two numbers were agreed on in the conversation. It adds to [the design of the comparison](2026-12-29-parser-features-design.md), whose rules stay: MediaWiki decides, every cell comes from evidence, no single score.

## Why

[The page](../../parser-features.md) lists over 220 names one by one. It answers "is `{{#titleparts:}}` right in Sweble?", not "can this parser give me the HTML of a Wikisource page offline?". Somebody who chooses a parser asks the second. Two of its sums also flatter us: the rows of Lua and Wikidata count cases that were written for our own modules.

## Goals

- One screen: about ten groups, two levels, readable without knowing MediaWiki's names.
- Each cell says **whether** a parser does the thing, and where it can be counted, **how well**, by tests that we did not write.
- Each row leads to the evidence below it.
- Editing libraries (mwparserfromhell, wikitextparser) have a fair place, which tables of expansion alone do not give them.

**Not:** a score for a parser or a group; speed; anything filled in from memory.

**The groups in one table,** always visible above the rows (added on 2026-12-30, so that the groups can be compared at one look): the state that all rows of a group have, else how many of the names and probes that were run are right, and how many rows were not run. It is no score: a row with many names weighs more. (At first it counted rows; then 31 right names of 33 and none of 33 looked the same.)

## The rows

| Group | Rows | Whether | How well: official tests |
| --- | --- | --- | --- |
| **1. Output** | tree; expanded text; HTML; plain text | a probe each | – |
| **2. Editing** | change, add, remove a template's value; the rest stays as it was | a probe each | none of MediaWiki's; the share of real pages given back unchanged |
| **3. Basic markup** | text and headings; links; lists and tables; pictures and galleries | a probe each | MediaWiki's parser tests, by file |
| **4. Templates** | parameters; conditions and calculation; text functions; dates; variables of page and wiki | from the names below | parser tests of MediaWiki and of ParserFunctions |
| **5. Lua** | the language; Scribunto's libraries | a probe each | Lua 5.1's own tests; Scribunto's |
| **6. Wikidata** | values in the text (`#property`, `#statements`); items in modules | from the names | Wikibase's Lua tests |
| **7. Tags of extensions** | footnotes; styles of templates; maps; image maps; timelines; formulas; music; highlighted code | from the names | the extension's own parser tests, where it has them |
| **8. Languages and settings** | numbers, dates, plurals and cases of a language; writing from right to left; variants of a script; a wiki's own names and messages | a probe each, by language | the language rows of our cases, marked as ours |
| **9. Families of wikis** | Wikisource; Commons; Wikivoyage; Wiktionary | from the names that only they have | – |
| **10. Where the data comes from** | a live wiki; a dump; without a network; an API like MediaWiki's | a probe, or the documentation | MediaWiki's `api-testing`, later |

The groups, their rows and which names and tests each takes are one file, `parser-features/overview.tsv`, written by hand. A name or a test file that no row takes is told by `make.py`, so nothing falls out unseen.

**Families of wikis** by what the 33 wikis told of themselves:

- **Wikisource** alone has `<pages>`, `<pagelist>`, `<pagequality>` and `__EXPECTWITHOUTSCANS__`.
- **Wikivoyage** alone has `#isin`, `#geoLink`, `#calendar`, `#insider`, `#dd2dms`, `#deg2dd`, and shares `PAGEBANNER` and `#assessment`; its maps have groups.
- **Commons** has nearly no names of its own; its row is about galleries, descriptions of files and pages in many languages.
- **Wiktionary has none at all.** What is special there is its modules, so its row has the number of real pages alone.

## A cell

**Whether**, one of these:

| | When |
| --- | --- |
| **yes** | a probe passes, or every name of the row is "yes" |
| **partly, n of m** | some do: n of the row's m names and probes are right in every case; those right in some are told beside it |
| **no** | none does |
| **says yes**, **says partly**, **says no** | the parser's documentation says so and nobody ran it; the cell has the address |
| **yes**, **partly**, **no**, **by its source** | the same, but its authors do not say it: we read it in its code |
| **not its aim** | its documentation promises no such thing; the address too |
| **unknown** | none of these. It never reads as "no" |

**"Not its aim" was replaced on 2026-12-31** by the owner's principle that parsers are judged by what they do, not by how we read what their authors say of their aims: such a cell is "no", with a run or the source as its evidence, and counts as nothing. The example below still shows the old state.

A **probe** is one to three small made-up pages for the plain use of a thing, such as a table of two rows. It asks whether, never how well. MediaWiki's answer decides; for editing, the text that must come out is written beside it.

Trees, tables, lists and changes of calls are asked by a program for each parser, with 8 to 15 pages a row ([plan](../plans/2026-12-31-parser-editing-runs.md)).

**How well**, two numbers that stand side by side and are never joined:

1. **Official tests: n %.** The share of the tests that MediaWiki's developers, or Lua's, wrote for this thing.
2. **Real pages: n %.** Of random pages that use the thing, how many come out as MediaWiki's.

### Official tests

| Suite | Tests | mediawiki4s today |
| --- | --- | --- |
| Lua 5.1 | 13 files | pass, but for 18 places left out, most of what MediaWiki's sandbox does not give |
| Scribunto, its libraries | about 690 | about 93%; 51 fail |
| Wikibase, its Lua files | about 200 | all |
| MediaWiki, Cite and Kartographer, pages as viewed | 1,755 | 92%; 145 fail |
| ParserFunctions | 43 | not counted yet |

The two counts with "about" are of the names in the test files; the first step counts them by running them.

- **The judge runs them too.** A test that our image of MediaWiki 1.47 fails itself is left out for everybody: 22 of Scribunto's 51 need a newer LuaSandbox or an option that is off. This is the one reason for leaving a test out, a program decides it, and the page tells how many.
- **A test counts once**, whatever it is about. That tells how complete a parser is, not how it does on everyday pages.
- **Lua and Wikidata as pages:** each test becomes a page that calls it by `#invoke`, as `ScribuntoSuiteSpec` does already, so every adapter can be asked. Wikibase's tests need the items that its PHP code sets up; they are written once as JSON and given to each parser that takes items.
- **At least 10 tests** for a percentage, else only their number.
- **Our own cases do not count here.** They stay in the tables below, under their name. The exception is group 8, where MediaWiki's tests of languages are PHP units that call classes and not pages: its numbers are marked "our cases".
- **What stays unfair:** we had these tests while building, and others perhaps not. That is said above the table. wikiparser-node publishes its own results on MediaWiki's parser tests, and is asked anew all the same.

### Real pages

- **Drawn anew for each edition,** and written down before anything runs. Afterwards their failures are studied and mended, as the owner wants; so the old pages show progress and only the new ones compare.
- **First edition:** 20 wikis, 10 random pages each, by the setups of [the trial](../../research/2026-12-29-other-wikis-trial.md), which says why more wikis tell more than more pages. The mean of the wikis with its range, not of the pages.
- **A row takes the pages that use its thing,** from the page's own text and its templates. A page may be wrong for another reason than this row's: the number means "pages with Lua that come out right", not "right Lua". The page says so.
- **At least 30 pages from 5 wikis,** else no number. Wikivoyage's and Wikisource's rows take pages of their own family, 30 of each.
- **It is not called a benchmark.**

## What it looks like

The numbers of mediawiki4s are real, those of the others are **invented** to show the form.

| | MediaWiki | mediawiki4s | Parser A | Library B |
| --- | --- | --- | --- | --- |
| **Output**: HTML | yes | yes | says yes | not its aim |
| **Editing**: change a value | not its aim | yes | no | yes |
| **Lua**: Scribunto's libraries | yes | partly · tests 93% · pages 32% | partly · tests 40% · pages 10% | not its aim |
| **Families**: Wikisource | yes | no | unknown | not its aim |

A group is one line and opens to its rows (`<details>`, which GitHub shows). Its cell is **one word** (the owner could not read "4 of 4; 2 said yes"): all, most, some, few or none, by the mean of its rows' shares, as a small picture in a shade from green to red, since GitHub takes no colours in a table. Two marks at most: `*` when some row is decided by documentation or source, `?` when some is unknown. What is right in part counts a half, else a parser with 7 of 10 names in part would read like one that does nothing; what is unknown counts nothing, else a parser would gain by it. The rows of a group stand by how widely they are supported.

## Columns

MediaWiki classic and Parsoid, then all others by their names: Bliki, mediawiki4s, Sweble, wikiparser-node, wikitextprocessor. That was the order while only cases that mediawiki4s's authors chose could sort them. Since step 2 the others stand by the mean of their shares of the official tests, the highest first. Then those that [the plan of adapters](../plans/2026-12-29-parser-adapters.md) has next: XOWA, mwparserfromhell, wikitextparser. A parser without an adapter may have a column of "says" and "unknown" only when it is planned; else the table fills with question marks.

## Approaches

| | For | Against |
| --- | --- | --- |
| **A. A layer over what is there** (chosen): `overview.tsv` maps groups to names, tests and probes, `make.py` writes the table at the top of the same page | one source of truth; each number leads to its evidence | the page grows by a screen |
| B. A page written by hand, as [mediawiki.org's](https://www.mediawiki.org/wiki/Alternative_parsers) | done in an hour | it is what we set out to replace |
| C. Only real pages, no features | the fairest number | does not say what a parser lacks |

## Steps

Each is a pull request.

1. **The table from what is there:** `overview.tsv`, the rules of a cell, the probes for groups 1, 2, 3, 8 and 10, "says" with addresses. Without the new numbers, and with the sums of our own cases taken out of the top.
2. **Official tests of expansion:** Scribunto, Wikibase, ParserFunctions, Lua, by all adapters, the judge first.
3. **Official tests of HTML:** the parser tests, by those that make HTML; the same work as the syntax rows of the older design.
4. **Editing libraries:** adapters for trees, and the number of pages given back unchanged.
5. **Real pages,** the first edition, after the approved plans of the renderer's gaps are merged.

## Not checked

- Whether the adapters of wikitextprocessor and Bliki can run Scribunto's tests, which load modules of their own: if not, that is a "failed", with the reason beside it.
- How long the suites take in the four containers.
- The licences of the suites forbid nothing here: they are run and counted, never copied.

## Decided by the owner

1. The ten groups and two levels, present or absent, with a percentage where it is objective.
2. MediaWiki's own tests in place of ours, and random pages beside them.
