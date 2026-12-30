# A Shorter CLAUDE.md of the Metrics Bot Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `bots/metrics/CLAUDE.md` goes from 29,250 bytes to at most 14,000 and `bots/metrics/ui/CLAUDE.md` from 13,089 to at most 6,000, both with headings, and no fact is lost.

**Architecture:** The way that `api/core` was shortened (#216). Each sentence is looked up in the code and in the bot's own documents. One that is said there already goes; one that belongs to a class and is said nowhere else moves to its scaladoc; a rule, a reason, a trap or how parts fit together stays, in fewer words. A table with a line for each sentence shows which happened. What is about the page alone goes to `bots/metrics/web/README.md`, which has most of it.

**Tech Stack:** Markdown, scaladoc, comments in TypeScript; the spec `DocumentsSpec`; Python 3 for the table.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md), its second stage ("The text gets shorter")

## What was measured

On 2026-12-30 the script of #216 compared each sentence with the comments of `bots/metrics` (and of `api/cache` or `bots/ui`) by their rare words:

| File | Sentences | Score under 0.5 | 0.5 to 0.65 | More |
|---|---|---|---|---|
| `bots/metrics/CLAUDE.md` | 132 | 53 | 39 | 40 |
| `bots/metrics/ui/CLAUDE.md` | 60 | 39 | 9 | 12 |

The scores are lower than those of `api/core`. In part that is the script: a sentence here is long and is about several classes, while it looks for one comment, and it reads no TypeScript and no Markdown. Some traps were then looked up by hand. In the scaladoc are: when `CachedReads.Versions` and `KeptEdits.Format` get a new number, that a tunnel without an account refuses the run and an account alone is no sign of Toolforge (`ReplicaChoice`), the order of the locks (`RunControl`), one pass at a time (`Engine`, `Progress`), that a finding accuses somebody's report (`Findings`), that the accounts of a payment are only compared (`Expenses`), that a changing request must be JSON (`Handlers`). Not found in one place: that nothing of the budget is in another answer, a log line or a refusal. So more has to stay or move here than in `api/core`, and each sentence is read.

The page's part (4,196 bytes of `ui/CLAUDE.md`) is mostly in `bots/metrics/web/README.md` already, under "How it is kept".

## Global Constraints

