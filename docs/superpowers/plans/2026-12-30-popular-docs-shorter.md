# A Shorter CLAUDE.md of the Popular Bot Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `bots/popular/CLAUDE.md` goes from 13,923 bytes to at most 5,500, in sections instead of one paragraph, and no fact is lost.

**Architecture:** As for [the metrics bot](2026-12-30-metrics-docs-shorter.md): each sentence is looked up, and stays, is said elsewhere, moves or is dropped, with a line in a table for each. The places that say it are the scaladoc of the bot's three projects and [the bot's README](../../../bots/popular/README.md).

**Tech Stack:** Markdown, scaladoc; the spec `DocumentsSpec`; Python 3 for the table.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md), its second stage ("The text gets shorter")

## What was measured

On 2026-12-30, at `8609694c2`, two scripts compared the file's 53 sentences with the comments of `bots/popular`, `bots/common` and `bots/ui`, and with the paragraphs of the bots' and the desktop app's guides and of this bot's designs.

- The whole file is one paragraph, line 3. Its longest parts are the classes of the page (`popular ui`), publishing, and how redirects are joined to articles.
- Nearly every class it lists has a scaladoc that says the same: `Handlers`, `Workspace`, `Publisher`, `LivePublishing`, `DumpedRedirects`, `Ranker`. Rights, redirects, the review table and the native executable are in the README too.
- Two rules are in no comment: that only exact methods are used for the views of redirects, and that nothing editorial is in the code. They stay.
- `build.sbt` says of the bot "It only reads", which is wrong since it can publish.
- The designs score high for many sentences, but a design tells what was planned. It is not a place that "says" a fact.

The scripts give hints and prove nothing: whoever fills in the table opens the place.

## Global Constraints

