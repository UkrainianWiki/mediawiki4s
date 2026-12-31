# A Shorter CLAUDE.md of codegen Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `codegen/CLAUDE.md` goes from 17,320 bytes to at most 7,000, no fact is lost, and `codegen/CONTRIBUTING.md` describes every name file.

**Architecture:** As for [`api/core`](2026-12-30-core-docs-shorter.md) and [the metrics bot](2026-12-30-metrics-docs-shorter.md): each sentence is looked up, and stays, is said elsewhere, moves or is dropped, with a line in a table for each. What is new here is that most of the text is said a second time in Markdown, so the place a sentence is "said" is as often `CONTRIBUTING.md` or the version scan's page as a scaladoc.

**Tech Stack:** Markdown, scaladoc; the spec `DocumentsSpec`; Python 3 for the table.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md), its second stage ("The text gets shorter")

## What was measured

On 2026-12-30, at `f8a21e939`, two scripts compared the file's 81 sentences with the comments of `codegen`, `core`'s tests and `scalafix-rules`, and with the paragraphs of `codegen/CONTRIBUTING.md`, `docs/version-scan/README.md` and `docker/README.md`.

- One paragraph, line 5, has 10,330 of the 17,320 bytes. About 2,000 of these are what the help filter takes for an account's name, which stands a second time in the scaladoc of `HelpFilter` and a third in `CONTRIBUTING.md`.
- The version scan takes about 4,900 bytes, nearly all of them on [its own page](../../version-scan/README.md) or in the scaladoc of `Main.scanCrawl`, `ScanDiff`, `ScanReport` and `ScanShapes`.
- `CONTRIBUTING.md` is behind the code: "The name files" announces three files beside the tables' and describes four, and has nothing on the fifth, `title-params.tsv` (78 entries). Its entry on `id-keys.tsv` lacks the title types.
- Said in no comment: with what `Coverage.of` fails, and what `Snapshot.read` refuses. Only the messages in the code tell.

The scripts give hints and prove nothing: whoever fills in the table opens the place.

## Global Constraints

- A sentence leaves only when somebody read the place that says it. Its line in the table names the file and the line.
- Of code, only comments change. No signature, no test, no `.tsv`, no snapshot and no generated file.
- `codegen/CONTRIBUTING.md` changes only as task 2 says. It is a procedure that a person opens on purpose, not a file that loads by itself, so its length is not this plan's matter.
- The headings `Commands` and `Tests` stay: the root's map names the first.
- `DocumentsSpec` needs no change: the file never had a limit of its own.
- One pull request; merged only on the owner's word. No names of people, no local paths in the repository.
- Working files go in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-docs-per-folder/` (else `~/.cache/…`).

## Review Focus

- A rule on names that got weaker: what may be recorded, what is never edited by hand, that a filter's bug is fixed in the filter. Task 1, step 3 lists the rules that stay.
- A crawl of a live wiki made to look routine: by hand, one wiki at a time, 60 seconds between two, never from a workflow. The sentence is copied.
- A detail said to be in `CONTRIBUTING.md` that is older there than in `CLAUDE.md`, as `title-params.tsv` shows. The reviewer opens each `said` that names it.
- A hand-kept table that a contributor must edit and that the short file no longer names. Trial 1 looks for that.
- A command that lost its condition: `MEDIAWIKI4S_CONTAINER=1`, the loopback host, the container's `env` that must not be read.

---

### Task 1: The table and the new file

**Files:**
- Modify: `codegen/CLAUDE.md`

**Interfaces:**
- Produces: `codegen-sentences.tsv` in the working folder, a line for each of the 81 sentences: number, score, nearest comment, `fate` (`stays`, `said`, `moves` or `drops`), `where`, sentence. `fates3.py`, which is `fates2.py` with the commit and the folder of the short file names as arguments.

- [ ] **Step 1: Fill in the table**

`said` needs a place that has the sentence's reason, exceptions and numbers; when one is missing there, the fate is `moves`, with what is missing. `drops` is only for a list of names that the code or the folder shows.
Expected: no line without a fate; `fates3.py` reports no place that is not found.

- [ ] **Step 2: Write the file anew**

| Part | Now | Aim | What stays |
|---|---|---|---|
| opening | 250 | 500 | what the generator serves and why it is in the root; unpublished, on no project of the build; the scaladoc and `CONTRIBUTING.md` have the details, for what each is opened |
| How a set goes through | 10,330 | 2,000 | a list: `snapshot` records, `Snapshot` normalises and checks, `ApiModel` and the renderers write, `Coverage` counts, `snapshot-tables` and `generate` for the dump tables; for each its class and the one thing a change there can break |
| Rules | in the above | 1,300 | step 3 |
| The hand-kept files | in the above | 900 | a table: file, what it settles, what fails without its line; `set.json` among them |
| Commands | 4,834 | 1,300 | the five `sbt` commands with their conditions; the four sets and where each is recorded from; for the version scan one sentence and the link |
| Tests | 2,027 | 900 | `UnpairedHelpSpec` and `NameFilesSpec` with their tables; the golden files; one JVM, one suite after another, and why; the scan's scripts in trace mode, cancelled on an old bash |

Expected: `wc -c codegen/CLAUDE.md` gives at most 7,000.

- [ ] **Step 3: Keep the rules**

In the file in so many words, whatever else says them:

- a snapshot file, a help file and a generated file are never edited by hand;
- an account's name that reaches a help file is a bug of `HelpFilter`: fixed there and recorded again. An error names the file and the place, never the name;
- a tightened filter may refuse help that is already stored, so `sbt generateModules` runs before such a change is opened, and the refused sets are recorded again in the same pull request;
- values that people define on a wiki are recorded without the values (`enumsAsString`);
- the three sets of Wikimedia's wikis are recorded by hand, one wiki at a time with at least 60 s between the crawls, never by a workflow;
- the container's crawl takes only a loopback host, needs no credentials, and the container's `env` is not `eval`ed for it;
- the version scan never writes under `snapshots/`;
- a crawl that fails or passes a bound writes nothing; the diff of a snapshot is read for names before it is committed;
- text of a wiki goes into a message only through `Shown`;
- the generator runs on the JDK major that CI uses.

---

### Task 2: What moves, and the name files

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/{Coverage,Snapshot}.scala` (comments), `codegen/CONTRIBUTING.md` ("The name files")

