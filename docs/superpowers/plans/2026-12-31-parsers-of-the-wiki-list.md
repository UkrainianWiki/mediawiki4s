# Every parser of the wiki's list: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** each of the 68 entries of [Alternative parsers](https://www.mediawiki.org/wiki/Alternative_parsers) has one line of the same form on [our page](../../parser-features.md): with its results when it was run, with a reason that can be checked when it was not.

**Architecture:** a saved copy of the wiki's list says who must be on the page, and `make.py` refuses a page that leaves one out. The page gets one table with a row for each parser; the two tables "At a glance" keep only the first ones. The parsers that can be run are then run in batches, by the adapters and programs that are there.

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

The 57 that were not run, sorted by the wiki's description and by whether their address still answers. **None of them was opened or started yet, so a parser may change its group in Task 3.**

| Group | Entries |
| --- | --- |
| A. Make a page or its text; in use, or changed of late | 8: wtf_wikipedia, Pandoc, WikiExtractor, WikiCloth, wikiparser-java, XWiki Rendering, wb2pdf, Mylyn WikiText |
| B. Read a page as a tree or as data | 7: MwParserFromScratch, mediawiki-parser (Haskell), mediawiki-parser (Python), parse_wiki_text, smc.mw, ParseWiki, DizzyLogic Wiki Parser |
| C. Small or old, with an address that answers | 18: Kiwi, Marker, Wiky, Wiky.js, Wiky.php, txtwiki.js, InstaView, its port to node.js, PHP5 WP, Text_Wiki_Mediawiki, Mediawiki2HTML Machine, LuaWiki, JAMWiki, FlexBisonParse, Waikiki, wikipedia-js, PHP-Wikipedia-Syntax-Parser, Wiki-infobox-parser |
| D. Perhaps no parser of wikitext of its own | 16: JWPL (the wiki says that it uses Sweble now), wiktextract (by the authors of wikitextprocessor), wiktei (reads Parsoid's HTML), mw2html (reads a wiki's pages), Tero-dump, WiktionaryParser, wiktionary-dumps, "other wiktionary parsers" (a link to a question), sanskrit-coders/wiki-tools (sections only), gensim.segment_wiki, YaCy, wik2dict, wiki2pdf, WikiPDF, Wikifilter, Wikipedia Dump Reader |
| E. Their address does not answer | 8: WikiTaxi, Perl Wikipedia Toolkit, WikiOnCD, WikiPress Publisher, Saya.Parser.Wiki, libmwparser, TomeRaider export, Wikiwyg |

## Decisions

1. **Six reasons, and no others.** Each needs what is in the right column, or `make.py` refuses the line.

   | Reason (`why`) | When | What must be told |
   | --- | --- | --- |
   | `uses` | it reads wikitext by another parser that we ask | which one, and where its source says so |
   | `other-input` | it does not read wikitext | what it reads |
   | `no-question` | it reads wikitext, and nothing that it gives is asked in our rows | what it gives |
   | `not-found` | neither its source nor a program is to be had | the addresses tried, a web archive among them, and the date |
   | `does-not-start` | it was tried and did not build or start | what was tried, and the error in our words |
   | `not-yet` | it could be run | the group (A–E) |

   **Never a reason:** age, no releases, "abandoned", few users, a licence, that nobody asked, or that it does little. XOWA's last release is of 2021 and it was run. A parser that does one thing is run and gets "none" elsewhere.
2. **The nine lines of `not-run.tsv` are written anew by these reasons**, also the five that are not on the wiki's list (scatter-wikitext, react-wikitext, tree-sitter-wikitext, wikitext-parser, `parsoid` of npm).
3. **One table for all parsers, a row for each**, in place of the list "Parsers that were not run": name, written in, newest release, last change, the share of each group in the colours of the page, and the reason where it was not run. Sorted by support; those not run follow by name. Two dozen more columns "At a glance" could not be read.
4. **"At a glance" shows the first ten of each table**, by the order that it has now; the others are in the table for all. The rule holds for mediawiki4s too. *Changes the page:* today 14 parsers stand in the first table and 12 in the second.
5. **Two entries of one name** (the two mediawiki-parsers, the two InstaViews) are two rows, with the language or the port in the name.
6. **A try has an end:** in group C two hours of an agent's work for a parser, in A and B a day. After it, `does-not-start` with what was tried.
7. **A parser of group D is opened first.** It is run when it has wikitext code of its own that gives something we ask; else it gets its reason with the place in its source.
8. **The wiki's words are not taken over.** Its column "Complete implementation" is neither copied nor contradicted on the page.

