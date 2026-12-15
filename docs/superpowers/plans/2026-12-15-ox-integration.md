# Ox integration and the `integrations/` directory: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Move the cats, zio and pekko adapters under `integrations/`, and add `mediawiki4s-ox`,
whose one import gives `pager.flow`, an ox `Flow[A]` over a blocking pager, with interruption by ox
shown to release everything the pipeline holds.

**Architecture:** The move is a pure `git mv` plus path changes in `build.sbt` and an unpublished
`integrations` aggregate. The ox module has no runtime of its own: it reuses core's
`ApiRuntime.identityRuntime` and adds one extension over `Pager[Identity, A]`. Core gets one small
change so that a failure caused by an interrupt is never retried.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, ox 1.1.3 (`com.softwaremill.ox` %% `core`), sttp client4
4.0.22 (`DefaultSyncBackend`), ScalaTest 3.2.20 (FlatSpec).

**Spec:** `docs/superpowers/specs/2026-12-15-ox-integration-design.md`

## Global Constraints

- Artifact names, sbt project ids and packages of `cats`, `zio` and `pekko` do not change; only the
  directories do.
- `OxVersion = "1.1.3"`; artifact `mediawiki4s-ox`; package `ua.org.wikimedia.mediawiki4s.ox`, in
  which the library is `_root_.ox`; import `ua.org.wikimedia.mediawiki4s.ox.syntax.*`.
- No dependency on sttp's own `ox` module; no ox-native `ApiRuntime`; no helpers beyond `pager.flow`.
- No change under `bots/`.
- Historical documents under `docs/superpowers/` and `docs/research/` keep the old paths.
- Repository privacy rules (CLAUDE.md): no names, home folders or local paths in files or commit
  messages; test data uses `ExampleUser`, `example.org`. The private-strings hook must pass; never
  `--no-verify`.
- Tests: concurrency is gated (latches), never by sleeping; every scripted spec ends with
  `assertExhausted()`.
- Each commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- `sbt scalafmtCheckAll scalafmtSbtCheck` passes after every task.

## Review Focus

1. A sync backend that reports an interrupted socket read as an `SttpClientException`: the read
   must not be retried after the cancel (Task 2, two tests).
2. A flow run twice: the second run starts from the first page (Task 3, "start over").
3. A flow cancelled while queued at the limiter: its request is never sent (Task 4, limiter test).
4. Downstream failing mid-flow (a `map` that throws): no further request, the same exception
   surfaces (Task 3, "downstream failure").
5. A cancel against the real `HttpClient`-based backend, not just the script (Task 4, loopback
   test).

---

### Task 1: Move the adapters under `integrations/`

**Files:**
- Move: `cats/` → `integrations/cats/`, `zio/` → `integrations/zio/`, `pekko/` →
  `integrations/pekko/` (`git mv`, whole directories)
- Modify: `build.sbt` (`.in(file(...))` of `cats`, `zio`, `pekko`; new `integrations` aggregate;
  `root` aggregate)
- Modify: `CLAUDE.md` (the modules list names no paths for the adapters today; add one sentence
  under "Modules" that the effect-library adapters live in `integrations/{name}/`)

**Interfaces:**
- Produces: `lazy val integrations = project.in(file("integrations")).aggregate(cats, zio, pekko)`
  with `compatNotPublished, publish / skip := true` (Task 3 adds `ox` to it); `root` aggregates
  `integrations` in place of `cats, zio, pekko`.

- [ ] **Step 1: Move the directories**

Run: `git mv cats integrations/cats && git mv zio integrations/zio && git mv pekko integrations/pekko`
(create `integrations/` first with `mkdir integrations`).

- [ ] **Step 2: Update `build.sbt`** as in Interfaces. The `integrations` project follows the
  shape of `bots` (`build.sbt`, `lazy val bots`).

- [ ] **Step 3: Verify the build and the tests of the moved projects**

Run: `sbt "projects" "integrations/test" scalafmtSbtCheck compatCheck`
Expected: `projects` lists `cats`, `zio`, `pekko`, `integrations`; all tests pass; both checks pass.
Then `git status` shows only renames plus `build.sbt` and `CLAUDE.md`.