**Interfaces:**
- Consumes: the `moves` of `codegen-sentences.tsv`

- [ ] **Step 1: The scaladoc**

| Fact | To |
|---|---|
| a binding file without a tier line, with a tier that is not `raw`, `fixed` or `selected`, or exporting a class that the set lacks fails with a `GenerationError` | `Coverage.of` |
| refused: a file whose `path` is not its name, a manifest whose list differs from the files either way or names a module twice, a value of `excludedValues`, help that names an account or disagrees with its module | `Snapshot.read` |

Whatever else task 1 marked `moves` goes the same way, with the code read beside it.

- [ ] **Step 2: "The name files"**

- "the other three are" becomes "the others are".
- A new entry after `id-params.tsv`: `title-params.tsv`, its three fields; the six forms and what each takes and sends, as the head of the file has them; which parameters it is for (`string` or `title`); that a line for another type, two lines for one parameter and an unknown form fail the generation; that `NameFilesSpec` fails for a line that matches nothing, and for a parameter named like a title that has neither a line nor an entry of `TitleLeftOut` with its reason.
- `id-keys.tsv`: the title types join the kinds, as the head of the file has them.
- Step 4 of "MediaWiki added or changed a parameter" names `title-params.tsv` beside `id-params.tsv`.

- [ ] **Step 3: Check and commit**

Run: `sbt scalafmtAll "all codegen/Test/compile examples/test"`
Expected: success; `DocumentsSpec` finds every link.

Commit: `codegen: a shorter CLAUDE.md, and every name file described`.

---

### Task 3: The whole, and the pull request

- [ ] **Step 1: The checks**

`only-comments.py` says `same` for each changed `.scala` file. `git status` shows nothing under `snapshots/`, `generated/` or `resources/`.

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all codegen/test examples/test"`
Expected: all pass, the golden files unchanged.

- [ ] **Step 2: Two trials**

Two fresh agents, side by side, that may read the repository but not `docs/superpowers` or its history. Each only plans, and names the rules with the file and line where it learnt them:

1. "The core container moved to the next MediaWiki version. Its API has a new module `query+pagenotes`, with a parameter for a page's title and one for a revision's id. Bring the generated classes up to date."
   It names: the container and `MEDIAWIKI4S_CONTAINER=1`; the manifest's `droppedKeys`, `unpairedHelp`, `droppedExamples` and `excludedValues`; the diff read for names; lines in `module-names.tsv`, `title-params.tsv` and `id-params.tsv`; `generateModules`; `WriteActions` only for a write; the generated part in a pull request of its own.
2. "An account's name turned up in a help file of the `wikimedia` set."
   It names: `HelpFilter` and a spec for the case, never the file; `generateModules`, to see which sets are refused; recording by hand, one wiki at a time, 60 seconds apart, never a workflow; the name in no message, commit or pull request.

What is missing goes back into the file, within its 7,000 bytes.

- [ ] **Step 3: Review, then the pull request**

One fresh reviewer gets the table, the old file and the Review Focus. It opens every `said` that names `CONTRIBUTING.md` or has a score under 0.5, compares every `stays` with the new text, and checks the new entries of `CONTRIBUTING.md` against `NameFiles.scala` and the heads of the `.tsv` files.

After its findings: push, open "A shorter CLAUDE.md for codegen" with the sizes, the sentences by fate, the `moves` and `drops`, and the table folded in `<details>`; follow the checks, answer the threads, and wait for the owner's word to merge.
