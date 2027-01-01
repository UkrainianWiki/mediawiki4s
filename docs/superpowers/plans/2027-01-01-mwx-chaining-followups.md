# mwx chaining follow-ups Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix the deferred findings of chaining in `mwx`, and give `list=querypage` an answer key.

**Architecture:** There are two pull requests.
- **PR A** (Task 1, branch `mwx-querypage-key` from `origin/main`) changes a generator input and the regenerated `docs.json`.
- **PR B** (Tasks 2–6, branch `mwx-chaining-followups`, which holds the design) changes only `api/cli` and its documents.

The two are independent.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalatest FlatSpec, ujson.

**Spec:** `docs/superpowers/specs/2027-01-01-mwx-chaining-followups-design.md`

## Global Constraints

- The root `CLAUDE.md` rules hold:
  - scalafmt and `sbt "scalafixAll --check"` must pass: no nested `flatMap`, no tuple accessors, no magic literals, no qualified names, and `// scalafix:ok DisableSyntax.var` on a `var`;
  - warnings are fatal;
  - no personal data or local paths;
  - commits end with the session's attribution lines.
- A change to the generated set goes in a pull request of its own (PR A). Its regenerated files come only from `sbt generateModules`.
- Concurrency tests hold replies and use observable gates, never sleeps, and pass on a one-thread pool.
- Use `SBT_OPTS=-Xmx5g sbt -batch …`, with long output redirected to a file.
- Everything in `cli.mwx` stays `private[mediawiki4s]`.

## Review Focus

