# Response Oracle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A `Container` spec that seeds the container wiki, observes how the 27 typed core read
modules answer, probes each binding's own decoder on those answers, and fails on every
disagreement that a hand-kept table does not accept with a reason.

**Architecture:** Test code only, in `core`'s test sources, package
`ua.org.wikimedia.mediawiki4s.oracle`. Offline parts (key paths and alterations, the probe, the
observed facts, the comparison, the report and its JSON Schema) are pure and specced without a
wiki; the Container parts (seeding, observing, the oracle spec) run only with
`MEDIAWIKI4S_CONTAINER=1`. One change to main code: `Fields.specs` becomes package-private.

**Tech Stack:** Scala 3.9.0, scalatest (FlatSpec), ujson/upickle, sttp's `Identity` wikis on the
container (`ContainerWiki`), the container's `docker/mediawiki/setup.sh`.

**Spec:** [docs/superpowers/specs/2026-12-17-response-oracle-design.md](../specs/2026-12-17-response-oracle-design.md)

## Global Constraints

- Scope: the 27 typed core read modules; the nine writes `block`, `delete`, `edit`, `move`,
  `protect`, `purge`, `revisiondelete`, `undelete`, `upload` are named and left out; no pack.
- Goals 1, 4 and 5 (a plain field omitted, a gate seen wrong, a real answer the decoder fails on)
  and a unit without samples cannot be accepted by the table; 2, 3, 6 fail unless listed; 7 fails
  on a stale entry; 8 fails on an uncovered typed core read binding.
- An example's answer is evidence of presence only (goals 3 and 4), never of omission, unread key
  or decode failure.
- Three readers: anonymous, `ExamplePatroller` (sysop, no `suppress`), `ExampleAdmin` (`suppress`).
- Only rows the run seeded count; every seeded title starts with `Oracle {run}/`.
- The table's entries: omission not seeded (state + PHP class and method), presence not seeded
  (state), deliberately unread (reason; a subtree only when the binding reads nothing under it).
- The report goes to `{repository root}/target/response-oracle/` and is never committed; it holds
  `{module}.json`, `summary.md` (with the time of seeding, observing and probing) and
  `schema/{module}.schema.json` (JSON Schema draft 2020-12, extra facts under `x-` annotations).
- Container: wiki 1 only, through `ContainerWiki` (loopback, sitename `ExampleWiki`); the output of
  `scripts/mediawiki-container.sh env` holds passwords and is never printed or saved.
- Style: CONTRIBUTING.md's code style, `.scalafix-test.conf` on tests, scalafmt 3.11.5 (column
  100); no tuple accessors, no nested `flatMap`, named constants.
- Privacy: neutral data (`Example*` accounts, `example.org`); no person's name or local path in any
  file or commit message. Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Pull requests: opened, never merged without the owner's explicit approval; review threads
  answered and resolved.

## Review Focus

- **Continued answers:** a prop module's second answer carries pages without the module's keys;
  counted raw, every such key would read as omitted. Facts come only from answers whose
  continuation fragments were merged (Task 3 test "merge continued fragments before facts").
