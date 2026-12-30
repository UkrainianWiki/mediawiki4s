# Parsers at a Glance, Step 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `docs/parser-features.md` opens with a table of ten groups and their rows that says for each parser whether it does the thing, each cell from a run or from an address.

**Architecture:** `overview.tsv` gives each row its names and its probes. `overview.py` makes the cells from the states that `make.py` has already, from the results of new small cases ("probes") and from what a parser's documentation says (`says` in `parser.json`). The adapters that make HTML learn to answer with it.

**Tech Stack:** Python 3.9+ standard library; the adapters' Java and JavaScript; Docker; `wikitextTools` for our answers. No new dependency.

**Spec:** [the design](../specs/2026-12-30-parser-overview-design.md), its step 1. One pull request.

## Global Constraints

- A cell comes from a run or has an address. A cell with neither is **unknown**, never "no".
- The states are the design's: yes, partly, no, says yes, says no, not its aim, unknown. A run counts before what documentation says.
- No percentage in the new table yet: those of official tests and real pages are steps 2 to 5. No score of a group or a parser.
- MediaWiki decides what a probe's answer is. An adapter never repairs an answer; a failure of an adapter is "unknown", with the reason in the JSON.
- Made-up cases only. Parsers run in containers without network, as `run.py` does today.
- `python3 -I`, tests first, `make.py --check` in CI stays offline and fast.

## Decided here, for the owner to look at

1. **A probe of HTML is lenient.** It passes when a reader sees the same text and the elements that the probe names are there (`table tr td`). Classes, ids and spaces do not count: "whether" is asked, and "how well" comes with the official tests.
2. **HTML of the others is run now, trees later.** Sweble, wikiparser-node and Bliki have adapters that need little to give HTML. Trees and editing need new ones (step 4), so until then these cells are "says".
3. **The sums of our own cases move down.** "Cases right, by area" and its like stay in the section "Other parsers" and are no longer the first percentages that one meets.
4. **Tags that our MediaWiki image lacks** (`<score>`, `<timeline>`, `<pages>`) have no judge. MediaWiki's columns then say "says yes" with the extension's page; ours says "no", since we ourselves tell that we lack them.

## Files

| | |
| --- | --- |
| Create `parser-features/overview.tsv` | the rows, by hand |
| Create `parser-features/overview.py`, `tests/test_overview.py` | cells and table |
| Create `parser-features/cases/probes.jsonl`, `answers/probes-1.47.jsonl`, `answers/ours-probes.jsonl` | probes with MediaWiki's answers and ours |
| Modify `parser-features/make.py`, `run.py`, `parsers/*/parser.json`, `parsers/README.md`, `README.md` | |
| Modify the adapters of Sweble, Bliki and wikiparser-node | `"want": "html"` |
| Modify `wikitext/tools/…/OurAnswers.scala`, `OurAnswersSpec.scala` | our answers to the probes |

## Review Focus

- A name that a new wiki brings and that no row takes: `make.py` stops and names it.
- A parser with a result for the names but none for the probes, or with an older one: its cells are "unknown" or refused, not wrong.
- A parser that leaves the markup of a probe as it stands, whose text then holds the words that are looked for: no "yes".
- A cell where a run says no and the documentation says yes: "no", and the JSON has both.
- A `says` without an address, for a row that is not there, or twice for one row: refused.

---

### Task 1: The rows

**Files:** Create `overview.tsv`, `overview.py`, `tests/test_overview.py`.

**Interfaces:** Produces

```python
Row = collections.namedtuple("Row", "group name names probes")   # names: {(kind, name)}, probes: a prefix or ""
def rows_of(path, names) -> list[Row]        # raises common.Refused
def of_names(states) -> str                  # "yes", "partly", "no" or "unknown" from the states of the row's names
```

`overview.tsv` has the columns `group`, `row`, `names`, `probes`. In `names` stand entries with commas: `tag:ref`, `call:#if`, `area:Dates and times` (all names of an area of the page), `only:Wikisources` (those that no wiki of another project has).

- [ ] **Step 1: tests.** `rows_of` reads each form of an entry; `only:Wikisources` gives `pages`, `pagelist`, `pagequality` and `expectwithoutscans`; refused, with the name or the line in the text: a name that is not in `names.json`, one that two rows of the groups 3 to 8 take, one that no row takes, an unknown kind or area, a row twice. A name of group 9 may stand in another group too.
- [ ] **Step 2: tests of `of_names`:** all "yes" is "yes"; "yes" beside "no, says so" is "partly"; all "no" or "no, says so" is "no"; "not measured" is left out, and nothing else is "unknown"; "only 0 or nothing" never makes a "yes".
- [ ] **Step 3:** see them fail; implement; write the file with the rows of the design. What fits none (`<templatedata>`, `<inputbox>`, `#babel`) goes to the row "Others" of group 7, so that it is seen.
- [ ] **Step 4:** `python3 -I -m unittest discover parser-features/tests` passes. Commit.

### Task 2: The probes and MediaWiki's answers

**Files:** Create `cases/probes.jsonl`, `answers/probes-1.47.jsonl`. Modify `run.py` (`case_sets`), `make.py` (`check`).

**Interfaces:** A probe is a case as those of `names.jsonl` without `kind` and `name`, with `"id": "probe/{row}-{n}"`, `"as": "text"` or `"html"`, and for `html` `"elements": ["table tr td"]`, each a path from outside to inside. `language` is `uk` unless given.

- [ ] **Step 1: the probes,** one to three for a row:

