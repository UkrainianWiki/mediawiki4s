# Official Tests in the Table of Parsers, Step 2 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Lua, Wikidata and parser functions in the first table of `docs/parser-features.md` are measured by the tests of MediaWiki's and Lua's own developers, for every parser alike, in the place of cases that we wrote.

**Architecture:** `official.py` makes cases (small pages) of the test suites, which lie in the cache and never in the repository. MediaWiki 1.47 answers first: a test that it fails itself is left out for everybody. Then mediawiki4s and the four adapters are asked the same pages, and only which tests passed is kept. `make.py` turns that into percentages.

**Tech Stack:** Python 3.9+ standard library, the adapters as they are, Docker, `wikitextTools`. No new dependency.

**Spec:** [the design](../specs/2026-12-30-parser-overview-design.md), "Official tests" and its step 2. It comes with pull request #210; this work starts after that and #211 are merged.

## Global Constraints

- One question for all: the same page, the same driver, the same site for MediaWiki, mediawiki4s and the others. No parser's name stands in `official.py`.
- One reason alone leaves a test out: MediaWiki 1.47 in our container does not pass it. A program decides that, and the page tells how many.
- A test counts once. At least 10 for a percentage, else "n of m tests".
- The texts of the suites do not go into the repository, nor what a parser answered to them: only the test's number, its state and a hash of the case.
- An adapter's own failure is "unknown" and stops the run for that suite. A parser that throws or is too slow has failed the test.
- mediawiki4s is one of the parsers: no words, place or rounding of its own.
- Other parsers run in containers without network. `python3 -I`, tests first, `make.py --check` offline and fast.

## What is measured