- [ ] **Step 4: Commit** (alone, so history shows a pure move)

```bash
git add -A integrations cats zio pekko build.sbt CLAUDE.md
git commit -m "The effect-library adapters move under integrations/

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 2: A failure caused by an interrupt is never retried

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/api/Pipeline.scala` (`retryDelay`,
  around line 199; `attempts`, around line 425)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/api/PipelineSpec.scala` (beside the
  `"retryDelay"` cases, around line 567)

**Interfaces:**
- Produces: `Pipeline.retryDelay(...)` returns `None` for an interrupt-caused failure (signature
  unchanged); `Pipeline.interrupted(failure: Throwable): Boolean` (private to `Pipeline`'s
  companion, `private[api]` so the spec can call it).

- [ ] **Step 1: Write the failing tests**

```scala
it should "never retry a failure that an interrupt caused" in {
  val policy = RetryPolicy()
  val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
  def read(cause: Exception) = new SttpClientException.ReadException(request, cause)
  Pipeline.retryDelay(policy, false, new InterruptedException, None, 1) shouldBe None
  Pipeline.retryDelay(policy, false, read(new java.io.InterruptedIOException), None, 1) shouldBe None
  Pipeline.retryDelay(
    policy, false, read(new java.nio.channels.ClosedByInterruptException), None, 1
  ) shouldBe None
  // a socket timeout is an InterruptedIOException too, and stays retryable
  Pipeline.retryDelay(policy, false, read(new java.net.SocketTimeoutException), None, 1) shouldBe
    Some(5.seconds)
}

it should "not retry a read while the thread is interrupted, and rethrow the failure as it is" in {
  val request = sttp.client4.basicRequest.get(TestWiki.config.endpoint)
  val closed = new SttpClientException.ReadException(
    request, new java.net.SocketException("Closed by interrupt")
  )
  val (pipeline, backend, time) =
    fixture(Step.api("action" -> "query")(Reply.fail(closed)), Step.api("action" -> "query")(ok))()
  Thread.currentThread().interrupt()
  try (the[SttpClientException.ReadException] thrownBy pipeline.run(q)) should be theSameInstanceAs closed
  finally Thread.interrupted() // clear the flag for the next test
  (backend.sent.size, time.slept) shouldBe (1, Vector.empty)
}
```

`fixture`, `q` and `ok` are the spec's existing helpers (see the `"retryDelay"` case); adapt the
argument list to `fixture`'s actual shape. The second step stays unsent, so do not call
`assertExhausted()` here; the `sent.size` check stands in for it.

- [ ] **Step 2: Run them to verify they fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.api.PipelineSpec"`
Expected: the two new cases FAIL (the `InterruptedIOException`/`ClosedByInterruptException` reads
get `Some(5.seconds)`; the interrupted read is retried, `sent.size` 2).

- [ ] **Step 3: Implement**

- `interrupted(failure)`: true when the cause chain (follow `getCause`, stop at a cycle) holds an
  `InterruptedException`, a `java.nio.channels.ClosedByInterruptException`, or a
  `java.io.InterruptedIOException` that is not a `java.net.SocketTimeoutException`.
- `retryDelay`: first case `case f if interrupted(f) => false`, before the 429 case.
- `attempts`: a retryable failure while `Thread.currentThread().isInterrupted` fails with the
  failure as it is (the `None` branch), checked before the `maxAttempts` case. Add a line to the
  scaladoc of `retryDelay`: an interrupt-caused failure is final.

- [ ] **Step 4: Run the core tests**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.api.*"`
Expected: PASS, including the existing `retryDelay` cases.

- [ ] **Step 5: Commit**

