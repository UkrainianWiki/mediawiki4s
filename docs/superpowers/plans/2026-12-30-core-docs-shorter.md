# A Shorter CLAUDE.md of api/core Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `api/core/CLAUDE.md` goes from 51,491 bytes to at most 18,000, and no fact is lost.

**Architecture:** Each sentence of the file is looked up in the code. One that a scaladoc says already goes; one that belongs to a class and is said nowhere else moves to that class's scaladoc; a rule, a reason, a trap or how parts fit together stays, in fewer words. A table with a line for each sentence shows which happened, and the reviewer checks it.

**Tech Stack:** Markdown, scaladoc; the spec `DocumentsSpec`; Python 3 for the table.

**Spec:** [the design](../specs/2026-12-30-docs-per-folder-design.md), its second stage ("The text gets shorter")

## What was measured

On 2026-12-30 a script (`coverage.py`, in the folder below) compared each sentence with the comments of `api/core`, `api/testkit` and `codegen` by their rare words. Of the 222 sentences before "Adding a New API Action", 32 have no comment that is close, and most of those only list names. Some twenty traps were then looked up by hand (the resume token and `/partial`, `badgenerator`, `missingcontent`, the whole seconds of a deleted revision, the write slot, the `transform` that must not write, the slow responder, `iistart`, the seeding limits of the oracle): each is in the scaladoc of its class. The script gives hints and proves nothing: a close comment may still lack the sentence's point.

## Global Constraints

