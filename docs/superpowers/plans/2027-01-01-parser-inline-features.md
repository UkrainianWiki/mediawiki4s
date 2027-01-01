# Web links, tags, bold and italic in the parser comparison: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** [docs/parser-features.md](../../parser-features.md) tells of every parser whether a program can get the links to the web, the tags of HTML, and the bold and italic texts of a page from it, by runs.

**Architecture:** Three rows more of the probes that exist for tables and lists: made-up pages in `cases/runs.jsonl`, MediaWiki's answers beside them, one function more in each parser's program, one judge for all (`runs.py`). Nothing new is built around them.

**Tech stack:** Python 3.9 without packages, the parsers' own languages in their containers, Scala for `wikitextTools`.

**Spec:** [the editing runs](2026-12-31-parser-editing-runs.md), whose way this follows, and the rules in [programs/README.md](../../../parser-features/programs/README.md). Approved in words: three features, pages chosen before any parser is run, and the page says when and why they came.

## Why, and what stands against it

mediawiki4s got these three readings on 2027-01-01 (#295, #301, #302) and the page has no row for them, for anybody. They are common: [the design](../specs/2027-01-01-wikitext-inline-design.md#why) counted 1,945 links to the web, 19,681 tags and 8,958 marks of bold and italic text in 225 articles.

Rows added because we can do them now favour us. So:

- **The pages go by use, not by our rules.** Nine of each row's twelve are the forms met most in the 225 articles, by a count; three are rules that change what is found. None is taken from the cases that our own functions were tested with, and the count is made before a page is written.
- **They are committed before any parser is run for them**, mediawiki4s too. One changed later has its reason in the commit.
- **The page says it:** the rows came after mediawiki4s had the functions, and its authors knew MediaWiki's rules for them by then.
- A wrong answer of another parser is read by hand, to tell its fault from one of our program.

## Where the rows stand

In the group Output, and **only in the table of parsers that read or change wikitext** (`text` in `overview.tsv`).

| | For | Against |
|---|---|---|
| **Output, second table only** (chosen) | The bar of that table is Editing alone, so **no parser can change its table or tier** by these rows; only the order and the word of Output may move | The first table does not show them; the group's own table does |
| Output, both tables, as tables and lists are | The same for all rows of a program | Output is part of the first table's bar, which was chosen with the results in view: a parser that makes pages could fall out of it for lacking a list of tags |
| A group of their own | Seen at once | It would weigh as much as Editing in the order, and our new functions would lift us by a third of the table |

What moves is worked out before the pull request and told in it: each parser's word and place in both tables, before and after, and what `both` would have given.

## Global constraints

- Python scripts run with `-I`; parsers run only in their containers, without network.
- A program uses the parser's public interface by the shortest way a user would take, reads no wikitext itself, and takes nothing out of a page in HTML (Parsoid's HTML is its tree).
- Made-up, neutral texts; `example.org` for addresses; no texts of articles in the repository.
- Our name is mediawiki4s. Parsers are rows, features are columns.
- "No" needs a run, or the address in its source or documentation; else the cell stays "unknown".
- Counts, logs and the ledger go in `~/.cache/mediawiki4s/perf/2027-01-01-parser-inline-features/`, with a script that makes them again.

## Review focus

1. **A parser that gives `'''''a'''''` as two elements, one in the other, or as one that is both:** both are right. (Task 1)
2. **A parser that only has a list of addresses, without labels (Classic):** it is right where a page asks for no label, and wrong, not "cannot", where one is asked. (Tasks 1, 3)
3. **Bold text written as `<b>`, which some trees do not tell from `'''`:** no page asks for it, in either row. (Task 2)
4. **A call that makes a link or a tag:** who expands is asked for the page with its templates put in, who cannot for the page as written; the page's right answer is the same for both. (Task 2)
5. **A parser whose program fails on a new row:** its older rows keep their results, and the cell is "unknown", not "no". (Task 3)

---

### Task 1: Judging the three rows

**Files:** Modify `parser-features/runs.py`; Test `parser-features/tests/test_runs.py`

**Interfaces (produces):** the answers of a program, by `row`:

| `row` | Key | The answer | Right is |
| --- | --- | --- | --- |
| `weblinks` | `weblinks` | `[address, label]` in the order of the page, `label` null for none | the same addresses in that order; the labels too where the page has `"labels": true`, compared as cells are (`is_same_cell`) |
| `tags` | `tags` | `[name, {attribute: value}]` for each tag that opens or stands alone, in the order of the page | the same names, in any case of letters, with the same attributes; an end tag is none of them |
| `emphasis` | `emphasis` | `["bold" or "italic", text]` | the same pairs with the same words, as cells are compared; of those that begin at one place the order does not count |

A text that is bold and italic gives two pairs. An address is right as MediaWiki links it or as the page writes it (`sources`).

