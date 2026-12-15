# The bots in direct style, on ox, with an orderly stop

## Intent

The bots (`bots/common`, `bots/oversight`) should read as plain blocking Scala, so that someone
without a background in functional Scala can follow them. Effect polymorphism (`F[_]`,
`MonadError`, for-comprehensions over an effect) belongs to the library, for callers who opt into
it; a bot uses the blocking API (`Wiki[Identity]`) directly.

Today the oversight engine is written over an abstract `F[_]` (about fifteen files: the ports, the
finder, the applier, the verifier, the dealing of work, the wiki adapters), although every port is
created as `Identity`, in `Main` and in every spec, `FakeSite` included. The generality costs
readability and buys nothing.

The follow-up recorded in [the ox design](2026-12-15-ox-integration-design.md) ("Follow-ups") also
lands here: `FanOut` and `Parallel` move onto ox's structured concurrency, and the bot gets a clear
rule for the writes in flight when the operator presses Ctrl-C. Today a Ctrl-C is not caught at
all: the JVM exits, the threads die mid-write, and nothing reports what was sent.

## Goals

- No `F[_]`, `MonadError`, `sttp.monad` or effect-level for-comprehension anywhere under `bots/`;
  the ports return plain values.
- The bots' concurrency on ox (`par`, `parLimit`): each site's failure stays with its site; an
  interrupt of the caller reaches every job and the call returns only once they have all ended.
- **Ctrl-C during the writes finishes the writes already started, starts no new one, and ends with
  the report** of what was done and what is left (exit code 1). A second Ctrl-C quits at once.
- A decision, recorded in the ox design, on which helpers (if any) belong in `mediawiki4s-ox`.

## Non-goals

- No change to the library (`core`, the packs, `mediawiki4s-ox`); the library stays
  effect-polymorphic.
- No change to what the bot finds, plans, writes or reports, apart from the stop.
- No graceful handling of Ctrl-C outside the writes: reading, planning and prompting hold nothing
  that a stop would lose, so a Ctrl-C there exits at once, as today.
- No parallel opening of the writers in `Sites.open` and no other new concurrency.

## Anti-goals

- A bot that still needs a reader to know what a monad is.
- An interrupt that cuts a write the bot has started (the outcome lost) on the first Ctrl-C.
- A stop that loses the report: the operator must see what was sent before the bot exits.
- A failure on one site that cancels the work on the others.

## Constraints

- The bots' `styleChecks` (fatal warnings) and the scalafix rules of `.scalafix.conf` (`noVars`,
  no tuple accessors, no magic numbers, no `println` outside the front end, no raw requests) apply
  to every change.
- Three pull requests, stacked, each green and reviewable on its own, each merged only on the
  owner's approval (CLAUDE.md, "Pull requests"). This design document goes in the first.
- Concurrency specs hold replies and use observable gates, never sleeps, and pass on a one-thread
  pool (CLAUDE.md, "Testing").
- No personal data or local paths in any file or commit (CLAUDE.md, "Privacy rules").

## Approaches

1. **Direct style first, then ox, then the stop (chosen), as three pull requests.** The engine loses
   `F[_]` in a change of shape that the existing specs check unchanged but for type arguments; then
   `FanOut` moves onto ox; then the stop. The owner chose this, and chose three pull requests over
   three commits of one.
2. **Ox only, keeping the generic engine.** A small diff, but the monad code the owner wants gone
   stays. Rejected.
3. **One pull request of three commits.** Rejected by the owner in favour of three pull requests.

For the stop, two mechanisms were weighed:

- **ox's `OxApp`** turns SIGINT into an interrupt of the main fork and waits for it, at most
  `shutdownTimeout` (10 s by default). It unwinds the run with `InterruptedException`: the run's
  report is lost unless every stage catches the interrupt, the wait is bounded by a timeout rather
  than by the writes, and a second Ctrl-C cannot force anything while the JVM is shutting down.
  Rejected for this bot.
- **A stop flag set by a SIGINT handler (chosen).** The first Ctrl-C during the writes sets a flag
  that the engine reads before each write; nothing is interrupted, so a started write runs to its
  end and the run ends normally with its report. A second Ctrl-C exits at once. With nothing
  interrupted, ox's `uninterruptible` is not needed.

## Design

### Pull request 1: direct style

- **Ports** (`Ports.scala`): `SiteReader`, `SiteWriter` and `Central` lose their type parameter;
  each method returns its value (`def contributions(name: String): Vector[Rev]`,
  `def operator: UserInfo`). `window` becomes
  `def window[S](since: Instant, zero: S)(step: (S, Vector[Change]) => S): S`, still folded one
  answer at a time.
