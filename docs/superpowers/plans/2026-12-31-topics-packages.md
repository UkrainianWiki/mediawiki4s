# Packages of the Topics Tool Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The flat package `bots.topics` becomes five packages by job, with nothing else changed.

**Architecture:** Files move with `git mv` by a map; a throwaway script rewrites `package` and `import` lines, and a second one proves that nothing else in a file changed. The compiler and the present specs are the tests.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalafmt, scalafix, scalatest; Python 3 for the scripts.

**Spec:** [2026-12-31-topics-packages-design.md](../specs/2026-12-31-topics-packages-design.md)

## Global Constraints

- Start only when `wikidata-links-topics` is merged into `main`.
- The table of the spec says where each main file goes, this plan where each spec goes. Move nothing else; `book`, `rule` and `cli` stay.
- Only these change in a Scala file: its place, `package` and `import` lines, and a top-level `private` widened to `private[topics]` where the compiler asks for it. No body, no name, no comment.
- One `package` clause a file, with the full name, as now. Main code imports names, and OrganizeImports folds a long list of them into `*`; a spec may use `*`.
- `-Werror` with `-Wunused:all` stays; no warning is silenced.
- `P` below is `ua/org/wikimedia/mediawiki4s/bots/topics`.
- Scripts and logs live in `${XDG_CACHE_HOME:-~/.cache}/mediawiki4s/perf/2026-12-31-topics-packages/`, with a README, and are not committed.
- Never push to `main`; the pull request is merged only when the owner approves it. Commit messages end with the attribution line of the session.

## Review Focus

- A name that two packages have (`Walk` in `list` and in `rule`): each file still means the one it meant (the compiler, and Task 1's check that bodies are equal).
- The assembled jar still starts and finds Jena's parts (Task 2, step 5).
- A folder of graphs, statements and ratings kept by the version before is read as before: no name or form of a file is touched (Task 2, step 4: no body changed; `PreparedSpec`, `StatementsSpec` and `TheirProjectSpec` pin the forms).

---

### Task 1: The scripts and the state before

**Files:**
- Create (not committed): `README.md`, `move.py`, `same.py`, `map.tsv` in the folder above

**Interfaces:**
- Produces: `python3 -I move.py {map} {repository}` and `python3 -I same.py {map} {repository} {base commit}`. The map has a line for each file: its path now and its path after, both from the root of the repository, with a tab between.

- [ ] **Step 1: Bring the branch up to date.** On `topics-packages`, run `git fetch origin && git merge origin/main`. Expected: `DumpStatements.scala` and `StatementAnswers.scala` are in `bots/topics/core/src/main/scala/P/`. The commit now at the top is the base. If that folder has a main file that the spec's table does not name, ask the owner where it goes.

- [ ] **Step 2: The scripts.** The plan for the metrics bot's packages (branch `metrics-packages`, `docs/superpowers/plans/2026-12-31-metrics-packages.md`, Task 1) describes the same two. If they exist in `perf/2026-12-31-metrics-packages/`, copy them and put `bots/topics` in the place of `bots/metrics`; else write them for `bots/topics`:
  - `move.py` refuses a missing source, an existing target or a file named twice. It indexes the top-level definitions by package, moves each file with `git mv` and sets its `package` line. Then in every Scala file under `bots/topics/*/src`, moved or not, it gives each import of a moved name its new package, splitting an import whose names now have different ones and keeping renames, and adds an import for each name used outside comments and strings that was in the file's own package and no longer is. An import `topics.*` becomes the `*` imports of the packages the file uses, and stays beside them only where a fixture is used. A name with two possible packages is printed and left to a person.
  - `same.py` compares each Scala file under `bots/topics/*/src` with the base, leaving out `package` and `import` statements (also those over several lines), blank lines, spaces and line ends, and reading a top-level `private[topics]` as `private` where the base has `private`. It prints each other difference, and each file gone or new, and then ends with status 1.

- [ ] **Step 3: Write the map.** The 29 main files of the spec's table and the 12 specs of Task 2: 41 lines.

- [ ] **Step 4: Try `same.py`.** With an empty map on the clean branch. Expected: no output, status 0. Change one word in a body: it is printed, status 1. Undo the change.

- [ ] **Step 5: Record the state before.** Run `sbt botsTopics/test botsTopicsCli/test` and write the two numbers of tests into the README. Expected: all pass.

---

### Task 2: The moves

**Files:**
- Move: the 29 main files, in `bots/topics/core/src/main/scala/P/`
- Modify: imports in `book`, `rule` and `cli`, main and test, and in the three fixtures; `bots/topics/CLAUDE.md`
- Test: the specs, moved within `bots/topics/core/src/test/scala/P/`:

| Package | Specs |
|---|---|
| `facts` (4) | `DumpStatementsSpec`, `LinkSetSpec`, `StatementSourceSpec`, `StatementsSpec` |
| `project` (3) | `ProjectSourceSpec`, `ReplicaProjectsSpec`, `TheirProjectSpec` |
| `prepare` (1) | `PreparedSpec` |
| `decide` (2) | `DecisionsSpec`, `EntryCountSpec` |
| `list` (2) | `ComparisonSpec`, `TopicListSpec` |

`MadeLinks`, `MadeRun` and `SmallWiki` stay in `topics`.

**Interfaces:**
- Consumes: `move.py`, `same.py` and `map.tsv` of Task 1.
- Produces: the packages `facts`, `project`, `prepare`, `decide` and `list` under `bots.topics`.

- [ ] **Step 1: Move.** Run `move.py`. Expected: `git status` shows 41 renames, and no main file is left directly in `bots/topics/core/src/main/scala/P/`.

- [ ] **Step 2: Compile.** Run `sbt botsTopicsCli/Test/compile`, which compiles all four parts. Fix only imports and, where the compiler names one, a top-level `private`. Expected: success, no warning.

- [ ] **Step 3: Test.** Run `sbt scalafmtAll botsTopics/test botsTopicsCli/test`. Expected: all pass, with the numbers of Task 1, step 5.

- [ ] **Step 4: Nothing else changed.** Run `same.py` with the map and the base. Expected: no output. Then `git grep -n 'import ua.org.wikimedia.mediawiki4s.bots.topics' -- bots/topics/core/src/main` and compare with the spec's list of which package needs which. Expected: no other direction.

- [ ] **Step 5: The jar.** Run `sbt botsTopicsCli/assembly`, then start the jar as CI's build job does (the step in `.github/workflows/` that names `mediawiki4s-topics.jar`). Expected: it ends as that step expects.

- [ ] **Step 6: The package map.** In `bots/topics/CLAUDE.md`, the table's row for `botsTopics` says "packages under `bots.topics`" and keeps the rest. After the table comes a section `## The packages` with one line each: `facts`, `project`, `prepare`, `decide` and `list` with the words of the spec's table, `book` (the rulebook's files) and `rule` (one rule, read and run). Then the rule: a new file goes in the package of its job, never in `topics` itself, where only the fixtures of specs are; and no two packages refer to each other, with the order of the spec. Run `sbt "examples/testOnly *DocumentsSpec"`. Expected: pass; if the file is over its size, shorten the section, never raise the limit.

- [ ] **Step 7: The build's checks.** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"`. Expected: success.

- [ ] **Step 8: Commit and open the pull request.** One commit, "The topics tool in packages by job". The description says that only places, imports and any visibility named there changed, and tells how to read the diff (`git diff -M`). Report when the checks are green, and wait for the owner's approval to merge.
