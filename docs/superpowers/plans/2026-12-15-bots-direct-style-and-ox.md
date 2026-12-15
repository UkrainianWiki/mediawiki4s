# The bots in direct style, on ox, with an orderly stop: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The bots become plain blocking Scala (no `F[_]`), fan out on ox, and stop in order on
Ctrl-C: writes already started finish, no new one starts, and the run ends with its report.

**Architecture:** Three stacked pull requests. PR 1 removes the effect type from the oversight
engine top-down (callers first, ports last), so every step compiles and the existing specs prove
behaviour unchanged. PR 2 rewrites `FanOut.each` over ox's `par`/`parLimit` and removes `Parallel`.
PR 3 adds a `StopSignal` that a SIGINT/SIGTERM handler sets and the applier reads before each unit
of writes.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, ox 1.1.3 (through the `ox` project, `mediawiki4s-ox`),
scalatest FlatSpec, scalafix (`.scalafix.conf`), `sun.misc.Signal` (module `jdk.unsupported`).

**Spec:** `docs/superpowers/specs/2026-12-15-bots-direct-style-and-ox-design.md`

## Global Constraints

- No `F[_]`, `MonadError`, `sttp.monad` or effect-level for-comprehension anywhere under `bots/`
  once PR 1 lands; ports return plain values; the library (`core`, packs, `mediawiki4s-ox`) is not
  changed.
- The bots' `styleChecks` (fatal warnings) and `.scalafix.conf` (`noVars`, `noNulls`, no `._N`, no
  magic numbers, no `println(`, no raw requests) hold for every commit that ends a task.
- Formatting: `sbt scalafmtCheckAll scalafmtSbtCheck` passes at the end of every task.
- Concurrency specs use observable gates (latches, permits), never sleeps; a timeout only keeps a
  broken run from hanging.
- No names of people, accounts, e-mail addresses, home folders or local paths in files, commits or
  pull requests; the private-strings hook (`core.hooksPath = .githooks`) runs on every commit and a
  hit is fixed, never bypassed.
- Three pull requests; each merged only on the owner's explicit approval, by squash; never push to
  `main`. Every review thread is answered and resolved.
- Ctrl-C exit code when quitting at once: 130. Exit code of a stopped run: 1
  (`RunResult.Unfinished`).
- Every commit ends with the line `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; every
  pull request description ends with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.

## Review Focus

1. A stop requested between a block and the hiding of its own log entry: the entry is still hidden
   (Task 12, `ApplierStopSpec` "finishes a started block with its entry").
2. A stop after a multi-save clean edit whose carrying revisions share a `revisiondelete` request
   with planned suppressions of the same page: only the carrying ids are sent, the planned ones are
   `NotSent` (Task 12, "sends carrying ids alone after a stop").
3. Ctrl-C while one site's write is stuck in `maxlag` retries: the "stopping" line appears at once,
   not when the write ends (Task 11, `CtrlCSpec` "calls onFirst on the first press inside a
   window").
4. An interrupt of `FanOut.each` while a job ignores interrupts for a while: `each` returns only
   after that job has ended (Task 8, "return only once every job has ended").
5. A Ctrl-C at a prompt between the lock from `confirm` and the apply stage: exits at once, never
   prints "stopping" (Task 13, `RunStopSpec` "keeps every prompt outside the windows").

---

## PR 1: direct style (branch `bots-direct-style`, from `main`)

The engine loses its effect type top-down: `Run` is already `Identity`, so the engine objects are
made `Identity`-only first (they still call generic helpers with `F = Identity`), then the helpers,
then the ports and adapters. After each task `sbt bots/test` passes.

### Task 1: Branch, design and plan, scalafix guard

**Files:**
- Add: `docs/superpowers/specs/2026-12-15-bots-direct-style-and-ox-design.md`,
  `docs/superpowers/plans/2026-12-15-bots-direct-style-and-ox.md` (both already written, uncommitted)
- Modify: `.scalafix.conf` (`DisableSyntax.regex`)

**Interfaces:**
- Produces: the guard `effectPolymorphism` that later tasks make pass.

- [ ] **Step 1: Branch**: `git switch -c bots-direct-style` from an up-to-date `main`.
- [ ] **Step 2: Add the guard** to `DisableSyntax.regex` in `.scalafix.conf`:

```hocon
    {
      id = effectPolymorphism
      pattern = "sttp\\.monad|\\bMonadError\\b|\\bF\\[_\\]"
      message = "The bots are direct style: return plain values on Wiki[Identity]; effect polymorphism belongs to the library"
    }