- **Engine** (`Finder`, `FinderRun`, `FinderItems`, `History`, `NearMisses`, `Applier`,
  `Verifier`, `Dealing`, `Run`): drop `[F[_]]`, `(using MonadError[F])`, `m.unit`, `m.suspend`,
  and turn effect `map`/`flatMap`/for-comprehensions into `val`s, `if`, `match`, `foldLeft` and
  `map` over collections. `safely` and `safelyClean` become `try … catch case NonFatal(e) => …`,
  which keeps today's rule: an `InterruptedException` or a fatal error is not caught.
- **Adapters** (`WikiSiteReader`, `WikiSiteWriter`, `WikiCentral`): take a `Wiki[Identity]` and
  call the blocking API directly (`wiki.call(...)`, `wiki.pager(...).all`, `.take`, `.foldLeft`).
- **`botsCommon`**: `Effects.scala` is deleted. `Parallel` loses its type parameter in this pull
  request (`Parallel.sequential`, `Parallel.threads`, both plain); it goes in pull request 2.
- **Tests**: `FakeSite`, `Forwarding`, `RunScene` and the specs drop `[Identity]` and
  `sttp.shared.Identity`; no assertion changes. Any spec that changes beyond types is a sign that
  behaviour changed, and the pull request explains it.
- **Guard**: a `DisableSyntax.regex` entry in `.scalafix.conf` (`id = effectPolymorphism`) refuses
  `sttp.monad`, `MonadError` and `F[_]` in the bots, with a message pointing at this rule.
- **Docs**: CLAUDE.md's `botsOversight` and `botsCommon` entries and the Known gaps' line on the
  bot ("blocking, `Identity`") say "direct style"; the oversight design's line 409 ("the core stays
  polymorphic") gets a note that the engine is now direct style; `bots/README.md`'s "effect-
  polymorphic" line is replaced.

### Pull request 2: the bots on ox

- `botsCommon` depends on the `ox` project (`mediawiki4s-ox`, so one ox version for the build).
- **`FanOut.each(keys, parallelism)(job)`** keeps its signature and its result
  (`Vector[Either[Throwable, A]]`, in key order) and is written over ox: each job is
  `() => try Right(job(k)) catch case NonFatal(e) => Left(e)`, run with `par` (no cap) or
  `parLimit(n)` (`Some(n)`). So a site's failure stays with its site and never cancels another; an
  `InterruptedException` or a fatal error is not caught, so ox cancels the rest and rethrows.
  **An interrupt of the caller interrupts every job and `FanOut` returns (by rethrowing) only once
  they have all ended**: the "without waiting" of today goes. `FanOut.run` stays as it is.
- **`Parallel` is removed.** `Dealing.deal(workers, items)(pageOf)(act)` runs the workers' shares
  through `FanOut.each` with no cap and then throws the first failure in share order, as
  `Parallel.threads` does today (the shares all end first, so a failed read on one worker never
  interrupts a write on another). `Finder.find`, `Applier.site` and `Run` lose their `parallel`
  parameter; the one-reader and one-writer overloads stay, dealing to a single worker.