```bash
git add core/src/main/scala/ua/org/wikimedia/mediawiki4s/api/Pipeline.scala core/src/test/scala/ua/org/wikimedia/mediawiki4s/api/PipelineSpec.scala
git commit -m "A failure that an interrupt caused is never retried

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 3: `mediawiki4s-ox` and `pager.flow`

**Files:**
- Modify: `build.sbt` (`val OxVersion`, `lazy val ox`, `integrations` aggregate, `extractDepSources`)
- Create: `integrations/ox/src/main/scala/ua/org/wikimedia/mediawiki4s/ox/syntax.scala`
- Create: `integrations/ox/src/test/scala/ua/org/wikimedia/mediawiki4s/ox/OxSyntaxSpec.scala`

**Interfaces:**
- Consumes: `integrations` aggregate (Task 1); `PagerAdapterBehaviours[F]` from core's tests
  (`core/src/test/scala/ua/org/wikimedia/mediawiki4s/api/PagerAdapterBehaviours.scala`).
- Produces:
  `object ua.org.wikimedia.mediawiki4s.ox.syntax { extension [A](pager: Pager[Identity, A]) def flow: _root_.ox.flow.Flow[A] }`

- [ ] **Step 1: Add the project to `build.sbt`**

`val OxVersion = "1.1.3"`; `lazy val ox = project.in(file("integrations/ox"))` with the same
settings shape as `pekko` (`dependsOn(core % "compile->compile;test->test")`, `compatSettings`,
`integrationSettings`), `name := "mediawiki4s-ox"`,
`description := "Ox flows for mediawiki4s in direct style"`, dependencies
`"com.softwaremill.ox" %% "core" % OxVersion` and ScalaTest in `Test`. Add `ox` to the
`integrations` aggregate and `(ox / Test / updateClassifiers).value` to `extractDepSources`. Run
`sbt extractDepSources` once so ox's sources are under `target/dep-sources/com.softwaremill.ox/`
for the signatures used below (`Flow.usingEmit`, `FlowEmit`, `forkCancellable`).

- [ ] **Step 2: Write the failing spec**

`class OxSyntaxSpec extends PagerAdapterBehaviours[Identity]` with:
`type Adapted[A] = Flow[A]`; `runtime = ApiRuntime.identityRuntime`; `monad = IdentityMonad`;
`run(fa) = fa`; `adapt(p) = p.flow`; `take(s, n) = s.take(n)`; `collect(s) = s.runToList()`;
`emissions(s, probe) = s.map(item => (List(item), probe())).runToList()`;
`emitsBatches = false`. Add three cases of its own:

```scala
"pager.flow" should "start over when it is run again" in {
  val backend = ScriptedBackend.sync(first(page("page1")), second(page("page2")),
                                     first(page("page1")), second(page("page2")))
  val flow = Wiki(TestWiki.config, backend).pager(CategoryMembers("Category:Test")).flow
  flow.runToList() shouldBe flow.runToList()
  backend.sent should have size 4
  backend.assertExhausted()
}

it should "stop requesting when downstream fails, and surface that failure" in {
  val boom = new IllegalStateException("downstream")
  val backend = ScriptedBackend.sync(first(page("page1")))
  val flow = Wiki(TestWiki.config, backend).pager(CategoryMembers("Category:Test")).flow
  (the[IllegalStateException] thrownBy flow.map(_ => throw boom).runToList()) should be theSameInstanceAs boom
  backend.assertExhausted()
}

it should "request nothing when it is built" in {
  val backend = ScriptedBackend.sync()
  val _ = Wiki(TestWiki.config, backend).pager(CategoryMembers("Category:Test")).flow
  backend.sent shouldBe empty
}
```

`first`, `second` and `page` are private to `PagerAdapterBehaviours`: copy the three one-line
helpers into the spec (the parameters are `action=query`, `list=categorymembers`,
`cmtitle=Category:Test`, `cmlimit=max`; the second adds `cmcontinue=page|TOKEN123|456`,
`continue=||`; fixtures `/categorymembers/page1` and `page2`).

- [ ] **Step 3: Run it to verify it fails**

Run: `sbt "ox/testOnly ua.org.wikimedia.mediawiki4s.ox.OxSyntaxSpec"`
Expected: compilation fails, `value flow is not a member of Pager`.

- [ ] **Step 4: Implement `syntax.flow`** in `syntax.scala`

Build it with `Flow.usingEmit`: a loop from `None` that calls `pager.step(continuation)`, emits each
item of the batch, and continues with `batch.next` until it is `None`. Scaladoc (the pekko
module's is the model): cold, nothing requested until the flow runs, each run starts from the first
page, the next response requested only once the previous batch's items have been emitted, a throw
while building the request fails the run, and an interrupt (ox's cancellation) stops it, releasing
the wiki's permits. Object scaladoc: `` `import ua.org.wikimedia.mediawiki4s.ox.syntax.*`. The runtime is core's `ApiRuntime.identityRuntime`. ``

- [ ] **Step 5: Run the spec**

Run: `sbt "ox/testOnly ua.org.wikimedia.mediawiki4s.ox.OxSyntaxSpec"`
Expected: PASS, the shared adapter cases included. If "not request a page that is not consumed"
fails because ox's `take` asks upstream for one more element, stop and report: the adapter's
laziness promise then needs a different construction, decided with the user.

- [ ] **Step 6: Commit**

```bash
git add build.sbt integrations/ox
git commit -m "mediawiki4s-ox: pager.flow, an ox Flow over a blocking pager

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 4: Cancelling a flow releases what the pipeline holds

