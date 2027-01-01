# mwx chaining Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `mwx` reads whose values come from the rows of the step before (`--then`) or from stdin
(`{field}`, `{}`), batched by the wiki's limit, paced by the last step, with `--cache`.

**Architecture:** A step is its words read once by `ParamReader` into a `StepTemplate` whose
parameters may hold placeholders (`Template`); `Chain` pushes rows through the steps, filling a
template per batch or per row and reading each request with `Rows.read`, and stops upstream
when the last step has what its bound asks. Bare parameters are filled by `apidocs`' `Links`
over the fields the step before gives (`RowSource`). The answer keys that the common first steps
lack are added first, in a pull request of generated code of their own.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalatest FlatSpec, decline, upickle (`ujson`),
`mediawiki4s-cache`.

**Spec:** `docs/superpowers/specs/2027-01-01-mwx-chaining-design.md`; the use cases in
`docs/research/2027-01-01-chaining-use-cases.md`.

## Global Constraints

- Three pull requests, in order; each is merged only on the owner's approval of that pull
  request, through `scripts/merge-queue.sh {number}`, never pushed to `main`:
  1. **PR 1 (branch `mwx-chaining`, Task 1):** the design, the research note, this plan and the
     answer keys, with the regenerated `docs.json` files (generated code in a pull request of
     its own, the root `CLAUDE.md`).
  2. **PR 2 (branch `mwx-chaining-stdin`, Tasks 2–5):** placeholders from stdin, after PR 1 lands.
  3. **PR 3 (branch `mwx-chaining-then`, Tasks 6–8):** `--then`, the link graph, `--cache`.
- All of `cli.mwx` stays `private[mediawiki4s]`; a new public method of `apidocs` is only
  `Links.otherWiki` (Task 7).
- Reads only: a step whose request writes (`request.write`) is refused as a usage error (2).
- A placeholder is `{}` or `{field}`; a field's path is segments `[A-Za-z][A-Za-z0-9_]*`, each
  optionally followed by `[]`, joined by `.` (`revid`, `merged[].id`, `revisions[].revid`).
- Braces in a run of two or more are literal; `\{` is a literal single brace; a `{` that does not
  open a placeholder is literal.
- Parameters of paraminfo's types `text`, `raw` and `password` hold no placeholder: their values
  are sent as written. `--unknown` parameters hold them, as single values.
- Batches: at most `wiki.multiValueLimit` values per multi-value parameter (50, 500 with
  `apihighlimits`); one request per row when any placeholder is in a single-value parameter.
- Paced by the last step: without `--rows`/`--all` the chain stops after the last step's first
  answer; `--rows N` after N rows; `--all` reads every step to its end; a chain cut before its end
  says so on stderr, naming `--all`.
- Refused with a chain or a placeholder: `--resume`, `--print-code`, and a first step with a
  placeholder while stdin is a terminal.
- Every row printed goes through `Redact.json`, as today; a failed batch's values are printed with
  `Redact.params`.
- Privacy: test data uses `example.org`, `ExampleUser` and synthetic ids; no local paths in files.
- Style: scalafmt (column 100), `sbt "scalafixAll --check"`, no tuple accessors, named constants,
  warnings fatal. Build with `SBT_OPTS=-Xmx5g`.
- Commits end with the two attribution lines of the session (`Co-Authored-By`, `Claude-Session`);
  each range passes `python3 scripts/check-private-strings.py --range origin/main..HEAD`.

## Review Focus

- **A stdin value holding `|`** (`A|B` into `titles={}`) must be one value, sent in MediaWiki's
  U+001F form, never split into two titles. Test in Task 3.
- **The same value twice, across batches** (stdin `A`, …, `A` 60 lines later) is sent once. Test
  in Task 5.
- **A large input** must not be held: stdin is read only as far as the batch being filled, and
  nothing but the record of values sent grows. Test in Task 5 (the lines read when the chain
  stops after its first answer).
- **Stdout closed in the middle** (`| head -1`) ends the chain at once: no further request is
  sent. Test in Task 5.