- A sentence leaves only when somebody read the text that says it. Its line in the table names the file and the line. That text is a comment beside the code, or, for what a person sees of the bot, its `README.md`, `DECISIONS.md` or `web/README.md`; a design under `docs/superpowers` alone is not enough, since it is dated.
- Of code, only comments change. No signature, no test but the size table of `DocumentsSpec`.
- The entry `"bots/metrics/CLAUDE.md"` leaves `Limits`, so the default of 20,000 bytes holds.
- `bots/metrics/README.md`, the operator's guide, is not shortened here. A sentence is added to it only for what an operator needs and it lacks.
- The files are read before a change in their folder, so a rule about the page's server stays in `ui/CLAUDE.md` and is not repeated in the bot's.
- One pull request; merged only on the owner's word. No names of people, no local paths in the repository.
- Working files go in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-docs-per-folder/` (else `~/.cache/…`).

## Review Focus

- A promise about people's names made weaker or lost: what names accounts (`local/` and the listed requests), that a refusal, an event and a note name none, that nothing of the budget leaves its own answers, what is sent to Google. These sentences are copied, not reworded.
- A sentence called "said" whose reason, number or exception is not there. The reviewer opens at least 50 lines of the table, all `said` with a score under 0.5 among them.
- A rule that makes a wrong figure when it is forgotten (what is not added up, `None` and never 0, never a silent change of source, a part never added to its whole) that is now only in a scaladoc. Task 2, step 3 lists those that stay.
- A new comment that says something the code does not do. Read the code beside each sentence that moves.
- A sentence of the page that now is in no document of its folder, since the script does not read TypeScript.

---

### Task 1: The table

**Files:** `examples/src/test/scala/ua/org/wikimedia/mediawiki4s/examples/DocumentsSpec.scala`

**Interfaces:**
- Produces: `metrics-sentences.tsv` and `metrics-ui-sentences.tsv` in the working folder, a line for each sentence: number, line, score, nearest comment, `fate` (`stays`, `said`, `moves`, `drops`), `where`, sentence. They are written by `fates.py` from a hand-kept table of fates that names each place by a text of it, so that a line number is looked up when the table is made.

- [ ] **Step 1: Take the limit away and see it fail**

Remove `"bots/metrics/CLAUDE.md" -> 30_000` from `Limits`; the comment above it no longer speaks of a folder's entry.

Run: `sbt "examples/testOnly *DocumentsSpec"`
Expected: `bots/metrics/CLAUDE.md has 29250 bytes, more than 20000: move or shorten, …`.

- [ ] **Step 2: Make `fates.py` take the file**

It is written for `api/core/CLAUDE.md`: the document, its coverage file, the hand-kept table and the output become arguments, and a place may be a `.ts`, `.vue` or `.md` file.
Expected: 132 and 60 lines, all `stays`.

- [ ] **Step 3: Fill in the fates while tasks 2 and 3 are written**

For `said`, open the text and read it against the sentence: when it lacks the reason, an exception or a number, the fate is `moves`, with what is missing. `drops` is for a sentence that only lists names which the code shows or says what a signature says.
Expected at the end: every `said` and `moves` has a place that is found, every `drops` a reason.

---

### Task 2: The engine

**Files:**
- Modify: `bots/metrics/CLAUDE.md`, scaladoc under `bots/metrics/core/src/main/scala/` and `bots/metrics/cli/src/main/scala/`

- [ ] **Step 1: Move what is said nowhere else**

Each `moves` goes into the scaladoc of its class, with the code beside it.

Run: `sbt botsMetrics/Test/compile botsMetricsCli/Test/compile`
Expected: success, no warning.

- [ ] **Step 2: Write the file anew, with headings**

| Heading | Now | Aim | What stays |
|---|---|---|---|
| (opening) | 1,236 | 700 | the three projects and what each is for; it only reads; only Wikimedia hosts; the links to the README, `DECISIONS.md` and the designs |
| The input files | 914 | 500 | one way to write a name (`AccountName.normal`); user pages of other languages are asked before anything is counted; every input is read before any wiki is asked |
| What a wiki is asked, and what is kept | 1,077 | 1,000 | the layers in their order, from `HistoryReads` through `CachedReads` and `ReplicaReads` to `LiveReads`; `gather` and `collect`; when a number of `CachedReads.Versions` is raised; the age of an answer |
| The edit history files | 2,169 | 1,300 | one version a run; one pass over a wiki's files into an `EditIndex` that keeps only `Wanted`; `KeptEdits` and `Format`; what is read from the wikis alone; a file that cannot be read refuses the run |
| The replicas | 1,758 | 900 | when they are read; what stays with the wiki and why; their age; refusal instead of another source |
| Rows with rules of their own | 4,391 | 1,900 | `year` and its three values, named editors, `proofread`, `wlx`, `hashtag` and `sources`: for each what is counted, what is never added up and what is not known |
| From activities to the year | 1,722 | 1,000 | `Rules` and `Year` are pure; an unknown figure is `None`; `ProgrammeRow` and `inAll`; targets of their own year, and another's only when chosen |
| Who still edits | 2,130 | 900 | which cohorts, the windows, from the files where they cover a window and else live; a small group is neither asked about nor shown |
| A run | 3,891 | 1,500 | the order: typed activities first, then the groups that share a wiki at once; one pass at a time; the order in which groups end changes no byte; `RunEvent`s and which have no line; no name in an event |
| What a person does during a run | 2,429 | 1,100 | `RunControl` is the page's alone; a `RunUnit`, never the id alone; which thread is interrupted; the order of the locks; a held report; `Bounds` and `Mark.Waiting`; what happens to `differences.tsv` |
| The published report | 3,372 | 1,100 | read by no count; told, never guessed; one form or none; the three files and what each keeps; a check that is silent when it is not certain; what goes to which host |
| The budget | 4,057 | 1,400 | pure and for the page alone; a line is known by its `LineKey`, never by its number; whose sum fills which column; never added over funds; `None`, never 0; when payments are joined; an account is only compared |

The numbers of "Now" are those of the text as it stands, in its order; a sentence may go to another heading.

- [ ] **Step 3: Keep the rules**

These stay in so many words, whatever a scaladoc says: only `local/` names accounts; never a silent change of source; what is not certain is told, never guessed; a figure that is not known is `None`, never 0; added sources and pages validated are never added up, and people only by the method that a figure names (the sum, the affiliate's, the exact count); the numbers of a contest's page are never added up by region; a new form or meaning of what is kept takes a new number; no count reads the published report or the budget; Google is never sent the operator's contact.

- [ ] **Step 4: Check and commit**

Run: `sbt scalafmtAll "examples/testOnly *DocumentsSpec"`; `wc -c bots/metrics/CLAUDE.md`
Expected: all pass; at most 14,000 bytes. If it is more, the next to go are sentences whose fate is `said`, never a rule of step 3.

Commit: `The metrics bot: how it works, in the words the scaladoc lacks`.

---

### Task 3: The page

**Files:**
- Modify: `bots/metrics/ui/CLAUDE.md`, `bots/metrics/web/CLAUDE.md`, `bots/metrics/web/README.md`, scaladoc under `bots/metrics/ui/src/main/scala/`

- [ ] **Step 1: The page's own part**

Compare each sentence from "The page itself is the npm project" on with `web/README.md`, "How it is kept". What it lacks is added there, at the entry it belongs to; known already: `groupsOf` (`src/parts/groups.ts`) gives the directions, sections and programmes to all lists, `useCheck` and `useRecount` are shared by all screens, `useProject` keeps the year of each screen, and `useLive` asks only when the number of the live report changes. `web/CLAUDE.md` says to read `web/README.md` before a change and names `ui/CLAUDE.md` for the server.

- [ ] **Step 2: The server's part, with headings**

| Heading | Now | Aim | What stays |
|---|---|---|---|
| (opening) | 1,278 | 800 | what serves what; a changing request must be `application/json`; the list of the requests that name accounts, word for word |
| The project's folder | 965 | 700 | `ProjectFolder` alone knows where files are; what is no part of the `Fingerprint`; a decision is saved only on the version that the page read |
| The one count | 1,060 | 700 | `stop` and the report exclude one another; the workspace's lock is never held when a `RunControl` is called; `LiveCount` never at a request |
| The time that is left | 2,021 | 800 | the percentage never falls and is 100 only once the report is written; no estimate without support; when the times of a count are kept. The rules of the reckoning are in `RunReckoning` and `RunProgress` |
| The published report | 777 | 500 | one reading at a time; when it waits for `keep`; the order in which its files are written, and why |
| The budget | 2,241 | 1,400 | the paragraph in bold, word for word; what may name a payment; no file of accounts is offered as a table; rows in memory alone; `HeldWrite` and `OneReading` |
| How it is built | 551 | 500 | `dist/`, `metricsPage`, what needs Node; the two commands |

The list of the budget's requests goes when `BudgetRequests` and the design's table have it; else it moves to the scaladoc of `BudgetRequests`.

- [ ] **Step 3: Check and commit**

Run: `sbt scalafmtAll botsMetricsUi/Test/compile "examples/testOnly *DocumentsSpec"`; `wc -c bots/metrics/ui/CLAUDE.md`
Expected: all pass; at most 6,000 bytes.

Commit: `The metrics bot's page: what its server must keep, shorter`.

