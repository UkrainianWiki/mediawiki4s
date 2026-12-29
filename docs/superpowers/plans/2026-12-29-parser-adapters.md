# Other Parsers in the Table Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The table of wikitext features has columns for seven other parsers, each cell made by running that parser on our cases and comparing with MediaWiki.

**Architecture:** An adapter for each parser reads cases as JSON lines and writes answers as JSON lines, in a container without network. One script compares the answers with those of MediaWiki that we have, and `make.py` makes the columns.

**Tech Stack:** Python 3.11+ (standard library outside the adapters), Node, Java, Docker. No sbt module.

**Spec:** [the design of the table](../specs/2026-12-29-parser-features-design.md), its steps 3 and 4 without Pandoc, wtf_wikipedia and the weekly job. By the owner's wish of 2026-12-29 XOWA, which the rule "a release or a commit within two years" would leave out, and Bliki are added.

## Global Constraints

- A cell comes from a run. "Not its aim" alone is set by a person, with the address that supports it.
- An adapter may translate names and forms; it never repairs an answer. A failure of the adapter is "not measured", never "no".
- A parser runs in a container with `--network none`, a read-only disk, 2 GB of memory and 10 s for a case; its version and those of its dependencies are pinned, the base image by digest.
- Our column goes through the same comparing. A case that we fail is never removed.
- Made-up cases only; no page of a real wiki, no other project's test texts and no source of a parser in the repository.
- No speed is measured or told. Nothing is posted anywhere; parsers' authors are written to by the owner alone.
- `python3 -I`, tests first, one pull request for each part. Never merge without the owner's word.

## What is known (2026-12-29)

**What a trial of four of them gave**: [the note](../../research/2026-12-26-wikitext-parsers.md): on 10,000 real pages 2 to 41 pages with other template calls. Its runners are a start for the adapters.

**Wikidata**, read in the sources:

| Parser | |
| --- | --- |
| wikitextprocessor | asks Wikidata over the network and keeps the answers in SQLite tables, which an adapter can fill. `formatValue` and `renderSnak` return nothing; `#statements` is `#property`, which by its own comment "does not pull correct data, for example coordinates" |
| XOWA | the widest: `mw.wikibase`, values, `#property`, `#statements`. One statement where MediaWiki shows all the best ones ([its review](../../research/2026-12-29-xowa.md)) |
| the four tree parsers | none, and not their aim |

**Cases with MediaWiki's answers that we have:**

| | Cases | Compared as |
| --- | ---: | --- |
| `parser-features/cases/names.jsonl` | 617 with a judge, 530 of them expanded text | text |
| the same and `parsers.jsonl`, in `answers/parsers-1.47.jsonl` | 765 at most | the classic page's HTML, by `shown.py` |
| `wikitext/wikidata`, made-up items | 740 | text |
| `wikitext/expand` and `wikitext/lua` | 1,966 and 937 | text |

## Decisions

1. **Which parsers, now:**