| Row | Probes |
| --- | --- |
| expanded text; HTML | a template with a named and a numbered parameter; the same as HTML with a bold word |
| text and headings | a heading of each of two levels, bold and italic, two paragraphs |
| links | to a page with other words, to a web address with words, to a category (not seen in the text) |
| lists and tables | a list in a list, a table of two rows with a heading |
| pictures and galleries | a thumbnail with a caption, a gallery of two (the facts of the made-up file as in `files` of `names.jsonl`) |
| numbers, dates, plurals | one text each in `uk`, `en`, `de`, `ar`, `tr` |
| from right to left | a page of an Arabic wiki with a `dir` that must be there |
| variants of a script | `-{sr-ec:а;sr-el:a}-` on a Serbian wiki |
| a wiki's own names and messages | the Ukrainian word for the template namespace, a localised word for `#if`, `{{int:}}` of a changed message |

- [ ] **Step 2:** `scripts/wikitext-truth.sh names` and `parsers` write MediaWiki's answers, text and HTML, classic and Parsoid. Look at each by eye: a probe whose answer could be right by leaving the source as it is (`{{…}}` or `{|` still in it) is made otherwise.
- [ ] **Step 3: tests in `test_make.py`:** answers of other probes than those that are there are refused; a probe whose own source would pass is refused. See them fail; implement. Commit.

### Task 3: Our answers

**Files:** Modify `OurAnswers.scala`, `OurAnswersSpec.scala`. Create `answers/ours-probes.jsonl`.

**Interfaces:** The line of a probe is that of the other cases, with `text` or `html` whole and `problems`. Beside them `probe/tree-1`, `probe/edit-1` to `-3` and `probe/edit-same`, which ask `Wikitext.parse`: the names and values of a call, `set` of a value, a new parameter, `remove`, and the text after an edit but for the changed place. What they must give is written in the case (`"expect"`), since MediaWiki edits nothing.

- [ ] **Step 1:** the spec for the five; see it fail; implement; `sbt "wikitextTools/run answers parser-features"` writes the file.
- [ ] **Step 2:** `OurAnswersSpec` fails when a change of a module changes an answer, as for the names. Commit.

### Task 4: HTML from the other parsers

**Files:** Modify the adapters and `parser.json` of Sweble, Bliki and wikiparser-node, `run.py`, `parsers/README.md`. Results: `results/{name}-{version}.tsv` anew.

**Interfaces:** The question has `"want": "html"`, the answer `html` in the place of `text`. An adapter that cannot says `{"id": …, "cannot": "html"}`, which is the state `cannot`: no run, so documentation may speak.

```python
def shows(expected, html, elements) -> bool   # in overview.py, over shown.Shown
```

- [ ] **Step 1: tests of `shows`:** the same text with other classes passes; a missing `td`, a missing word, markup left in the text (`'''`, `[[`) and an empty answer do not; spaces do not count; HTML cut in the middle is read without an error.
- [ ] **Step 2: tests in `test_run.py`** with the made-up adapter that is there: `want`, `cannot`, an answer without `html`.
- [ ] **Step 3:** see them fail; implement. Each adapter uses the parser's own way to HTML with its defaults: Sweble's `HtmlRenderer`, Bliki's `render`, `toHtml` of wikiparser-node. wikitextprocessor answers `cannot`, since its `to_html` leaves the markup by its own comment.
- [ ] **Step 4:** run all four parsers, all cases: the answers to the old ones must be the same as before. Commit.

### Task 5: What documentation says

**Files:** Modify the `parser.json` of each parser, `overview.py`, its test. Create `parsers/mediawiki.json` with the same for classic and Parsoid.

**Interfaces:** `"says": [{"row": "a dump", "answer": "yes", "url": "https://…"}]`; `not_aim` may name a row of the overview.

- [ ] **Step 1: tests** of the refusals in the Review Focus, and of the order run, not its aim, says, unknown.
- [ ] **Step 2:** see them fail; implement.
- [ ] **Step 3:** read each parser's README, manual and, where these are silent, source at the pinned version, for the rows without a run: plain text, tree, editing, a live wiki, a dump, without a network, an API like MediaWiki's, tags of extensions. An address leads to a file at the commit, not to a page that changes. What nobody says stays "unknown". For ours the address is that of the module or its `DECISIONS.md`.
- [ ] **Step 4:** a second reading of every entry by somebody who did not write it. Commit.

### Task 6: The table on the page

**Files:** Modify `overview.py`, `make.py`, `summary.py`, `README.md`; `docs/parser-features.md` and `.json` made again.

**Interfaces:** `overview.section(rows, parsers) -> list[str]`; in the JSON a key `overview` with, for each row and parser, the state, what it comes from (`run`, `says`, `not_aim`), the cases or names behind it, and the address.

- [ ] **Step 1: tests:** a group is a `<details>` whose line has its rows' states for each parser in short ("Lua: ours yes 1, partly 1"); a cell from a run links to its part of the page, one that "says" to its address; the row of Wiktionary says that it has no names of its own and waits for real pages; the columns are classic, Parsoid, ours, then the others by name.
- [ ] **Step 2:** see them fail; implement. The section "At a glance" stands right after the title, with five lines on how to read it; the page's first table of states goes under "All names".
- [ ] **Step 3:** look at the page on GitHub in the pull request's branch, on a wide and a narrow window: the table must be readable without scrolling sideways with seven columns. If not, the states become signs with a legend, and the words stay for readers with a screen reader.
- [ ] **Step 4:** give the page to a fresh reader (an agent that knows nothing of this work) with three questions: which parsers make HTML of a table, which run Lua, what is not known about Bliki. A wrong answer is a fault of the page.
- [ ] **Step 5:** `make.py --check`, the unit tests, `sbt wikitextTools/test`, private strings. Commit.

## Not in this plan

Official tests, real pages, trees of other parsers, XOWA and the editing libraries: steps 2 to 5 of the design, each with a plan of its own.
