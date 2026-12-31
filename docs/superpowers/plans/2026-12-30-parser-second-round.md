# Eight More Parsers in the Comparison Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** eight more parsers are asked the questions that the first seven were asked, and [the comparison](../../parser-features.md) stays easy to read with all of them.

**Architecture:** an adapter and a container for each parser by [the protocol that is there](../../../parser-features/parsers/README.md); `run.py`, the cases and the judging stay as they are. Before the columns are added, the first table is divided into two by what the parsers are for.

**Tech Stack:** Python, JavaScript and Rust in the adapters, Docker; Python 3.9+ standard library for the page. No sbt module.

**Spec:** [the design of the table](../specs/2026-12-29-parser-features-design.md) and [that of the overview](../specs/2026-12-30-parser-overview-design.md). This is the second round that [the plan of the first](2026-12-29-parser-adapters.md) names in its decision 2.

**When:** after the first round's second pull request (XOWA and the trees), which makes the questions about trees that tasks 3 and 4 use. Two pull requests.

## Global Constraints

Those of the first round hold, among them:

- A cell comes from a run, or from an address where the parser's authors say it. "Not its aim" needs their own word. **Replaced on 2026-12-31 by the owner's principle:** parsers are judged by what they do, not by how we read what their authors say of their aims. There is no "not its aim" any more; what a parser does not do is "no" with its evidence, and counts as nothing.
- An adapter may translate names and forms; it never repairs an answer. Its own failure is "not measured", never "no".
- A parser runs in a container without network, on a disk that it cannot write to, with 2 GB of memory and 10 s for a case; its version, its dependencies' and the base image are pinned.
- What a parser can be told of the wiki, it is told. What it cannot is in its `parser.json` and on the page.
- No source of a parser, no text of its tests and no page of a real wiki in the repository. No speed is measured or told. Nobody is written to but by the owner.

## What they say of themselves (read 2026-12-30, nothing run)

All eight had a commit in the last five months.