| Row of the table | Suite | Tests | Pinned |
| --- | --- | --- | --- |
| Lua: the language | [Lua 5.1's own tests](https://www.lua.org/tests/) | 13 files | by SHA-256, in `SuiteFiles` |
| Lua: Scribunto's libraries | [Scribunto](https://github.com/wikimedia/mediawiki-extensions-Scribunto) | about 690 in 12 files | commit `dd9f03d3` |
| Wikidata: items in modules | [Wikibase's Lua tests](https://github.com/wikimedia/mediawiki-extensions-Wikibase) | about 200 | commit `551f71f0` |
| Templates: conditions and calculation | [ParserFunctions](https://github.com/wikimedia/mediawiki-extensions-ParserFunctions)' parser tests | 43 in 2 files | REL1_47, to be pinned |

"Wikidata: values in the text" (`#property`, `#statements`) has no official test that is a page, so it keeps its own cases and says so. The same goes for languages.

## Decided here, for the owner to look at

1. **The percentage takes the place of our own count.** Where a row has official tests its cell says "tests 93 %" and no longer "11 of 16 (5 in part)", which moves to the tables below. Two measures in one cell were hard to read, and the count is the one that favours mediawiki4s.
2. **The first table keeps its one word for a group** ("all", "most", "some"); a row with official tests gives its share of them. The percentages of the suites stand in the rows below, each by itself.
3. **A parser that runs no Lua is not given "0 %":** its cell stays "no". One case of each suite is run to see that this is so.
4. **Lua's files are cut as `LuaSuiteSpec` cuts them.** They use what MediaWiki's sandbox does not have (`io`, coroutines). Each cut must be one without which MediaWiki fails; a cut that MediaWiki does not need is taken back.
5. **The advantage that stays is told on the page:** mediawiki4s was built with these tests at hand. Whether the others' authors had them we don't know.

6. **The parsers' order.** MediaWiki's two stay first. The others are then sorted by support: the mean of their shares of official tests, highest first. Until now they stand by name, since an order by our own cases would favour mediawiki4s.

## Files

| | |
| --- | --- |
| Create `parser-features/official.py`, `tests/test_official.py` | suites to cases, answers to states |
| Create `parser-features/official/driver.lua`, `wikibase-items.json`, `site.json`, `suites.json` | the caller of a test, the items, the wiki, the pins |
| Create `parser-features/results/official-{parser}.tsv`, also for MediaWiki and mediawiki4s | states by test |
| Modify `run.py`, `make.py`, `overview.py`, `columns.py`, `overview.tsv`, `README.md` | |
| Modify `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php` | the judge on these cases |
| Modify `OurAnswers.scala`, `OurAnswersSpec.scala`; `WikibaseSuiteSpec` reads the items from the JSON | |

## Review Focus

- A test file that a parser cannot load: all its tests fail at once for one missing function. The page must tell this apart ("the file did not load") from tests that ran and failed.
- A parser that gives the page back unread, or an error whose text has the word of success in it: not a pass.
- Tests that depend on an earlier one of the same file, since each runs on a page of its own.
- Suites or adapters changed after a result was saved: refused by the hash, not shown as if new.
- A test that passes one time and fails the next (time, order of `pairs`): found by two runs.

---

### Task 1: Suites to cases

**Interfaces:** Produces

```python
Suite = collections.namedtuple("Suite", "name url sha256 root files")
def suites(cache) -> dict            # downloads what is missing, checks the SHA-256, else common.Refused
def cases(suite, texts, driver) -> list   # {"id": "official/scribunto/TextLibrary/12", "text", "pages", "site", "items"?}
def passed(answer, token) -> bool
```

The pins agree with those of `SuiteFiles.scala`; a test compares the two files.

- [ ] **Step 1: tests** with a made-up suite of three tests: one case for each, with stable ids; the number of tests comes from running `count`, not from a regular expression; a changed archive is refused; ParserFunctions' `!! article`, `!! test`, `!! wikitext` and `!! options` are read, and an unknown section is refused.
- [ ] **Step 2: tests of `passed`:** the driver answers with a token that is made of the case's id and stands nowhere in the page's text; the page given back, a message with the token inside an error, and an empty answer do not pass.
- [ ] **Step 3:** see them fail; implement. The driver starts from the one in `ScribuntoSuiteSpec`, without what is about mediawiki4s. It answers one of: the token, `failed`, `did not load`.
- [ ] **Step 4:** `python3 -I -m unittest discover parser-features/tests` passes. Commit.

### Task 2: The judge

- [ ] **Step 1:** `Truth.php` gets the items as Wikibase's own set-up helper has them, from `wikibase-items.json`, and the site of `site.json`. `WikibaseSuiteSpec` reads the same JSON and still passes.
- [ ] **Step 2:** `scripts/wikitext-truth.sh official {cases} {out}` runs all cases twice in fresh processes. Tests with another state the second time are left out and listed.
- [ ] **Step 3:** look at each test that MediaWiki fails, and write the reason in the results file: what the container lacks is mended in the container; what its LuaSandbox lacks stays out. Expected: about 22 of Scribunto, none of Wikibase. **If over 10 % of a suite are out, stop and find the driver's fault.**
- [ ] **Step 4:** for ParserFunctions the page's HTML must be what the test expects; then the expanded text by `expandtemplates` is what a parser is compared with.
- [ ] **Step 5:** the cuts in Lua's files, each tried without it (decision 4). Commit the states.

### Task 3: mediawiki4s and the others

- [ ] **Step 1: tests in `test_run.py`** with the made-up adapter: a suite that did not load, an adapter's own failure, a case over the time, a parser without Lua, which is asked one case a suite.
- [ ] **Step 2:** see them fail; implement `run.py --official`.
- [ ] **Step 3:** `sbt "wikitextTools/run official parser-features {cases}"`; `OurAnswersSpec` fails when a state changes. The failures are those of `suites/scribunto.tsv` and `wikibase.tsv` without the ones that the judge fails too; any other difference is explained by the driver or mended there.
- [ ] **Step 4:** run the four others. For each suite with under 50 % read ten failures by hand and tell whose fault they are: a site, message, item or page that our adapter did not give is mended, and the suite run again. This is the step that makes the numbers fair.
- [ ] **Step 5:** run everything a second time; the states are the same. Commit.

### Task 4: The page

**Interfaces:** `overview.tsv` gets a column `suites`; `official.share(states) -> (passed, of, left_out, not_loaded)`.

- [ ] **Step 1: tests:** "tests 93 %"; "over 99 %" and "under 1 %" as `summary.percent` has it; fewer than 10 as "7 of 9 tests"; a row with a suite but without a result for a parser is "not measured"; the first table's word goes by the tests where a row has them; the parsers in the order of decision 6; a changed hash is refused.
- [ ] **Step 2:** see them fail; implement. Below the rows a small table: suite, its address, tests, left out and why, and for each parser passed, failed, not loaded.
- [ ] **Step 3:** the guide above the first table gets shorter, not longer: what "tests n %" means, the advantage that stays, and where the own cases are.
- [ ] **Step 4:** a reader who does not know this work answers: how much of Scribunto does Bliki have; who wrote these tests; why has Sweble no percentage.
- [ ] **Step 5:** all checks: unit tests, `make.py --check`, `names.py --check`, the tests of `wikitextTools` and `wikitextWikidata`, scalafmt, scalafix, private strings. Commit.

## Not in this plan

The parser tests that compare HTML (MediaWiki, Cite, Kartographer: 1,755 pages) are step 3. Mending what mediawiki4s fails is separate work, and a test is never left out for it.
