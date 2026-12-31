# The useful parsers compared, the others archived: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the [comparison](../../parser-features.md) shows the parsers that somebody may want to use, in tiers by what they can do, and an archive names every other entry of [Alternative parsers](https://www.mediawiki.org/wiki/Alternative_parsers) with an objective reason. It is not the goal to assess all 68.

**Architecture:** the tier of a parser that was run follows from its results by one rule in `overview.py`. A parser that was not run is either a candidate to run or in the archive, by facts that anybody can check. A saved copy of the wiki's list shows that no entry was forgotten.

**Tech Stack:** Python (`parser-features/`), containers for the parsers.

**Spec:** [the design of the overview](../specs/2026-12-30-parser-overview-design.md), and the [plan of the second round](2026-12-30-parser-second-round.md), whose rules hold.

**Builds on:** the pull request of WikiOxide, wikiapi and wikrs (branch `parser-last-three`), which brings `not-run.tsv`.

## Global Constraints

- **Judged by what it does:** the same questions for all, mediawiki4s included; look for a way before a "no", and note where.
- A parser runs in a container without network, with 2 GB of memory and 10 s for a case; its version, its dependencies' and the base image are pinned.
- An adapter may translate names and forms; it never repairs an answer.
- No source of a parser, no text of its tests and no names of its authors in the repository. Nobody is written to but by the owner; the wiki's page is not edited by an agent.
- No speed is measured or told.

## Where the list stands (revision 8788303 of 2026-12-15, looked at 2026-12-31)

| | Entries |
| --- | --- |
| run already | 11: Parsoid, mwparserfromhell, wikiapi, Sweble, wikitextparser, mwlib, wikrs, wikitextprocessor, wikiparser-node, wikitext2html, Bliki |
| in our list of those not run | 4: wtf_wikipedia, Pandoc, smc.mw, parse_wiki_text |
| nowhere on our page | 53 |

The 57 that were not run, sorted by the wiki's description and by whether their address still answers. **None of them was opened or started for this plan yet; Task 3 does it.**

| Group | Entries |
| --- | --- |
| A. Make a page or its text; in use, or changed of late | 8: wtf_wikipedia, Pandoc, WikiExtractor, WikiCloth, wikiparser-java, XWiki Rendering, wb2pdf, Mylyn WikiText |
| B. Read a page as a tree or as data | 7: MwParserFromScratch, mediawiki-parser (Haskell), mediawiki-parser (Python), parse_wiki_text, smc.mw, ParseWiki, DizzyLogic Wiki Parser |
| C. Small or old, with an address that answers | 18: Kiwi, Marker, Wiky, Wiky.js, Wiky.php, txtwiki.js, InstaView, its port to node.js, PHP5 WP, Text_Wiki_Mediawiki, Mediawiki2HTML Machine, LuaWiki, JAMWiki, FlexBisonParse, Waikiki, wikipedia-js, PHP-Wikipedia-Syntax-Parser, Wiki-infobox-parser |
| D. Perhaps no parser of wikitext of its own | 16: JWPL (the wiki says that it uses Sweble now), wiktextract (by the authors of wikitextprocessor), wiktei (reads Parsoid's HTML), mw2html (reads a wiki's pages), Tero-dump, WiktionaryParser, wiktionary-dumps, "other wiktionary parsers" (a link to a question), sanskrit-coders/wiki-tools (sections only), gensim.segment_wiki, YaCy, wik2dict, wiki2pdf, WikiPDF, Wikifilter, Wikipedia Dump Reader |
| E. Their address does not answer | 8: WikiTaxi, Perl Wikipedia Toolkit, WikiOnCD, WikiPress Publisher, Saya.Parser.Wiki, libmwparser, TomeRaider export, Wikiwyg |

## Decisions

1. **Three tiers and an archive.**

   | | Who | How it is shown |
   | --- | --- | --- |
   | **Main** | who can do the work of the table on real pages (Decision 2) | a column in "At a glance", as now |
   | **Narrower** | who was run and does something of use, but not that | one table, a row for each: what it is for, written in, last change, its shares of Output, Templates and Editing |
   | **Candidates** | who may reach one of the two and was not run yet | a line with "not run yet"; the tier is empty when this plan is done |
   | **Archive** | all others, for a reason of Decision 3 | a page of its own, `docs/parser-archive.md`, linked from the comparison: what it gives, last change, reason |

2. **The bar of the main tables is a level, not a number of places.** The words are those of the page ("most" is two thirds and more, "some" one third and more).
   - *Parsers that make a page:* "some" of Templates or more, **and** "most" of Output or of Basic markup in HTML. Hardly a page of a wiki is without templates.
   - *Parsers that read or change wikitext:* "most" of Editing or more.

   By today's results the first table has 11 of its 14 (wikitexthtml, WikiOxide and wikitext2html become narrower) and the second 9 of its 12 (XOWA, wikitextprocessor and rWikiText leave it, and stay in the first). MediaWiki's two always stand there, as the measure. **The bar was chosen with these results in view**, which the page says. It holds for mediawiki4s too.
