# Ox integration and the `integrations/` directory

## Intent

[Ox](https://ox.softwaremill.com) is SoftwareMill's direct-style library for Scala 3: blocking code on
virtual threads, structured concurrency, and `Flow`, a lazy stream. Callers who write direct-style
code should get a stream over a pager the way cats-effect, ZIO and pekko callers already do. The
four effect-library adapters (cats, zio, pekko, ox) are grouped in one directory, `integrations/`,
so that the root stays readable as more adapters arrive.

## Goals

- A published artifact `mediawiki4s-ox` with one import,
  `ua.org.wikimedia.mediawiki4s.ox.syntax.*`, which adds `pager.flow`: an ox `Flow[A]` over a
  `Pager[Identity, A]`.
- `cats/`, `zio/` and `pekko/` move to `integrations/cats/`, `integrations/zio/` and
  `integrations/pekko/`. The new module goes in `integrations/ox/`.
- Tests show that interrupting a running flow (how ox cancels a fork) releases everything the
  pipeline holds.

## Non-goals

- No ox runtime of its own. Core's `ApiRuntime.identityRuntime` is the runtime: ox code calls the
  blocking API (`wiki.call`, `wiki.pages.edit`, ...) directly, on the plain `DefaultSyncBackend`.
  No dependency on sttp's own `ox` module.
- No other helpers (a `Wiki` whose backend is closed with an ox scope, `pager.channel`, `par` over
  pages). **Follow-up:** reconsider them when the bots move to ox (see below).
- No change to the bots. They are being refactored now; moving `FanOut`/`Parallel` onto ox is a
  separate piece of work after that.

## Anti-goals

- A change of artifact names, sbt project ids or packages through the move: the published
  coordinates (`mediawiki4s-cats`, `-zio`, `-pekko`) and the imports stay the same.
- A stream that requests ahead of its consumer, or that keeps going after the flow is cancelled.

## Approaches

1. **`pager.flow` only (chosen).** It matches the pekko module (one stream method over a runtime
   core already has). Everything else already works from ox code.
2. **`pager.flow` plus small ox helpers** (a scoped `Wiki`, a channel). Each is a line or two of ox
   for the caller, and it would become API we keep stable from the first release. Recorded as a
   follow-up for when the bots start using ox, which will show which helpers are really needed.
3. **An ox-native `ApiRuntime`** on ox's own locks, timers and retry tools. Rejected: the blocking
   runtime already responds to ox's interrupts, and a second runtime would mean twice the pacing and
   retry code to test and keep stable.

## Design

### Directory and build

- `integrations/{cats,zio,pekko,ox}/`, moved with `git mv` in a commit of its own, before the ox
  commit, so the history shows a pure move. In `build.sbt` only the `.in(file(...))` paths change.
- A new aggregate project `integrations` (as `bots` is) that aggregates the four. Root aggregates
  `integrations` instead of the three projects. The `integrations` aggregate is unpublished
  (`publish / skip`, `compatNotPublished`).
- `extractDepSources` adds `ox`.
- Every current reference to the old paths is updated: `CLAUDE.md` (modules list and the testing
  notes), `CONTRIBUTING.md` if it names them, CI if it names them. The historical plans and specs
  under `docs/superpowers/` and `docs/research/` stay as they were written.

### `mediawiki4s-ox`

- Project `ox`, `integrations/ox/`, `name := "mediawiki4s-ox"`, `compatSettings`,
  `integrationSettings`, `dependsOn(core % "compile->compile;test->test")`.
- Dependency `"com.softwaremill.ox" %% "core" % OxVersion` with `OxVersion = "1.1.3"`. It was
  checked on 2026-12-15: ox 1.1.3 is built on Scala 3.9.0 (ours), needs JDK 21 (ours), and its only
  compile dependency besides the Scala library is `com.softwaremill.jox:channels`.
- The package is `ua.org.wikimedia.mediawiki4s.ox`, so the library's own package is `_root_.ox`
  inside it (as `_root_.cats` in the cats module).
- `object syntax` with
  `extension [A](pager: Pager[Identity, A]) def flow: Flow[A]`. The flow:
  - is cold: nothing is requested until it runs, and each run starts from the first page;
  - requests the next response only after the previous batch's items have been emitted (`emit`
    returns only when downstream has processed the element);
  - fails with the pager's exception (`ApiError`, `DecodeError`, ...) as thrown, including a throw
    while the request is built;
  - stops on interruption. The blocking runtime's `Thread.sleep` (retry and pacing waits),
    `Semaphore.acquire` (the limiter and the write slot) and the sync backend's HTTP call throw
    `InterruptedException`, and every permit is released in a `finally`.

  Whether to build it with `Flow.usingEmit` or `Flow.unfold` plus `mapConcat` is the builder's call.