1. **The stdin reader thread.** A chain that ends early (at its bound, at a bad row or on a failed request) must not leave the reader thread blocked when the stdin is in memory. `StdinFeed.close` interrupts it, and `Run` closes the feed in a `finally` (Task 2's test 3).
2. **The look ahead.** Looking one line ahead at the bound must never send the batch that line would start. The chain must end right after the look ahead, whatever it finds (Task 3's test 2).
3. **Blank lines.** A blank line after the last full batch is not "more". The look ahead skips blank lines as `stdinRows` does (Task 3's test 3).
4. **Counts.** A row whose array is empty counts once, not once per hole. The counts of a chain with no condition stay as they were (Task 4's test 3 keeps the existing `StepCount`s green).
5. **A parameter without its own limit** (no `lowlimit` in paraminfo) keeps the session's limit (Task 5's test 2).

---

## PR A

### Task 1: an answer key for `list=querypage`

**Files:**
- Modify: `codegen/src/main/resources/id-keys.tsv` (one line, in sorted order).
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala`: a line of `ReadOutside`.
- Regenerated: the `docs.json` files that `sbt generateModules` changes.
- Test: `api/apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/LinksSpec.scala`.

**Interfaces:**
- Consumes: `Links.feeds(module, path)`, as in LinksSpec's `"query+globaluserinfo", "id"` case.
- Produces: the answer key `results[].title`, of kind `PageTitle`, for `query+querypage`.

- [ ] **Step 1: Make the branch.** `git switch -c mwx-querypage-key origin/main`, in a worktree of its own (`git worktree add ../mwx-querypage-key -b mwx-querypage-key origin/main`).
- [ ] **Step 2: Write the failing test** in LinksSpec, after "link the titles of the common first steps to the page set's titles":

```scala
it should "link querypage's titles to the page set's titles" in {
  targets(links.feeds("query+querypage", "results[].title")) should contain(("query", "titles"))
}
```

- [ ] **Step 3: Run it.** `sbt "apidocs/testOnly *LinksSpec"`. Expected: FAIL, because the feeds are empty.
- [ ] **Step 4: Add the key.**
  - Add the line `query+querypage	results[].title	PageTitle` to `id-keys.tsv`, tab-separated and in sorted order.
  - Add `("query+querypage", "results[].title", "no binding yet: apidocs' link graph (mwx's chains)")` to `IdKeyCheck.ReadOutside`, in its order.
  - Run `sbt generateModules`.
- [ ] **Step 5: Run the checks.**

```bash
sbt "apidocs/testOnly *LinksSpec" "core/testOnly *IdKeyCheckSpec" "codegen/test" cli/test
```

Expected: all pass. `git status` shows only `id-keys.tsv`, `IdKeyCheck.scala`, `LinksSpec.scala` and the regenerated `docs.json` files.
- [ ] **Step 6: Commit and open the PR.**
  - The commit is "apidocs: an answer key for list=querypage's titles".
  - PR A's body says it is the generated part of the follow-ups and links the design.

## PR B (branch `mwx-chaining-followups`)

### Task 2: a stop while stdin waits

**Files:**
- Create: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/StdinFeed.scala`
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Run.scala` (`chained` and `stdinRows`).
- Modify: `api/cli/DECISIONS.md`: remove the gap "A chain reads stdin inside its read's window…".
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/StdinFeedSpec.scala` (new) and `RunSpec.scala`.

**Interfaces:**
- Produces: `private[mediawiki4s] final class StdinFeed(lines: Iterator[String], stop: () => Boolean) extends Iterator[String], AutoCloseable`, with a companion `StdinFeed.PollMillis = 100`.
  - A daemon thread named `mwx-stdin` reads `lines` and hands each line over through a `SynchronousQueue`, so it reads at most one line ahead. It hands over an end mark at the end, and a failure mark carrying the exception if `lines` throws.
  - `hasNext` waits for the next mark in `poll(PollMillis)` rounds. It returns `false` once `stop()` is true or at the end, and rethrows a failure.
  - `close()` interrupts the thread.
  - The thread starts on the first `hasNext`.

- [ ] **Step 1: Write the failing tests** in `StdinFeedSpec`.
  1. "hand over the lines in order, then end": `StdinFeed(Iterator("A", "B"), () => false).toVector shouldBe Vector("A", "B")`.
  2. "end when a stop comes while the lines block". `lines` is an iterator whose first `hasNext` is true with `"A"`, and whose second `hasNext` sets an `AtomicBoolean` stop and then waits on a `CountDownLatch` that the test releases in a `finally`. Check that `feed.next() shouldBe "A"` and `feed.hasNext shouldBe false`.
  3. "let its thread go when closed".
     - The blocking iterator's second `hasNext` records `Thread.currentThread()` in an `AtomicReference`, counts down a `blocked` latch, then waits with `latch.await()` (interruptible).
     - The test calls `feed.next()`, starts `feed.hasNext` on a thread of its own (it blocks), awaits `blocked`, then calls `feed.close()`.
     - Expected: `recorded.get.join(10000)` returns with `isAlive` false. The join's bound only keeps a failing run from hanging; a passing run is woken by the interrupt.
  4. "rethrow a failure of the lines": `lines` throws `UncheckedIOException` on its first `hasNext`, and `feed.hasNext` throws the same exception.
- [ ] **Step 2: Run them.** `sbt "cli/testOnly *StdinFeedSpec"`. Expected: FAIL at compile, because `StdinFeed` does not exist.
- [ ] **Step 3: Implement `StdinFeed`** as the Interfaces block says.
- [ ] **Step 4: Run the tests again.** Expected: 4 pass.
- [ ] **Step 5: Write the failing RunSpec test** "end a chain with the signal's status when a stop comes while stdin waits".
  - The `Io` is `Io.streams(out, err, blocking, false, Io.DefaultWidth)`. `blocking` gives `"A"`, then on its second `hasNext` calls `stop.stopIfWriting(ExitStatus.Interrupted) shouldBe true` and waits on a latch released in `finally`.
  - The line is `Vector("query", "prop=info", "titles={}")`, with `ScriptedBackend.sync()`, which has no replies.
  - Expected: `status shouldBe ExitStatus.Interrupted`, and `backend.assertExhausted()`: nothing was sent.
- [ ] **Step 6: Run it.** Expected: it hangs today, so run it with `failAfter(Span(30, Seconds))` around `Run.line`, using `org.scalatest.concurrent.TimeLimits` with the `ThreadSignaler`. Expected: FAIL with a timeout.
- [ ] **Step 7: Wire the feed.**
  - In `Run.chained`, wrap `io.stdin` in `StdinFeed(io.stdin, () => stop.requested)` with `Using.resource`, so the feed is closed when the chain ends however it ends.
  - `stdinRows` takes the feed in place of `io.stdin`.
  - Remove the gap's sentence from `DECISIONS.md`.
- [ ] **Step 8: Run the tests.** `sbt "cli/testOnly *RunSpec *ChainSpec *StdinFeedSpec"`. Expected: all pass.
- [ ] **Step 9: Commit:** "mwx: a stop while stdin waits ends the chain".

### Task 3: Cut only when there is more

**Files:**
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Chain.scala` (`Runner.drive`, `read`).
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/ChainSpec.scala`

**Interfaces:**
- Consumes: the `input: Option[Iterator[Row]]` of `Chain.run`, unchanged.

- [ ] **Step 1: Write the failing tests** in ChainSpec.
  1. "end complete when the input ends at a full batch": the input is `lines(numbered(Limit))`, one reply `info(numbered(Limit))`, and `Extent.FirstAnswer`. Expected: `result.end shouldBe ChainEnd.Complete`.
  2. "say cut when a line follows a full batch, without sending it": the input is `lines(numbered(Limit + 1))`, with one reply. Expected: `ChainEnd.Cut` and `backend.assertExhausted()`.
  3. "take blank lines after a full batch as no more": the input is `numbered(Limit) :+ " "`, with `Row.Line` values built the way `stdinRows` builds them. `stdinRows` leaves out blank lines, so the test builds the iterator with the same `collect` (or calls `Run`'s helper if it is made `private[mwx]`). Expected: `Complete`.
- [ ] **Step 2: Run them.** `sbt "cli/testOnly *ChainSpec"`. Expected: tests 1 and 3 FAIL with `Cut`. Test 2 passes, as it guards the rule.
- [ ] **Step 3: Implement.**
  - `Runner` keeps the input iterator.
  - In `read`, when `isLast && reached`:
    - for a chain of one step (`last == 0`) while the input is still being fed (`draining < 0`), `more` is `token.isDefined || batches(last).nonEmpty || input.exists(_.hasNext)`;
    - otherwise it stays as it is.
  - The `Ended` is thrown at once, so a line the look ahead found is never fed.
- [ ] **Step 4: Run the tests again.** Expected: all of ChainSpec passes. If an existing test asserts `Cut` at an exact batch, it asserted the fault: change it, and ledger a ruling.
- [ ] **Step 5: Commit:** "mwx: a chain is cut only when its input has more".

### Task 4: rows and values left out, counted; stdin lines

**Files:**
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/StepTemplate.scala` (`fill`, `linkedValues`, `units`).
- Modify: `Chain.scala` (`feed`).
- Modify: `Run.scala` (`stdinRows`, `problemLine`).
- Modify: `api/cli/README.md`, the count line of "Values from stdin".
- Test: `StepTemplateSpec.scala`, `RunSpec.scala`, `ChainSpec.scala`

**Interfaces:**
- Produces: `private[mediawiki4s] final case class Fills(units: Vector[Filled], leftOut: Int)`.
  - `StepTemplate.fill(row: Row): Either[RowProblem, Fills]`, where `leftOut` counts the values a condition dropped from a row that still sends others.
  - A row that sends nothing (an empty array in a named or bare field, or every value dropped) is `Left(RowProblem.LeftOut)`, counted once.
  - `Chain.feed` adds `fills.leftOut` to the step's count.

- [ ] **Step 1: Write the failing tests.**
  1. StepTemplateSpec, "leave out a row whose field is an empty array": `step("query", "prop=info", "titles={categories[].title}")`, with `fill(json("""{"categories":[]}""", 1))`. Expected: `Left(RowProblem.LeftOut)`.
  2. StepTemplateSpec, "count the values a condition drops inside an array":
     - the source is a linked field with a file condition;
     - the row's array holds one title in the File namespace and one article;
     - take the pair from `LinksSpec`'s file links, such as a step after `prop=links` filling a bare file-title parameter; LinksSpec and ConditionsSpec name the links with a file condition.
     - Expected: `Right(Fills(Vector(Filled(Vector("File:A.jpg"))), 1))`.
  3. Update every existing `fill(…) shouldBe Right(Vector(…))` to `Right(Fills(Vector(…), 0))`, and keep the existing `StepCount` expectations as they are.
  4. RunSpec, "take a stdin line that is JSON but not an object as a line": stdin is `Vector("{\"title\":\"A\"}", "7")`, with `titles={title}`. Expected: stderr includes `"line 2 of stdin is not a JSON object"`.
  5. RunSpec, "trim the spaces around a stdin line": stdin is `Vector("  A  ")`, with `titles={}`. The scripted step expects `titles=A`.
  6. Change the existing "name a line of stdin that is not JSON for a field" expectation, and ChainSpec's "name a line that is not JSON for a field", to the new text.
- [ ] **Step 2: Run them.** `sbt "cli/testOnly *StepTemplateSpec *RunSpec *ChainSpec"`. Expected: FAIL at compile, because `Fills` does not exist. Once it compiles, tests 1, 2, 4 and 5 fail on their values.
- [ ] **Step 3: Implement.**
  - `fill` returns `Fills`. `units` returns `Left(RowProblem.LeftOut)` when a field gave no value.
  - `linkedValues` returns the kept values and the dropped count.
  - `Chain.feed` adds the count.
  - `stdinRows` strips the line, and makes `Row.Json` only of a `ujson.Obj`.
  - `problemLine`'s `NotJson` text is `s"line $n of stdin is not a JSON object, and a placeholder takes a field of it"`.
  - The README's count sentence says that "left out" counts the rows that sent nothing and the values that a condition dropped from a row.
- [ ] **Step 4: Run the tests again,** with `examples/testOnly *MwxReadmeSpec` too. Expected: all pass.
- [ ] **Step 5: Commit:** "mwx: left-out rows and values counted, stdin lines trimmed".

### Task 5: a parameter's own limit; long values

**Files:**
- Modify: `StepTemplate.scala` (a `limits` field built in `of`, and `capacity`).
- Modify: `Placeholder.scala` (`Template.parse`).
- Test: `StepTemplateSpec.scala`, `PlaceholderSpec.scala`

**Interfaces:**
- Produces:
  - `private[mediawiki4s] final case class ValueLimits(low: Int, high: Int)`;
  - `StepTemplate` gains `limits: Map[String, ValueLimits]`, taken from the `ParamDoc`s of the parameters with holes that give both `lowLimit` and `highLimit`;
  - `capacity(limit)` uses, for each such parameter, `limit.min(if limit >= UserInfo.HighMultiValueLimit then high else low)`.

- [ ] **Step 1: Write the failing tests** in StepTemplateSpec.
  1. "hold a parameter to its own limit on values": `step("block", "user=ExampleUser", "pagerestrictions={}")`. Expected: `.capacity(UserInfo.MultiValueLimit) shouldBe 10` and `.capacity(UserInfo.HighMultiValueLimit) shouldBe 10`. The recorded `pagerestrictions` has lowlimit and highlimit 10, and `StepTemplate.of` does not refuse writes: `Run` does.
  2. "keep the session's limit for a parameter without its own": `step("query", "prop=info", "titles={}").capacity(UserInfo.HighMultiValueLimit) shouldBe UserInfo.HighMultiValueLimit`. If the recorded `titles` gives 50/500, this equals the session's limit anyway; the test pins that nothing lower is taken.
- [ ] **Step 2: Run them.** `sbt "cli/testOnly *StepTemplateSpec"`. Expected: test 1 FAILs with 50 and 500.
- [ ] **Step 3: Implement** `limits` and `capacity` as in Interfaces.
- [ ] **Step 4: Refactor `Template.parse`** to build the literal in a `StringBuilder`: a `var` marked `// scalafix:ok DisableSyntax.var` is allowed where needed. This is a refactor with no change of behaviour, covered by `PlaceholderSpec`, so it adds no timing test (ruling: such a test would be flaky, and an argument is at most 128 KiB on Linux).
- [ ] **Step 5: Run the tests.** `sbt "cli/testOnly *StepTemplateSpec *PlaceholderSpec *ChainSpec"`. Expected: all pass.
- [ ] **Step 6: Commit:** "mwx: a parameter's own limit on values, and a linear placeholder reader".

### Task 6: `--cache-age`, and completion after `--then`

**Files:**
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/CommandLine.scala` (`cacheOf`, `steps`).
- Modify: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Complete.scala` (`scan`, and the options it offers).
- Test: `CommandLineSpec.scala`, `CompleteSpec.scala`

- [ ] **Step 1: Write the failing tests.**
  1. CommandLineSpec, "refuse a cache age too long for a duration": `--cache=answers --cache-age=99999999999999d` gives a `UsageError` whose text is the existing message, ending with `not 99999999999999d`.
  2. CommandLineSpec, "refuse --then with a value": `query list=allpages --then=x` gives `UsageError("--then takes no value: mwx {action} ... --then {action} ...")`. Use `CommandLine`'s program-name and `ThenWord` constants.
  3. CompleteSpec, "complete a step after --then that follows --": `candidates(Vector("query", "--", "list=recentchanges", "--then"), "qu") should contain("query")`.
  4. CompleteSpec, "offer only --then as an option after a --then": `candidates(Vector("query", "list=recentchanges", "--then", "query", "prop=info"), "--") shouldBe Vector("--then")`.
- [ ] **Step 2: Run them.** `sbt "cli/testOnly *CommandLineSpec *CompleteSpec"`. Expected:
  - 1 FAILs with an `IllegalArgumentException`;
  - 2 FAILs with decline's own message, or passes with a different text;
  - 3 and 4 FAIL on their values.

  Ledger any test that passes before the change.
- [ ] **Step 3: Implement.**
  - `cacheOf` builds the duration in `Try(FiniteDuration(n, u)).toOption`.
  - `steps` refuses a word that starts with `ThenWord + "="`.
  - In `scan`, after `--` the words are split at the last `ThenWord`, and the words after it are the positional ones.
  - `Scanned` gains `chained: Boolean` (a `--then` was seen). When it is set, the options offered are only `ThenWord`, filtered by what is typed.
- [ ] **Step 4: Run the full checks.**

```bash
sbt scalafmtAll cli/test examples/test scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"
```

Expected: all pass, with style clean.
- [ ] **Step 5: Commit and open the PR.**
  - The commit is "mwx: --cache-age and completion after --then".
  - Push `mwx-chaining-followups` and open PR B. Its body lists the design's items 1–8 and links the design, this plan and PR A.