- **A page row without the field a bare parameter takes** (a `missing` page of `prop=revisions`,
  which has no `revisions`) is left out and counted, not a stop; a named `{field}` missing stops
  (ruling of this plan: the user did not choose a bare parameter's field). Test in Task 7.
- **Wikitext in a text parameter** (`text={{Cite web|title={x}}}`) is sent as written, even in
  a step that has placeholders elsewhere. Test in Task 3.

---

### Task 1: The answer keys of the common first steps (PR 1)

**Files:**
- Modify: `codegen/src/main/resources/id-keys.tsv`
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala` (a
  table of lines read by a hand-written model)
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheckSpec.scala`
- Regenerated: the five `docs.json` files (and whatever else `generateModules` writes from the
  table; all of it goes in this pull request)

**Interfaces:**
- Produces: module lines of `id-keys.tsv` that `DocsResource` writes as `answerKeys`, so
  `Links` links `list=allpages`' `title` to `titles` and the rest.

Why the check matters: `IdKeyCheck.unused` fails a line that no binding field reads, and
`AllPages` and `CategoryMembers` read their items with the hand-written `PageEntry` (outside the
check), so a new line for them would fail `IdKeyCheckSpec`'s "The core bindings" test.

- [ ] **Step 1: List the modules.** From the snapshots of the five sets, every `query+` list
  module whose items carry `title` (or, for `allimages`, `name`) and that `id-keys.tsv` does not
  list. At least: `query+allpages title PageTitle`, `query+categorymembers title PageTitle`,
  `query+embeddedin title PageTitle`, `query+allimages title FileTitle`,
  `query+allimages name FileName`; then `backlinks`, `imageusage`, `alllinks`, `prefixsearch`,
  `random`, `watchlist`, `protectedtitles`, `querypage`, `exturlusage`, `allcategories`
  (`category`, `CategoryName`) and the others the snapshots show. Kinds: `PageTitle` unless the
  module lists only files or categories. Write the list in the commit message.

- [ ] **Step 2: Write the failing test** in `IdKeyCheckSpec`:

```scala
it should "not count a line read by a hand-written model as unused" in {
  val lines = Seq(IdKeyCheck.Line("query+allpages", "title", "PageTitle"))
  IdKeyCheck.unused(Seq.empty, lines, Set("query+allpages"), wildcards = false) shouldBe
    Vector("query+allpages\ttitle\tPageTitle: no field reads it")
  IdKeyCheck.unused(
    Seq.empty, lines, Set("query+allpages"), wildcards = false,
    readByModel = Vector(("query+allpages", "title", "PageEntry"))
  ) shouldBe empty
}
it should "find a stale entry of the table of lines read by a model" in {
  IdKeyCheck.staleReadByModel(
    Seq.empty, Vector(("query+allpages", "title", "PageEntry"))
  ) shouldBe Vector("query+allpages title: no line of id-keys.tsv")
}
```

- [ ] **Step 3: Run it.** `SBT_OPTS=-Xmx5g sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.IdKeyCheckSpec"`.
  Expected: compile error (`readByModel`, `staleReadByModel` unknown).

- [ ] **Step 4: Implement** in `IdKeyCheck`: `unused(..., readByModel: Seq[(String, String, String)] = ReadByModel)`
  leaves out a line whose (module, path) is in `readByModel`;
  `staleReadByModel(lines: Seq[Line], readByModel: Seq[(String, String, String)]): Vector[String]`
  names an entry without its line; `val ReadByModel: Vector[(String, String, String)]` holds
  (module, key, the model that reads it) for every new line a binding reads through a model
  (`PageEntry` and the others the failing run names). The core run of the check calls
  `staleReadByModel` beside `staleLeftOut`. A default argument is allowed here: test code.

- [ ] **Step 5: Add the lines** of Step 1 to `id-keys.tsv`, sorted (the loader refuses an
  unsorted table), and regenerate: `SBT_OPTS=-Xmx5g sbt generateModules coverageReport`.
  Expected: the `docs.json` files gain the `answerKeys`; `git status` shows no hand-written file
  but the two of this task.

- [ ] **Step 6: Run the checks.** `SBT_OPTS=-Xmx5g sbt "core/testOnly *IdKeyCheckSpec" "codegen/testOnly *NameFilesSpec *DocsResourceSpec" apidocs/test cli/test`.
  Expected: all pass; `LinksSpec` unchanged (it builds its own docs). Add to
  `api/apidocs/src/test/.../LinksSpec.scala` one test over the real docs:

```scala
it should "link allpages' title to the page set's titles in the recorded docs" in {
  Links(ApiDocs.default).feeds("query+allpages", "title").map(l => (l.to.module, l.to.wireName)) should
    contain(("query", "titles"))
}
```
  (use the name of the recorded docs' entry point that `ApiDocsSpec` uses.)

- [ ] **Step 7: Commit and open PR 1.** `git add` the table, the regenerated files and the two
  specs; commit "mwx chaining, 1 of 3: answer keys of the common first steps". Push
  `mwx-chaining`, open the pull request with the design, the note and this plan, check its body
  with `--message`, and report when its checks are green. Do not merge.

---

### Task 2: Placeholders and field paths (PR 2)

Branch `mwx-chaining-stdin` from `origin/main` once PR 1 has landed.

**Files:**
- Create: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Placeholder.scala`
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/PlaceholderSpec.scala`

**Interfaces:**
- Produces:
  - `final case class FieldPath(segments: Vector[FieldPath.Segment])`, `toString` its text
    (`revisions[].revid`); `FieldPath.Segment(name: String, each: Boolean)`;
    `FieldPath.parse(text: String): Option[FieldPath]`;
    `FieldPath.read(path: FieldPath, row: ujson.Value): FieldValue`.
  - `enum FieldValue { case Missing; case NotAValue; case Values(values: Vector[String]) }`: a
    string as it is, a whole number as its digits (`12`, not `12.0`), `true`/`false`; an object
    or an array at the end is `NotAValue`; `[]` over an array gives each element's value.
  - `enum Part { case Literal(text: String); case Field(path: FieldPath); case Whole }`
  - `final case class Template(parts: Vector[Part])` with `plain: Boolean`,
    `fields: Vector[FieldPath]`, `whole: Boolean`,
    `render(values: Map[FieldPath, String], line: String): String`;
    `Template.parse(value: String): Template`.

- [ ] **Step 1: Write the failing tests** (`PlaceholderSpec`), one per rule:

```scala
"Template.parse" should "read a whole placeholder and a field inside a value" in {
  Template.parse("{}").parts shouldBe Vector(Part.Whole)
  Template.parse("File:{name}").parts shouldBe
    Vector(Part.Literal("File:"), Part.Field(FieldPath.parse("name").get))
}
it should "keep runs of braces, an escaped brace and a brace of no placeholder literal" in {
  Template.parse("{{Cite web|title={{{1}}}}}").plain shouldBe true
  Template.parse("""\{revid}""").plain shouldBe true
  Template.parse("""\{revid}""").render(Map.empty, "") shouldBe "{revid}"
  Template.parse("insource:/a{2}/").plain shouldBe true
  Template.parse("{ revid }").plain shouldBe true
}
"FieldPath.read" should "give each value of an array path and a number's digits" in {
  val row = ujson.read("""{"revisions":[{"revid":12},{"revid":13}],"ns":0}""")
  FieldPath.read(FieldPath.parse("revisions[].revid").get, row) shouldBe
    FieldValue.Values(Vector("12", "13"))
  FieldPath.read(FieldPath.parse("ns").get, row) shouldBe FieldValue.Values(Vector("0"))
  FieldPath.read(FieldPath.parse("title").get, row) shouldBe FieldValue.Missing
  FieldPath.read(FieldPath.parse("revisions").get, row) shouldBe FieldValue.NotAValue
}
```

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "cli/testOnly ua.org.wikimedia.mediawiki4s.cli.mwx.PlaceholderSpec"`. Expected: compile error.
- [ ] **Step 3: Implement** `Placeholder.scala` (one scan of the value; no regular expression
  over the whole value is needed).
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** "mwx: placeholders and field paths".

---

### Task 3: A step's template (PR 2)

**Files:**
- Create: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/StepTemplate.scala`
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/StepTemplateSpec.scala`

**Interfaces:**
- Consumes: Task 2's `Template`, `FieldPath`, `FieldValue`; `ParamReader.read`,
  `ParamReader.layout`, `Requests.build`.
- Produces:
  - `enum Fill { case Written(template: Template); case Linked(paths: Vector[FieldPath], condition: Option[LinkCondition], kind: AnswerKind) }`
    (`Linked` is made by Task 7; here only `Written`).
  - `final case class Hole(param: String, multi: Boolean, fill: Fill)`
  - `enum Row { case Line(text: String, number: Int); case Json(value: ujson.Value, number: Int) }`
  - `final case class Filled(values: Map[String, Vector[String]])`: one row's value(s) for each
    hole.
  - `enum RowProblem { case NoField(number: Int, path: FieldPath); case NotAValue(number: Int, path: FieldPath); case NotJson(number: Int); case LeftOut }`
  - `final case class StepTemplate(action: String, built: Built, holes: Vector[Hole], facts: Facts)`
    with `perRow: Boolean` (a hole not `multi`), `wholeLines: Boolean` (a `{}` in a hole),
    `fill(row: Row): Either[RowProblem, Vector[Filled]]` (several when one path gives several
    values, the others repeated beside each; two paths giving several are a usage error found
    at the first such row) and `request(filled: Vector[Filled]): ApiRequest` (a `multi` hole
    takes every filled value, distinct, in order, as `ParamValue.Multi`; a single hole the one
    filled value, as `ParamValue.Single`).
  - `StepTemplate.of(action: String, words: Vector[Word], facts: Facts, env: Map[String, String], unknown: Boolean): Either[UsageError, StepTemplate]`

- [ ] **Step 1: Write the failing tests** (`StepTemplateSpec`, on `Facts.default`):

```scala
"StepTemplate.of" should "find a multi-value hole and a single-value hole" in {
  val step = StepTemplate.of("query", words("prop=revisions", "revids={revid}"), Facts.default, Map.empty, false).toOption.get
  step.holes.map(h => (h.param, h.multi)) shouldBe Vector(("revids", true))
  step.perRow shouldBe false
  StepTemplate.of("compare", words("fromrev={old_revid}", "torev={revid}"), Facts.default, Map.empty, false)
    .toOption.get.perRow shouldBe true
}
it should "send a text parameter's braces as written beside a hole" in {
  val step = StepTemplate.of("parse", words("text={{Cite web|title={x}}}", "title={}"), Facts.default, Map.empty, false).toOption.get
  step.holes.map(_.param) shouldBe Vector("title")
  step.request(Vector(Filled(Map("title" -> Vector("Example"))))).params should contain(
    ("text", ParamValue.Single("{{Cite web|title={x}}}"))
  )
}
"StepTemplate.request" should "send a value holding | as one value" in {
  val step = StepTemplate.of("query", words("prop=info", "titles={}"), Facts.default, Map.empty, false).toOption.get
  val filled = step.fill(Row.Line("A|B", 1)).toOption.get
  step.request(filled).params should contain(("titles", ParamValue.Multi(Vector("A|B"))))
}
"StepTemplate.fill" should "give one filled unit per value of an array path and name a missing field" in {
  val step = StepTemplate.of("query", words("prop=info", "pageids={revisions[].revid}"), Facts.default, Map.empty, false).toOption.get
  step.fill(Row.Json(ujson.read("""{"revisions":[{"revid":1},{"revid":2}]}"""), 1)).map(_.size) shouldBe Right(2)
  step.fill(Row.Json(ujson.read("""{"title":"A"}"""), 7)) shouldBe
    Left(RowProblem.NoField(7, FieldPath.parse("revisions[].revid").get))
}
```
  (`words(...)` is a local helper over `Word.of`.)

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "cli/testOnly ua.org.wikimedia.mediawiki4s.cli.mwx.StepTemplateSpec"`. Expected: compile error.
- [ ] **Step 3: Implement** `StepTemplate`: read the words once with `ParamReader.read`; a
  parameter's kind from `ParamReader.layout(...).lookup(name)`; a `Multi` value's elements and a
  `Single` value are parsed as `Template`s; `request` replaces them and calls `Requests.build`
  with `built.copy(params = …)`.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** "mwx: a step's template".

---

### Task 4: The record of values sent (PR 2)

**Files:**
- Create: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/SentValues.scala`
- Test: `api/cli/src/test/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/SentValuesSpec.scala`

**Interfaces:**
- Produces: `final class SentValues` (mutable, one thread) with
  `add(values: Vector[String]): Boolean` (true the first time this tuple of a unit's values is
  added, false after) and `size: Int`; `SentValues()`.

How it is kept (the design's option A): a tuple of one value in canonical decimal form (`0`, or
digits without a leading zero, at most 18) goes to an open-addressed `Array[Long]` hash table
(linear probing, doubled when more than half full; the empty slot marked without taking an id,
as `0` is one). Any other tuple is encoded as each value's UTF-8 length (a varint) then its
bytes, appended to a byte buffer in chunks (no single array over 64 MB), with an open-addressed
table of where each entry starts (a `Long`) and its 32-bit hash; a lookup compares the whole
encoded entry. No library: the class is about a hundred lines.

- [ ] **Step 1: Write the failing tests** (`SentValuesSpec`):

```scala
"SentValues" should "add a value once" in {
  val sent = SentValues()
  sent.add(Vector("12")) shouldBe true
  sent.add(Vector("12")) shouldBe false
  sent.add(Vector("Kyiv")) shouldBe true
  sent.add(Vector("Kyiv")) shouldBe false
  sent.size shouldBe 2
}
it should "tell apart values that only a lax reading would join" in {
  val sent = SentValues()
  Vector(Vector("7"), Vector("007"), Vector("0"), Vector("a\u001fb"), Vector("a", "b"),
    Vector("ab"), Vector(""), Vector("", "")).foreach(v => sent.add(v) shouldBe true)
}
it should "keep a million ids and as many titles through its growth" in {
  val sent = SentValues()
  (1 to 1000000).foreach(i => sent.add(Vector(i.toString)) shouldBe true)
  (1 to 1000000).foreach(i => sent.add(Vector(s"Title $i")) shouldBe true)
  (1 to 1000000 by 997).foreach(i => sent.add(Vector(i.toString)) shouldBe false)
  sent.size shouldBe 2000000
}
```

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "cli/testOnly ua.org.wikimedia.mediawiki4s.cli.mwx.SentValuesSpec"`. Expected: compile error.
- [ ] **Step 3: Implement** `SentValues` as above.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** "mwx: the compact record of values sent".

---

### Task 5: The chain over stdin (PR 2)

**Files:**
- Create: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/Chain.scala`
- Modify: `Run.scala` (an action whose template has holes runs as a chain), `Io.scala`
  (`stdinTerminal`), `api/cli/src/test/.../RecordingIo.scala` (its `stdinTerminal`)
- Test: `api/cli/src/test/.../ChainSpec.scala` (the engine on `ScriptedBackend`), `RunSpec.scala`
  (the line)
- Docs: `api/cli/README.md` (a section "Values from stdin"), `api/cli/CLAUDE.md` ("How a line
  runs": a step with placeholders), `api/cli/DECISIONS.md` (the gaps: no writes, one wiki, no
  resume or code of a chain)

**Interfaces:**
- Consumes: Task 3's `StepTemplate`, `Row`, `Filled`, `RowProblem`; Task 4's `SentValues`;
  `Rows.read`, `Rows.mode`,
  `Extent`, `ResumeToken.Read`, `StopSignal`.
- Produces:
  - `final case class StepCount(step: Int, action: String, requests: Int, rows: Int, leftOut: Int)`
  - `enum ChainEnd { case Complete; case Cut; case Stopped; case OutputLost; case Failed(step: Int, error: Throwable, sent: ApiRequest); case BadRow(step: Int, problem: RowProblem) }`
  - `Chain.run(wiki: Wiki[Identity], steps: Vector[StepTemplate], input: Option[Iterator[Row]], extent: Extent, stop: StopSignal, readAs: ApiRequest => ResumeToken.Read, emit: ujson.Value => Unit, io: Io): (ChainEnd, Vector[StepCount])`
    (return a small case class instead of a tuple if scalafix asks for it): `input` feeds the
    first step; `None` when the first step has no hole (Task 6's plain first step, read once).
  - `Io.stdinTerminal: Boolean`, in `Io.system` true when stdin is a terminal (decided as
    `terminal` is, by `Console.isTerminal` where the JDK has it, else by `System.console()`).

How `run` paces (the one algorithm the signatures do not fix): a step gathers filled units until
a batch is full (a multi hole has `wiki.multiValueLimit` values, or one unit when `perRow`) or
its input ends, then reads the batch's request with `Rows.read(..., Extent.All, ...)` and feeds
each row to the next step; the last step's read takes the chain's extent, narrowed by the rows
already printed (`Extent.Rows(n - printed)`), and `FirstAnswer` for its first request only.
When the last step has what its bound asks, a private control exception unwinds the reads above
it, so nothing more is sent; `Cut` is returned when input or a continuation was left, `Complete`
when none was. A value (the tuple of a unit's values) already sent in the step is not sent again
(`SentValues`, one per step). The units that fed a request are kept only while it is read.

- [ ] **Step 1: Write the failing tests** (`ChainSpec`, with `ScriptedBackend.sync` steps as
  `RunSpec` writes them, the info answer `{"batchcomplete":true,"query":{"pages":[{"pageid":1,"ns":0,"title":"A"}]}}`):

```scala
"Chain" should "send stdin's lines in batches of the wiki's limit" in {
  // 60 distinct titles, limit 50: two requests, titles 1–50 then 51–60, with --all
  ...
  backend.assertExhausted(); end shouldBe ChainEnd.Complete
  counts shouldBe Vector(StepCount(1, "query", 2, rowsOfBothAnswers, 0))
}
it should "send a value once across batches" in { /* A, 49 others, A again: A only in batch 1 */ }
it should "stop after the last step's first answer and say it was cut" in {
  // 60 lines, no --rows or --all: one request sent, ChainEnd.Cut
}
it should "read stdin only as far as the batch it fills" in {
  // an input iterator of 10 000 lines that counts what it gave; no --rows or --all:
  // one request, and at most 51 lines taken from it
}
it should "send no request for empty stdin" in { /* ChainEnd.Complete, StepCount(1, "query", 0, 0, 0) */ }
it should "stop when stdout fails, sending nothing more" in {
  // emit marks RecordingIo's stdout as failed after the first row: one request, ChainEnd.OutputLost
}
it should "stop before the next batch at a stop signal" in { /* ChainEnd.Stopped, one request */ }
it should "name a line that is not JSON for a field" in {
  // template revids={revid}, input line 3 "not json": ChainEnd.BadRow(1, RowProblem.NotJson(3))
}
```
  In `RunSpec`:

```scala
it should "read stdin's lines into a placeholder and print the rows" in {
  val ran = runWith(anonymous, backend, StopSignal(), Vector("A", "B"), "query", "prop=info", "titles={}")
  ran.status shouldBe ExitStatus.Ok
  ran.io.errText.last shouldBe "2 rows"
}
it should "refuse a placeholder while stdin is a terminal" in { /* status 2, nothing sent */ }
it should "refuse --resume and --print-code with a placeholder" in { /* status 2 each */ }
it should "refuse a write with a placeholder" in { /* mwx edit title={} text=x: status 2 */ }
it should "check a step with a placeholder without reading stdin" in { /* --check: status 0, stdin untouched */ }
it should "name the step and its values when a request fails" in {
  // an API error on the batch: status as today's failure, a line naming step 1 and titles=A|B
}
```
  (Fill in each body with the helpers of `RunSpec`; each comment gives its assertion.)

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "cli/testOnly *ChainSpec *RunSpec"`. Expected: compile errors, then failures.
- [ ] **Step 3: Implement** `Chain.run` as above; in `Run`, `Command.Action` whose
  `StepTemplate.of` has holes goes to a new `Running.chain(steps: Vector[StepTemplate])`, which
  refuses as the constraints say, reads stdin lines as `Row.Line` when `wholeLines`, else as
  `Row.Json` (a line that does not parse is a `BadRow`; blank lines are left out), prints each
  step's count on stderr (`step {n} ({action}): {requests} requests, {rows} rows` and
  `, {n} left out` when some were), the closing row count as today, and on `Cut` a line naming
  `--all`. `--check` checks each step's request with its holes filled by a value of the
  parameter's kind (`1` for an id, `Example` for a title) and reads no stdin; `--explain` gives
  each step's findings before its first request; `--trace` needs nothing new. `Chain` keeps, for
  each request it sends, the `Filled` units that fed it (for a failed batch's values, and in a
  form the joins of the next design step can use).
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Docs.** The README section with the stdin examples of the design (each `mwx`
  line must pass `MwxReadmeSpec`'s `--check`), the `CLAUDE.md` and `DECISIONS.md` lines.
- [ ] **Step 6: Run the project's checks.** `SBT_OPTS=-Xmx5g sbt cli/test examples/test scalafmtCheckAll "scalafixAll --check"`. Expected: all pass.
- [ ] **Step 7: Commit, push, open PR 2** ("mwx chaining, 2 of 3: values from stdin"); report
  when green. Do not merge.

---

### Task 6: `--then` on the line (PR 3)

Branch `mwx-chaining-then` from `origin/main` once PR 2 has landed.

**Files:**
- Modify: `CommandLine.scala`, `Invocation.scala`, `Options.scala` (`Options.Then`, for help and
  completion), `Run.scala`, `Complete.scala`, `Help.scala`
- Test: `CommandLineSpec.scala`, `RunSpec.scala`, `CompleteSpec.scala`, `HelpSpec.scala`

**Interfaces:**
- Consumes: Task 5's `Running.chain`, `Chain.run(…, input = None, …)`.
- Produces: `Command.Chain(first: Command.Action, rest: Vector[Command.Action])`;
  `CommandLine.ThenWord: String = "--then"`.

Rules: the line is split at every word `--then` before decline reads the first part; a later
part's words are words only (a word starting with `-` there is refused: "a step has no options
of its own: put --{name} before the first --then"), its first word an action. A part with no
words is refused. `--help` with `--then` gives the first step's help. Completion after the last
`--then` completes as at the start of a line.

- [ ] **Step 1: Write the failing tests:**

```scala
// CommandLineSpec
it should "read steps after --then, the options before the first" in {
  parse("--wiki", "example.org", "query", "list=recentchanges", "--then", "query", "prop=revisions", "revids={revid}")
    .map(_.command) shouldBe Right(Command.Chain(
      Command.Action("query", Vector(Word.of("list=recentchanges"))),
      Vector(Command.Action("query", Vector(Word.of("prop=revisions"), Word.of("revids={revid}"))))))
}
it should "refuse an option after --then and an empty step" in { /* UsageError each */ }
// RunSpec
it should "feed the first step's rows into the second" in {
  // recentchanges answer with revid 11 and 12, then revisions?revids=11|12: both sent, rows of the second printed
}
it should "refuse a later step without a placeholder" in { /* status 2: "step 2 takes nothing from step 1" */ }
it should "refuse {} in a later step" in { /* status 2: {} takes stdin's lines */ }
// CompleteSpec
it should "complete an action after --then" in { /* candidates include "query" */ }
```

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "cli/testOnly *CommandLineSpec *RunSpec *CompleteSpec *HelpSpec"`. Expected: failures.
- [ ] **Step 3: Implement** the split in `CommandLine.parse`, `Command.Chain`, its `toString`
  through `Redact.word`, `Run`'s case for it (each step's `StepTemplate.of`, then
  `Running.chain`), completion and the help's line for `--then` in the options' list.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Commit** "mwx: --then".

---

### Task 7: Bare parameters by the link graph (PR 3)

**Files:**
- Create: `api/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/cli/mwx/RowSource.scala`,
  `Conditions.scala`
- Modify: `StepTemplate.scala` (`Fill.Linked`; `of` takes the step before's `RowSource`),
  `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Links.scala`
  (`def otherWiki(module: String, path: String): Boolean`, public)
- Test: `RowSourceSpec.scala`, `ConditionsSpec.scala`, `StepTemplateSpec.scala`, `RunSpec.scala`,
  `api/apidocs/src/test/.../LinksSpec.scala`
- Docs: `api/cli/README.md` (the `--then` section with the design's examples), `CLAUDE.md`,
  `DECISIONS.md` (no `RequestNamespace` from a bare parameter; one wiki)

**Interfaces:**
- Consumes: `Facts.links`, `Facts.module`, `ModuleDoc.answerKeys`, `ApiDocs#sharedAnswerKeys`,
  `Layout`'s owner of a wire name (its `ModuleDoc.path` and `prefix`; make the owner lookup
  visible to `mwx` if it is private).
- Produces:
  - `final case class SourceField(field: AnswerField, paths: Vector[FieldPath])`
  - `final case class RowSource(fields: Vector[SourceField])`, `RowSource.Unknown`,
    `RowSource.of(request: ApiRequest, mode: RowMode, facts: Facts): RowSource`:
    `ListItems(key)`: the keys of `query+{key}` and the shared keys at their paths; `Pages`: the
    generator's keys and the shared keys at their paths, and each `prop` module's keys and the
    shared keys at their path and at `{prop}[].{path}`; `Responses` and stdin: `Unknown`.
  - `Conditions.apply(condition: Option[LinkCondition], kind: AnswerKind, value: String, ns: Option[Int]): Conditions.Outcome`,
    `enum Outcome { case Send(value: String); case LeftOut }`.

Rules (the design's "my calls"): among `Links.fedBy(owner, wire)` whose `from` is a field of the
source, the field whose last segment equals the wire name without the owner's prefix and a final
`s` wins (`revids` → `revid`, `cmtitle` → `title`); else the one key of a module of the source;
else refused, naming each candidate's `{path}`. A `RequestNamespace` link is refused, asking for
a named field. A bare parameter's row without any of its paths, or without `ns` where the
condition needs it, is left out and counted. A `{field}` whose path is a known key of the source
with no link to the parameter is refused ("{title} cannot fill revids: it holds a PageTitle"); a
path no key names is taken on trust. A field of another wiki (`Links.otherWiki`) is refused in any
parameter.

- [ ] **Step 1: Write the failing tests:**

```scala
// ConditionsSpec: the table of the design
Conditions(Some(LinkCondition.FileNamespace), AnswerKind.PageTitle, "File:A.jpg", Some(6)) shouldBe Outcome.Send("File:A.jpg")
Conditions(Some(LinkCondition.FileNamespace), AnswerKind.PageTitle, "A", Some(0)) shouldBe Outcome.LeftOut
Conditions(Some(LinkCondition.FileNamespace), AnswerKind.PageTitle, "A", None) shouldBe Outcome.LeftOut
Conditions(Some(LinkCondition.FileNamespaceWithoutPrefix), AnswerKind.PageTitle, "Файл:A:B.jpg", Some(6)) shouldBe Outcome.Send("A:B.jpg")
Conditions(Some(LinkCondition.WithoutPrefix), AnswerKind.CategoryTitle, "Category:X", None) shouldBe Outcome.Send("X")
Conditions(Some(LinkCondition.WithPrefix), AnswerKind.FileName, "A.jpg", None) shouldBe Outcome.Send("File:A.jpg")
Conditions(Some(LinkCondition.WithPrefix), AnswerKind.CategoryName, "X", None) shouldBe Outcome.Send("Category:X")
Conditions(None, AnswerKind.PageTitle, "A", None) shouldBe Outcome.Send("A")
// RowSourceSpec
RowSource.of(recentChanges, RowMode.ListItems("recentchanges"), Facts.default).fields
  .map(f => f.field.key.path) should contain allOf ("old_revid", "revid", "title")
RowSource.of(revisionsOfTitles, RowMode.Pages, Facts.default).fields.find(_.field.key.path == "revid")
  .map(_.paths.map(_.toString)) shouldBe Some(Vector("revid", "revisions[].revid"))
// StepTemplateSpec
it should "fill a bare revids with recentchanges' revid, its name winning" in { /* Fill.Linked(paths "revid") */ }
it should "refuse a bare parameter with two candidates, naming them" in { /* message holds {a} and {b} */ }
it should "refuse a {title} into revids, naming its kind" in { /* "it holds a PageTitle" */ }
it should "refuse a field of another wiki" in { /* globaluserinfo merged[].id into any parameter */ }
// RunSpec
it should "leave out a missing page's row for a bare parameter and count it" in {
  // step 1 answers two pages, one missing (no revisions); step 2 sent for one revid; stderr ", 1 left out"
}
it should "stop at a named field a row lacks, naming the row and the field" in { /* status 1 */ }
// LinksSpec
it should "say which fields name a thing of another wiki" in {
  Links(docs).otherWiki("query+globaluserinfo", "merged[].id") shouldBe true
  Links(docs).otherWiki("query+recentchanges", "revid") shouldBe false
}
```

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "apidocs/testOnly *LinksSpec" "cli/testOnly *ConditionsSpec *RowSourceSpec *StepTemplateSpec *RunSpec"`. Expected: failures.
- [ ] **Step 3: Implement** `RowSource`, `Conditions` (canonical prefixes from `title.Namespace`'s
  names; the prefix cut at the first colon), `Fill.Linked` in `StepTemplate` (a step after the
  first takes the `RowSource` of the step before's request and row mode; a bare word of a
  non-boolean parameter becomes a `Linked` hole), `Links.otherWiki`.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Docs**, as listed; each README line passes `MwxReadmeSpec`.
- [ ] **Step 6: Commit** "mwx: bare parameters by the link graph".

---

### Task 8: `--cache` (PR 3)

**Files:**
- Modify: `build.sbt` (`cli` depends on `cache`), `Options.scala`, `CommandLine.scala`,
  `Run.scala` (the backend), `api/cli/README.md`, `api/cli/CLAUDE.md` (its dependencies)
- Test: `CommandLineSpec.scala`, `RunSpec.scala`

**Interfaces:**
- Consumes: `AnswerCache(folder: Path, maxAge: FiniteDuration)`, `AnswerCache#over(backend: Backend[Identity]): Backend[Identity]`.
- Produces: `Options.cache: Option[Path]`, `Options.cacheAge: Option[FiniteDuration]`;
  `ToolOption`s `cache` (`{folder}`) and `cache-age` (`{age}`).

Rules: the age is a whole number and `d`, `h` or `m` (`1d`, `12h`, `30m`); each option refused
without the other ("--cache needs --cache-age", and back); the cache wraps the traced backend,
so a kept answer is not traced as sent. If the first use prints slf4j's "no providers" line on
stderr, the tool gets `slf4j-nop` so that it does not, without changing what the bots log
(rule on how, and record it in `DECISIONS.md`).

- [ ] **Step 1: Write the failing tests:**

```scala
// CommandLineSpec
it should "read --cache with its age and refuse either alone or an age it cannot read" in {
  parse("--cache", "answers", "--cache-age", "12h", "query", "list=allpages").map(_.options.cacheAge) shouldBe
    Right(Some(12.hours))
  parse("--cache", "answers", "query", "list=allpages").isLeft shouldBe true
  parse("--cache-age", "1d", "query", "list=allpages").isLeft shouldBe true
  parse("--cache", "answers", "--cache-age", "soon", "query", "list=allpages").isLeft shouldBe true
}
// RunSpec
it should "answer a read run again from the cache, sending nothing" in {
  // run 1 on a backend with one step and a temporary folder; run 2 on an empty ScriptedBackend: same rows, assertExhausted
}
```

- [ ] **Step 2: Run them.** `SBT_OPTS=-Xmx5g sbt "cli/testOnly *CommandLineSpec *RunSpec"`. Expected: failures.
- [ ] **Step 3: Implement** as the rules say.
- [ ] **Step 4: Run them.** Expected: PASS.
- [ ] **Step 5: Run the project's checks.** `SBT_OPTS=-Xmx5g sbt test scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check"`. Expected: all pass (a timing spec that fails once under load is rerun alone and named in the report).
- [ ] **Step 6: Commit, push, open PR 3** ("mwx chaining, 3 of 3: --then, the link graph and --cache");
  report when green. Do not merge.
