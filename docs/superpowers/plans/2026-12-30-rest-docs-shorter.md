# Shorter CLAUDE.md Files of the Rest Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The 27 `CLAUDE.md` files that no step has shortened yet go from 78 KB to about 48 KB, in sections or lists instead of one paragraph each, and no fact is lost. With this the second stage of the design is done.

**Architecture:** As for [the dumps](2026-12-30-dumps-docs-shorter.md): each sentence is looked up, and stays, is said elsewhere, moves or is dropped, with a line in a table for each. Three pull requests, one after another: the API modules; `model`, `database`, `tables`, the bots and the apps; `wikitext`. The last waits for the open branches that change its files.

**Tech Stack:** Markdown, scaladoc; the spec `DocumentsSpec`; Python 3 for the tables.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md), its second stage ("The text gets shorter")

## What was measured

On 2026-12-30, at `370ccd83f`. The aims are aims and no limits: an exact exception goes before a size (the dumps ended 1,000 bytes over theirs for that reason), and the pull request tells the difference.

| Pull request 1 | Bytes | Aim | Pull request 2 | Bytes | Aim | Pull request 3 | Bytes | Aim |
|---|---|---|---|---|---|---|---|---|
| `api/apidocs` | 10,628 | 4,500 | `database` | 6,645 | 3,300 | `wikitext/html` | 3,475 | 2,300 |
| `api/cli` | 6,178 | 3,000 | `bots` | 6,269 | 3,500 | `wikitext/core` | 3,461 | 2,200 |
| `api/ext-wikimedia` | 4,314 | 2,200 | `model` | 5,590 | 2,800 | `wikitext/lua` | 2,642 | 1,900 |
| `api/ext-wikibase` | 1,971 | 1,200 | `bots/topics` | 4,087 | 2,400 | `wikitext/expand` | 2,344 | 1,800 |
| `api/ext-wikisource` | 1,914 | 1,200 | `tables` | 2,894 | 1,600 | `wikitext/api` | 1,877 | 1,500 |
| `api` | 1,788 | 1,400 | `apps/popular-desktop` | 1,423 | 1,300 | `wikitext` | 1,748 | 1,400 |
| `api/cache` | 1,608 | 1,000 | `bots/oversight` | 1,107 | 1,600 | `wikitext/wikidata` | 1,387 | 1,200 |
| `api/integrations` | 1,125 | 1,100 | `apps/monument-lists` | 873 | as it is | `tools`, `server`, `language-names` | 2,395 | 2,350 |
| **together** | 29,526 | 15,600 | `bots/metrics/web` is as it is | 28,888 | 17,373 | **together** | 19,329 | 14,650 |

- In the API modules about two sentences of three have a comment that says much the same; in `model`, `tables` and `bots` fewer than half. There more will move into scaladoc, and the aims are less sure.
- **Outdated or misplaced already, found while measuring:**
  - `model/CLAUDE.md` says that every title of the bots has a title type. Those of the topics tool are `String`s with underscores (`Rulebook`).
  - `docs/compatibility.md` ends its part on titles with "The generated setters of title parameters still take a `String`". Since #94 they take the title types, but for a title on another wiki (`iwtitle`), which stays a `String`.
  - The section "Tests" of `bots/CLAUDE.md` is about the oversight bot alone and goes to `bots/oversight/CLAUDE.md`, which grows by it.
  - `database/CLAUDE.md` refers to a section "Testing" that is called "Tests" now.
