# The response side's id check Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A test that fails when a binding's selection reads a response key as another kind than
the one `id-keys.tsv` gives it (a `parentid` read as a `Long`, a `userid` as a `RevisionId`), or
leaves a line of the table unused.

**Architecture:** `Fields.Spec` records the value kind of a field, the name of an id type of the
shared model or `Namespace`, from an evidence `query.ValueKind[A]` summoned where the spec is built
(`Fields.Define.apply`, `BindingSupport.optionalBy`). A hand-kept table
`codegen/src/main/resources/id-keys.tsv` (`{module path or *}`, `{key path}`, `{type}`, the format
of `id-params.tsv`) is read by codegen's name-file loader (format errors) and by a shared test check
in core's tests, which walks every binding object's public selections by reflection and compares
each field's kind with the table, both ways; `core`, `ext-wikibase` and `ext-wikimedia` each run it
on their own bindings.

**Tech Stack:** Scala 3.9.0, scalatest (FlatSpec), sbt 1.13.1.

**Spec:** `docs/superpowers/specs/2026-12-24-response-metadata-design.md`, "Recommendation" (a),
"Decisions (owner, 2026-12-24)".

## Global Constraints

- Two tables: `id-keys.tsv` beside `id-params.tsv`; key paths, so that `id` and `merged[].id` can
  differ; the kinds are one vocabulary, named in both tables by the model's type names (`PageId`,
  `RevisionId`, `UserId`, `GlobalUserId`, `LogId`), with `Namespace` for a namespace.
- A field built some other way than `Define.apply` or `optionalBy` is either given the evidence too
  or listed as outside the check, never silently left out (computed fields and flags name no kind).
- A nested key read by a model's own reader inside one selection stays out of the completeness
  check, in a table of its own with the reader that holds it.
- The kinds left out (`rcid`, block and AbuseFilter ids, Wikibase entity ids, which are strings)
  are a short table with reasons, as `NameFilesSpec`'s `LeftOut` is.
- The hand-written id reads (decoders, upickle models) are left to review: CLAUDE.md's "Adding a
  New API Action" gets the sentence "an id read outside a selection goes through `Fields` or
  `BindingSupport.requiredKey[Id]`, never a bare `.num.toLong`".
- No change on the wire and none at run time beyond one field per `Spec`.
- Code style (CONTRIBUTING.md): no tuple accessors, no nested `flatMap`, named constants, no fully
  qualified names; `sbt "scalafixAll --check"` and `scalafmtCheckAll` pass; warnings are fatal.
- No personal data or local paths in any file or commit message.
- Commit trailers: `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and
  `Claude-Session: https://claude.ai/code/session_01HvCCHNoZpXBfkwmiybuQcz`.

## Review Focus