- A sentence leaves only when somebody read the comment that says it. Its line in the table names the file and the line.
- Of code, only comments change. No signature, no test but the size table of `DocumentsSpec`, no generated file.
- The entry `"api/core/CLAUDE.md"` leaves `Limits`, so the default of 20,000 bytes holds. The aim is 18,000, so that the next change has room.
- No link is broken: the headings `Layering`, `Adding a New API Action` and `Tests` stay, and `DocumentsSpec` checks the rest.
- One pull request; merged only on the owner's word. No names of people, no local paths in the repository.
- Working files go in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-docs-per-folder/` (else `~/.cache/…`).

## Review Focus

- A sentence called "in the scaladoc" whose reason or exception is not there. Task 4's reviewer opens at least 40 lines of the table, all of those with a score under 0.65 among them.
- A rule for who writes a binding that is now only in a scaladoc they do not open. Task 2, step 3 lists the rules that stay.
- A promise about safety (what is never sent twice, what is redacted, what fails before anything is sent) made weaker by fewer words. These sentences are copied, not reworded.
- A comment in another module that names a passage that is gone. Task 3, step 3.
- A new scaladoc that says something the code does not do. Read the code beside each sentence that moves.

---

### Task 1: The table

**Files:** none in the repository but `examples/src/test/scala/ua/org/wikimedia/mediawiki4s/examples/DocumentsSpec.scala`

**Interfaces:**
- Produces: `core-sentences.tsv` in the working folder, a line for each sentence of the file: line number, score, nearest comment (`{file}:{line}`), `fate`, `where`, sentence. `fate` is `stays`, `said`, `moves` or `drops`; `where` the file and line for `said` and `moves`, the reason for `drops`.

- [ ] **Step 1: Take the limit away and see it fail**

Remove `"api/core/CLAUDE.md" -> 52_000` from `Limits`.

Run: `sbt "examples/testOnly *DocumentsSpec"`
Expected: `api/core/CLAUDE.md has 51491 bytes, more than 20000: move or shorten, …`.

- [ ] **Step 2: Make the table**

`python3 coverage.py api/core/CLAUDE.md api/core/src api/testkit/src codegen/src` with `LC_ALL=C.UTF-8`, and add the two empty columns.
Expected: 334 lines.

- [ ] **Step 3: Fill in `fate` and `where`**

By the tables of tasks 2 and 3. For `said`, open the comment and read it against the sentence: when it lacks the reason, an exception or a number, the fate is `moves`, with what is missing. `drops` is for a sentence that only lists names which the code shows (the files of a folder, the methods of a class, the cases of an enum) or says what a signature says.
Expected: no line without a fate; every `said` and `moves` has a place, every `drops` a reason.

---

### Task 2: How it works

**Files:**
- Modify: `api/core/CLAUDE.md` (up to "Adding a New API Action"), scaladoc under `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/` and in `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/{ScalaParam,Naming}.scala`, `api/DECISIONS.md`

**Interfaces:**
- Consumes: `core-sentences.tsv`

- [ ] **Step 1: Move what is said nowhere else**

Write each `moves` into the scaladoc that its `where` names, with the code beside it. Known already:

| Fact | To |
|---|---|
| how a setter is named and typed, by the kind of parameter; that a variadic setter has `@varargs` but a title setter has not, since Scala 3.9.0 refuses it before a `using` clause | `ScalaParam` and `Naming` of `codegen`, where their scaladoc lacks it |
| plain strings at the conveniences keyed by a user are an option that a design records | `api/DECISIONS.md`, under "Known gaps", with the link |
| the rights of CentralAuth are in the Wikimedia pack (`CentralAuthRights`) | `UserInfo.hasRight` |

Run: `sbt Test/compile`
Expected: success, no warning.

- [ ] **Step 2: Write the section "Layering" anew**

The numbers and the order stay. What each part keeps:

| Part | Now | Aim | What stays |
|---|---|---|---|
| opening | 700 | 500 | what `core` is, its dependencies, the import of `IdCodecs` |
| 1 Pipeline | 2,962 | 1,100 | every request goes through one; when a request is a POST, so that no secret is in a URL; a write is retried only when the server refused it outright, and never after a lost answer; the write slot; `dryRun`; an interrupt is never retried |
| 2 Runtime | 423 | 300 | written once over `ApiRuntime`; `cancelsByInterrupt` |
| 3 Session | 4,096 | 1,500 | the only caller of `Pipeline.run`; `assert` and `assertuser`; the two repairs, once each; a request is bound to its account; a write without credentials fails before it is sent; the responder must not use the same `Wiki`; the generation and the wallet in one sentence |
| 4 Pager | 969 | 500 | the whole `continue` object is the position; one that does not advance fails; `query-continue` |
| 5 Wiki | 928 | 400 | constructing sends nothing; the errors; `ModuleUnavailable` and its two makers |
| 6 Generated | 3,659 | 900 | never edited; which values are typed by which file of `codegen`; no `String` or `Long` overload; `param(…)` for the rest; what `toRequest` sets |
| 7 Bindings | 10,870 | 2,300 | the shape of a binding file; `BindingSupport`, never a copy of it; an answer's user is an `Actor` and its title a title type; what is refused inside `F`, as a list; that each binding's own scaladoc has its traps |
| 8 Query engine | 4,510 | 1,500 | the three ways to read and what each promises; a page's answers are merged as JSON and decoded once; how page sets are split; the resume token and its mark; the slice row |
| 9 Convenience | 4,496 | 900 | what is asked once per `Wiki`; `save` and `edit` in the write slot, and that the function of `edit` must not write to the same `Wiki`; the page-management writes are bindings only |
| 10, 11 Model | 600 | 400 | the link to `model`; that rows are read through `Fields` |
| the design | 480 | 480 | as it is |

The example of the query goes: it is `FlagshipSpec`, which the section names.

- [ ] **Step 3: Keep the rules**

These stay in the file in so many words, whatever a scaladoc says: a write is never sent twice but by a repair or after an outright refusal; the library's fixed parameters are never set by a binding; a binding takes a parameter's name from its `meta`; a check that refuses does so inside `F`, before anything is sent; a decoder that fails does so inside `F` with `DecodeError`; absent data is `Option` or `false`, never `""` or `0`; the warning's text is never parsed.

- [ ] **Step 4: Check and commit**

Run: `sbt scalafmtAll "examples/testOnly *DocumentsSpec"`; `wc -c api/core/CLAUDE.md`
Expected: the links pass, the size still fails; about 27,000 bytes. The change of `DocumentsSpec` stays out of this commit and goes in task 3's, where it passes.

Commit: `api/core: how it works, in the words the scaladoc lacks`.

---

### Task 3: How to add to it, and the tests

**Files:**
- Modify: `api/core/CLAUDE.md` (the rest), scaladoc of the test sources, `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedBindings.scala`

- [ ] **Step 1: "Adding a New API Action"**

From 7,458 bytes to 4,900. It is a procedure, so its steps and the seven kinds (`prop=`, `list=`, call, model, fixtures, oracle line, write) stay, each with the file to follow. Shorter: the entry points become a table of three rows (fixed, selection, keyed by a value) with one sentence on those without `apply()`, whose list of names goes, since each object shows it. The rule for response types stays word for word.

- [ ] **Step 2: "Tests"**

From 8,424 bytes to 2,200. Each tool gets a line with its purpose and when it matters, and its scaladoc has the rest:

| Tool | What stays |
|---|---|
| fixtures, `ScriptedBackend`, `VirtualTime`, `TestWiki`, `TestSession` | as they are, without the lists of steps |
| `IdKeyCheck` | a new id, namespace or title key needs its line in `id-keys.tsv`; what the check cannot see (computed fields, hand-written decoders, the models) |
| `GeneratedSetBehaviours` | a new write action needs its line in `WriteActions` |
| `ContainerWiki` | loopback only; the site's name is checked before the first login |
| the response oracle | what it compares; an accepted difference is an entry of `OracleTable` or `OracleRefusals` with its reason, and one that nothing uses fails; where the report is; about 1,000 seedings, then the container `down` and `up`; the link to its design |
| `PipelineTestingSpec` | as it is |

- [ ] **Step 3: Comments that name the file**

`git grep -n 'api/core/CLAUDE.md' -- '*.scala'`: the seven of `TypedBindings.scala` name the binding whose scaladoc has the refusal (`Revisions`, `ImageInfo`, `Backlinks`, `Parse`, `Compare`, `Upload`), after a look that it is there.
Expected afterwards: only `DocumentsSpec`.

- [ ] **Step 4: Check and commit**

Run: `sbt scalafmtAll "examples/testOnly *DocumentsSpec"`; `wc -c api/core/CLAUDE.md`
Expected: all pass; at most 18,000 bytes. If it is more, the next to go are sentences of `Layering` whose fate is `said`, never a rule of task 2, step 3.

Commit: `api/core: the how-to and the tests, shorter`.

---

### Task 4: The whole, and the pull request

- [ ] **Step 1: See that only comments changed**

`git diff origin/main -- '*.scala'` with the comments removed on both sides (a few lines of Python in the working folder) gives no difference but the entry of `DocumentsSpec`.

- [ ] **Step 2: Run the checks**

Run: `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" Test/compile codegen/test core/test apidocs/test examples/test`
Expected: all pass, `GeneratorSpec` and its golden files unchanged.

- [ ] **Step 3: Try the file**

Ask a fresh agent that may read nothing but the repository: "Add a typed binding for `list=protectedtitles`. Write only the steps and the files, with the rules you must keep." Compare with the file before the change: it names the generated class, the module file, fixtures, scripted spec, the line in `BindingsOracleSpec`, the entry of `TypedBindings`, `id-keys.tsv`, the coverage report, and the rule on `Option`.
Expected: nothing of these is missing. What is missing goes back into the file.

- [ ] **Step 4: Review, then the pull request**

A fresh reviewer gets the table, the old file and the Review Focus. After its findings: push, open "A shorter CLAUDE.md for api/core" with the sizes, the number of sentences by fate, the list of all `moves` and `drops` (the whole table folded in `<details>`), follow the checks, answer the threads, and wait for the owner's word to merge.