| Parser | Version | By its own words |
| --- | --- | --- |
| [mwlib](https://github.com/pediapress/mwlib) | [0.19.0](https://pypi.org/project/mwlib/), 2026-10-30 | "parsing MediaWiki articles and converting them to various output formats"; made the PDF files of Wikipedia. Templates and variables are in its source (`parser/templ`) |
| [wikitexthtml](https://github.com/TrueBrain/wikitexthtml) | [1.3.1](https://pypi.org/project/wikitexthtml/), 2026-12-28 | HTML with templates and `#if`, `#ifeq`, `#ifexist`, `#ifexpr`, `#expr`, `#switch`; reads by wikitextparser, which the first round has |
| [rWikiText](https://github.com/librewiki/rWikiText) | [1.0.1](https://crates.io/crates/rwikitext), 2026-11-28 | wikitext to HTML and Markdown and back; templates and core parser functions; extensions are not in its first release |
| [WikiOxide](https://github.com/Newmcpe/WikiOxide) | [0.1.1](https://crates.io/crates/wikioxide), 2026-11-22 | a page's templates, links and categories after expansion, "without HTML"; ParserFunctions, `#time`, `#tag`; "No Scribunto/Lua" |
| [scatter-wikitext-expand](https://github.com/scatterbase/triplespace/tree/main/crates/scatter-wikitext-expand) | [0.2.0](https://crates.io/crates/scatter-wikitext-expand), 2026-12-17 | templates as MediaWiki's preprocessor; variables and parser functions "not yet", left as written |
| [wikiapi](https://github.com/kanasimi/wikiapi) | [1.20.0](https://www.npmjs.com/package/wikiapi) of 2024-02-06, on [CeJS](https://github.com/kanasimi/CeJS), which has newer commits | a client for bots whose parser reads a page, changes parts and writes it back; its source has files for some templates' and functions' values |
| [wikrs](https://github.com/SFARL/wikrs) | [0.4.0](https://crates.io/crates/wikrs), 2026-07-06 | text, sections and Markdown from a dump; "Templates are dropped and flagged" |
| [wikitext2html](https://github.com/LesBoys43/wikitext2html) | [1.1.7](https://www.npmjs.com/package/wikitext2html), 2026-12-04 | bold, italic, headings, lists, links; tables are next, templates and parser functions in the future |

None says that it runs Lua modules, so the official tests of Lua, Scribunto and Wikibase are answered at the first question. Those of ParserFunctions are asked of all that expand templates.

## Decisions

1. **The table "At a glance" becomes two**, or it would have eighteen columns, which nobody reads:
   - **Parsers that make a page**: MediaWiki's two, ours, XOWA, mwlib, Bliki, Sweble, wikiparser-node, wikitextprocessor, wikitexthtml, rWikiText, wikitext2html, scatter-wikitext-expand.
   - **Parsers that read or change wikitext**: Parsoid, ours, wikiparser-node, Sweble, mwparserfromhell, wikitextparser, wikiapi, WikiOxide, wikrs.

   **Since 2026-12-31** (the principle above) a parser stands where what it does puts it: the first table when it puts templates in or writes HTML at least in part, the second when it has a row of Editing at least in part. `make.py` derives it and `for` is gone. As planned at first: a parser stands where its own description puts it, and in both when it says both; `parser.json` has the word (`"for": ["page", "text"]`) with its address. Each table has only the groups that are of its kind, and the same colours and order (by support) as now.
2. **When a table is still wider than nine parsers**, those with nothing but "no" and "few" stand below it in a list by name, each with its one sentence of what it is for. The JSON has all of them. The rule is by the shares alone, and holds for ours too.
3. **The newest release is asked, not the newest commit**, since that is what a user gets. Where the release is over a year older than the last commit (wikiapi), the commit is asked and the page says so.
4. **A parser is asked only what it does.** WikiOxide gives no expanded text by its description, only what is in it: when its API has none, its expansion is judged by the links, categories and templates of the expanded page, as rows of their own, not by a text that we put together.
5. **A try has an end.** When a parser does not build or answers no case after a day's work of an agent, the page says "could not be run" with what was tried, and the plan goes on.
6. **wikitexthtml, mwlib and rWikiText are asked for HTML with templates**, by the probes of the overview; and for expanded text only where they have a function for it.

## Review Focus

- A call left as written where the parser "leaves unsupported ones literal": right only where MediaWiki does so too (`control`).
- Ours is not better placed by the division: every row that a group has today is in one of the two tables, and none is in neither.
- mwlib reads pages by a database object of its own (`dummydb.py`) and may want a language's configuration: the wiki's own names must reach it, or be told as missing.
- Rust panics: the process ends, and the case is `failed`; the others are still asked.
- CeJS loads its parts while it runs and may want the network or a disk to write to.
- A parser's log on standard output between the answers.

---

## Pull request 1: two tables, and the parsers that make a page

### Task 1: Two tables

**Files:** Modify `parser-features/overview.py`, `overview.tsv` (a column: `page`, `text` or both), `make.py`, `parsers/*/parser.json`, `parsers/said.json`; test `tests/test_overview.py`

**Interfaces:** `overview.tables(rows, parsers) -> list[Table]` with `Table(kind, groups, parsers, below)`; the JSON's `glance` has the kind for each group

- [ ] Tests first: a row in neither table is refused; a parser without `for`, or without its address, is refused; the tenth parser with only "no" goes below; the order is by support in each table
- [ ] The page with today's parsers in two tables; every share is the one of before (compared by a script, the result in the pull request); commit

### Task 2: mwlib, wikitexthtml, rWikiText, wikitext2html

**Files:** Create `parser-features/parsers/{mwlib,wikitexthtml,rwikitext,wikitext2html}/`, `results/`

- [ ] One at a time, the easiest first (wikitext2html): the container, the adapter, one case by hand, all cases, **ten wrong answers read by hand** for faults of the adapter before any is believed
- [ ] What the parser was told; what it `says`, each with an address at the version's commit
- [ ] The official tests (`--official all`)
- [ ] A commit for each parser

### Task 3: scatter-wikitext-expand, and the pull request

**Files:** Create `parser-features/parsers/scatter-wikitext-expand/`, `results/`

- [ ] As in task 2; its registry gets the wiki's names of functions and tags, by `Registry::parse`
- [ ] `make.py`, `make.py --check`, the Python tests, `DocumentsSpec`, private strings; an independent review that runs two of the adapters itself; pull request

## Pull request 2: the parsers that read a page

### Task 4: WikiOxide, wikiapi, wikrs

**Files:** Create `parser-features/parsers/{wikioxide,wikiapi,wikrs}/`, `results/`; modify `run.py`, `cases/` where decision 4 needs links and categories of an expanded page

- [x] The cases of trees of the first round; for wikiapi also whether the text comes back unchanged and the changes of a call; for wikrs its plain text by the rows that `overview.tsv` has for it
- [x] WikiOxide by decision 4, with the names of our wiki through its `SiteConfig`
- [x] Ten wrong answers of each read by hand; the official tests of ParserFunctions for WikiOxide if it gives the text; a commit for each

**As built (2026-12-31),** where the runs of real tasks (#243) and the owner's principle are newer than this plan:

- Decision 4 asked for rows of the links, categories and calls of an expanded page. Every parser would have to be asked them. Instead a parser may give a page as words alone (`"makes": ["plain"]`), and the probes that are there are judged by their words: WikiOxide and wikrs.
- Each of the three has a program too (tree, read, change, stays, tables, lists), as far as its interface offers these.
- wikiapi asks a wiki for its settings and pages, so its container has a small API of its own. Asked are the newest commits of wikiapi and CeJS, since the last release is of 2024.
- wikrs stands in neither table: it puts no template in, writes no HTML and changes nothing. What it has is told below the tables.

### Task 5: The page as a whole

- [x] Read as somebody who chooses a parser: which would they take for a page, for reading, for changing, and does the page tell it in a minute? What does not help goes
- [x] The list of parsers that were looked at and not run, with the reason and the date, brought up to date
- [x] In the pull request, for each parser what surprised us, so that the owner can write to its authors if they want
- [x] Checks and review as in task 3; pull request

## Not in this plan

Pandoc and wtf_wikipedia; speed; the 200 real pages and those of nine wikis asked of the new parsers, which can follow for those that expand templates and do well here; a repository of its own for the table.