- [ ] **Step 1: Failing tests** in `test_runs.py`: for each row one right answer with other blanks, letters' case and entities, and the wrong ones: another order, one missing, one too many, a wrong attribute, a lost label where labels are asked and not where they are not, bold for italic; `'''''а'''''` right in either order of its pairs; `is_answer` refuses an answer of another form without an exception.
- [ ] **Step 2:** `python3 -I -m unittest discover parser-features/tests`: they fail with `KeyError: 'weblinks'`.
- [ ] **Step 3: Implement:** `KEYS`, `TOLD` (`labels`), `WANTED`, `is_right`, `is_answer`; in `Page` what MediaWiki's HTML has (`a.external` with its `href`, and no label for a free link or a number; `b` and `i` with their words; the names and attributes of the tags that a page asks for, in `names`), and its comparison in `check`; `judge` asks the HTML of the new rows.
- [ ] **Step 4:** the tests pass. Commit "Parser comparison: judging links to the web, tags, bold and italic".

### Task 2: The pages, before any parser is run

**Files:** Modify `parser-features/cases/runs.jsonl`, `parser-features/answers/runs-1.47.jsonl`, `parser-features/programs/README.md`

- [ ] **Step 1: Count the forms** in the 225 articles, templates expanded, and as written in the 1,563 project pages: a script with patterns of its own, which uses no parser. The forms of each row with their numbers go into `forms.md` beside the script.
- [ ] **Step 2: Write 12 pages for each row**, `run/weblinks-1…12`, `run/tags-1…12`, `run/emphasis-1…12`: nine for the nine commonest forms, in the order of the count, and these three:

  | Row | The three rules |
  | --- | --- |
  | `weblinks` | a full stop or a bracket behind a free address is no part of it; an address in `<nowiki>` and in a comment is no link; a link made by a template's call |
  | `tags` | one in `<nowiki>` and in a comment is none; a name that is no tag of HTML (`<місто>`) is text; one without an end |
  | `emphasis` | a mark without an end stops at its line; `l'''a''` is italic behind an apostrophe; italic within bold |

  Texts that cross (`'''а ''б''' в''`) are left out and the README says so: MediaWiki splits them in its HTML, a tree has to, and a list of places need not, so there is no one right answer.
- [ ] **Step 3:** `python3 -I parser-features/runs.py judge` (Docker). Expected: it prints nothing. Where MediaWiki has another answer, the expected answer is changed, never the form that was counted.
- [ ] **Step 4:** the README's table of rows, with the sentence that these came on this day, after mediawiki4s had the functions. Commit "Parser comparison: 36 pages for three more features". **No program for these rows exists before this commit.**

### Task 3: The programs

**Files:** Modify `parser-features/programs/*/` (22), `wikitext/tools/src/main/scala/…/tools/OurRuns.scala` with `OurRunsSpec`, `parser-features/parsers/*/parser.json`; Create results `runs-*.tsv`, `answers/ours-runs.jsonl`

- [ ] **Step 1: mediawiki4s by the same rules:** a failing case for each row in `OurRunsSpec`, then `weblinks` by `Document.webLinks`, `tags` by `Document.tags` (those that are no end), `emphasis` by `Document.emphasis`, on the expanded page as `tables` and `lists`.
- [ ] **Step 2: Look at each parser's documentation and source first**, and write into the ledger what it offers for each row and where that stands. 13 programs already tell bold text in a tree, so that is taken from there; Classic has its list of external links and no labels.
- [ ] **Step 3: Write the functions.** A parser without one answers `cannot`. Ask with `run.py {parser} --runs weblinks` (`tags`, `emphasis`) while writing, which writes no result.
- [ ] **Step 4: Read every wrong answer by hand** where a parser has up to ten, else ten of each row. Ours that are wrong stay wrong in the table; a fault goes to `wikitext/core/DECISIONS.md` and is mended in a pull request of its own.
- [ ] **Step 5:** `run.py {parser} --runs all` for the 22, and `sbt "wikitextTools/run answers parser-features"`. Expected: **no state of an older page changes**; one that does is explained before going on.
- [ ] **Step 6:** for each `cannot`, and for the parsers without a program, a `says` in `parser.json` with the address in the source or documentation, looked up now; without one the cell stays "unknown". Commit.

### Task 4: The page, its date, and the pull request

**Files:** Modify `parser-features/overview.tsv`, `overview.py` (the sentences on the probes), `parsers/said.json`, `README.md`, `DECISIONS.md`; Regenerate `docs/parser-features.{md,json}`, `docs/parser-archive.md`; Test `tests/test_overview.py`

- [ ] **Step 1: Failing test:** a row of Output that is only of the table `text` changes no tier, no word and no place in the table of parsers that make a page, and stands in the group's own table for every parser.
- [ ] **Step 2:** the rows `links to the web` (`run-weblinks`), `tags of HTML` (`run-tags`) and `bold and italic text` (`run-emphasis`) in `overview.tsv`, table `text`, each with its remark of when it came.
- [ ] **Step 3: The date:** `changed` of mediawiki4s in `said.json` becomes the day of its last change of the parser, and the README says to set it whenever our answers change.
- [ ] **Step 4:** `make.py`, `make.py --check` (0), the unit tests, `sbt wikitextTools/test "examples/testOnly *DocumentsSpec"`.
- [ ] **Step 5:** `moved.md` in the cache folder and in the pull request: words and places in both tables before and after, and what `both` would have given. If a parser did change its table or tier, stop and tell the owner first.
- [ ] **Step 6:** one fresh reviewer over the branch, above all for programs that ask another parser less well than its documentation allows. Then the pull request; it is merged when the owner approves it.

## Left out

- The newest versions of the other parsers: a refresh of all of them is a step of its own.
- Plain `<b>` and `<i>`, tags of extensions (in the trees already), `RFC 1`, entities.