- A field built with an explicit reader, `required[PageId]("pageid", gate)(using
  wholeNumber.map(PageId(_)))` (`GlobalUsage`, `BindingSupport`'s own example), must still record
  `PageId`: the evidence is a second `using` clause, so an explicit first clause leaves it summoned.
  Pinned in Task 1.
- A field whose key differs from its label (`required[Long]("bytes", gate, "size")`) is checked by
  its key, not its label. Pinned in Task 3.
- A `*` line and a module's own line for the same key would make the kind depend on the order of
  lines: the loader refuses the pair, as `IdParams` refuses two lines matching one parameter. Pinned
  in Task 2.
- A line whose module the binding of another project reads (`query+globaluserinfo` in
  `ext-wikimedia`) must not fail core's run as stale, and a `*` line must be used by some core
  binding. Pinned in Task 3.
- A comment line, a blank line, a trailing tab or a line of two fields in `id-keys.tsv` is read
  the same way by codegen's loader and by the test's reader (the reader fails naming the line).
  Pinned in Tasks 2 and 3.

---

### Task 1: the value kind of a field

**Files:**
- Create: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/ValueKind.scala`
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/Fields.scala` (`Spec`, `Define`,
  `single`, `flag`, `computed`)
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/BindingSupport.scala`
  (`optionalBy`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/query/FieldsSpec.scala`

**Interfaces:**
- Produces:
  - `trait ValueKind[A] { def name: Option[String] }` in package `query`, public (it appears in
    `Define.apply`'s signature); companion `object ValueKind extends ValueKind.Fallback` with one
    given per kind, `PageId` → `Some("PageId")`, `RevisionId` → `"RevisionId"`, `UserId` →
    `"UserId"`, `GlobalUserId` → `"GlobalUserId"`, `LogId` → `"LogId"`, `Namespace` →
    `"Namespace"`, and in `trait Fallback` a lower-priority `given other[A]: ValueKind[A]` with
    `None`. The names are constants of the companion (`ValueKind.Names: Set[String]`, the six).
  - `Fields.Spec(label, gate, read, keys, kind: Option[String])`.
  - `Define.apply` in its three forms takes `(using FieldReader[A])(using ValueKind[A])`, two
    clauses, so an explicit reader leaves the kind summoned.
  - `BindingSupport.optionalBy[A](label, gate, key)(read)(using ValueKind[A])`.
  - `flag` and `computed` record `None`.

- [ ] **Step 1: Write the failing tests** in `FieldsSpec`:

```scala
"A field" should "record the kind of the id or namespace it reads" in {
  def kind(fields: Fields[?, ?]): Option[String] = fields.specs.head.kind
  kind(Fields.required[PageId]("pageid")) shouldBe Some("PageId")
  kind(Fields.optionalId[RevisionId]("parentid")) shouldBe Some("RevisionId")
  kind(Fields.optional[UserId]("userid")) shouldBe Some("UserId")
  kind(Fields.required[GlobalUserId]("id")) shouldBe Some("GlobalUserId")
  kind(Fields.required[LogId]("logid")) shouldBe Some("LogId")
  kind(Fields.required[Namespace]("ns")) shouldBe Some("Namespace")
  kind(Fields.required[Long]("rcid")) shouldBe None
  kind(Fields.optionalId[Long]("rcid")) shouldBe None
  kind(Fields.required[String]("title")) shouldBe None
  kind(Fields.flag("minor", Gate.Always)) shouldBe None
  kind(Fields.computed("x", Gate.Always)(_ => 1)) shouldBe None
}

it should "keep its kind when its reader is given explicitly" in {
  val fields = Fields.required[PageId]("pageid", Gate.Always)(using
    BindingSupport.wholeNumber.map(PageId(_))
  )
  fields.specs.head.kind shouldBe Some("PageId")
}

it should "record the kind of a field read by optionalBy" in {
  BindingSupport
    .optionalBy[RevisionId]("revid", Gate.anyOf("revid"), "revid")(v => Some(RevisionId(v.num.toLong)))
    .specs.head.kind shouldBe Some("RevisionId")
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.query.FieldsSpec"`
Expected: compilation fails, `kind` is not a member of `Spec`.

- [ ] **Step 3: Implement** `ValueKind` and the changes listed under Interfaces. `single` takes the
  kind as a parameter (no default argument); every caller passes one.

- [ ] **Step 4: Run them and the build's checks**

Run: `timeout 3000 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtAll "core/testOnly ua.org.wikimedia.mediawiki4s.query.*" Test/compile "scalafixAll --check" > {log} 2>&1`
Expected: `[success]` for each task, the new cases among them; every project compiles (the packs
and bots build `Fields` through the same entry points).

- [ ] **Step 5: Commit** — `Fields: each field records the kind of id or namespace it reads`.

### Task 2: `id-keys.tsv` and its loader

**Files:**
- Create: `codegen/src/main/resources/id-keys.tsv`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFiles.scala` (class and
  object `IdKeys`, after `IdParams`)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFilesSpec.scala`

**Interfaces:**
- Produces: `final class IdKeys(val rules: Vector[IdKeys.Rule])`; `object IdKeys` with
  `final case class Rule(module: String, path: String, kind: String)` (`line` as the file writes
  it), `AnyModule = "*"`, `Kinds: Set[String]` (`IdKind.values.map(_.modelName)` and
  `"Namespace"`), `parse(text): IdKeys`, `load(): IdKeys` (`/id-keys.tsv`). `parse` refuses, with
  `TsvFile.bad(number, …)`: a line of another count of fields (`TsvFile.entries` does), a module
  that is a pattern other than `*` alone, a kind outside `Kinds` (the message lists them), a path
  that is empty or holds a space, and two lines for one key path where one module is `*` or both
  name the same module (the message names both line numbers).

The file's header comment, then its lines, sorted (`*` first):

```
# {module path or *}<TAB>{key path in the answer object a selection reads}<TAB>{type}, sorted. The response keys that hold an id of the shared model or a namespace; read by codegen's loader and core's IdKeyCheck.
*	lastrevid	RevisionId
*	logid	LogId
*	ns	Namespace
*	pageid	PageId
*	parentid	RevisionId
*	revid	RevisionId
*	userid	UserId
compare	fromid	PageId
compare	fromns	Namespace
compare	fromrevid	RevisionId
compare	fromuserid	UserId
compare	next	RevisionId
compare	prev	RevisionId
compare	toid	PageId
compare	tons	Namespace
compare	torevid	RevisionId
compare	touserid	UserId
query+allredirects	fromid	PageId
query+globaluserinfo	id	GlobalUserId
query+globaluserinfo	merged[].id	UserId
query+info	talkid	PageId
query+logevents	logpage	PageId
query+recentchanges	old_revid	RevisionId
```

(Task 3's check settles the list: a line it finds unused is removed, a key it finds missing is
added, each change named in the task's report.)

- [ ] **Step 1: Write the failing tests** in `NameFilesSpec`:

```scala
"IdKeys" should "read the repository's id-keys.tsv" in {
  val keys = IdKeys.load()
  keys.rules should contain(IdKeys.Rule("*", "pageid", "PageId"))
  keys.rules should contain(IdKeys.Rule("query+globaluserinfo", "merged[].id", "UserId"))
  keys.rules.map(_.kind).toSet should be subsetOf IdKeys.Kinds
}

it should "refuse an unknown kind, a pattern, two fields and an overlap, naming the line" in {
  def refused(text: String): String = intercept[IllegalArgumentException](IdKeys.parse(text)).getMessage
  refused("*\tpageid\tPageID") should include("line 1")
  refused("query+*\tpageid\tPageId") should include("pattern")
  refused("*\tpageid") should include("line 1")
  refused("*\tns\tNamespace\nquery+info\tns\tNamespace") should (include("line 1") and include("line 2"))
  refused("compare\tprev\tRevisionId\ncompare\tprev\tRevisionId") should include("line 2")
}

it should "skip comments and blank lines" in {
  IdKeys.parse("# header\n\n*\tns\tNamespace\n").rules shouldBe Vector(IdKeys.Rule("*", "ns", "Namespace"))
}
```

(`TsvFile.bad` throws what `IdParams`' tests intercept: use that type if it is not
`IllegalArgumentException`.)

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "codegen/testOnly ua.org.wikimedia.mediawiki4s.codegen.NameFilesSpec"`
Expected: compilation fails, `IdKeys` not found.

- [ ] **Step 3: Implement** `IdKeys` and write `id-keys.tsv` as above.

- [ ] **Step 4: Run them**

Run: `timeout 1800 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtAll "codegen/testOnly ua.org.wikimedia.mediawiki4s.codegen.NameFilesSpec" "scalafixAll --check" > {log} 2>&1`
Expected: `[success]`; the generator's output is unchanged (`git status` shows no generated file).

- [ ] **Step 5: Commit** — `id-keys.tsv: the response keys that hold ids, and its loader`.

### Task 3: the check, in core and both packs, and the documents

**Files:**
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala` (the shared
  check, beside `BindingStyle`)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheckSpec.scala` (the
  check's own cases and core's run)
- Modify: `ext-wikimedia/src/test/scala/ua/org/wikimedia/mediawiki4s/wikimedia/WikimediaBindingsSpec.scala`
- Modify: `ext-wikibase/src/test/scala/ua/org/wikimedia/mediawiki4s/wikibase/WikibaseBindingsSpec.scala`
- Modify: `CLAUDE.md` ("Adding a New API Action", "Testing", the `codegen` module paragraph where
  `id-params.tsv` is described), `CONTRIBUTING.md` (where `id-params.tsv` is described, if it is),
  the spec's status line (`docs/superpowers/specs/2026-12-24-response-metadata-design.md`: "(a)
  built")

**Interfaces:**
- Consumes: `Fields.Spec.kind` (Task 1); the file `/id-keys.tsv` on the test classpath (Task 2;
  core's test classpath holds `codegen/src/main/resources`, the packs see it through `test->test`);
  `BindingStyle.sourceDir`, `bindingFiles`, `bindingObjects`, `metaOf`; `oracle.Claims.selections`
  and `Claims.Composites`; `SetSnapshot(set).paths`.
- Produces, in `object IdKeyCheck`:
  - `final case class Line(module: String, path: String, kind: String)`; `read(text: String):
    Vector[Line]` (comment and blank lines skipped, a trailing CR dropped, a line that is not three
    tab-separated fields fails with an `IllegalArgumentException` naming its number); `lines:
    Vector[Line]` (the classpath file).
  - `final case class Keyed(module: String, label: String, key: String, kind: Option[String])`;
    `fields(objects: Seq[Class[?]]): Vector[Keyed]`: per binding object (its `MODULE$`), its module
    path from `metaOf`, and every single field of `Claims.selections(binding, Set.empty)` with one
    key (a computed field, which has none, is skipped and counted in the spec's report line).
  - `kindOf(lines, module, key): Option[String]`: the line of `module`, else the `*` line.
  - `mismatches(fields, lines, leftOut): Vector[String]`: a field whose kind differs from
    `kindOf` for its key (either side `None` included), and a field of kind `None` whose key is
    `id` or ends in `id` or `ids`, that no line gives a kind and `leftOut` does not hold; each
    message `{module}: {label} reads {key} as {kind or "no id"}, id-keys.tsv says {kind or
    "nothing"}`.
  - `unused(fields, lines, modules: Set[String], wildcards: Boolean): Vector[String]`: a line of
    a module in `modules` whose (module, path) no field reads, and with `wildcards` a `*` line no
    field reads; lines whose path holds `.` or `[]` are left to `Nested`.
  - `LeftOut: Vector[(String, String, String)]` (module, key, reason) and `Nested:
    Vector[(String, String, String)]` (module, path, the reader that holds it), with
    `staleLeftOut(fields, modules: Set[String])` (an entry of a module in `modules` that no field
    reads as `None`) and `nestedProblems(lines)` (a nested
    line without an entry, an entry without its line).
- `LeftOut` starts as below; Step 3's run may add only entries of these kinds (a recent-change id,
  a block id, an AbuseFilter log or filter id, a Wikibase entity id, a flag whose key merely ends
  in `id`), each with its reason; any other finding is a missing line or a binding bug, fixed and
  named in the report:

```scala
("query+recentchanges", "rcid", "a recent-change id (rcid)"),
("query+users", "blockid", "a block id"),
("query+abuselog", "id", "an AbuseFilter log id, not a logging id"),
("query+abuselog", "filter_id", "an AbuseFilter filter id"),
("wbgetentities", "id", "a Wikibase entity id, a string")
```

  `Nested` starts as `("query+globaluserinfo", "merged[].id", "model.MergedAccount's reader")`.

- [ ] **Step 1: Write the failing tests** in `IdKeyCheckSpec`, the check's own cases first:

```scala
private val table = Vector(
  IdKeyCheck.Line("*", "parentid", "RevisionId"),
  IdKeyCheck.Line("compare", "prev", "RevisionId")
)

"IdKeyCheck" should "find a key read as another kind or as a plain number" in {
  val fields = Vector(
    IdKeyCheck.Keyed("query+revisions", "parentid", "parentid", None),
    IdKeyCheck.Keyed("compare", "prev", "prev", Some("UserId"))
  )
  IdKeyCheck.mismatches(fields, table, Vector.empty) should have size 2
}

it should "check a field by its key, not its label" in {
  val fields = Vector(IdKeyCheck.Keyed("query+revisions", "parent", "parentid", Some("RevisionId")))
  IdKeyCheck.mismatches(fields, table, Vector.empty) shouldBe empty
}

it should "find an id kind on a key the table does not give, and an id-like key left unlisted" in {
  val fields = Vector(
    IdKeyCheck.Keyed("query+info", "touched", "touched", Some("PageId")),
    IdKeyCheck.Keyed("query+blocks", "id", "id", None)
  )
  IdKeyCheck.mismatches(fields, table, Vector.empty) should have size 2
  IdKeyCheck.mismatches(fields.take(1), table, Vector.empty) should have size 1
  IdKeyCheck.mismatches(fields.drop(1), table, Vector(("query+blocks", "id", "a block id"))) shouldBe empty
}

it should "find an unused line of the project's modules and an unused * line only where asked" in {
  val fields = Vector(IdKeyCheck.Keyed("query+revisions", "parentid", "parentid", Some("RevisionId")))
  IdKeyCheck.unused(fields, table, Set("compare"), wildcards = true) should have size 1
  IdKeyCheck.unused(fields, table, Set("query+revisions"), wildcards = true) shouldBe empty
  IdKeyCheck.unused(Vector.empty, table, Set.empty, wildcards = false) shouldBe empty
}

it should "read a line of two fields as an error naming it" in {
  intercept[IllegalArgumentException](IdKeyCheck.read("# c\n*\tns\n")).getMessage should include("line 2")
  IdKeyCheck.read("# c\r\n\r\n*\tns\tNamespace\r\n") shouldBe Vector(IdKeyCheck.Line("*", "ns", "Namespace"))
}
```

then core's run:

```scala
"The core bindings" should "read every id key as the kind id-keys.tsv gives it" in {
  val objects = BindingStyle.bindingObjects(BindingStyle.bindingFiles(coreDir), corePackage)
  val fields = IdKeyCheck.fields(objects)
  IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
  IdKeyCheck.unused(fields, IdKeyCheck.lines, CoreSnapshot.paths.toSet, wildcards = true) shouldBe empty
  IdKeyCheck.staleLeftOut(fields, CoreSnapshot.paths.toSet) shouldBe empty
  IdKeyCheck.nestedProblems(IdKeyCheck.lines) shouldBe empty
}

it should "name only modules of the recorded sets" in {
  val known = Vector("core", "wikibase", "wikimedia").flatMap(SetSnapshot(_).paths).toSet + "*"
  IdKeyCheck.lines.map(_.module).filterNot(known) shouldBe empty
}
```

(`coreDir` and `corePackage` as `BindingStyleSpec` passes them.) Then in each pack's spec one case
of the same shape over its own objects, with `SetSnapshot("wikimedia")` (or `"wikibase"`) and
`wildcards = false`. Each run checks the `LeftOut` entries of its own modules (the set's paths), since no one run sees
all three projects' fields.

- [ ] **Step 2: Run them to see them fail**

Run: `sbt "core/testOnly ua.org.wikimedia.mediawiki4s.modules.IdKeyCheckSpec"`
Expected: compilation fails, `IdKeyCheck` not found.

- [ ] **Step 3: Implement** `IdKeyCheck`, then run the three projects' cases and settle the table
  and `LeftOut` by what they find, under the rule in Interfaces.

- [ ] **Step 4: Run the whole build**

Run: `timeout 5400 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck > {log} 2>&1`
Expected: every task `[success]`, no `OutOfMemoryError`; the three runs' cases pass.

- [ ] **Step 5: Write the documents**: CLAUDE.md's "Adding a New API Action" gets, after step 3,
  "an id read outside a selection goes through `Fields` or `BindingSupport.requiredKey[Id]`, never
  a bare `.num.toLong`; a selection's id field needs a line of `id-keys.tsv` (`IdKeyCheck`)"; its
  "Testing" section a sentence on `IdKeyCheck` (what it compares, both ways, the `LeftOut` and
  `Nested` tables, run by core and both packs); the `codegen` paragraph names `id-keys.tsv` beside
  `id-params.tsv`; the spec's status line says (a) is built.

- [ ] **Step 6: Check private strings and commit**

Run: `python3 -I scripts/check-private-strings.py --staged`
Expected: exit 0.
Commit — `IdKeyCheck: every binding's id fields against id-keys.tsv, in core and both packs`.