```

- [ ] **Step 3: Run it to see it fail**: `sbt "bots/scalafix --check"`.
  Expected: FAIL, `effectPolymorphism` reported in `Effects.scala`, `FanOut.scala`, `Ports.scala`
  (if it mentions `F[`), the engine files and the three `Wiki*` adapters. Record the file count in
  the commit message.
- [ ] **Step 4: Commit** design, plan and guard:
  `git commit -m "Bots: design and plan for direct style, ox and the orderly stop; guard against effect polymorphism"`.
  (Intermediate commits of this PR may fail the guard; the PR's head must not.)

### Task 2: `Applier` in direct style

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/Applier.scala`
- Modify: `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/ApplierSpec.scala` (type arguments only)

**Interfaces:**
- Consumes: `SiteWriter[Identity]`, `Central[Identity]`, `Parallel[Identity]`, `Dealing.deal[Identity, …]` (still generic until Task 5/6).
- Produces:
  - `Applier.global(central: Central[Identity], name: String, lock: Stop.GlobalLock, texts: Texts): Outcome`
  - `Applier.site(writer: SiteWriter[Identity], name: String, plan: SitePlan, matcher: Matcher, texts: Texts): SiteOutcome`
  - `Applier.site(writers: Vector[SiteWriter[Identity]], parallel: Parallel[Identity], name: String, plan: SitePlan, matcher: Matcher, texts: Texts): SiteOutcome`

- [ ] **Step 1: Rewrite** every `[F[_]]` method of `Applier` for `Identity`: drop
  `(using m: MonadError[F])`, `m.unit(x)` → `x`, `m.suspend(x)` → `x`, the for-comprehension in
  `site` → a sequence of `val`s; `safely`/`safelyClean`/`suppressOne`'s `m.handleError` →
  `try … catch case NonFatal(e) => …` (an `InterruptedException` and fatal errors stay uncaught,
  as today). `Dealing.deal` is called with an explicit `IdentityMonad` given until Task 5.
- [ ] **Step 2: Verify**: `sbt "botsOversight/testOnly *ApplierSpec *RunSpec"`. Expected: PASS with
  no assertion changed.
- [ ] **Step 3: Commit**: `git commit -m "Bots: the applier in direct style"`.

### Task 3: The finder in direct style (`Finder`, `FinderRun`, `History`, `NearMissReader`)

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/{Finder,FinderRun,History,NearMisses}.scala`
- Modify: `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/{FinderSpec,HistorySpec}.scala` (type arguments only)

**Interfaces:**
- Produces:
  - `Finder.find(reader: SiteReader[Identity], sensitive: Sensitive, options: FindOptions, now: Instant): SiteFindings`
  - `Finder.find(readers: Vector[SiteReader[Identity]], parallel: Parallel[Identity], sensitive: Sensitive, options: FindOptions, now: Instant): SiteFindings`
  - `final class FinderRun(readers: Vector[SiteReader[Identity]], parallel: Parallel[Identity], sensitive: Sensitive, options: FindOptions, t0: Instant)` with `def run(seeds: Seeds): Found`
  - `History.carriers(revs: Vector[Rev], matcher: Matcher, reader: SiteReader[Identity]): …` (its current result type without `F`)
  - `final class NearMissReader(inner: SiteReader[Identity], …) extends SiteReader[Identity]`, methods returning plain values; `tap(value)(f)` runs `f` on the value and returns it.

- [ ] **Step 1: Rewrite** top-down: `Finder`, then `FinderRun` (its window fold's `step` returns
  `S`, given to the still-generic `window` as `Identity[S]`), then `History`, then `NearMissReader`.
  Same rules as Task 2, Step 1.
- [ ] **Step 2: Verify**: `sbt "botsOversight/testOnly *FinderSpec *HistorySpec *RunSpec"`.
  Expected: PASS with no assertion changed.
- [ ] **Step 3: Commit**: `git commit -m "Bots: the finder in direct style"`.

### Task 4: `Verifier` in direct style

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/Verifier.scala`
- Modify: `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/VerifierSpec.scala` (type arguments only)

**Interfaces:**
- Produces: `Verifier.verify(operator: SiteReader[Identity], anonymous: SiteReader[Identity], name: String, plan: SitePlan, findings: SiteFindings, sensitive: Sensitive, lock: Option[LockResult]): Verification`

- [ ] **Step 1: Rewrite** as in Task 2, Step 1 (`keep` returns `Seen`).
- [ ] **Step 2: Verify**: `sbt "botsOversight/testOnly *VerifierSpec *RunSpec"`. Expected: PASS.
- [ ] **Step 3: Commit**: `git commit -m "Bots: the verifier in direct style"`.

### Task 5: `Dealing`, `Parallel` and `Effects` without an effect type

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/Dealing.scala`
- Modify: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/FanOut.scala` (`Parallel`)
- Delete: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/Effects.scala`
- Modify: `bots/common/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/FanOutSpec.scala`, and every caller of `Parallel.sequential[…]`/`Parallel[Identity]` in main and test sources

**Interfaces:**
- Produces:
  - `trait Parallel { def all[A](jobs: Vector[() => A]): Vector[A] }`
  - `Parallel.sequential: Parallel` (one after another, in order), `Parallel.threads: Parallel` (as today)
  - `Dealing.deal[W, A, B](workers: Vector[W], parallel: Parallel, items: Vector[A])(pageOf: A => Option[Long])(act: (W, A) => B): Vector[B]`

- [ ] **Step 1: Rewrite** `Parallel` and `Dealing` with the signatures above; replace
  `Parallel.sequential[F]`/`[Identity]` and `Parallel[Identity]` everywhere (`Finder`, `FinderRun`,
  `Applier`, `Run`, `Main`, specs, `OversightContainerSpec`); delete `Effects.scala` and the
  temporary `IdentityMonad` givens of Tasks 2–4.
- [ ] **Step 2: Verify**: `sbt bots/test`. Expected: PASS; `FanOutSpec`'s `Parallel.sequential`
  case asserts the same `Vector(0, 10, 20)`.
- [ ] **Step 3: Commit**: `git commit -m "Bots: Dealing and Parallel without an effect type; Effects removed"`.

### Task 6: Ports and adapters without an effect type

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/{Ports,WikiSiteReader,WikiSiteWriter,WikiCentral,NearMisses,Run,Main,Finder,FinderRun,History,Applier,Verifier}.scala`
- Modify (tests): `FakeSite.scala`, `Forwarding.scala`, `RunScene.scala`, `WikiPortsSpec.scala`, `RunSpec.scala`, `FinderSpec.scala`, `ApplierSpec.scala`, `OversightContainerSpec.scala`, `ContainerSites.scala` (type arguments only)

**Interfaces:**
- Produces:
  - `trait SiteReader`, `trait SiteWriter`, `trait Central` without type parameter; every method returns its former `F[X]` as `X`; `def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S`
  - `final class WikiSiteReader(val site: Site, wiki: Wiki[Identity]) extends SiteReader`, `final class WikiSiteWriter(val site: Site, wiki: Wiki[Identity]) extends SiteWriter`, `final class WikiCentral(wiki: Wiki[Identity]) extends Central`
  - every `SiteReader[Identity]`/`SiteWriter[Identity]`/`Central[Identity]` of Tasks 2–5 becomes `SiteReader`/`SiteWriter`/`Central`

- [ ] **Step 1: Rewrite the ports**, then the adapters: drop `private given m: MonadError[F] = wiki.monad`
  and the `sttp.monad` imports; `wiki.session.userInfo.flatMap { me => … }` → `val me = wiki.session.userInfo` and so on;
  pager reads stay (`wiki.pager(…).take(1)`, `.all`, `.foldLeft`) as they return plain values on
  `Identity`. `Run` loses `private given MonadError[Identity] = IdentityMonad`.
- [ ] **Step 2: Fix the fakes and specs** (type arguments and `sttp.shared.Identity` imports only).
- [ ] **Step 3: Verify**: `sbt bots/test "bots/scalafix --check" scalafmtCheckAll scalafmtSbtCheck`.
  Expected: PASS, and the guard of Task 1 reports nothing.
- [ ] **Step 4: Verify the container end-to-end**: Docker up (see the project memory on Rancher
  Desktop), `MEDIAWIKI4S_CONTAINER_WIKIS=3 scripts/mediawiki-container.sh up`,
  `eval "$(scripts/mediawiki-container.sh env)"` (never print its output),
  `sbt "botsOversight/testOnly *OversightContainerSpec"`, then `scripts/mediawiki-container.sh down`.
  Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Bots: ports and adapters in direct style"`.

### Task 7: PR 1 docs and pull request

**Files:**
- Modify: `CLAUDE.md` (the `botsCommon` entry: no `Effects`; the `botsOversight` entry; the Known
  gaps' bot line "The run is blocking (`Identity` …)": the engine is direct style)
- Modify: `bots/README.md:371-372` ("effect-polymorphic" → "direct style, blocking on virtual threads")
- Modify: `docs/superpowers/specs/2026-12-12-oversight-bot-design.md:409` (a note that the engine is now direct style, linking the new design)

- [ ] **Step 1: Edit** the three documents.
- [ ] **Step 2: Verify**: `sbt bots/test "bots/scalafix --check" scalafmtCheckAll scalafmtSbtCheck`.
  Expected: PASS.
- [ ] **Step 3: Commit, push, open the PR** against `main` ("Bots in direct style: no effect type
  in the engine"), body: what changed, that no assertion changed, the guard, the container run's
  result. Report when CI is green; do not merge.

---

## PR 2: the bots on ox (branch `bots-on-ox`, from `bots-direct-style`)

Opened against `bots-direct-style`; after PR 1's squash, `git merge origin/main` and retarget to
`main`.

### Task 8: `FanOut.each` over ox

**Files:**
- Modify: `build.sbt` (`botsCommon`: `.dependsOn(core % "compile->compile;test->test", ox)`)
- Modify: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/FanOut.scala`
- Test: `bots/common/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/FanOutSpec.scala`

**Interfaces:**
- Produces (signatures unchanged): `FanOut.run[A](sites: Seq[Site], parallelism: Option[Int])(job: Site => A): Vector[(Site, Either[Throwable, A])]`,
  `FanOut.each[K, A](keys: Vector[K], parallelism: Option[Int])(job: K => A): Vector[Either[Throwable, A]]`.
  New guarantee: an interrupt of the caller interrupts every running job, and `each` rethrows only
  once every job has ended. A `NonFatal` failure stays with its key; an `InterruptedException` or a
  fatal error is rethrown and cancels the rest.

- [ ] **Step 1: Write the failing tests** in `FanOutSpec`:
  - `"FanOut.each" should "return only once every job has ended when the caller is interrupted"`:
    three jobs each `countDown` a `started` latch and then wait on a latch never released, catching
    `InterruptedException` and then blocking on a `release` latch the test controls before adding
    their key to an `ended` queue; the caller runs `each` on a virtual thread that records whether
    it threw `InterruptedException` into a `done` queue. The test waits for `started`, interrupts
    the caller, asserts `done.poll(100, MILLISECONDS)` is `null` while `release` is closed, opens
    `release`, then asserts `done` yields the interrupt and `ended` holds all three keys.
  - `it should "leave the other jobs running when one fails"`: with `None`, job 0 throws
    `IllegalStateException` once jobs 1 and 2 have started (latch); jobs 1 and 2 finish after the
    failure (a latch opened by job 0's `finally`); result `Vector(Left(boom), Right(1), Right(2))`.
  - `it should "not hand a job's exception to the uncaught-exception handler"`: with a recording
    `Thread.setDefaultUncaughtExceptionHandler` (restored in `finally`), a failing job leaves the
    record empty.
- [ ] **Step 2: Run them**: `sbt "botsCommon/testOnly *FanOutSpec"`. Expected: the interrupt case
  FAILS (today `each` rethrows without waiting); the other two may already pass.
- [ ] **Step 3: Implement** `each` with `ox.par` (`parallelism = None`) or `ox.parLimit(n)`
  (`Some(n)`, keeping `require(n >= 1, …)`) over
  `keys.map(k => () => try Right(job(k)) catch case NonFatal(e) => Left(e))`; rewrite the scaladoc
  for the new guarantee (no "without waiting").
- [ ] **Step 4: Verify**: `sbt "botsCommon/test" "bots/scalafix --check"`. Expected: PASS, with
  the existing cap, order and refusal cases unchanged.
- [ ] **Step 5: Commit**: `git commit -m "Bots: FanOut on ox's par and parLimit; an interrupt waits for every job"`.

### Task 9: `Parallel` removed

**Files:**
- Modify: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/FanOut.scala` (delete `Parallel`)
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/{Dealing,Finder,FinderRun,Applier,Run,Main}.scala`
- Modify (tests): `FanOutSpec.scala` (drop the `Parallel` cases), `FinderSpec.scala` (drop the
  `Parallel.sequential` comparison at the start of "find what one reader finds"; the threaded one
  stays), `ApplierSpec.scala`, `RunSpec.scala`, `RunScene.scala`, `OversightContainerSpec.scala`
- Modify: `CLAUDE.md` (`botsCommon`: "`FanOut` (every site at once on ox's `par`, an optional cap;
  an interrupt waits for every job)", no `Parallel`), `docs/superpowers/specs/2026-12-15-ox-integration-design.md`
  ("Follow-ups": the bots moved; nothing added to `mediawiki4s-ox`, with the design's reasoning)

**Interfaces:**
- Produces:
  - `Dealing.deal[W, A, B](workers: Vector[W], items: Vector[A])(pageOf: A => Option[Long])(act: (W, A) => B): Vector[B]`: the shares through `FanOut.each(shares, None)`, then the first `Left` in share order thrown, else the results in item order.
  - `Finder.find(readers: Vector[SiteReader], sensitive: Sensitive, options: FindOptions, now: Instant): SiteFindings` (the one-reader overload stays)
  - `Applier.site(writers: Vector[SiteWriter], name: String, plan: SitePlan, matcher: Matcher, texts: Texts): SiteOutcome` (the one-writer overload stays)
  - `Run(…)` without its `parallel` parameter; `FinderRun` likewise.

- [ ] **Step 1: Write the failing test** in `DealingSpec` (new, `bots/oversight/src/test/.../DealingSpec.scala`):
  `"Dealing.deal" should "let every share end before throwing the first failure"`: two workers, the
  call on a virtual thread; worker 0's share adds `"failed"` to a queue and throws; worker 1's share
  waits on a `go` latch and adds `"finished"`, or `"interrupted"` if the wait is interrupted. The
  test takes `"failed"`, asserts that a `poll(100, MILLISECONDS)` yields nothing more (an
  interrupted worker 1 would show at once), opens `go`, then asserts `"finished"` and that the call
  threw worker 0's exception. It does not compile yet (the new signature).
- [ ] **Step 2: Implement** the signatures above and remove `Parallel`.
- [ ] **Step 3: Verify**: `sbt bots/test "bots/scalafix --check" scalafmtCheckAll scalafmtSbtCheck`,
  then the container run of Task 6, Step 4. Expected: PASS.
- [ ] **Step 4: Commit, push, open PR 2** against `bots-direct-style` ("Bots on ox: FanOut over
  par, Parallel removed"); report when CI is green; do not merge.

---

## PR 3: the orderly stop (branch `bots-orderly-stop`, from `bots-on-ox`)

Opened against `bots-on-ox`; retargeted to `main` once PR 2 lands.

### Task 10: Check that `sun.misc.Signal` is usable

**Files:** a throwaway file under `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/`, not committed.

- [ ] **Step 1:** Write a scratch object that calls
  `sun.misc.Signal.handle(sun.misc.Signal("INT"), (_: sun.misc.Signal) => ())` and compile it:
  `sbt botsCommon/compile`. Expected: compiles with no warning under `-java-output-version 21` and
  `-Werror`. Delete the file.
- [ ] **Step 2: Decide**: if it compiles, Tasks 11–13 as written. If it does not, use the
  fallback of the design: `CtrlC.install` registers a shutdown hook that calls `stop.request()`
  and joins the run's thread (no second-press force), and Task 14 records that as a known gap.
  Report which path was taken.

### Task 11: `StopSignal` and `CtrlC`

**Files:**
- Create: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/StopSignal.scala`
- Create: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/CtrlC.scala`
- Test: `bots/common/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/{StopSignalSpec,CtrlCSpec}.scala`

**Interfaces:**
- Produces:
  - `final class StopSignal` (over `AtomicBoolean`s): `def request(): Unit`, `def requested: Boolean`, `def inWriteWindow: Boolean`, `def duringWrites[A](body: => A): A` (opens the window, runs `body`, closes it in `finally`; `require(!inWriteWindow)` refuses nesting); `object StopSignal { def apply(): StopSignal }`.
  - `object CtrlC`: `val QuitCode: Int = 130`; `def handler(stop: StopSignal, onFirst: () => Unit, exit: Int => Unit): () => Unit`; `def install(stop: StopSignal, onFirst: () => Unit, exit: Int => Unit): Unit` (registers `handler` for `INT` and `TERM`).
  - The handler's rule: outside a window, or once a stop was requested, `exit(QuitCode)`; else `stop.request()` then `onFirst()`.

- [ ] **Step 1: Write the failing tests**:
  - `StopSignalSpec`: "is not requested at first"; "is requested after request()"; "is in a write
    window only inside duringWrites, also when the body throws"; "refuses a nested window".
  - `CtrlCSpec` (a recording `exit` and `onFirst`): "exits with 130 outside a window" (exits
    `Vector(130)`, `onFirst` not called, not requested); "calls onFirst on the first press inside a
    window" (inside `duringWrites`: requested, `onFirst` called once, no exit, and `onFirst` runs
    before `handler` returns); "exits with 130 on the second press inside a window".
- [ ] **Step 2: Run**: `sbt "botsCommon/testOnly *StopSignalSpec *CtrlCSpec"`. Expected: FAIL to
  compile (types missing).
- [ ] **Step 3: Implement** the interfaces above.
- [ ] **Step 4: Verify**: `sbt botsCommon/test "bots/scalafix --check"`. Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Bots: StopSignal and the Ctrl-C handler"`.

### Task 12: The applier honours a stop

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/{Model,Applier,Report}.scala`
- Test: `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/ApplierStopSpec.scala`

**Interfaces:**
- Consumes: `StopSignal` (Task 11).
- Produces:
  - `Outcome.NotSent` (a new case of `enum Outcome`), rendered `"not sent"` by `Report` (reuse `Report.LockNotSentState`).
  - `Applier.global(central: Central, name: String, lock: Stop.GlobalLock, texts: Texts, stop: StopSignal): Outcome` (`NotSent` when requested before it starts).
  - `Applier.site(writers: Vector[SiteWriter], name: String, plan: SitePlan, matcher: Matcher, texts: Texts, stop: StopSignal): SiteOutcome`; the overloads without `stop` pass `StopSignal()`.
  - `Report.state(plan, outcome, check, declined)` gives `Report.NotApplied` for a wiki whose outcome holds any `NotSent` (block, clean edit or item), before the "not verified" rule.

- [ ] **Step 1: Write the failing tests** in `ApplierStopSpec` (on `FakeSite`, with a writer
  wrapper that calls `stop.request()` at a chosen write):
  - "sends nothing once a stop is requested before the site starts": block, clean edits and
    suppressions all `NotSent`; the fake saw no write.
  - "finishes a started block with its entry": stop requested inside `block`; block `Done`, entry
    hidden (`entry == Some(Done)`), clean edits and suppressions `NotSent`.
  - "finishes a started clean edit with all its saves": stop requested at the first save of a
    two-save clean edit; both saves made; later clean edits `NotSent`.
  - "sends carrying ids alone after a stop": a clean edit whose intermediate revision carries a
    string, and a planned text suppression on the same page; stop requested during that clean
    edit; the carrying revision's item `Done`, every planned item `NotSent`, the fake saw one
    `revisiondelete` holding only the carrying id.
  - "keeps a clean edit not sent out of the hand-offs": its `CleanOutcome` is `NotSent`, no
    `CleanEditStopped` hand-off, the base revision's planned text suppression is still listed (and
    `NotSent`).
  - "gives a site with a NotSent write the state not applied" (on `Report.state`).
- [ ] **Step 2: Run**: `sbt "botsOversight/testOnly *ApplierStopSpec"`. Expected: FAIL (no
  `stop` parameter, no `NotSent`).
- [ ] **Step 3: Implement**: `stop.requested` is read before the block (the entry's hiding follows
  a sent block whatever the flag), before each clean edit, and in `send` for each request: after a
  stop, a request is cut to the ids of `followUp.carrying` and the others become `NotSent` items;
  `afterCleaning` treats a `NotSent` clean edit as "saved nothing, not failed" (no hand-off, the
  base text suppression kept).
- [ ] **Step 4: Verify**: `sbt bots/test "bots/scalafix --check"`. Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Bots: the applier stops between units of writes"`.

### Task 13: Write windows in `Run`, the stopped run, `Main` wiring

**Files:**
- Modify: `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/{Run,Operator,ConsoleOperator,Main}.scala`
- Test: `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/RunStopSpec.scala`

**Interfaces:**
- Consumes: `StopSignal`, `CtrlC` (Task 11), `Applier.global`/`site` with `stop` (Task 12).
- Produces:
  - `Run(…, stop: StopSignal, clock: () => Instant)`.
  - `RunEvent.RunStopped`: told once, when a window closes with a stop requested; `ConsoleOperator`
    prints "stopped: the writes in flight have ended; nothing more is sent".
  - `Main`: `CtrlC.install(stop, () => terminal.println("stopping after the writes in flight; press Ctrl-C again to quit at once"), code => sys.exit(code))`
    before the run.

- [ ] **Step 1: Write the failing tests** in `RunStopSpec` (on `RunScene`, a recording `Operator`
  and a writer that requests the stop at its n-th write):
  - "stops after the stop-first stage without searching": `--stop-first`, stop at the first block;
    the result is `Unfinished` with leftovers holding the lock or block outcomes and every wiki
    `not searched`, `planSaved = false`; no `PlanShown`, no `SitePlanShown`; `RunStopped` told.
  - "skips the remaining prompts and the apply after a stop during the lock from confirm": per-wiki
    confirmation, stop requested inside `Central.lock`; no `confirmSite` asked; every wiki
    `not applied`.
  - "stops the apply and skips the verification": stop at the second write of the apply; no
    `NotVerified`/verifier read happened; the report's states hold `not applied` for wikis with a
    `NotSent` write and `not verified` for the others; `ExitCode.of(result) == SomethingLeft`.
  - "keeps every prompt outside the windows": a recording `Operator` asserts `stop.inWriteWindow`
    is `false` at every question it is asked.
- [ ] **Step 2: Run**: `sbt "botsOversight/testOnly *RunStopSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement**: windows (`stop.duringWrites`) around the stop-first lock and blocks
  (after `confirmStopFirst`), around `sendLock` in `confirm`, and around the apply's `FanOut.each`
  (after the last `confirmSite`); after each window, `if stop.requested` the run tells `RunStopped`
  and returns the stopped result for that stage, as the design's "After a stop" lists. `Main`
  creates the `StopSignal`, installs `CtrlC` and passes it to `Run`.
- [ ] **Step 4: Verify**: `sbt bots/test "bots/scalafix --check" scalafmtCheckAll scalafmtSbtCheck`.
  Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Bots: Ctrl-C finishes the writes in flight and ends with the report"`.

### Task 14: Manual check, docs, pull request

**Files:**
- Modify: `bots/README.md:369-370` (the Ctrl-C known gap → the rule: the first Ctrl-C during the
  writes finishes those started, the follow-ups that cover the bot's own writes included, and ends
  with the report, exit 1; outside the writes, or a second time, it quits at once with 130; a
  second Ctrl-C, SIGKILL or a crash still leaves the writes in flight unreported: rerun)
- Modify: `CLAUDE.md` (the Known gaps' bot line on interrupts; `botsCommon` lists `StopSignal`, `CtrlC`)

- [ ] **Step 1: Manual check against the container** (three wikis, as in Task 6, Step 4): stage
  the attack as `OversightContainerSpec` does, run the bot with `java -cp "$CP" …Main …` as bots/README.md shows (not `sbt run`, whose forked JVM sbt may end itself on Ctrl-C, cutting the orderly stop) in a
  terminal, press Ctrl-C once during the apply. Expected: the "stopping" line at once, the report,
  exit code 1, `NotSent` items listed; a rerun finishes the work. Then press Ctrl-C twice in a
  second run: exit 130. Record the result (no names or credentials) for the PR body.
- [ ] **Step 2: Edit** the docs.
- [ ] **Step 3: Verify**: `sbt bots/test "bots/scalafix --check" scalafmtCheckAll scalafmtSbtCheck`.
  Expected: PASS.
- [ ] **Step 4: Commit, push, open PR 3** against `bots-on-ox` ("Bots: an orderly stop on
  Ctrl-C"), the manual check's result in the body; report when CI is green; do not merge.