- **A unit whose request returned no seeded row:** nothing to probe, so every goal would pass
  vacuously. It is the finding `NoSample`, never accepted (Task 4 test "fail a unit without
  samples").
- **An example that sends parameters the binding never sends:** its answer must not create an
  omission, an unread key or a decode failure (Task 4 test "count an example only as presence").
- **An omission seen by one reader only:** a plain field whose key the anonymous reader lacks fails
  goal 1 even though the suppressor gets it (Task 4 test "fail a plain field one reader lacks").
- **Empty versus absent:** `[]`, `{}` and `""` are values, not omissions; a key holding them is
  present (Task 3 test "treat an empty value as present").

---

### Task 1: Key paths, alterations and value differences

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/KeyPath.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Alteration.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ValueDiff.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/KeyPathSpec.scala`

**Interfaces:**
- Produces:

```scala
/** A path to a key; the segment "[]" stands for every element of an array. */
final case class KeyPath(segments: Vector[String]):
  def show: String                       // "query.pages[].revisions[].user"
  def /(key: String): KeyPath
  def elements: KeyPath                  // this / "[]"
  def isPrefixOf(other: KeyPath): Boolean
object KeyPath:
  val Root: KeyPath
  def parse(text: String): KeyPath
  def of(value: ujson.Value): Set[KeyPath]              // every key path under value, arrays as "[]"
  def at(value: ujson.Value, path: KeyPath): Vector[ujson.Value]

enum JsonType:
  case Null, Bool, Integer, Number, Text, List, Object
object JsonType:
  def of(value: ujson.Value): JsonType                  // Integer for a whole number

enum Alteration:
  case Remove, SetNull, SetZero, SetEmpty, OtherType
object Alteration:
  /** A copy of body with the alteration applied at every match of path; None when nothing
    * matches. SetEmpty: "" for a string, [] for an array, {} for an object, 0 otherwise.
    * OtherType: a string becomes 1, a number true, a boolean "x", an array {}, an object [].
    */
  def apply(body: ujson.Value, path: KeyPath, alteration: Alteration): Option[ujson.Value]

object ValueDiff:
  /** The pairs of leaf values that differ, walking Products (named tuples, case classes),
    * Options, Maps and Iterables in step. */
  def changes(before: Any, after: Any): Vector[(Any, Any)]
  /** None, false, "", or an empty collection or map. */
  def isNone(value: Any): Boolean
```

- [ ] **Step 1: Write the failing tests**

```scala
"KeyPath.of" should "list every key path, arrays as []" in {
  KeyPath.of(ujson.read("""{"a":{"b":1},"c":[{"d":2},{"e":3}]}""")).map(_.show) shouldBe
    Set("a", "a.b", "c", "c[]", "c[].d", "c[].e")
}
"Alteration" should "remove a key in every element" in {
  Alteration(ujson.read("""{"c":[{"d":2},{"d":3}]}"""), KeyPath.parse("c[].d"), Alteration.Remove) shouldBe
    Some(ujson.read("""{"c":[{},{}]}"""))
}
it should "give None when the path holds nothing" in {
  Alteration(ujson.read("""{"c":[]}"""), KeyPath.parse("c[].d"), Alteration.SetNull) shouldBe None
}
it should "empty a string, an array and an object by their kind" in {
  Alteration(ujson.read("""{"s":"x","a":[1],"o":{"k":1}}"""), KeyPath.parse("a"), Alteration.SetEmpty) shouldBe
    Some(ujson.read("""{"s":"x","a":[],"o":{"k":1}}"""))
}
"ValueDiff.changes" should "find the changed cells of named tuples inside vectors" in {
  val before = Vector((revid = 5L, user = Option("ExampleOracle")))
  val after = Vector((revid = 5L, user = Option.empty[String]))
  ValueDiff.changes(before, after) shouldBe Vector(Some("ExampleOracle") -> None)
}
"ValueDiff.isNone" should "hold for None, false, empty text and empty collections" in {
  Seq(None, false, "", Vector.empty, Map.empty).forall(ValueDiff.isNone) shouldBe true
  ValueDiff.isNone(0L) shouldBe false
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.oracle.KeyPathSpec"`
Expected: FAIL (`KeyPath` not found).

- [ ] **Step 3: Implement** the three files. `ValueDiff.changes` compares an `Option` as a leaf
  when one side is `None`, so `Some(x) -> None` is one change.
- [ ] **Step 4: Run the tests**: same command. Expected: PASS.
- [ ] **Step 5: Commit**: `git add core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle && git commit -m "Response oracle: key paths, alterations and value differences"`

### Task 2: Claim units and the probe

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/Fields.scala:47`
  (`private val specs` becomes `private[mediawiki4s] val specs`)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Claims.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Probe.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ProbeSpec.scala`

**Interfaces:**
- Consumes: `KeyPath`, `Alteration`, `ValueDiff` (Task 1); `Answer` (Task 3) only as a sample's
  carrier: define `Probe` over `Seq[ujson.Value]` bodies, and let Task 3's caller pass
  `answers.map(_.body)`.
- Produces:

```scala
/** One claim of a binding: one field (or a fixed row's whole model), the request that selects it,
  * and the binding's own decoder applied to a whole answer body. */
final case class ClaimUnit(
    module: String,                  // "query+revisions"
    label: String,                   // the field's label, or "row" for a fixed row
    gate: Option[Gate],              // None for a fixed row
    request: ApiRequest,
    decode: ujson.Value => Any
)

object Claims:
  /** One single-field selection per field of `fields`, in order: `new Fields(Vector(spec))`. */
  def labels[N <: Tuple, V <: Tuple](fields: Fields[N, V]): Vector[Fields[Tuple, Tuple]]
  def gate(single: Fields[Tuple, Tuple]): Gate
  def label(single: Fields[Tuple, Tuple]): String
  /** The public `Fields` values of a binding object (zero-argument methods returning Fields),
    * split into single fields, one per label, skipping the names in `composites`. */
  def selections(binding: AnyRef, composites: Set[String]): Vector[Fields[Tuple, Tuple]]
  val Composites: Set[String]        // "default", "recordFields"
  /** A decoder over an answer body: every page object of query.pages through module.decode. */
  def pages(module: PropModule[?, ?]): ujson.Value => Any
  def batch(call: PagedCall[?]): ujson.Value => Any   // decodeBatch(ApiResponse(body, Nil, None, true))
  def call(call: ApiCall[?]): ujson.Value => Any      // decode(ApiResponse(body, Nil, None, true))

final case class ProbeResult(
    unit: ClaimUnit,
    reads: Set[KeyPath],
    requires: Set[KeyPath],
    absentAsNone: Set[KeyPath],
    zeroOrEmptyAsNone: Set[KeyPath],
    failures: Vector[String],        // decode failures on unaltered samples, with the request
    samples: Int
)
object Probe:
  /** Runs unit.decode on each sample and on each alteration of each key path in `region` that the
    * sample holds; a path is read when some alteration changes the result or fails the decode,
    * required when Remove fails it, absentAsNone when Remove's changes are all ValueDiff.isNone,
    * zeroOrEmptyAsNone when SetZero's or SetEmpty's are. */
  def apply(unit: ClaimUnit, samples: Seq[ujson.Value], region: Set[KeyPath]): ProbeResult
```

- [ ] **Step 1: Write the failing tests** over a small selection decoded as a prop module's rows
  (`fields.decodeArray(page, "revisions")` for each page) and a fixed model with a renamed key:

```scala
private val content = Fields.computed("content", Gate.anyOf("content")) { obj =>
  obj.value.get("slots").flatMap(_.obj.get("main")).flatMap(_.obj.get("content")).map(_.str)
}
private val fields =
  Fields.required[Long]("revid", Gate.anyOf("ids")) ++ Fields.optional[String]("user") ++
    Fields.optionalId("parentid", Gate.anyOf("ids")) ++ Fields.flag("minor", Gate.anyOf("flags")) ++
    content
private val body = ujson.read(
  """{"query":{"pages":[{"title":"Oracle 1/A","revisions":[{"revid":5,"parentid":4,
    |"user":"ExampleOracle","minor":true,"slots":{"main":{"content":"x"}}}]}]}}""".stripMargin)
private def path(text: String) = KeyPath.parse(text)
private def probe(label: String): ProbeResult = ... // the single of that label, decoded per page

"Probe" should "find a required key" in {
  probe("revid").requires shouldBe Set(path("query.pages[].revisions[].revid"))
}
it should "find an optional key read as None when absent" in {
  probe("user").absentAsNone shouldBe Set(path("query.pages[].revisions[].user"))
  probe("user").requires shouldBe empty
}
it should "find an id read as None for 0" in {
  probe("parentid").zeroOrEmptyAsNone should contain(path("query.pages[].revisions[].parentid"))
}
it should "find a flag false without its key" in {
  probe("minor").absentAsNone shouldBe Set(path("query.pages[].revisions[].minor"))
}
it should "find the nested key a computed field reads" in {
  probe("content").reads should contain(path("query.pages[].revisions[].slots.main.content"))
}
it should "probe a fixed model through its renamed key" in {
  // final case class Row(@key("pageid") pageId: Long, title: String) with macroR, read from query.list
  ...requires shouldBe Set(path("query.list[].pageid"), path("query.list[].title"))
}
it should "report a decode failure on an unaltered sample" in {
  // a sample whose revid is "five"
  probe on it .failures should have size 1
}
"Claims.gate" should "read a field's gate" in {
  Claims.gate(Claims.labels(fields).head) shouldBe Gate.AnyOf(Seq("ids"))
}
```

- [ ] **Step 2: Run them and see them fail**: `sbt "core/testOnly *oracle.ProbeSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement** the visibility change, `Claims` and `Probe`.
- [ ] **Step 4: Run** `sbt "core/testOnly *oracle.*" "scalafixAll --check"`. Expected: PASS, and
  `sbt compatCheck` still passes (the change is package-private).
- [ ] **Step 5: Commit**: `git commit -am "Response oracle: claim units and the decoder probe"` (add the new files first).

### Task 3: Answers, seeded data and observed facts

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Answer.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeded.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Observed.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ObservedSpec.scala`

**Interfaces:**
- Consumes: `KeyPath`, `JsonType` (Task 1).
- Produces:

```scala
enum Reader:
  case Anonymous, Sysop, Suppressor

enum Shape:
  case Unit(label: String)       // the binding's own request for one claim unit
  case PropValue(value: String)  // the prop parameter with this value alone
  case AllValues
  case Baseline                  // the same targets without the module
  case Example(index: Int)       // MediaWiki's example, targets replaced

/** One request's answer: its continuation fragments merged, rows the run did not seed removed. */
final case class Answer(
    module: String, reader: Reader, shape: Shape, request: ApiRequest,
    props: Set[String],          // the prop values the request sent ("" for a fixed row)
    body: ujson.Value
)
object Answer:
  /** Merges fragments: objects key by key, page objects of query.pages by pageid (or title),
    * arrays concatenated. */
  def merge(fragments: Seq[ujson.Value]): ujson.Value

final case class StateId(name: String)
object StateId:
  val Unconditional: StateId     // the state of a module without seeded rows (siteinfo)

/** What a run seeded: its prefix and how to tell a row's state. */
final case class Seeded(
    run: String,
    prefix: String,                         // "Oracle {run}/"
    titles: Map[String, StateId],
    revisions: Map[Long, StateId],
    logs: Map[Long, StateId],
    users: Map[String, StateId],
    targets: Map[StateId, Vector[String]]   // the titles or names that select each state's rows
):
  /** By revid, then logid, then title, then user or name; None for a row the run did not seed. */
  def stateOf(row: ujson.Obj): Option[StateId]
  /** Drops every element of the arrays at `rows` whose stateOf is None. */
  def keep(body: ujson.Value, rows: KeyPath): ujson.Value

final case class KeyFacts(
    path: KeyPath,
    types: Set[JsonType],
    presentWith: Set[String],               // prop values whose answers held the key
    absentIn: Set[(StateId, Reader)],       // rows of answers that requested one of presentWith
    fromExamplesOnly: Boolean
)
final case class Observed(module: String, keys: Map[KeyPath, KeyFacts], own: Set[KeyPath])
object Observed:
  /** Facts per key path under `rows` (the whole body when rows is None); `own` holds the paths seen
    * in AllValues or Unit answers and never in Baseline answers. Example answers add presence and
    * types only. */
  def apply(module: String, rows: Option[KeyPath], answers: Seq[Answer], seeded: Seeded): Observed
```

- [ ] **Step 1: Write the failing tests**:

```scala
"Observed" should "record an absence with the row's state and the reader" in {
  // two revisions of one page, one with "user", one hidden; Unit("user") answer for Anonymous
  facts("query.pages[].revisions[].user").absentIn shouldBe Set(StateId("user hidden") -> Reader.Anonymous)
}
it should "merge continued fragments before facts" in {
  // fragment 1: page with "touched"; fragment 2: the same pageid with only "revisions"
  Observed(..., Seq(answer(Answer.merge(Seq(f1, f2))))).keys(path("query.pages[].touched")).absentIn shouldBe empty
}
it should "treat an empty value as present" in {
  // "tags": [] in every row
  facts("query.pages[].revisions[].tags").absentIn shouldBe empty
  facts("query.pages[].revisions[].tags").types shouldBe Set(JsonType.List)
}
it should "count no absence from an example" in {
  // the same hidden-user row, shape Example(0)
  facts("query.pages[].revisions[].user").absentIn shouldBe empty
}
it should "leave baseline keys out of own" in {
  observed.own should not contain path("query.pages[].title")
}
"Seeded.keep" should "drop rows the run did not seed" in {
  seeded.keep(body, KeyPath.parse("query.recentchanges[]")) shouldBe bodyWithOnlySeededRows
}
```

- [ ] **Step 2: Run** `sbt "core/testOnly *oracle.ObservedSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement** the three files. An absence is recorded for a key K in a row R of a
  non-example answer A when K's `presentWith` meets `A.props` and R lacks K.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Response oracle: answers, seeded rows and observed facts"`.

### Task 4: Findings, the table and the comparison

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Finding.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Accepted.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Compare.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleTable.scala` (empty `Vector`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/CompareSpec.scala`

**Interfaces:**
- Consumes: `Observed`, `KeyFacts` (Task 3); `ProbeResult`, `ClaimUnit` (Task 2).
- Produces:

```scala
enum Finding:
  case PlainOmitted(module: String, label: String, path: KeyPath, state: StateId, reader: Reader) // goal 1
  case OptionNeverAbsent(module: String, label: String, path: KeyPath)                            // goal 2
  case NeverSent(module: String, label: String, path: KeyPath)                                    // goal 3
  case GateMismatch(module: String, label: String, path: KeyPath, sends: Set[String], seenWith: Set[String]) // goal 4
  case DecodeFailed(module: String, label: String, message: String)                               // goal 5
  case Unread(module: String, path: KeyPath)                                                      // goal 6
  case Stale(entry: Accepted)                                                                     // goal 7
  case NoSample(module: String, label: String)
  def acceptable: Boolean        // true only for OptionNeverAbsent, NeverSent, Unread

enum Accepted:
  case OmissionNotSeeded(module: String, label: String, path: String, state: String, php: String)
  case PresenceNotSeeded(module: String, label: String, path: String, state: String)
  case Unread(module: String, path: String, reason: String)   // a key, or a subtree the binding reads nothing under

object OracleTable:
  val entries: Vector[Accepted]  // hand-kept; empty until Task 9

final case class Verdict(failing: Vector[Finding], accepted: Vector[(Finding, Accepted)])
object Compare:
  def apply(observed: Observed, probes: Seq[ProbeResult], table: Seq[Accepted]): Verdict
  /** Entries no finding used, or naming a module, label or path that no longer exists. */
  def stale(table: Seq[Accepted], used: Seq[Accepted], observed: Seq[Observed], probes: Seq[ProbeResult]): Vector[Finding]
```

Rules (the implementer writes them from these):
- A unit's keys are its probe's `reads`. Goal 1: a `requires` path with any `absentIn`. Goal 2: an
  `absentAsNone` or `zeroOrEmptyAsNone` path whose facts have no `absentIn` and no zero or empty
  value seen. Goal 3: a read path with no facts. Goal 4: a read path with facts where
  `Fields.values` of the unit's single (what it sends) does not meet `presentWith`, or where
  `presentWith` holds a value the gate lacks while the gate is not `Always`. Goal 5: any
  `failures`. Goal 6: an `own` path read by no unit of the module, and not a prefix of a read path.
- An `Unread` entry whose path is a subtree accepts every unread path under it only when no unit
  reads a path under it; otherwise it is `Stale`.

- [ ] **Step 1: Write the failing tests**, one per rule, on hand-built `Observed` and `ProbeResult`
  values:

```scala
"Compare" should "fail a plain field one reader lacks" in {
  // requires user; absentIn (user hidden, Anonymous)
  verdict.failing shouldBe Vector(Finding.PlainOmitted(m, "user", userPath, StateId("user hidden"), Reader.Anonymous))
}
it should "accept an Option never seen absent only through the table" in {
  // absentAsNone comment; facts of comment with no absentIn
  Compare(observed, probes, Nil).failing shouldBe Vector(Finding.OptionNeverAbsent(m, "comment", commentPath))
  val entry = Accepted.OmissionNotSeeded(m, "comment", commentPath.show, "a state", "ApiQueryRevisionsBase::extractRevisionInfo")
  Compare(observed, probes, Seq(entry)).failing shouldBe empty
  Compare(observed, probes, Seq(entry)).accepted.map(_._2) shouldBe Vector(entry)
}
it should "never accept a gate mismatch" in {
  // unit sends "ids"; facts of revid presentWith Set("timestamp")
  verdict.failing should contain(Finding.GateMismatch(m, "revid", revidPath, Set("ids"), Set("timestamp")))
  Finding.GateMismatch(m, "revid", revidPath, Set("ids"), Set("timestamp")).acceptable shouldBe false
}
it should "fail a unit without samples" in {
  // a ProbeResult with samples = 0
  verdict.failing shouldBe Vector(Finding.NoSample(m, "user"))
}
it should "count an example only as presence" in {
  // facts of user fromExamplesOnly, no absentIn; the unit requires user; own holds user
  verdict.failing shouldBe empty
}
it should "accept an unread subtree the binding reads nothing under" in {
  // own holds query.namespacealiases, …[].id, …[].alias; no unit reads under it
  Compare(observed, probes, Seq(Accepted.Unread(m, "query.namespacealiases", "raw tier"))).failing shouldBe empty
}
it should "find a subtree entry stale once a key under it is read" in {
  // a unit reads query.general.sitename; entry Unread(m, "query.general", …)
  Compare.stale(Seq(entry), Nil, Seq(observed), probes) shouldBe Vector(Finding.Stale(entry))
}
it should "find an entry stale when its difference is gone" in {
  // OmissionNotSeeded for comment while comment now has an absentIn
  Compare.stale(Seq(entry), Nil, Seq(observed), probes) shouldBe Vector(Finding.Stale(entry))
}
```

- [ ] **Step 2: Run** `sbt "core/testOnly *oracle.CompareSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Response oracle: findings, the table of accepted differences and the comparison"`.

### Task 5: The report and its JSON Schema

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/SchemaRenderer.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Report.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ReportSpec.scala`

**Interfaces:**
- Consumes: `Observed` (Task 3), `ProbeResult` (Task 2), `Verdict`, `Finding`, `Accepted` (Task 4).
- Produces:

```scala
object SchemaRenderer:
  val Draft: String = "https://json-schema.org/draft/2020-12/schema"
  /** One schema of the module's observed shapes: "$schema", "title" (the module path), nested
    * "properties" and "items", "type" from the facts (["integer", "string"] when both were seen),
    * "required" for keys no reader's row lacked, and the annotations "x-gate" (presentWith),
    * "x-none" ("absent", "0", "" as the probes found), "x-absent-in" ([{"state", "reader"}]) and
    * "x-accepted" ({"kind", "reason"}). */
  def apply(observed: Observed, probes: Seq[ProbeResult], accepted: Seq[(Finding, Accepted)]): ujson.Obj

final case class Timings(seeding: FiniteDuration, observing: FiniteDuration, probing: FiniteDuration)
object Report:
  /** `{repository root}/target/response-oracle`, the root found as BindingStyle.sourceDir finds it. */
  def directory: java.nio.file.Path
  /** Writes {module}.json, schema/{module}.schema.json and summary.md (timings, then failing
    * findings, then accepted ones with their entries), replacing an earlier run's files. */
  def write(dir: java.nio.file.Path, observed: Seq[Observed], probes: Seq[ProbeResult], verdict: Verdict, timings: Timings): Unit
```

- [ ] **Step 1: Write the failing tests**:

```scala
"SchemaRenderer" should "describe types, nesting and required keys" in {
  schema("$schema").str shouldBe SchemaRenderer.Draft
  schema("properties")("query")("properties")("pages")("items")("properties")("revisions")
    ("items")("required").arr.map(_.str) should contain("revid")
}
it should "carry the gate, the none values and the absences as annotations" in {
  user("x-gate").arr.map(_.str) shouldBe Seq("user")
  user("x-none").arr.map(_.str) shouldBe Seq("absent")
  user("x-absent-in").arr.head("reader").str shouldBe "Anonymous"
}
it should "give both types of a number sent as a string" in {
  size("type").arr.map(_.str).toSet shouldBe Set("integer", "string")
}
"Report.write" should "write the summary with the timings first" in {
  // into a temporary directory
  Files.readString(dir.resolve("summary.md")) should startWith("# Response oracle")
  ... should include("seeding")
}
```

- [ ] **Step 2: Run** `sbt "core/testOnly *oracle.ReportSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Response oracle: the report and the observed shapes as JSON Schema"`.

### Task 6: The container's oracle accounts, language prefixes and the seeding

**Files:**
- Modify: `docker/mediawiki/setup.sh` (accounts, bot passwords, env lines, interwiki rows)
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/ContainerWiki.scala` (credentials)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Catalogue.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeder.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/SeedContainerSpec.scala`

**Interfaces:**
- Consumes: `Seeded`, `StateId` (Task 3); the typed writes `wiki.pages.save`, `Upload`, `Delete`,
  `Protect`, `RevisionDelete`, `Block`.
- Produces:

```scala
// ContainerWiki, beside vandal and patroller
val OracleUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_USER"            // ExampleOracle@ExampleBot
val OracleBlockedUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_BLOCKED_USER"
val OracleHiddenUserVariable = "MEDIAWIKI4S_CONTAINER_ORACLE_HIDDEN_USER"
// and the three *_PASSWORD variables
def oracle: Credentials.BotPassword
def oracleBlocked: Credentials.BotPassword
def oracleHidden: Credentials.BotPassword

object Catalogue:
  // one StateId per state of the design's catalogue, as named constants:
  val OrdinaryPage, OtherNamespace, Redirect, Protected, EmptyCategory, FullCategory, Linking,
      IpEdit, UserHidden, CommentHidden, TextHidden, Suppressed, Creation, DeletedPage,
      FileTwoVersions, OldVersionDeleted, PerformerHidden, Missing, Invalid, Special, Interwiki,
      Editor, Blocked, HiddenUser: StateId
  val all: Vector[StateId]

final class Seeder(admin: Wiki[Identity], anonymous: Wiki[Identity], editor: Wiki[Identity],
    blocked: Wiki[Identity], hidden: Wiki[Identity]):
  /** Creates every state under "Oracle {run}/" and returns what it made. */
  def seed(run: String): Seeded
```

- [ ] **Step 1: Change `setup.sh`**: create `ExampleOracle`, `ExampleOracleBlocked` and
  `ExampleOracleHidden` with `createAndPromote --force` and generated passwords, each with a bot
  password `--appid ExampleBot --grants basic,editpage,createeditmovepage`; append their six
  `export` lines with `${S}`; add the language prefixes `de` and `fr` to the interwiki table
  (`https://de.example.org/wiki/$1`, `https://fr.example.org/wiki/$1`, not local, not
  transcludable), through a maintenance script of the container (the builder confirms which one
  REL1_43 offers). A container started before this change keeps its old setup: `down`, then `up`.
- [ ] **Step 2: Check the container without printing secrets**:
  `scripts/mediawiki-container.sh down; scripts/mediawiki-container.sh up` then
  `scripts/mediawiki-container.sh env | grep -c '_ORACLE_'` prints `6`. Never print the lines.
- [ ] **Step 3: Write the failing Container spec** `SeedContainerSpec` (tag `Container`): after
  `seed(run)`, read back as the anonymous reader with raw requests that
  - the `UserHidden` revision has `userhidden` and no `user`;
  - the `Redirect` title resolves (`redirects`) to the `OrdinaryPage` title;
  - the `Linking` page's `langlinks` has a `de` row;
  - `Missing` comes back `missing`, `Invalid` `invalid`, `Interwiki` under `interwiki`;
  - `list=users` gives the `Blocked` account a `blockid`, and the `HiddenUser` account is `missing`
    for the anonymous reader;
  - every seeded title starts with `Oracle {run}/`.
- [ ] **Step 4: Run it and see it fail**:
  `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *oracle.SeedContainerSpec"`.
  Expected: FAIL (`Seeder` not found).
- [ ] **Step 5: Implement** `Catalogue` and `Seeder` (ids collected from the writes' results and,
  where a result carries none, from `LogEvents`); the IP edit through `anonymous` with
  `anonymousWrites = true`.
- [ ] **Step 6: Run it.** Expected: PASS.
- [ ] **Step 7: Commit**: `git commit -m "Response oracle: the container's oracle accounts and language prefixes, and the seeding"`.

### Task 7: The 27 modules, their examples and the coverage check

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleModule.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleModules.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Examples.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleCoverageSpec.scala`

**Interfaces:**
- Consumes: `ClaimUnit`, `Claims` (Task 2); `Seeded`, `StateId` (Task 3); `Catalogue` (Task 6);
  `BindingStyle.bindingFiles`, `statedTiers`, `bindingObjects`, `metaOf`; `CoreSnapshot`.
- Produces:

```scala
final case class OracleModule(
    path: String,
    rows: Option[KeyPath],                    // query.pages[].revisions[], query.recentchanges[], …; None for siteinfo, userinfo, paraminfo
    propParameter: Option[String],            // rvprop, …; None for a fixed row
    units: Seeded => Vector[ClaimUnit],
    baseline: Seeded => Option[ApiRequest],   // the same page set without the module, for prop modules
    targets: Seeded => Vector[(String, ParamValue)],
    targetParams: Set[String]                 // example parameters the targets replace: titles, pageids, revids, ucuser, …
)
object OracleModules:
  val all: Vector[OracleModule]               // 27, in path order
  val Writes: Set[String]                     // the nine write paths
  /** The prop parameter's values, from CoreSnapshot. */
  def propValues(module: OracleModule): Vector[String]

object Examples:
  /** MediaWiki's examples of a module from the test classpath's core/help/{path}.json, as
    * decoded wire parameters, with their index. */
  def of(path: String): Vector[(Int, Vector[(String, String)])]
  /** The example as a request with targetParams replaced by the module's targets; None when it
    * names none of them and needs a page set. */
  def request(module: OracleModule, seeded: Seeded, example: Vector[(String, String)]): Option[ApiRequest]
```

Each entry builds its units from the binding: for a selection, `Claims.selections(Binding,
Claims.Composites)` and the binding's own form keyed by the targets (the table below); for a fixed
row, one unit labelled `row`. The forms:

| Module | Unit's form | Rows |
|---|---|---|
| `query+revisions`, `+categories`, `+imageinfo`, `+info`, `+langlinks` | `Binding(single)` as a prop over the state titles | `query.pages[].{module}[]` (`query.pages[]` for info) |
| `query+links`, `+templates`, `+images`, `+categoryinfo` | `Binding()` over the state titles | as above |
| `query+users` | `Users.byNames(state names, single)` | `query.users[]` |
| `query+allusers`, `+logevents`, `+recentchanges`, `+allrevisions` | `Binding(single)` with the seeded user or prefix as filter | `query.{list}[]` |
| `query+usercontribs` | `UserContribs.byUser(editor, single)` | `query.usercontribs[]` |
| `query+alldeletedrevisions` | `AllDeletedRevisions.byUser(editor, single)` | `query.alldeletedrevisions[].revisions[]` |
| `query+search` | `Search(prefix, single)` | `query.search[]` |
| `query+categorymembers`, `+embeddedin`, `+backlinks` | `Binding(state title)` | `query.{list}[]` |
| `query+allpages` | `AllPages(AllPagesParams().prefix(run prefix))` | `query.allpages[]` |
| `parse` | `Parse.page(state title, single)` | None (the `parse` object is one row of the page's state) |
| `expandtemplates` | `ExpandTemplates(text, single)` | None |
| `compare` | `Compare.revisions(first, second, single)` of the two revisions of `OrdinaryPage` | None |
| `query+siteinfo`, `+userinfo`, `paraminfo` | `SiteInfo()`, `UserInfo()`, `ParamInfo("query+revisions")` | None |

- [ ] **Step 1: Write the failing offline spec**:

```scala
"OracleModules" should "cover every typed core read binding" in {
  OracleModules.all.map(_.path).toSet shouldBe typedCorePaths -- OracleModules.Writes   // goal 8
}
it should "name 27 modules" in { OracleModules.all.size shouldBe 27 }
it should "give every selection at least one unit and a prop parameter the snapshot knows" in { ... }
"Examples.of" should "read query+revisions' four examples" in {
  Examples.of("query+revisions").size shouldBe 4
}
it should "decode percent and plus" in {
  Examples.of("query+revisions").head._2 should contain("titles" -> "API|Main Page")
}
```
  `typedCorePaths` comes from `BindingStyle`: the binding files of `core`'s `modules` directory
  whose tier is `fixed` or `selected`, their objects' `metaOf(...).path`. Read each example with a
  pattern match, never a tuple accessor.

- [ ] **Step 2: Run** `sbt "core/testOnly *oracle.OracleCoverageSpec"`. Expected: FAIL.
- [ ] **Step 3: Implement** the three files. Units need a `Seeded`, so the spec builds a synthetic
  one (no wiki) to check that every module yields units.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Response oracle: the 27 modules, MediaWiki's examples and the coverage check"`.

### Task 8: Observing

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Observer.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ObserverContainerSpec.scala`

**Interfaces:**
- Consumes: `OracleModule`, `OracleModules`, `Examples` (Task 7); `Answer`, `Shape`, `Reader`,
  `Seeded` (Task 3); `Seeder` (Task 6).
- Produces:

```scala
final class Observer(readers: Map[Reader, Wiki[Identity]]):
  /** For every reader: each unit's request (Shape.Unit), the prop parameter with each value alone
    * and all together, the baseline, and each example; continuation followed to the end and merged
    * (Answer.merge), then `seeded.keep(body, rows)`; an answer's `props` are the prop values its
    * request sent. A request the server refuses (an ApiError) becomes no answer and one line of
    * the report. */
  def observe(module: OracleModule, seeded: Seeded): Vector[Answer]
```

- [ ] **Step 1: Write the failing Container spec**: seed once; observe `query+revisions`; assert
  an answer of every shape for every reader, that every `Unit` answer holds only seeded titles, and
  that the anonymous reader's `Unit("user")` answer holds the `UserHidden` revision without `user`.
- [ ] **Step 2: Run it and see it fail**, with the container's env as in Task 6.
- [ ] **Step 3: Implement** `Observer`; readers: anonymous `ContainerWiki.wiki()` after
  `requireExampleWiki`, `Sysop` logged in as `ContainerWiki.patroller`, `Suppressor`
  `ContainerWiki.loggedIn()`.
- [ ] **Step 4: Run it.** Expected: PASS.
- [ ] **Step 5: Commit**: `git commit -m "Response oracle: observing the modules as three readers"`.

### Task 9: The oracle spec, the first run, the table and the documents

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/ResponseOracleSpec.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/OracleTable.scala`
- Modify: `CLAUDE.md` (Testing; the container's accounts), `CONTRIBUTING.md` ("Tests that write")

**Interfaces:**
- Consumes: everything above.

- [ ] **Step 1: Write `ResponseOracleSpec`** (tag `Container`): seed with a fresh run id; per
  module observe, build `Observed`, probe each unit on its `Unit` answers (`region` = the module's
  observed paths), compare with `OracleTable.entries`; add `Compare.stale`; time the three phases;
  `Report.write(Report.directory, …)`; then one assertion per module that its failing findings are
  empty, the clue naming the count and `summary.md`'s path, and one for the stale entries.
- [ ] **Step 2: Run it**: `eval "$(scripts/mediawiki-container.sh env)" && sbt "core/testOnly *oracle.ResponseOracleSpec"`, then read `target/response-oracle/summary.md`.
- [ ] **Step 3: Triage, and stop where the owner decides.** If the run has any `PlainOmitted`,
  `GateMismatch`, `DecodeFailed` or `NoSample`: a `NoSample` or a finding caused by the oracle's
  own code is fixed here; every finding that a binding is wrong is listed (module, label, path,
  state, reader, request) and reported to the owner, and work on this branch stops until the
  binding fixes have landed in pull requests of their own (each with a scripted spec of the case),
  merged into this branch with `git merge origin/main`.
- [ ] **Step 4: Fill the table** for the remaining findings: an `OmissionNotSeeded` names the
  state and the PHP class and method that omits the key, read in the container's source
  (`/var/www/html/includes/api/` of the `mediawiki` service); a `PresenceNotSeeded` names the
  state the catalogue cannot make; an `Unread` gives its reason (a known gap of CLAUDE.md, or the
  raw tier). Rerun until the spec passes; record the phase times from `summary.md`.
- [ ] **Step 5: Documents**: CLAUDE.md's Testing section gets one item for `ResponseOracleSpec`
  (what it checks, its table `OracleTable`, the report under `target/response-oracle/`, run
  locally); its container paragraph names the oracle's three accounts and the language prefixes.
  CONTRIBUTING.md's "Tests that write" gets the step: a pull request that changes a typed core read
  binding, its model, `snapshots/core/` or `docker/` runs the oracle locally and says so in its
  description.
- [ ] **Step 6: Run the build's checks**: `sbt test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`. Expected: PASS.
- [ ] **Step 7: Commit and open the pull request**: `git commit -am "Response oracle: the spec, its table and the documents"`, push the branch, open a pull request whose description lists the first run's phase times and the table's entries by kind; report its checks. Never merge it without the owner's explicit approval.