### Tests (`integrations/ox/src/test/...`, FlatSpec, `ScriptedBackend.sync`)

- `OxSyntaxSpec`, the counterpart of `PekkoSyntaxSpec`: items across several responses in order;
  laziness (no request before `run`, none after `take(n)` is satisfied for `n` ≥ 1; ox checks the
  count only when an item arrives, so `take(0)` still requests until the first item); a second run
  starts over; failures surface unchanged; `assertExhausted()`.
- Interruption, run inside `supervised` and cancelled with `forkCancellable(...).cancel()`, with
  gates that hold replies (no sleeps, per the testing rules): cancelled while a reply is held, while
  waiting for a limiter permit, in a retry wait, and while a write holds the write slot; and once
  against the real `DefaultSyncBackend` and a loopback server that holds its answer. After each
  cancel, a new request on the same `Wiki` goes through, which shows that no permit or write slot
  was leaked. `ScriptedBackend` has no holding gate, so the ox tests wrap it in a test-local backend
  whose gate is a `CountDownLatch` (interruptible); the published test kit does not change.
- Core's interrupt-safety, audited by reading: no handler in `core/src/main` swallows an
  `InterruptedException` (`NonFatal` does not match it), and the pipeline's catch of `Exception`
  around the send hands it to the retry rules, which treat it as final and rethrow it unchanged.
  One gap: a backend that reports an interrupted socket read as an `SttpClientException` (a
  `SocketException` "Closed by interrupt" on a virtual thread, an `InterruptedIOException`) would
  have a read retried after the cancel. Core is changed so that a failure is never retried when
  its cause chain holds an `InterruptedException` or a `ClosedByInterruptException`, or when the
  thread's interrupt flag is set. An `InterruptedIOException` alone does not count: OkHttp types its
  call timeout so, and a socket timeout is one too; an interrupted read keeps the flag set. The flag
  is read only on a runtime that says an interrupt cancels its calls
  (`ApiRuntime.cancelsByInterrupt`, a member with a default of `false`, `true` for `Identity`): an
  effect runtime cancels without interrupting threads, and a flag left on one of its pool threads
  would otherwise cut an unrelated call's retries short. The token wallet treats such a failure as
  it treats a fetch that declines: it goes to its caller only, and the callers waiting behind it
  fetch for themselves instead of receiving a cancellation that is not theirs.

### Publication and docs

- README: the artifact table gets `mediawiki4s-ox` ("`Flow`s for ox's direct style") and the
  streams paragraph gets the ox import.
- `docs/compatibility.md`: `-ox` joins the list of published artifacts.
- `smoke/`: `"ox"` in its artifacts and a `locally: import ...ox.syntax.*` line; the smoke job's
  Scala matrix (the build's and 3.10.1) covers it.
- `CLAUDE.md`: the module in the modules list, its import beside the cats and zio ones.
- No release baseline exists yet, so `compatCheck` passes for the new artifact. If a release came
  before this lands, the ox project would need an empty baseline until its own first release.

## Follow-ups

- **When the bots move to ox** (after their current refactoring): replace `FanOut` and `Parallel`
  with ox's `supervised`/`par`, and then decide which helpers of approach 2 belong in
  `mediawiki4s-ox` (a `Wiki` whose backend closes with its scope, a channel over a pager), judged by
  what the bots actually needed. **Done** ([the bots on ox](2026-12-15-bots-direct-style-and-ox-design.md)):
  `FanOut` runs on `par`/`parLimit` and `Parallel` is gone. Nothing was added to `mediawiki4s-ox`:
  the bots needed ox itself, a per-site `Either` (their policy) and, for the orderly stop, a flag of
  their own; the bot closes its one backend in `Main`'s `finally` and folds its paged reads in
  place, so neither a scoped `Wiki` nor a channel over a pager was needed.
- **sttp's own `ox` module** (`"com.softwaremill.sttp.client4" %% "ox"`: bodies as `Flow`s,
  WebSockets, server-sent events) stays out of `mediawiki4s-ox`: nothing here uses it, and as of
  sttp 4.1.6 (2026-12-11) it still depends on ox 0.6.1, older than the stable 1.x line that
  `mediawiki4s-ox` uses (tapir is on ox 1.1.2). Reconsider it only for a reader of Wikimedia's
  EventStreams (server-sent events), and only once that module depends on ox 1.x.

## Left to the builder

- `Flow.usingEmit` versus `Flow.unfold`.
- Wording of the scaladoc and README lines.
- The exact gates of the interruption tests.