**Files:**
- Create: `integrations/ox/src/test/scala/ua/org/wikimedia/mediawiki4s/ox/OxInterruptionSpec.scala`
- Create: `integrations/ox/src/test/scala/ua/org/wikimedia/mediawiki4s/ox/HeldBackend.scala`

**Interfaces:**
- Consumes: `syntax.flow` (Task 3); `PipelineTesting.CountingLimiters` (core tests,
  `api/PipelineTesting.scala:106`, `awaitWaiting(n)`); `ScriptedBackend.sync`, `Step`, `Reply`,
  `TestWiki.config`.
- Produces (test-only): `final class HeldBackend(underlying: ScriptedBackend[Identity], holdFirst: Int) extends Backend[Identity]`
  with `entered: CountDownLatch` (counted down when a held request arrives), `release: CountDownLatch`
  (a held request waits on it with `await()`, which throws `InterruptedException` on interrupt),
  `sent: Vector[SentRequest]` from the underlying script. It holds the first `holdFirst` requests and
  passes the rest straight through.

Every case runs in `supervised { ... }`, starts the work with `forkCancellable`, waits on a latch
for the state it targets, calls `cancel()` and checks the result is a `Left` holding an
`InterruptedException`. Config for all: `TestWiki.config.copy(maxConcurrent = 1, writeInterval = Duration.Zero)`.
Each case bounds its waits (`await(5, SECONDS)` failing the test) so a broken case fails instead
of hanging.

- [ ] **Step 1: Write the spec**, one test per case:
  1. **"release the permit when cancelled while a reply is held"**: `HeldBackend(holdFirst = 1)`
     over the categorymembers `page1` step plus the plain step
     `Step.api("action" -> "query")(Reply.json("{}"))` (the "plain request" of every case below is
     `wiki.request(ApiRequest("query"))` against this step); fork
     `wiki.pager(CategoryMembers("Category:Test")).flow.runToList()`; await `entered`; cancel; then
     the plain request succeeds without a hang; `assertExhausted()`.
  2. **"give up waiting for a permit when cancelled, and send nothing"**: runtime
     `CountingLimiters(ApiRuntime.identityRuntime)`; fork A, a plain request held by `HeldBackend`
     (it holds the permit); fork B, the flow; `counting.awaitWaiting(1)`; cancel B; count down
     `release`; join A; then one more plain request succeeds; the script holds exactly A's step and
     the last one, so `assertExhausted()` shows B sent nothing.
  3. **"stop a retry wait when cancelled"**: a runtime wrapping `identityRuntime` whose `sleep`
     counts down a `sleeping` latch and then waits on a latch that never opens; script: the
     categorymembers first step answering `Reply.status(429)`, then a plain step; fork the flow;
     await `sleeping`; cancel; `sent.size` is 1; the plain request then succeeds;
     `assertExhausted()`.
  4. **"release the write slot when a held write is cancelled"**: config also
     `anonymousWrites = true`; `HeldBackend(holdFirst = 1)` over two
     `Step.api("action" -> "purge", "titles" -> "Example one")` steps answering
     `{"batchcomplete":true,"purge":[{"ns":0,"title":"Example one","purged":true}]}`; fork
     `wiki.call(Purge.titles(Seq("Example one")))`; await `entered`; cancel; the second purge
     returns `PurgeResult.Purged`; `assertExhausted()`.
  5. **"stop a real sync backend's request when cancelled"**: a
     `com.sun.net.httpserver.HttpServer` bound to `127.0.0.1` port 0, whose handler counts requests,
     counts down `entered` and waits on `release` before answering the `page1` fixture body; a wiki
     on `DefaultSyncBackend()` with that endpoint (`uri"http://127.0.0.1:{port}/api.php"`); fork the
     flow; await `entered`; cancel; the request count is 1 (no retry); then count down `release`,
     stop the server (`stop(0)`) and close the backend in `finally`.