## Review Focus

- A reason that is our lack, told as the parser's: `no-question` where a row would fit, `does-not-start` after one try.
- An address that does not answer to a program but does in a browser: XWiki's and Wikiwyg's answered 403.
- A name that is on the list twice, or renamed since: ParseWiki, WiktionaryParser and Wiki-infobox-parser have moved to other accounts.
- Old programs that load code while they build: a build has the network, a run never.
- The order and the cells of the parsers that are there now must not change by the new table.

---

## Pull request 1: every entry has its row

### Task 1: The wiki's list, saved

**Files:** Create `parser-features/wiki_list.py`, `parser-features/wiki-list.tsv`; Test `tests/test_wiki_list.py`

**Interfaces:** `entries(wikitext: str) -> list[Entry]` with `Entry(section, name, address)`; the file has a line for each with the column `ours`, the name on our page, written by hand.

- [ ] Tests first, on a made-up list: a table with `|-----` between rows, a row that begins with `|` instead of `!`, translators' marks, two entries of one name, an address with a web archive's template behind it
- [ ] `python3 wiki_list.py --save` reads the page once from the API with `UserAgent`'s project page and writes the revision and the 68 entries, without the column of authors; expected: 68 lines
- [ ] `--compare` tells which entries are new, gone or renamed since; it changes nothing
- [ ] Commit

### Task 2: Reasons that are checked, and the table for all

**Files:** Modify `overview.py`, `make.py`, `not-run.tsv`, `README.md`; Test `tests/test_overview.py`, `tests/test_make.py`

**Interfaces:** `not-run.tsv` gets the columns `name url language newest changed gives why detail looked`; `overview.not_run` refuses another `why` than the six, an empty `detail`, and an entry of `wiki-list.tsv` whose `ours` is neither a parser that was run nor a line here.

- [ ] Tests that fail: each refusal above; the table has every parser once; the order of those that were run is the one of now; "At a glance" has ten
- [ ] The table for all, with the cells and colours of the tables that are there
- [ ] Compare by a script: no cell and no word of the parsers of now has changed
- [ ] Commit

### Task 3: A look at the 57

- [ ] Each is opened: its source, its newest release, its last change, what it gives by its public interface. Notes, with addresses, go to the folder of the work
- [ ] Group E: the web archive, the archives of its host, a search by name; then `not-found`, or the group that it belongs to
- [ ] Group D: Decision 7
- [ ] All lines of `not-run.tsv`; `not-yet` for A, B and C; the groups of this plan corrected where the look showed otherwise
- [ ] `make.py`, `make.py --check`, the Python tests, `DocumentsSpec`, private strings; an independent review of the reasons; pull request

## Pull requests 2 to 4: the runs

### Task 4: Group A, those that make a page or its text

- [ ] For each: an adapter for what it gives (`expanded`, `html`, or `plain`), the official tests of ParserFunctions where it puts templates in, and a program for reading, changing, tables and lists as far as it offers these
- [ ] Ten wrong answers of each read by hand, to tell its faults from ours
- [ ] Its row; its line leaves `not-run.tsv`; checks; an independent review; pull request

### Task 5: Group B, those that read a page

- [ ] The same, with the 223 texts of the trees for those with a tree; pull request

### Task 6: Group C, small and old

- [ ] In the order of the languages, so that one image serves several: JavaScript, PHP, Ruby, C and C++, Java, Lua
- [ ] The same steps, within the time of Decision 6; pull request

## Not in this plan

- Parsers that are on no list: they are added when somebody finds them, by the same rules.
- Real pages for the new ones: the trial over nine wikis asks only the parsers of the first table, and is decided there.
- Changing the wiki's page. Our table could be offered there by the owner once it has a place of its own.
