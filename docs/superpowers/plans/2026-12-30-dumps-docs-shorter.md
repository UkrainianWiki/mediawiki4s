# Shorter CLAUDE.md Files of dumps Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The six `CLAUDE.md` files of `dumps` go from 20,932 bytes together to at most 11,500, in sections instead of one paragraph each, and no fact is lost.

**Architecture:** As for [the metrics bot](2026-12-30-metrics-docs-shorter.md): each sentence is looked up, and stays, is said elsewhere, moves or is dropped, with a line in a table for each. What is new here: six files at once, so what holds for all modules (one source of dumps, one layout, the store's rules, no value in an error) is said in `dumps/CLAUDE.md` alone, and a module's file has only what is its own.

**Tech Stack:** Markdown, scaladoc; the spec `DocumentsSpec`; Python 3 for the tables.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md), its second stage ("The text gets shorter")

## What was measured

On 2026-12-30, at `d6aff08b4`, two scripts compared the 123 sentences with the comments of `dumps`, and with the paragraphs of its READMEs and of the living documents.

| File | Bytes | Sentences | Aim |
|---|---|---|---|
| `dumps/CLAUDE.md` | 7,717 | 42 | 4,000 |
| `dumps/history/CLAUDE.md` | 3,990 | 24 | 2,000 |
| `dumps/pages/CLAUDE.md` | 3,402 | 21 | 1,900 |
| `dumps/pageviews/CLAUDE.md` | 3,244 | 21 | 1,700 |
| `dumps/categories/CLAUDE.md` | 1,799 | 9 | 1,100 |
| `dumps/wikidata/CLAUDE.md` | 780 | 6 | 800 |

- Most sentences describe a class that has the same in its scaladoc: `DumpStore`, `DumpFolder`, `DumpRun`, `TableReader`, `HistoryFiles`, `HistoryPart`, `RevisionRow`, `PageFile`, `PageRun`, `SliceStore`, `CategoryGraph.read`.
- The rules for a folder, for downloads and for files of earlier builds are in `dumps/README.md` as well.
- `dumps/categories/CLAUDE.md` says that the graph's titles get types "once the topics tool's branch in flight … has landed". It has (#83, #84, #88, on 2026-12-24), and the titles are still `String`s. So this is a known gap without a reason, and not a follow-up that waits.
- `dumps/wikidata/CLAUDE.md` is short already and has its `DECISIONS.md`. It only gets sections if that helps, and is checked against the code.

The scripts give hints and prove nothing: whoever fills in the tables opens the place. The first script's comparison of `dumps/CLAUDE.md` with the Markdown files found the file itself, so its Markdown scores say nothing; task 1 runs it again without that file.

## Global Constraints