---

### Task 4: The whole, and the pull request

- [ ] **Step 1: See that only comments changed**

`only-comments.py` of the working folder.
Expected: `same` for every `.scala` file but `DocumentsSpec`, whose one difference is the entry. The same by eye for a `.ts` or `.vue` file, if one changed.

- [ ] **Step 2: Run the checks**

In one call, side by side: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all botsMetrics/test botsMetricsCli/test botsMetricsUi/test examples/test"` and, in `bots/metrics/web`, `npm ci --ignore-scripts && npm run check && npm test`.
Expected: all pass.

- [ ] **Step 3: Try the files**

Two fresh agents that may read the repository but not `docs/superpowers` or its history; each writes only the steps, the files and the rules to keep:

1. "Add a kind of row `quiz` to the register: its page on a wiki lists who took part, and only their number counts." It must name: `Register` and its README section, `gather` and `collect`, a kind of kept answer with a number in `CachedReads.Versions` and its form in `CachedReadsSpec`, both `LiveReads` and `ReplicaReads`, how the year's three ways of counting people take a number without names, `None` for a page that does not read, no name outside `local/`, the figure in `ReportData`, the text in `en`, `uk` and `qqq`.
2. "Show on the budget's page who approved a payment." It must name: the rows are kept in memory alone, which one answer may name people of payments, that nothing of it goes in a log line, a refusal, an address or the browser's storage, `types.ts` with its sample, the texts in three files.

Expected: nothing of these is missing. What is missing goes back into the files, also when the old text lacked it.

- [ ] **Step 4: Review, then the pull request**

A fresh reviewer gets both tables, the old files and the Review Focus. After its findings: push, open "A shorter CLAUDE.md for the metrics bot" with the sizes, the number of sentences by fate, all `moves` and `drops` and the whole tables folded in `<details>`, follow the checks, answer the threads, and wait for the owner's word to merge.
