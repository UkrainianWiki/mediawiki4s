# Packages of the Oversight Bot Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The oversight bot's flat package becomes packages by job, with nothing else changed.

**Architecture:** Files move with `git mv` by the spec's table; `package` lines are set from the folder and imports are fixed until the compiler is content. A script proves that nothing else in a file changed. The compiler and the present specs are the tests; no new spec is needed.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalafmt, scalafix, scalatest; Python 3 for the script.

**Spec:** [2026-12-31-oversight-packages-design.md](../specs/2026-12-31-oversight-packages-design.md)

## Global Constraints

- The spec's table says where each main file and each spec goes. Move nothing else.
- In a Scala file only its place and its `package` and `import` lines change. No body, no name, no comment, no visibility.
- One `package` clause a file, with the full name, as now. Imports name what they take (`import ….oversight.site.{Rev, SiteReader}`); the build's `OrganizeImports` turns more than five names of one package into `*`.
- `-Werror` with `-Wunused:all` stays; no warning is silenced.
- `P` below is `ua/org/wikimedia/mediawiki4s/bots/oversight`.
- The script and its logs live in `${XDG_CACHE_HOME:-~/.cache}/mediawiki4s/perf/2026-12-31-oversight-packages/`, with a README, and are not committed.
- Never push to `main`; the pull request is merged only when the owner approves it. Commit messages end with the attribution line of the session.

## Review Focus

- The operators' command (`java -cp … bots.oversight.Main`) still starts the bot: Task 1, step 7.
- Main code of a package that uses one below it in the table: the compiler allows it, so Task 1, step 6 looks for it.
- A raw title or string on the terminal: `RunSpec` checks the masking and passes unchanged (Task 1, step 5).

---

### Task 1: The move

**Files:**
- Move: 25 main files in `bots/oversight/src/main/scala/P/` and 17 specs in `bots/oversight/src/test/scala/P/`, by the spec's table
- Modify: the imports of the 8 files that stay (`Main`; `MainSpec`, `OversightContainerSpec`, `FakeSiteSpec`, `ContainerSites`, `FakeSite`, `Forwarding`, `RunScene`), where needed
- Modify: `bots/oversight/CLAUDE.md`
- Create (not committed): `same.py` and `README.md` in the folder above

**Interfaces:**
- Produces: the packages `text`, `site`, `find`, `plan`, `write` and `run` under `bots.oversight`.

- [ ] **Step 1: The state before.** The last commit of the branch `oversight-packages` before the move (the design and this plan) is `{base}`. Run `sbt botsOversight/test` and write the number of tests, and of those skipped, into the README. Expected: all pass.

- [ ] **Step 2: Write `same.py`.** `python3 -I same.py {repository} {base}` pairs the Scala files under `bots/oversight/src` at `{base}` with those of now by set (main or test) and file name, which is unique within a set. It drops `package` and `import` statements (also those over several lines) and blank lines from both, and prints each other difference with its path. Exit status 1 when there is one, or when a file is gone or new. Try it before the move: no output, status 0; with one word of a body changed it prints that line, status 1. Undo the change.

- [ ] **Step 3: Move.** `git mv` the 42 files, and set each one's `package` line from its new folder. Expected: `git status` shows 42 renames.

- [ ] **Step 4: Fix the imports.** Run `sbt botsOversight/Test/compile` and add the imports it asks for, in main code first, until it succeeds with no warning. If it asks for a wider visibility, stop and report: the design says none is needed.

- [ ] **Step 5: Test.** Run `sbt scalafmtAll botsOversight/test`. Expected: all pass, with the numbers of step 1. The container spec is compiled but not run.

- [ ] **Step 6: Nothing else changed, and the order holds.** Run `same.py`. Expected: no output, status 0. Then list the imports of `bots.oversight` in each package's main code (`grep -rn 'import ua.org.wikimedia.mediawiki4s.bots.oversight' bots/oversight/src/main`). Expected: each package imports only packages above it in the spec's table.

- [ ] **Step 7: `Main` starts.** Run `sbt "botsOversight/run --help"`. Expected: the usage text.

- [ ] **Step 8: The package map.** In `bots/oversight/CLAUDE.md` replace "The engine" and "The command line" of the first list so that they name the packages, and add the rule. They become:

```markdown
- **The packages**, each using only those before it: `text` (finds and masks the sensitive strings), `site` (the items, the ports, their adapters), `find` (the search), `plan`, `write` (`Applier`, `Verifier`), `run` (one run, from `Options` to `Report`). A new file goes in the package of its job; `oversight` itself has only `Main` and what the specs share.
- **The engine** (`find`, `plan` and `write`) works over the ports `SiteReader`, `SiteWriter` and `Central`: plain values, a failed read or write thrown. `WikiSiteReader`, `WikiSiteWriter` and `WikiCentral` implement them over the bindings.
- **The command line:** `Run` asks and tells through an `Operator` of typed questions and `RunEvent`s and ends with a `RunResult`; `ConsoleOperator` is the terminal's. `Main` is the only place where a `RunResult` becomes an `ExitCode`.
```

  Run `sbt "examples/testOnly *DocumentsSpec"`. Expected: pass (it holds the file's size and links).

- [ ] **Step 9: The build's checks.** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"`. Expected: success.

- [ ] **Step 10: Commit and open the pull request.** One commit for the move, "The oversight bot in packages by job". The description says that only places, `package` and `import` lines and `CLAUDE.md` changed, how that was checked, and how to read the diff (`git diff -M`). Answer and resolve the review threads, report when the checks are green, and wait for the owner's approval to merge.