3. **Reasons to archive.** Each needs the facts on the right, or `make.py` refuses the line.

   | Reason | Facts |
   | --- | --- |
   | `unmaintained` | no change of its source and no release for three years, with the date; **and** what its documentation or source shows to be missing for the bar (no templates, or nothing written back) |
   | `gone` | neither source nor program is to be had: the addresses tried, a web archive among them, and the date |
   | `uses` | it reads wikitext by a parser that is compared: which, and where its source says so |
   | `other-input` | it does not read wikitext: what it reads |
   | `one-purpose` | it takes a few fields of one kind of page or one wiki: which |
   | `below-the-bar` | its source shows, whatever its age, that it cannot reach the bar of either table: the place for each of the two (added by the owner after the look of Task 3) |
   | `does-not-start` | it was tried and did not build or start: what was tried, the error in our words |

   **No reason:** a licence, few users, that nobody asked, or what the authors say of their aims.
4. **Age alone archives nobody.** An old parser whose source shows templates with functions, or writing back, is a candidate. One that was run stays in the tier of its results, with the date of its last change beside it: XOWA is such a one.
5. **The archive is open:** each line has the date it was looked at, and a parser comes back when its reason no longer holds.
6. **A try of a candidate has an end:** a day of an agent's work, then `does-not-start`.
7. **The nine parsers that are "not run" now** are sorted by the same rules, also the five that the wiki's list does not have.
8. **The wiki's words are not taken over.** Its "almost" and "Abandoned" may say where to look, never decide.

## Review Focus

- An archive line whose reason is our lack of a try, not a fact about the parser.
- An old parser that would pass the bar, archived without a look at its templates (Kiwi and libmwparser are "almost" complete by the wiki).
- The bar bent by who passes it: it is applied by code, to mediawiki4s too, and no name stands in it.
- An address that does not answer to a program but does in a browser: XWiki's and Wikiwyg's answered 403.
- Repositories that moved: ParseWiki, WiktionaryParser and Wiki-infobox-parser have other addresses now.

---

## Pull request 1: tiers and archive

### Task 1: The wiki's list, saved

**Files:** Create `parser-features/wiki_list.py`, `parser-features/wiki-list.tsv`; Test `tests/test_wiki_list.py`

**Interfaces:** `entries(wikitext: str) -> list[Entry]` with `Entry(section, name, address)`; the file has a line for each with the column `ours`, the name on our pages, written by hand.

- [ ] Tests first, on a made-up list: a table with `|-----` between rows, a row that begins with `|` instead of `!`, translators' marks, two entries of one name
- [ ] `--save` reads the page once from the API and writes the revision and the 68 entries, without the column of authors; `--compare` tells what is new, gone or renamed since
- [ ] Commit

### Task 2: The tiers

**Files:** Modify `overview.py`, `make.py`, `README.md`; Test `tests/test_overview.py`

**Interfaces:** `overview.tier_of(cells: dict[str, Cell], kind: str) -> Tier` with `Tier.MAIN` or `Tier.NARROWER`, by Decision 2; it takes the place of `is_low` and `WIDEST`.

- [ ] Tests that fail: "some" of Templates with "most" of Output is main; "few" of Templates is not, whatever its Output; a share just below two thirds; a parser that is main in one table only is not repeated among the narrower ones; the rule sees no names
- [ ] The table of the narrower ones; a script shows that no cell has changed, only its place
- [ ] Commit

### Task 3: The archive

**Files:** Create `parser-features/archive.tsv` (in place of `not-run.tsv`), `docs/parser-archive.md` (written by `make.py`); Test `tests/test_overview.py`, `tests/test_make.py`

**Interfaces:** columns `name url language changed gives reason facts looked`, where `reason` is one of Decision 3 or `candidate`.

- [ ] Tests that fail: another reason, no facts, `unmaintained` with a date of less than three years before `looked`, an entry of `wiki-list.tsv` that is nowhere
- [ ] A look at each of the 57, short and by its source: does it have templates with functions, does it write back, what does it read; for group E also the web archives and a search by name
- [ ] All lines. **The list of candidates goes to the owner before any is run**
- [ ] `make.py --check`, the Python tests, `DocumentsSpec`, private strings; an independent review of the reasons; pull request

## Pull request 2: the candidates run

### Task 4: Candidates

By the wiki's words and the dates these may be candidates; Task 3 decides: wtf_wikipedia, Pandoc, WikiExtractor, WikiCloth, wikiparser-java, XWiki Rendering, MwParserFromScratch, ParseWiki, and of the old ones Kiwi.

- [ ] For each: an adapter for what it gives, the official tests of ParserFunctions where it puts templates in, and a program for reading, changing, tables and lists as far as it offers these
- [ ] Ten wrong answers of each read by hand, to tell its faults from ours
- [ ] Its tier follows from the results; its line leaves the archive's file; checks; an independent review; pull request (two, when there are more than six)

## Not in this plan

- Running a parser only to fill the archive. Parsers that are on no list are added when somebody finds them, by the same rules.
- Real pages for the new ones: the trial over nine wikis asks only the parsers of the first table, and is decided there.
- Changing the wiki's page. Our table could be offered there by the owner once it has a place of its own.