- [ ] **Step 2: Run it**

Run: `sbt "ox/testOnly ua.org.wikimedia.mediawiki4s.ox.OxInterruptionSpec"`
Expected: PASS. These cases pin behaviour that Task 2 and the runtime should already give; a
failure is a real bug in core: stop and report which case failed and where the interrupt was lost,
and do not loosen the test.

- [ ] **Step 3: Commit**

```bash
git add integrations/ox/src/test
git commit -m "mediawiki4s-ox: a cancelled flow releases the permit, the write slot and the request

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 5: Publication and documentation

**Files:**
- Modify: `README.md` (artifact table near line 14; streams paragraph near line 96)
- Modify: `docs/compatibility.md:3` (list of published artifacts)
- Modify: `smoke/build.sbt:6` (artifact list), `smoke/src/main/scala/smoke/Smoke.scala` (adapter
  block near line 40)
- Modify: `CLAUDE.md` (Modules list: an `ox` entry after `pekko`; the sentence on adapters "written
  once per effect library")

- [ ] **Step 1: Edit the documents**
  - README table row: `` | `mediawiki4s-ox` | `Flow`s over the blocking API, for ox's direct style | ``.
  - README streams paragraph: add "With ox, `import ua.org.wikimedia.mediawiki4s.ox.syntax.*` adds
    `pager.flow`, an ox `Flow` over a `Pager[Identity, A]`." If README carries Scala blocks for the
    others, any new block must compile in `examples` (`DocSnippetsSpec`); a prose line needs none.
  - `docs/compatibility.md`: `-ox` joins the list (the count of published artifacts becomes nine
    wherever a number is stated, including CLAUDE.md's "eight published artifacts" for
    `compatCheck`).
  - smoke: `"ox"` in the list; `locally: import ua.org.wikimedia.mediawiki4s.ox.syntax.*`.
  - CLAUDE.md `ox` entry: "`ox`: `import ua.org.wikimedia.mediawiki4s.ox.syntax.*` adds
    `pager.flow`, an ox `Flow` over a `Pager[Identity, A]`; the runtime is core's
    `identityRuntime`, and a failure caused by an interrupt is never retried."

- [ ] **Step 2: Verify**

Run: `sbt "examples/testOnly *DocSnippetsSpec"`, then
`sbt 'set ThisBuild / version := "0.0.0-SMOKE"' publishLocal` and
`cd smoke && sbt -Dsmoke.scala=3.9.0 -Dsmoke.version=0.0.0-SMOKE run`.
Expected: `DocSnippetsSpec` passes; the smoke run prints `smoke ok`. Afterwards remove
`~/.ivy2/local/ua.org.wikimedia`.

- [ ] **Step 3: Commit**

```bash
git add README.md docs/compatibility.md smoke CLAUDE.md
git commit -m "mediawiki4s-ox in the README, the compatibility policy, the smoke project and CLAUDE.md

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 6: Whole-branch verification

- [ ] **Step 1:** `sbt test scalafmtCheckAll scalafmtSbtCheck compatCheck` passes.
- [ ] **Step 2:** `sbt generateModules` leaves no diff (`git status` clean), as CI's `generated` job
  checks.
- [ ] **Step 3:** every commit went through the private-strings hook (`git config core.hooksPath`
  prints `.githooks`); CI's `private-strings` job checks the pull request again.
- [ ] **Step 4:** Push the branch and open a pull request against `main` (main is protected); do
  not merge it without the owner's approval.