- **Tests** (`FanOutSpec`, gates, no sleeps): results in key order; the cap holds (with `Some(2)`
  never more than two jobs inside the gate); one job's failure leaves the others to finish with
  their results; an interrupt of the caller interrupts the running jobs and `each` returns only
  after each has ended (each job records its end before the caller's catch reads it); a failed
  job's exception never reaches the thread's uncaught-exception handler. `Dealing`'s and the
  finder's specs that use several workers keep passing.
- **Docs**: CLAUDE.md's `botsCommon` entry (`FanOut` on ox, no `Parallel`); the ox design's
  "Follow-ups" records the decision below.

**`mediawiki4s-ox` gets nothing.** What the bots needed was ox itself (`par`, `parLimit`), a
per-site `Either` (a bot's policy, four lines) and a stop flag (the bot's policy for its own
writes). A `Wiki` closed with a scope and a channel over a pager were not needed: the bot closes
its one backend in `Main`'s `finally`, and its paged reads fold in place. The ox design's
follow-up is closed with that reasoning.

### Pull request 3: the orderly stop

- **`Stop`** (`botsCommon`): a flag the front end sets and the engine reads:
  `final class Stop` over an `AtomicBoolean`, with `request(): Unit` and `requested: Boolean`;
  `Stop.never` for the specs and callers that do not stop.
- **Write windows**: `Run` marks the stretches where writes are sent through a `Stop` method
  `duringWrites[A](body: => A): A` that records that a window is open. A window holds writes only,
  never a prompt (a console read is not interrupted, so a Ctrl-C at a prompt must exit at once):
  - the "stop first" stage's lock and blocks, opened after `confirmStopFirst` is answered;
  - the global lock that `RunSession.confirm` sends when the operator takes it, a window of its
    own between the prompts;
  - the apply stage, opened after the last `confirmSite` is answered.
- **The SIGINT handler** (`botsCommon`, `CtrlC.install(stop, onFirst, exit)`, installed by `Main`):
  - outside a write window: `exit(130)` at once (what the JVM does today);
  - the first press inside a window: `stop.request()` and `onFirst()`, which in `Main` prints
    "stopping after the writes in flight; press Ctrl-C again to quit at once" (the front end
    prints, as the `println` rule wants);
  - a second press: `exit(130)`.
  The same handler takes SIGTERM. It uses `sun.misc.Signal` (module `jdk.unsupported`); the plan's
  first task checks that it compiles under `-java-output-version 21` and the bots' fatal warnings.
  **Fallback** if it cannot: a shutdown hook that requests the stop and waits for the run to end
  (no second-press force; the operator kills the process instead), recorded as a known gap.
- **The engine reads the flag before each unit of writes it starts**: in `Applier`, before the
  block, each clean edit and each planned `revisiondelete`; in `Run`, before the lock. A unit not
  started gets the new `Outcome.NotSent`. **A unit runs to its end once started, together with
  the follow-up writes that cover what the bot itself just did** (the owner's choice: the bot never
  leaves exposed what it caused):
  - a block, and the hiding of its own log entry (`hideEntry`);
  - a clean edit, all its saves (they are one page's, and a clean edit cut between undo and
    redaction is what `CleanEditStopped` already hands off), and the text suppression of the
    revisions it saved that still carry a string (`CleanResult.carrying`), which are sent even
    after a stop.
- **A `NotSent` clean edit is not a hand-off**: `afterCleaning` treats it as not applied (rerun),
  never as `CleanEditStopped`, and keeps the planned text suppression of its base revision (which
  is then `NotSent` too).
- **After a stop** (checked when a window closes) nothing more is read, asked or written, and the
  run ends with `RunResult.Unfinished`, exit code 1, after a `RunEvent` telling the operator that
  the run stopped:
  - a stop in the "stop first" stage: no search, no plan, no prompt, no apply, no verification.
    The leftovers are the stop-first outcomes (the lock and each block, `NotSent` where not
    started) and every wiki `not searched`; the full report, which needs a plan, is not rendered,
    and `--plan-out` saves nothing (there is no plan; `planSaved` is false);
  - a stop during the lock sent from `confirm`: the remaining `confirmSite` prompts and the whole
    apply stage are skipped, every wiki `not applied`; the report renders the plan as usual;
  - a stop in the apply stage: no verification; every applied wiki `not verified`, every wiki with
    a `NotSent` write `not applied`; the report renders the plan as usual, and `--plan-out` saves
    it as before.
- **Tests**: `RunSpec` with a `FakeSite` writer that requests the stop at its n-th write: that
  write is `Done` in the report, the later ones `NotSent`, nothing is verified, the result is
  `Unfinished`; a stop in the "stop first" stage skips the search and the prompts; a stop during
  the lock from `confirm` skips the remaining prompts and the apply; a stop at a block still hides
  its entry, and a stop inside a multi-save clean edit still suppresses its carrying revisions; a
  clean edit not sent is not a hand-off. `CtrlCSpec` drives the
  handler's logic with a fake `exit` (no real signal): outside a window, inside once, inside twice.
  A manual check against the container (start an apply, press Ctrl-C) is described in the plan and
  its result given in the pull request.
- **Docs**: `bots/README.md`'s known gap on Ctrl-C is replaced by the rule above, with what remains
  (a second Ctrl-C, SIGKILL or a crash still leaves the writes in flight unreported: rerun);
  CLAUDE.md's Known gaps line for the bot likewise.

## Calls made in this design (not discussed with the owner)

- Ctrl-C outside the write windows exits at once, as today.
- SIGTERM is handled like SIGINT.
- A clean edit, once started, finishes all its saves.
- After a stop the bot does not verify.
- A stop in the "stop first" stage ends the run before the search, with a short list of leftovers
  instead of the full report.
- Windows hold writes only; every prompt is outside them, so a Ctrl-C at a prompt exits at once.
- A clean edit not sent is "not applied, rerun", never a hand-off.
- A fatal error (not `NonFatal`) in one site's job now ends the run instead of staying with the
  site.
- The bots depend on `mediawiki4s-ox` rather than on ox directly.
- The scalafix guard against effect polymorphism in the bots.

## Left to the builder

- The names `Stop`, `CtrlC`, `Outcome.NotSent` and the stop's `RunEvent`.
- How `Run` threads the window and the flag through its stages.
- The wording of the operator's lines and the docs.
- The exact gates of the concurrency tests.
