# Bots: the deferred minors — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix the points the final reviews of the direct-style, ox and Ctrl-C changes deferred.

**Architecture:** Small fixes in `botsCommon` (`CtrlC`) and `botsOversight` (`Applier`, `Run`,
`Main`), each with a test that fails first; two tests strengthened; docs tidied.

**Tech Stack:** Scala 3.9.0, scalatest, sbt 1.13.1.

**Spec:** [docs/superpowers/specs/2026-12-17-bots-deferred-minors-design.md](../specs/2026-12-17-bots-deferred-minors-design.md)

## Global Constraints

- The bots' rules apply: `sbt "bots/scalafix --check"`, `styleChecks` (warnings fatal), no `var`,
  no `println(` outside `ConsoleOperator.say`, no tuple accessors, no magic numbers.
- Every printed error goes through `SafeError.describe`.
- Tests: `sbt "bots/test"`; formatting: `sbt bots/scalafmtCheckAll scalafmtSbtCheck`.

## Review Focus

- A SIGTERM inside a write window still requests the stop as INT does (only the quit code differs).
- An id with both halves `NotSent` and an id with both halves done keep their outcomes.
- A stop-first block that was itself refused or not sent does not get the entry leftover.
- The edge catch must not swallow `sys.exit` or change the exit codes of results.

---

### Task 1: SIGTERM quits with 143

**Files:** Modify `bots/common/.../CtrlC.scala`, `bots/README.md`; Test `bots/common/.../CtrlCSpec.scala`.

**Interfaces:** Produces `CtrlC.TermCode: Int = 143` and
`CtrlC.handler(stop, onFirst, exit, code: Int): () => Unit`; `install` registers INT with
`QuitCode` and TERM with `TermCode`.

- [ ] Test: "quit with the code it was given outside a window" — `handler(stop, ..., exit, TermCode)()` records `143`; `TermCode shouldBe 143`. Run, see it fail to compile.
- [ ] Implement; README exit codes: `130` Ctrl-C, `143` SIGTERM.
- [ ] `sbt "botsCommon/testOnly *CtrlCSpec"` passes. Commit.

### Task 2: an id with a half not sent reads `NotSent`

**Files:** Modify `bots/oversight/.../Applier.scala` (`suppressAll`); Test `ApplierStopSpec.scala`.

- [ ] Test: "read an id as not sent when its text half was cut after its other half failed" — a
  writer that fails the summaries' step and requests the stop; the revision's id with text and
  comment parts reads `Outcome.NotSent`, `notSent` is true and `Report.state` reads `not applied`.
  Run, see it fail (`Failed`).
- [ ] Implement: `os.find(_.outcome == NotSent).orElse(os.find(_.outcome != Done)).getOrElse(os.head)`; scaladoc of `site` updated.
- [ ] `sbt "botsOversight/testOnly *ApplierStopSpec *ApplierSpec"` passes. Commit.

### Task 3: a stop-first block's entry not hidden is a leftover; the stop-first test forced

**Files:** Modify `bots/oversight/.../Run.scala` (`stoppedFirst`); Test `RunStopSpec.scala`.

- [ ] Test (strengthened): "stop after the stop-first stage without searching" runs with
  `--parallelism 1`; the blocks are exactly `Vector(Done, NotSent)`.
- [ ] Test: "leave a stop-first block whose log entry was not hidden among the leftovers" — a
  writer whose `blockEntry` gives `None`; the leftover of `a` is
  `not searched; block log entry not hidden`. Run, see it fail.
- [ ] Implement from `StopFirst.blocks` (block `Done`, entry present and not `Done`).
- [ ] `sbt "botsOversight/testOnly *RunStopSpec"` passes. Commit.

### Task 4: a fatal error at Main's edge

**Files:** Modify `bots/oversight/.../Main.scala`; Test `bots/oversight/.../MainSpec.scala` (new).

**Interfaces:** Produces `private[oversight] def guarded(body: => ExitCode, err: String => Unit): ExitCode`.

- [ ] Test: "print a fatal error as its class only and exit 1" — `guarded(throw StackOverflowError("Example Street"), lines.add)` gives `ExitCode.SomethingLeft`, the lines are `Vector("stopped: StackOverflowError")`; a body's own code passes through. Run, see it fail to compile.
- [ ] Implement; `main` is `sys.exit(guarded(run(args.toVector), System.err.println).code)`.
- [ ] Test passes. Commit.

### Task 5: FanOutSpec's test proves its name; tidying

**Files:** `FanOutSpec.scala`, `Finder.scala`, `Applier.scala`, `CLAUDE.md`, `docs/code-style-tooling.md`.

- [ ] "leave the other jobs running when one fails": jobs 1 and 2 wait `Quiet` after job 0 failed and return whether they were interrupted; all `Right(false)`.
- [ ] Remove the blank line in `Finder`; reflow `work` if scalafmt keeps it; CLAUDE.md and code-style-tooling.md as the spec says.
- [ ] Full checks: `sbt "bots/test" "bots/scalafix --check" bots/scalafmtCheckAll scalafmtSbtCheck`. Commit.