- **Open branches that change these files:** `wikitext-small-gaps` (#224), `wikitext-tables`, `wikitext-script-conversion`, and more wikitext plans are approved. None changes a file of the first two pull requests.
- What a new module needs is written nowhere: a trial for the dumps had to find `build.sbt`'s lists, `docs/compatibility.md`, `docs/releasing.md` and `smoke/` by searching.

The scripts give hints and prove nothing: whoever fills in the tables opens the place.

## Global Constraints

- A sentence leaves only when somebody read the place that says it, in a comment or a living document, with its reasons, exceptions and numbers. Its line in the table names the file and the line. A design, a plan or a research note is no such place.
- A rule that is said for a whole group is checked against each of its modules, and against each caller. The exceptions are named.
- Of code, only comments change. No signature, no test, no `.tsv`, no snapshot and no generated file.
- The READMEs change only where they lack a fact that a user needs. A known gap goes to the `DECISIONS.md` of its module.
- Safety rules stay in so many words (task 1, 2 and 3 list them).
- Each pull request is merged only on the owner's word. No names of people, no local paths in the repository.
- Working files go in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-docs-per-folder/` (else `~/.cache/…`).

## Review Focus

- A secret that a reader would let through: which values `Snippet`, `mwx` and `Redact` hide, and the few that they show. A shorter list that leaves out a case or an exception.
- A sentence that lets an agent run what only a person may: the specs tagged `Replica`, a real credential store, a write to a wiki.
- What "never fails", "never thrown" and "never loses" exclude: the wikitext modules fail by what their source throws; an outcome that is not known.
- Who alone writes a recorded file (a script, `sbt generateModules`): each such name stays, since an edit by hand would be overwritten or would hide a difference.
- An old form that is still read (`query-continue`, the answers of REL1_43): a reader who takes it for dead code would remove it.

---

### Task 1: The API modules (pull request 1)

**Files:**
- Modify: `api/CLAUDE.md`, `api/{apidocs,cli,cache,integrations,ext-wikimedia,ext-wikibase,ext-wikisource}/CLAUDE.md`; comments in `api/*/src/main` and `api/apidocs/gen/src/main`, as the tables say

**Interfaces:**
- Produces: `rest-{name}-sentences.tsv` in the working folder for each file: number, score, nearest comment, `fate`, `where`, sentence
- Consumes: `api/core/CLAUDE.md` for what holds for all bindings; the packs link it and do not repeat it

- [ ] **Step 1: Fill in the tables**

Expected: no line without a fate; `fates3.py {file} rest-{name} 370ccd83f {folder}` finds every place.

- [ ] **Step 2: Write the files anew**

| File | Sections | What stays in so many words |
|---|---|---|
| `apidocs` | The docs resource; Snippets, raw and typed; Queries and `Layout`; `Explain`; The examples (`gen`) | secrets are redacted by default and only `WriteExamples` keeps them; an unknown name in the resource fails the read; no dependency on `codegen`; `TypedBindings` is kept by hand, and what a new typed binding needs there; what a typed snippet may add to a request; the tables that a spec keeps (`Unreproducible`, `Invalid`, `Unexercised`, `RawOnly`); what is not promised |
| `cli` | The layer `cli`; `mwx`: words and parameters; Reads and resuming; Writes; Secrets; Tests | a write is a dry run without `--confirm`; a secret comes only from `MWX_{NAME}`; no login and no secret over plain http but to this computer; what `Redact` hides and its two exceptions; `--resume` of another read is refused; `mwx` is the exception to the rule on bindings; facts are the recorded ones |
| `ext-*` | The bindings, a line or a row each; Traps; Tests | a refused global lock may have been applied in part, so the account is read again; `reason` must be set; a cut list is an error and never whole; `ModuleUnavailable`; what differs in REL1_43; what the wiki leaves out untold |
| `api` | The modules; Why `core` compiles `testkit`'s sources; The packs | the cycle that sbt rejects |
| `cache` | What may be kept; The files | which requests are never kept, all of them |
| `integrations` | as it is, the general part first | `{*, given}` |

- [ ] **Step 3: What moves**

Each `moves` goes to the scaladoc of the class it is about, with the code read beside it. Where the code says otherwise than the old sentence, the code is right, and the table's line says so. A public class's scaladoc is written for its users.

Run: `sbt scalafmtAll "all api/Test/compile examples/test"`
Expected: success. Commit: `api: shorter CLAUDE.md files, in sections`.

- [ ] **Step 4: Checks, trials and review, side by side**

- `only-comments.py` says `same` for each changed `.scala` file.
- `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all api/test examples/test"` passes.
- A fresh agent plans, from the repository without `docs/superpowers` and its history: "Add a typed binding for `list=globalgroups` to the Wikimedia pack." It names `api/core/CLAUDE.md`'s steps, `BindingSupport`, `ModuleUnavailable`, the oracle, that generated files are not edited, and `limit=max`.
- A fresh agent plans: "`mwx` should write what it prints to a file with `--log`." It names `Redact`, the trace's bodies, `Io`, that secrets come only from the environment, and `MwxReadmeSpec`.
- One fresh reviewer gets the tables, the old files and the Review Focus. It opens every `said` with a score under 0.5, compares every `stays` with the new text, and checks every claim of the new files against the code.

- [ ] **Step 5: The pull request**

After the findings: merge `origin/main`, push, open "Shorter CLAUDE.md files for the API modules" with the sizes, the fates, the `moves` and `drops`, and the tables folded in `<details>`; follow the build to its end, answer the threads, and wait for the owner's word.

---

### Task 2: model, database, tables, bots and apps (pull request 2)

**Files:**
- Modify: `model/CLAUDE.md`, `database/CLAUDE.md`, `tables/CLAUDE.md`, `bots/CLAUDE.md`, `bots/{topics,oversight}/CLAUDE.md`, `apps/popular-desktop/CLAUDE.md`; `CONTRIBUTING.md` (the list of step 3); `docs/compatibility.md` where it is wrong; comments, as the tables say

**Interfaces:**
- Produces: the tables, as in task 1

- [ ] **Step 1: Tables and files**, as steps 1 to 3 of task 1

| File | Sections | What stays in so many words |
|---|---|---|
| `model` | What it may depend on; Ids; Titles; Users; Records | no library, JSON included, and why; `==` only within a kind, by a `CanEqual` given and without `strictEquality`; `Namespace` has no `IdNumber`; each type reads `_` as a space and folds nothing else; what `UserTarget.parse` cannot tell; names that equal a binding's |
| `database` | How a host is reached; `Rows` and connections; Lookups and what they do not show; Errors; `ToolsDb`; Tests | `ReplicaLiveSpec` is run by a person, never by an agent or CI; an error names no value, account or SQL, and the driver's own logging does unless it is turned off; a value is only ever bound; a dead network without `within`; what is missing without a sign (deleted versions, moved pages) |
| `tables` | The core; The formats and what each escapes; Reading; Who uses them | escaping in `WikiTable`, `HtmlTable` and `neutraliseFormulas` |
| `bots` | What a bot is built of; Texts; The server of a page; The sign-in | nothing published depends on them; direct style; a Wikimedia host without a contact is refused; `Shown` and `SafeError`; a platform thread for each request, and why; the token, the host and the body's limit; the sign-in refreshes and keeps its token only through its `Keeper` |
| `bots/topics` | The rulebook; Rules; Decisions; What is kept; The commands | writes to no wiki; `prepare` alone uses the network; the order of files never matters; certain and undecided are never mixed; a run is never replaced by another |
| `bots/oversight` | as it is, and the tests from `bots/CLAUDE.md` | nothing but masked text reaches the terminal |
| `apps/popular-desktop` | The parts; What a page cannot reach; Checks and CI | the sign-in is never in a file and never printed; no capability; start the workflow `Native` by hand |

- [ ] **Step 2: The two wrong statements**

Correct `model/CLAUDE.md` by the topics tool's code, and `docs/compatibility.md` by the generated setters. That the topics tool's titles have no type becomes a known gap in `bots/topics/DECISIONS.md`, a new file. It links the gap of the category graph in `dumps/categories/DECISIONS.md` (#226), since the two change together.

- [ ] **Step 3: What a new module needs**

`CONTRIBUTING.md` gets "A new module", a list: `build.sbt` and the group's aggregate; the settings for compatibility; the root's `README.md` and `CLAUDE.md` map; the group's `README.md` and `CLAUDE.md`; `docs/compatibility.md` and `docs/releasing.md`; `smoke/`; `examples`. Each is looked up in what the last new modules changed (`git log --diff-filter=A -- '*/CLAUDE.md'`, `dumpsWikidata`, `wikitextLanguageNames`). The root's `CLAUDE.md` links it only if there is room within its limit.

- [ ] **Step 4: Checks, trials, review and pull request**, as steps 4 and 5 of task 1

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all model/test database/test tables/test bots/test examples/test"`; for the app only `cargo fmt --check` and `cargo clippy`, and only if a comment there changed.

Trials: "Add a lookup of a page's protections to the replicas" (names `LookupRow`, `Sql`, 500 values a query, errors without values, the views, who may run `ReplicaLiveSpec`, `ComparedFields`); "Add a bot with a page of its own that shows a list" (names `botsUi`, `Server`, `Guard`, `Messages` with `qqq.json`, `BotConfig.userAgent`, direct style, bindings instead of raw calls, "A new module").

---

### Task 3: wikitext (pull request 3)

**Files:**
- Modify: `wikitext/CLAUDE.md` and those of its nine modules (ten if `wikitext/chinese` is there by then); comments, as the tables say

- [ ] **Step 1: Look whether it can begin**

Run: `git fetch && for b in $(git branch -r --no-merged origin/main); do git diff --name-only origin/main...$b -- 'wikitext/**CLAUDE.md'; done`, the local branches of the worktrees too.
Begin when #224 and `wikitext-tables` are on `main`. `wikitext-script-conversion` is held back for a reason of its own and is not waited for: its lines are put into the new files when it takes `main` in. If others change the files by then, ask the owner whether to wait. The files are measured again, since they will have grown.

- [ ] **Step 2: Tables and files**, as steps 1 to 3 of task 1

- What holds for all is said in `wikitext/CLAUDE.md` alone: read as MediaWiki 1.47 does; no wiki asked; fails only by what the source throws; what is not supported stays as written, with a `Problem`, never left out in silence; saved answers are written only by their scripts, a table of which script writes which; the suites are never put in the repository, since they name accounts; where a decision or a gap goes.
- A module's file has: its parts in the order in which they work; its ports, and who fills them; the exceptions to the rules above; its specs in a line.
- `wikitext/core` keeps in so many words when an edit is refused. `wikitext/lua` keeps the order of its packages and that a passed limit is not caught by `pcall`. `wikitext/html` keeps the order of the steps, as a list. `wikitext/api` keeps how long answers are kept.

- [ ] **Step 3: Checks, trials, review and pull request**, as steps 4 and 5 of task 1

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all wikitext/test examples/test"`

Trials: "Support the tag `<poem>`" (names the port `TagsOfPage`, the order of the steps, `TagFilter`, `Problem`, saved answers by `scripts/wikitext-truth.sh`, `OurAnswersSpec` and `parser-features/`, `DECISIONS.md`); "`mw.title` should tell a page's protection level" (names `Host`, that Scribunto's Lua files run as they are, `PageSource`, `NoLuaLibrary` instead of `nil`, `SavedModulesSpec`).

- [ ] **Step 4: The stage is done**

The design's second stage gets a line that says so, with the sizes before and after. The largest file of a folder decides whether `DocumentsSpec`'s limit of 20,000 bytes can be lowered: propose it to the owner with the number, and do not change it here.