- A sentence leaves only when somebody read the place that says it, in a comment or a living document. Its line in the table names the file and the line.
- Of code, only comments change, one of them in `build.sbt`. No signature, no test, no text of `i18n/`, no golden card, no reachability metadata.
- `bots/popular/README.md` changes only where it lacks a fact that the operator needs. Its length, and moving its "Known gaps" to a `DECISIONS.md`, are not this plan's matter.
- `bots/CLAUDE.md` and `apps/popular-desktop/CLAUDE.md` stay as they are.
- One pull request; merged only on the owner's word. No names of people, no local paths in the repository.
- Working files go in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-docs-per-folder/` (else `~/.cache/…`).

## Review Focus

- A rule on writing to a wiki that got weaker: what a dry run is, what is checked before the count, what stops the cards, what happens to a write in flight. Task 1, step 3 lists them.
- A number or an order that is only in the old text: 28 days, a day before the run, an hour before the instant, 4 s, "the list then the cards".
- The contract with the desktop app: the address on the first line, the end when the input closes, the words of `Pipes`. The app is in Rust, so no compiler finds a break.
- A condition that is said of the page only, or of the command line only, and got applied to both: a flagged article is left out on the page, and only flagged on the command line.
- What a contributor must do by hand and no longer finds: an answer in `OfflineSites`, the metadata recorded again, a language added to `Labels.Languages`. Trial 1 looks for that.

---

### Task 1: The table and the new file

**Files:**
- Modify: `bots/popular/CLAUDE.md`

**Interfaces:**
- Produces: `popular-sentences.tsv` in the working folder, a line for each of the 53 sentences: number, score, nearest comment, `fate` (`stays`, `said`, `moves` or `drops`), `where`, sentence. A sentence that holds several facts with different fates is split (`3a`, `3b`).

- [ ] **Step 1: Fill in the table**

`said` needs a place that has the sentence's reason, exceptions and numbers; when one is missing there, the fate is `moves`, with what is missing. `drops` is only for a list of names that the code or the folder shows.
Expected: no line without a fate; `fates3.py bots/popular/CLAUDE.md popular 8609694c2 bots/popular/` reports no place that is not found.

- [ ] **Step 2: Write the file anew**

| Section | Aim | What stays |
|---|---|---|
| opening | 500 | what the bot is; the README is for the person who runs it, the scaladoc for each class; the desktop app over `popular ui` |
| The three projects | 500 | `core` (the engine: no `Main`, no argument reading, no console), `ui`, `cli`; who depends on whom |
| How a count goes | 1,000 | a list: `LiveSources`, `Tally`, `Ranker` with its `PageDirectory` (`CachedDirectory` over `DumpedRedirects` over `WikiPageDirectory`), `Review`, `Render`, `Cards`, `publish`; for each what it is for, in one line |
| Rules | 2,000 | step 3 |
| The page | 500 | `Workspace` holds one server's run and is never global; `Handlers` has the routes; markup only through `html"…"`; the pinned htmx and Codex, no CDN and no build step |
| Tests and the native executable | 1,000 | the offline stand-in and what a new request needs; the killed scenario last; `nativeTrace`, `nativeImage` and the check, and when the metadata is recorded again; `FontMeasureSpec` |

Expected: `wc -c bots/popular/CLAUDE.md` gives at most 5,500.

- [ ] **Step 3: Keep the rules**

In the file in so many words, whatever else says them:

- the bot writes to a wiki only with `--publish-list` or `--publish-cards` and `--confirm`; without `--confirm` it is a dry run (`WikiConfig.dryRun`);
- the page publishes only what a preview showed: the same count and the same account, once;
- credentials and rights are checked after the login and before the count, and a missing right is a `UsageError` that names it;
- the list is published before the cards; in a confirmed run a list that was not saved uploads no card, and one refused card uploads none;
- a failure whose outcome is not known is thrown, never told as a refusal;
- each write is in a `StopSignal` write window, so a stop lets the one in flight finish;
- the text around the list's markers is kept, and a page without them is refused;
- only exact methods join the views of redirects to articles, never an approximation;
- nothing editorial is in the code: what is left out and how a card names an article are a person's, in the review table; the page leaves a flagged article out until a person unticks it, the command line only flags it;
- the page and the command line publish through the same `Engine` calls;
- what the desktop app relies on (`--no-browser`, `--sign-in-from-input`, `Pipes`) changes only together with `apps/popular-desktop`;
- texts for a wiki or a card come from `i18n/{language}.json`, never from the code;
- the main code does not use `java.awt`, whose libraries the native executable would need beside it.

---

### Task 2: What moves

**Files:**
- Modify: comments in `bots/popular/{core,ui,cli}/src/main` and in the tests' `cli/offline`, as the table says; `build.sbt` (the comment above `botsPopular`)

**Interfaces:**
- Consumes: the `moves` of `popular-sentences.tsv`

- [ ] **Step 1: The scaladoc**

Each `moves` goes to the scaladoc of the class it is about, with the code read beside it. Where the code says otherwise than the old sentence, the code is right, and the table's line says so.

- [ ] **Step 2: `build.sbt`**

The comment above `botsPopular`: "It only reads." becomes "It writes to a wiki only when asked to publish and to confirm."

- [ ] **Step 3: Check and commit**

Run: `sbt scalafmtAll scalafmtSbt "all botsPopular/Test/compile botsPopularUi/Test/compile botsPopularCli/Test/compile examples/test"`
Expected: success; `DocumentsSpec` finds every link.

Commit: `The popular bot: a shorter CLAUDE.md, in sections`.

---

### Task 3: The whole, and the pull request

- [ ] **Step 1: The checks**

`only-comments.py` says `same` for each changed `.scala` file; the diff of `build.sbt` is the one comment. `git status` shows nothing under `resources/`.

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all botsPopular/test botsPopularUi/test botsPopularCli/test examples/test"`
Expected: all pass, the golden cards unchanged.

- [ ] **Step 2: Two trials**

Two fresh agents, side by side with the checks, that may read the repository but not `docs/superpowers` or its history. Each only plans, and names the rules with the file and line where it learnt them:

1. "The count should also ask the wiki for each article's short description and show it in the list."
   It names: a binding, not a raw call; the port and its adapter; the header's text in `i18n/` with `qqq.json`; an answer in `OfflineSites`; the metadata recorded with `nativeTrace` only if a dependency changes; the output of the jar and of the executable equal byte for byte.
2. "On the page, let a person publish the cards without the list."
   It names: preview, then confirm on that very preview; the same `Engine` calls as the command line; the link to the list's page only when the same count's list was saved; rights before the write; what a stop does to a write in flight; no test that writes to a real wiki.

What is missing goes back into the file, within its 5,500 bytes.

- [ ] **Step 3: Review, then the pull request**

One fresh reviewer gets the table, the old file and the Review Focus. It opens every `said` with a score under 0.5, compares every `stays` with the new text, and reads `apps/popular-desktop/src-tauri/src/bot.rs` and `keeper.rs` against what the new file says of the app.

After its findings: merge `origin/main`, push, open "A shorter CLAUDE.md for the popular bot" with the sizes, the sentences by fate, the `moves` and `drops`, and the table folded in `<details>`; follow the build run to its end, answer the threads, and wait for the owner's word to merge.