| Parser | Version | Table |
| --- | --- | --- |
| [wikitextprocessor](https://github.com/tatuylonen/wikitextprocessor) | commit `76598f8` | expansion |
| [Sweble](https://central.sonatype.com/artifact/io.github.rzo1.org.sweble.wikitext/swc-parser-lazy) | 4.1.0 | trees, expansion |
| [Bliki](https://github.com/axkr/info.bliki.wikipedia_parser) | `bliki-core` 3.1.0 of 2016, or the newest commit when it builds; the heading says which | expansion |
| [XOWA](https://github.com/gnosygnu/xowa/releases) | 4.6.15.2101, of January 2021 | HTML; its heading says the year |
| [mwparserfromhell](https://pypi.org/project/mwparserfromhell/) | 0.7.3 | trees |
| [wikitextparser](https://pypi.org/project/wikitextparser/) | 4.0.7 | trees |
| [wikiparser-node](https://www.npmjs.com/package/wikiparser-node) | 2.4.0 | trees, expansion, HTML |

2. **The parsers that the [wiki's list](https://www.mediawiki.org/wiki/Alternative_parsers) calls almost complete and that we had not judged:** [wikiapi](https://github.com/kanasimi/wikiapi) is worked on (October 2026) and goes to the second round, beside mwlib, wikitext2html and wikrs. Out are [mediawiki-parser in Haskell](https://github.com/bgamari/mediawiki-parser) (last commit in 2023), WikiTaxi (no source) and libmwparser (listed as abandoned; its host is gone).
   Looked for beyond that list (GitHub, npm, crates.io, Packagist, 2026-12-29), by what their own pages say, none run: for the second round, since they expand templates, [wikioxide](https://github.com/newmcpe/wikioxide), [rWikiText](https://github.com/librewiki/rWikiText) and [wikitexthtml](https://github.com/TrueBrain/wikitexthtml), and [scatter-wikitext-expand](https://github.com/scatterbase/triplespace), which has no parser functions yet; all four had a commit or release in the last two months.
3. **Everybody is asked in the language that they can.** Of 617 cases 224 have Cyrillic letters or names. wikitextprocessor is given the wiki's language; Sweble and wikiparser-node get the namespaces and words of the Ukrainian wiki from `siteinfo`. What a parser cannot be told counts as it comes out, and the page says what it was told.
4. **Three tables, and small sums in percent before them.** (First "never one score"; the owner found the raw numbers hard to understand, 2026-12-29.) The section opens with the cases right by area, the names weighted by how many pages use them, and the pages that need Lua, with classic MediaWiki and Parsoid beside the others, and says that the cases were written for our own modules. *Expansion*: names by parsers. *Trees*: elements by parsers. *HTML*: Parsoid, ours, wikiparser-node, XOWA.
5. **The rows of trees** are those whose truth MediaWiki gives. From its preprocessor's tree: template calls, their names and arguments (by name, by place, empty, repeated), template parameters with defaults, extension tags, comments, headings with their level, `<includeonly>`, `<noinclude>`, `<onlyinclude>`, `<nowiki>`. From its parser: links, categories, files, language links. Tables, bold and lists have no such truth, so they are left out until the syntax rows. A test of nesting and a test of broken markup for each row.
6. **Beside each cell of a tree parser: whether the text comes back unchanged** (yes or no over all cases), since editing depends on it.
7. **Wikidata has rows of its own** in the expansion table: `#property`, `#statements`, and `mw.wikibase` by groups of functions (the ids of the 740 cases have the group), since "partly" for all of it says little.
8. **XOWA is a trial with an end.** Nobody of us has run it. It gets a made-up wiki by an XML dump, our cases as its pages, and answers through its command line or HTTP server. When no page of ours comes out after the steps of Task 5, the page says "not measured: could not be run" with what was tried, and the plan goes on.
9. **Results in the repository:** `parser-features/parsers/{name}/` with the adapter, lock file and `Dockerfile`; `results/{name}-{version}.tsv`, a line a case: id and state (`same`, `same text`, `other`, `failed`, `slow`). Not the answers: they are written to the cache, where a person can look at them.

## Review Focus

- A parser that returns the call as written where MediaWiki does too: a control, not a "yes".
- An adapter that catches an error and writes an empty answer: it must read as `failed`.
- A crash or endless loop at one case: the others are still asked, by a new process.
- Whitespace, entities and `\n` at the ends: compared the same for all; never trimmed for one parser alone.
- wikitextprocessor's network: with none it may wait, retry or log; a case must not turn "slow" by that.

---

## Pull request 1: the comparing, and expansion

### Task 1: The harness

**Files:** Create `parser-features/run.py`, `parser-features/tests/test_run.py`, `parser-features/parsers/README.md` (the protocol)

**Interfaces — produces:**
- To the adapter, a line each: `{"site": {siteinfo}, "entities": […]}`, then `{"id","title","text","pages":{…},"want":"text|tree|html"}`. From it, for each: `{"id","text"}`, `{"id","tree":[…],"back":true}`, `{"id","html"}` or `{"id","failed":"{kind}"}`
- `run.py {parser} [--cases {set}]`: builds the image, runs, writes answers to the cache and `results/{parser}-{version}.tsv`
- `state_of(case, answer) -> str`

- [ ] **Step 1: Write the failing test** with made-up adapters (small Python programs): right, wrong, a control left as written, `failed`, one that dies at the second of three cases, one that sleeps, one that answers an id twice or none, one that writes to standard output beside its answers.
- [ ] **Step 2: Implement.** One process for all cases; after a death or 10 s it is started anew from the next case. The comparing of texts is equality; of HTML `shown.compared`.
- [ ] **Step 3: Put our own answers through it** (`ours.jsonl` turned into the protocol): the states equal those on the page today. Commit.

### Task 2: wikitextprocessor

**Files:** Create `parser-features/parsers/wikitextprocessor/{adapter.py,Dockerfile,requirements.txt}`

- [ ] **Step 1:** The adapter: `Wtp(lang_code=…, project="wikipedia")`, `add_page` for each page of a case with its model (`Scribunto` for modules), `start_page`, `expand`. The errors that it tells go beside the answer, not in its place.
- [ ] **Step 2: Items:** the tables `wikidata_items`, `wikidata_properties`, `wikidata_property_values`, `wiki_articles` filled from the made-up items. Where it asks the network for what no table can hold, the case is "no", with a note that says so.
- [ ] **Step 3: Read ten wrong answers by hand** for faults of the adapter before any is believed. Run all; commit adapter and results.

### Task 3: Sweble, expansion

**Files:** Create `parser-features/parsers/sweble/{Adapter.java,pom.xml,Dockerfile}`

- [ ] **Step 1:** Its engine with an `ExpansionCallback` that gives the case's pages, and a `WikiConfigImpl` from `siteinfo` (namespaces, words). Which parser functions it has is its own list. No Lua: "no" for what calls a module.
- [ ] **Step 2: Ten wrong answers read by hand; run; commit.**

### Task 3b: Bliki, expansion

**Files:** Create `parser-features/parsers/bliki/{Adapter.java,pom.xml,Dockerfile}`

- [ ] **Step 1:** A `WikiModel` of its own that gives the case's pages (`getRawWikiContent`) and the wiki's namespaces, and the text after templates, not its HTML. It runs modules with Luaj 3.0.1 and Scribunto files of its own; whether the release of 2016 has that is looked at first, and the newest commit is built when it has not. Wikidata: nothing found in its source, so "no" by the run.
- [ ] **Step 2: Ten wrong answers read by hand; run; commit.**

### Task 3c: wikiparser-node, expansion

**Files:** Create `parser-features/parsers/wikiparser-node/{adapter.js,package.json,package-lock.json,Dockerfile}`

- [ ] **Step 1:** `Token#expand` with the case's pages as its templates. By its documents it has no `#time`, `#formatdate` and `#invoke`: they count as they come out.
- [ ] **Step 2: Ten wrong answers read by hand; run; commit.** Its HTML (`Token#toHtml`, of the cases with a judge in `answers/parsers-1.47.jsonl`) is run with XOWA's in Task 5, when the HTML table is made.

### Task 4: The page

- [ ] **Step 1: Write the failing test** of `make.py`: columns from results, "not measured" without one, "not its aim" only with an address, the version in the heading, a result to cases that have changed refused.
- [ ] **Step 2: Implement:** the table "Expansion" and, below it, what each parser was told and what its notes are. Read the page as an author of one of these parsers would. Commit, review, pull request 1.

## Pull request 2: XOWA, and the trees

### Task 5: XOWA

**Files:** Create `parser-features/parsers/xowa/{adapter.py,Dockerfile,make_dump.py}`

- [ ] **Step 1: By hand first,** in a container without network, with Java 8 and the release's zip (125 MB, its SHA-256 written down): one page of a made-up `simple.wikipedia.org` from an XML dump, by `--app_mode cmd` and `app.shell.fetch_page`. Its server listens on all interfaces and runs commands sent to `/exec/`: never outside such a container.
- [ ] **Step 2: All cases as pages** `Case 1`, `Case 2`, …; two cases with different pages of one name go into dumps of their own. The content is cut out of the page by the id of its element.
- [ ] **Step 3: Wikidata:** a second dump as `www.wikidata.org` with the made-up items as pages. Compared are the cases whose expanded text has no markup.
- [ ] **Step 4: Ten wrong answers read by hand; run; commit.** Or decision 8.

### Task 6: The rows of trees, and MediaWiki's answers

**Files:** Create `parser-features/cases/trees.jsonl`, `answers/trees-1.47.jsonl`; modify `scripts/wikitext-truth.sh` (its commands for trees and links, both into one file)

- [ ] **Step 1: Write the cases:** for each row of decision 5 at least five, usual ones first, one nested, one broken.
- [ ] **Step 2: Ask MediaWiki twice; the same bytes. Commit.**

### Task 7: Four tree parsers, and ours

**Files:** Create `parser-features/parsers/{mwparserfromhell,wikitextparser,wikiparser-node}/`; modify `parsers/sweble/`, `wikitextTools` (`Main trees`)

- [ ] **Step 1: The form of a tree** in `parsers/README.md`: a list of elements in the order of the text, each `{"kind","at":[from,to]}` with what its row compares: `name`, `args`, `level`, `target`. An element that a parser does not have is left out by the adapter and named in its list `lacks`, so that "no" is not taken for a fault.
- [ ] **Step 2: Each adapter, with ten wrong answers read by hand.** Positions are characters of Unicode; wikiparser-node and Sweble count UTF-16.
- [ ] **Step 3: The table "Trees"; commit, review, pull request 2.** The pull request says for each parser what surprised us, so that the owner can write to its authors.