- A sentence leaves only when somebody read the place that says it, in a comment or a living document. Its line in the table names the file and the line. A design, a plan or a research note is no such place.
- Of code, only comments change. No signature, no test, no `.tsv`, no snapshot and no generated file (`dumps.tables`).
- The READMEs change only where they lack a fact that a user needs.
- A known gap goes to the `DECISIONS.md` of its module, which is new for `categories`.
- A module's file does not repeat what `dumps/CLAUDE.md` says for all. It names the exceptions.
- One pull request; merged only on the owner's word. No names of people, no local paths in the repository.
- Working files go in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-docs-per-folder/` (else `~/.cache/…`).

## Review Focus

- A rule said for all in `dumps/CLAUDE.md` that one module does not follow: a history file has no checksum and `verify` changes nothing there; page views keep theirs in `SliceStore`, not in the source's folder; a wiki without page texts is `NoFile`, not an empty list; `PageFile` compares no checksum.
- What is deleted, and by whom: only a file that the site has made again. A sentence that lets a reader think that more is cleaned up, or less.
- The limit of the dumps' site, three connections at once, which it may enforce by blocking. It is kept in so many words.
- An error that names a value: no title, account or text in a message, in any module.
- An old form that is still read, or is not: `categorylinks` with `cl_to`, the first format of kept lines, the flat names, `mediawiki4s/history`. A reader who takes one for dead code would remove it.

---

### Task 1: The tables and the new files

**Files:**
- Modify: `dumps/CLAUDE.md`, `dumps/{categories,history,pages,pageviews,wikidata}/CLAUDE.md`
- Create: `dumps/categories/DECISIONS.md`

**Interfaces:**
- Produces: `dumps-{root,categories,history,pages,pageviews,wikidata}-sentences.tsv` in the working folder, a line for each sentence: number, score, nearest comment, `fate` (`stays`, `said`, `moves` or `drops`), `where`, sentence. A line with facts of several fates names every place.

- [ ] **Step 1: Fill in the tables**

`said` needs a place that has the sentence's reason, exceptions and numbers; when one is missing there, the fate is `moves`, with what is missing. `drops` is only for a list of names that the code or the folder shows.
Expected: no line without a fate; `fates3.py {file} dumps-{name} d6aff08b4 dumps/` reports no place that is not found, for each of the six.

- [ ] **Step 2: Write `dumps/CLAUDE.md` anew**

| Section | Aim | What stays |
|---|---|---|
| The modules | 700 | a table: folder, package, what it reads, on what it is built; direct style; each has its own file and README |
| Where the dumps are read from | 900 | `DumpSource`, chosen once for a run: `Site` or `Folder`; the order of `fromEnv()`; one layout (`SiteLayout`), the site's own |
| What is kept | 900 | step 3, "Files" |
| Tables | 800 | `DatabaseDumps`, `DumpRun`, `TableReader`; the generated `dumps.tables` and what decides a column's type; `raw` for a table without an object; `PageIndex` |
| Shared parts and rules | 700 | `Http`, `Bzip2`, `SiteListing`, `ReadThreads`, `WorkInOrder` and who uses them; step 3, "Errors" and "Load" |

Expected: `wc -c` gives at most 4,000.

- [ ] **Step 3: Keep the rules**

In `dumps/CLAUDE.md` in so many words, whatever else says them:

- Files: a file gets its name only after it was checked; one account and one site to a folder, so a mirror needs its own; two programs of one account may share it without a lock; only a file that the site has made again is removed, before the new status is kept; a `.mediawiki4s-*.part` file is safe to delete; a `Folder` is only read, and nothing is downloaded in its place.
- Runs: `latest` passes over a run that has not finished a table, and fails as `NoTable` for one that does not list it, so an older run is never given unnoticed.
- Errors: a `DumpError` names files, folders, tables and columns, never a value.
- Load: the dumps' site takes at most three connections from an address and may block one that takes more (`Dumps.SiteConnections`); `HistoryFiles` and `PageDumps` ask it one thing at a time.
- Generated: `dumps.tables` is written by `sbt generateModules` and never edited; a column's type comes from `codegen`'s `table-columns.tsv`.
- Memory: `PageIndex` and `CategoryGraph` hold a run in memory; the rest streams, and new code streams too unless it says what it needs.

- [ ] **Step 4: Write the modules' files anew**

- `history`: a `Site` must keep files; the site keeps the newest two versions; files are checked by length only, `verify` changes nothing, a damaged file fails until somebody deletes it; one pass in the order of time; what a read refuses; whose time a name and a title are of; `None` and `hidden`.
- `pages`: content file exports, never `pages-articles` in their place; one read at a time and what fails as `IllegalStateException`; the limit of 64 MB before the end of a page; who cuts, who parses, on which threads; `textMissing`, and `bytes` that differ; `CheckTexts` by hand, with the note.
- `pageviews`: how `WikiSlice` finds a wiki; what `SliceStore` keeps and why two files; the version of a file at the site and in a folder; the older format still read; the threads and the semaphore; the REST API's 404 is no data.
- `categories`: what the graph leaves out; the three forms of `categorylinks`, with the link to `CategoryGraph.read`; the numbering; the file's version and end mark, no checksum.
- `wikidata`: as it is, checked against the code.
- `dumps/categories/DECISIONS.md`: the head that the others have, and "Known gaps" with the titles that are `String`s with underscores, and `categorylinks.cl_to`; no more is there of a branch in flight. The module's `CLAUDE.md` links it.

Expected: `wc -c dumps/CLAUDE.md dumps/*/CLAUDE.md` gives at most 11,500 together.

---

### Task 2: What moves

**Files:**
- Modify: comments in `dumps/{core,categories,history,pages,pageviews,wikidata}/src/main`, as the tables say

**Interfaces:**
- Consumes: the `moves` of the six tables

- [ ] **Step 1: The scaladoc**

Each `moves` goes to the scaladoc of the class it is about, with the code read beside it. Where the code says otherwise than the old sentence, the code is right, and the table's line says so. These are published modules: a public class's scaladoc is written for its users, and what is only for a contributor goes to a `private` member's comment or stays in `CLAUDE.md`.

- [ ] **Step 2: Check and commit**

Run: `sbt scalafmtAll "all dumpsCore/Test/compile dumpsCategories/Test/compile dumpsHistory/Test/compile dumpsPages/Test/compile dumpsWikidata/Test/compile pageviews/Test/compile examples/test"`
Expected: success; `DocumentsSpec` finds every link.

Commit: `dumps: shorter CLAUDE.md files, in sections`.

---

### Task 3: The whole, and the pull request

- [ ] **Step 1: The checks**

`only-comments.py` says `same` for each changed `.scala` file. `git status` shows nothing under `snapshots/`, `generated/`, `tables/` or `resources/`.

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" "all dumpsCore/test dumpsCategories/test dumpsHistory/test dumpsPages/test dumpsWikidata/test pageviews/test examples/test"`
Expected: all pass.

- [ ] **Step 2: Two trials**

Two fresh agents, side by side with the checks, that may read the repository but not `docs/superpowers` or its history. Each only plans, and names the rules with the file and line where it learnt them:

1. "Add a module that reads Wikimedia's dumps of the site's search index (`other/cirrus_search_index/`), from the site or from a mounted folder."
   It names: `DumpSource` and one layout in `SiteLayout`; a module of its own on `dumpsCore`; `Http`, `ReadThreads` or `WorkInOrder` instead of new ones; the store's rules, the `.part` name and the check before a file gets its name; a `Folder` only read; `DumpError` without values; one thing at a time at the site; the root's map and a `CLAUDE.md` of the new folder.
2. "`CategoryGraph` should give its titles as `CategoryName` and `TitleText` instead of `String`."
   It names: the known gap in `DECISIONS.md`; the three forms of `categorylinks`, the older one by title; the file's format version, so that a kept graph of the old one gives `None`; the topics tool, which uses it; that the generated tables are not edited; `docs/compatibility.md` for a published type.

What is missing goes back into the files, within their sizes.

- [ ] **Step 3: Review, then the pull request**

One fresh reviewer gets the six tables, the old files and the Review Focus. It opens every `said` with a score under 0.5, compares every `stays` with the new text, and checks each rule of `dumps/CLAUDE.md` against every module.

After its findings: merge `origin/main`, push, open "Shorter CLAUDE.md files for dumps" with the sizes, the sentences by fate, the `moves` and `drops`, and the tables folded in `<details>`; follow the build run to its end, answer the threads, and wait for the owner's word to merge.
