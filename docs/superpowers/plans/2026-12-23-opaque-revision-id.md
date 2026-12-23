# Opaque RevisionId Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The bots compile under strict equality, and every hand-written public signature that
holds a MediaWiki revision id holds an `id.RevisionId`, from the records through `core`, the packs
and the oversight bot, with `RevisionDelete` typed per kind at both ends.

**Architecture:** First the bots take `-language:strictEquality` (main code), so that comparing two
ids of different kinds, bare or wrapped (`Option(pageId) == Option(revId)`), fails to compile there;
each id type gets a `CanEqual` given in its companion, which code without strict equality ignores
for wrapped values. Then `id.RevisionId` joins `id.PageId` in `model` (an opaque type over `Long`),
its codec a given of `core`'s `json.IdCodecs`, its number a given of `query.IdNumber`. Each layer
takes the type: records, fields, the engine and the writes, `RevisionDelete`'s new entry points
(`revisions`, `archived`), the typed snippets, the oversight bot (whose items are keyed by a
`Kind[Id]` that carries the id type). Generated setters still take numbers: a binding unwraps with
`.value` at the one setter it fills.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle 4.4.1, ScalaTest (FlatSpec).

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (pull request 2 of step 1), as
amended by `docs/superpowers/specs/2026-12-23-json-free-model-design.md` (codecs in `core`).

## Global Constraints

- Owner's decision (2026-12-23): strict equality in the bots first; the library later. Main code
  only (`Compile`), as `-Wtostring-interpolated` is: the tests compare with `shouldBe`, which strict
  equality does not check.
- Typed literals only: no entry point keeps a `Long` overload beside the `RevisionId` one; the one
  named exception is `RevisionDelete.apply(params)`, giving `RevisionDeleteResult[Long]`.
- `RevisionId`'s companion has exactly `apply`, `value`, `unapply`, a `given Ordering` and a
  `given CanEqual[RevisionId, RevisionId]`; no implicit conversion, no arithmetic. Its upickle
  `ReadWriter` is a given of `core`'s `json.IdCodecs`, never in `model`, which depends on no library.
- The wire is unchanged: a revision id is sent and read as the number it is; a deleted revision is
  sent and answered as its `yyyyMMddHHmmss` timestamp, a form `core` owns.
- Not in this pull request: user, log ids and namespaces, the generated classes (`baserevid`,
  `rvstartid`, `fromrev` and the rest still take `Long`), `RevisionDelete.logEntries` (the `LogId`
  pull request). The oversight bot's `Kind.Logging` is over `Long` until then; its `Log.logId`,
  `Change.logId`, `abuseLog` ids and block entries stay `Long`.
- Code rules (CLAUDE.md): no default arguments in new signatures, no `var`/`null`/`return`, no tuple
  accessors, no fully qualified names, named constants, fatal warnings; in the bots a revision id
  goes into a string as `id.value` (`-Wtostring-interpolated` does not see a bare opaque id).
- Tests write their expected values typed (`RevisionId(5001)`, `Some(RevisionId(7))`), never
  `5001L`: `shouldBe` compares as `Any`.
- The bots do not compile between Task 3 and Task 7 (the bindings change under them, as in the
  `PageId` pull request); each task's test command names the projects that do.
- Synthetic ids and neutral accounts in fixtures; nothing personal in files or commit messages;
  the private-strings hook is never bypassed. Every commit message ends with the session's two
  attribution lines; commits on branch `opaque-revision-id` only; the pull request is opened, never
  merged without the owner's approval.

## Review Focus

1. A deleted revision's item in a `revisiondelete` answer, named by its timestamp
   (`20261201120000`), reads as the `Instant` `2026-12-01T12:00:00Z` (test in Task 5).
2. A page creation's `parentid` 0 and a new page's `old_revid` 0 read as `None`, a revision id
   otherwise, through `optionalId[RevisionId]` (Task 3).
3. AbuseLog's `revid` of `""` (REL1_43, a reader not allowed to see it) reads as `None`, and a
   number as `RevisionId` (Task 3).
4. `wiki.pages.save`'s guard still goes out as `baserevid={number}` from a typed `PageText.revId`
   (Task 4).
5. The oversight bot's one checked narrowing, `Kind.refine`, gives `None` for an item of another
   kind, also of another kind over the same id type (`Archive` asked of a `Revision` item); two
   planned deleted revisions of one second share their one item's outcome, as before (Task 7).

---

### Task 1: Strict equality in the bots

**Files:**
- Modify: `build.sbt` (`botsChecks`: `Compile / scalacOptions` gains `-language:strictEquality`;
  `Test / scalacOptions -= "-language:strictEquality"`, as the existing line does for
  `-Wtostring-interpolated`, with the comment that tests compare through `shouldBe`)
- Modify: `model/.../id/PageId.scala` (`given CanEqual[PageId, PageId] = CanEqual.derived`)
- Modify: `ext-wikimedia/.../wikimedia/model/` the file of `HiddenLevel` (`derives CanEqual`)
- Create: `bots/common/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/Equality.scala`
- Modify: the bots' own types the compiler names (`derives CanEqual` on the enums `Outcome`,
  `ItemType`, `Part`, `NameLevel`, `Carry`, `ReplanReason`, `CleanKind`, `ApplyChoice`,
  `UsageProblem`, `HandOffReason`, `RunEvent`, `RunResult` in `bots/oversight`; `Format`,
  `RedirectSource`, `RedirectStep`, `Reason`, `PageNow`, `cards.Shape`, `cards.Anchor`,
  `cards.Shaping.SpaceWidth`, `cards.Shaping.Kind` in `bots/popular`; a case class that is
  compared derives it too), and `import ua.org.wikimedia.mediawiki4s.bots.Equality.given` in the
  files that compare a type of `Equality`
- Modify: `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (the equality paragraph: decided)
- Modify: `CONTRIBUTING.md` (code style: the bots' main code compiles under strict equality; a type
  they compare derives `CanEqual`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/PageIdSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  package ua.org.wikimedia.mediawiki4s.bots
  /** CanEqual for the types the bots compare that cannot derive it themselves. */
  object Equality:
    given CanEqual[Instant, Instant]
    given CanEqual[MonthDay, MonthDay]
    given CanEqual[Character.UnicodeScript, Character.UnicodeScript]
    given CanEqual[LogEventsParams.Type, LogEventsParams.Type]   // generated: no derives
  ```
  each `= CanEqual.derived`. `PageId`'s and (Task 2) `RevisionId`'s `CanEqual` live in their
  companions, so they need no import.

- [ ] **Step 1: In `PageIdSpec`, pin what strict equality refuses**

  In a nested object or a second spec file of the same package that starts with
  `import scala.language.strictEquality`:
  ```scala
  "PageId under strict equality" should "compare with a page id only, bare or wrapped" in {
    typeCheckErrors("PageId(1) == PageId(1)") shouldBe empty
    typeCheckErrors("Option(PageId(1)) == Option(PageId(1))") shouldBe empty
    typeCheckErrors("Option(PageId(1)) == Option(1L)") should not be empty
    typeCheckErrors("Vector(PageId(1)) == Vector(1L)") should not be empty
  }
  ```

- [ ] **Step 2: Run it, then turn the bots strict**

  Run: `sbt -Dsbt.color=false "core/testOnly ua.org.wikimedia.mediawiki4s.id.PageIdSpec"`
  Expected: FAIL on the first line (`PageId` has no `CanEqual`).
  Then add the option to `botsChecks` and run
  `sbt -Dsbt.color=false botsCommon/compile botsOversight/compile` and, separately,
  `botsPopular/compile`.
  Expected: `botsCommon` compiles; `botsOversight` fails with 95 `cannot be compared` errors (a probe
  on this branch's base), `botsPopular` with 26.

- [ ] **Step 3: Add the givens and the `derives CanEqual` clauses until the three compile**

  Never by `.toString`, `.ordinal` or `.wire` comparisons, which would hide the types; a pattern
  match on an enum case also needs the derivation.

- [ ] **Step 4: Run** `sbt -Dsbt.color=false "core/testOnly *PageIdSpec" extWikimedia/test botsCommon/test botsOversight/test botsPopular/test`; expected: pass.

- [ ] **Step 5: Amend the design and CONTRIBUTING.md**

  In the design's "Equality refuses only a bare comparison" paragraph, replace "Whether to add
  `strictEquality` … is decided before the `RevisionId` pull request" with the decision and its
  grounds: strict equality in the bots' main code (owner, 2026-12-23), the library later; each id's
  companion has a `CanEqual` given; without strict equality the givens refuse only a bare
  comparison (`Option(pageId) == Option(revId)` still compiles, a probe on this branch), under it
  every mix in `Option` and the collections is refused, while `Set(pageId).contains(revId)` still
  compiles (a generic method, not `==`); the generated enums derive nothing until the generator
  does (step 2 or the library's own strict equality), so the bots give `LogEventsParams.Type` a
  given in `bots.Equality`.

- [ ] **Step 6: Commit** (`The bots compile under strict equality`)

### Task 2: `id.RevisionId`

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/id/RevisionId.scala`
- Modify: `core/.../json/IdCodecs.scala` (a revision id as its number), `core/.../query/IdNumber.scala`
  (`given IdNumber[RevisionId] = _.value`)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/RevisionIdSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  package ua.org.wikimedia.mediawiki4s.id
  opaque type RevisionId = Long
  object RevisionId:
    def apply(id: Long): RevisionId
    extension (id: RevisionId) def value: Long
    def unapply(id: RevisionId): Some[Long]
    given Ordering[RevisionId]                       // Ordering.Long
    given CanEqual[RevisionId, RevisionId]           // CanEqual.derived
  // core: json.IdCodecs
  given ReadWriter[RevisionId]                       // readwriter[Long].bimap
  // core: query.IdNumber
  given IdNumber[RevisionId]
  ```
  Its scaladoc follows `PageId`'s: MediaWiki's `rev_id` (and `ar_rev_id`, the same number once the
  revision is deleted).

- [ ] **Step 1: Write `RevisionIdSpec`** (`import ua.org.wikimedia.mediawiki4s.json.IdCodecs.given`)

  ```scala
  "RevisionId" should "read and write the number" in {
    upickle.default.read[RevisionId]("5001") shouldBe RevisionId(5001)
    upickle.default.write(RevisionId(5001)) shouldBe "5001"
  }
  it should "sort as its number" in {
    Vector(RevisionId(9), RevisionId(3)).sorted shouldBe Vector(RevisionId(3), RevisionId(9))
  }
  it should "not be taken for a Long or a PageId, nor either for it" in {
    typeCheckErrors("val n: Long = RevisionId(5)") should not be empty
    typeCheckErrors("val r: RevisionId = 5L") should not be empty
    typeCheckErrors("val r: RevisionId = PageId(5)") should not be empty
    typeCheckErrors("RevisionId(1) == PageId(1)") should not be empty
  }
  ```
  and, beside Task 1's strict-equality test (same file and import), `Option(RevisionId(1)) ==
  Option(PageId(1))` not empty and `Option(RevisionId(1)) == Option(RevisionId(1))` empty.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "core/testOnly ua.org.wikimedia.mediawiki4s.id.*"`; expected: compile error, `RevisionId` not found.
- [ ] **Step 3: Create `RevisionId.scala`, add the two givens in `core`**
- [ ] **Step 4: Run the same command**; expected: pass.
- [ ] **Step 5: Commit** (`id.RevisionId, its codec in json.IdCodecs`)

### Task 3: The records and the fields read revision ids

**Files:**
- Modify: `model/.../record/RevisionRecord.scala` (`revId: RevisionId`, `parentId:
  Option[RevisionId]`), `PageRecord.scala` (`latestRevId: Option[RevisionId]`; its existing default
  stays)
- Modify (fields): `core/.../modules/Revisions.scala` (`ids`: `required[RevisionId]("revid", …)`,
  `optionalId[RevisionId]("parentid", …)`; both `toRecord` forms and their row types),
  `Info.scala` (`optionalId[RevisionId]("lastrevid", …)`; `toRecord`), `RecentChanges.scala`
  (`revid`, `old_revid`), `UserContribs.scala` (`revid`, `parentid`), `LogEvents.scala`
  (`optional[RevisionId]("revid", …)`), `Parse.scala` (`optionalId[RevisionId]("revid", …)`),
  `Compare.scala` (`fromrevid`, `torevid`); `ext-wikibase/.../WbGetEntities.scala`
  (`required[RevisionId]("lastrevid", …)`); `ext-wikimedia/.../AbuseLog.scala` (`revid`: the
  `optionalBy` reader mapped to `RevisionId`)
- Test: `core/.../record/RecordsSpec.scala`, `query/FieldsSpec.scala`, the specs of the bindings
  above (`RevisionsSpec`, `InfoSpec`, `RecentChangesSpec`, `UserContribsSpec`, `LogEventsSpec`,
  `ParseSpec`, `CompareSpec`), `ext-wikibase`'s and `ext-wikimedia`'s specs of `WbGetEntities` and
  `AbuseLog`

**Interfaces:**
- Consumes: `RevisionId`, its `ReadWriter` (import `IdCodecs.given` where `required[RevisionId]`
  needs a reader) and `IdNumber[RevisionId]` (Task 2).
- Produces: the row fields `revid: RevisionId`, `parentid: Option[RevisionId]` (Revisions,
  UserContribs), `lastrevid: Option[RevisionId]` (Info), `revid`/`old_revid: Option[RevisionId]`
  (RecentChanges), `revid: Option[RevisionId]` (LogEvents, Parse, AbuseLog),
  `fromrevid`/`torevid: Option[RevisionId]` (Compare), `lastrevid: RevisionId` (WbGetEntities);
  `RevisionRecord.revId: RevisionId`, `parentId: Option[RevisionId]`,
  `PageRecord.latestRevId: Option[RevisionId]`. After this task no `optionalId[Long]` is left that
  reads a revision id (the user ids stay `[Long]` for their pull request).

- [ ] **Step 1: Write the expectations typed and the readings of Review Focus 2 and 3**

  `FieldsSpec`:
  ```scala
  "optionalId" should "read a revision id, 0 as none" in {
    val f = Fields.optionalId[RevisionId]("parentid", Gate.Always)
    // decoded in the spec's existing way of decoding one row
    f.decode(ujson.Obj("parentid" -> 7)).parentid shouldBe Some(RevisionId(7))
    f.decode(ujson.Obj("parentid" -> 0)).parentid shouldBe None
  }
  ```
  `RecentChangesSpec`: a new page's row (`old_revid` 0) reads `old_revid` `None` and `revid`
  `Some(RevisionId(n))`. The `AbuseLog` spec: `"revid": ""` reads `None`, `"revid": 7` reads
  `Some(RevisionId(7))`. `RecordsSpec`: `typeCheckErrors` refuses a `RevisionRecord` built with a
  `Long` `revId`; every expected revision id in these specs becomes `RevisionId(n)`.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "core/testOnly *FieldsSpec *RecordsSpec *RecentChangesSpec"`; expected: compile failure on the typed expectations.
- [ ] **Step 3: Change the records and the fields listed above**
- [ ] **Step 4: Update the other expectations** (the compiler finds a typed `val`; `grep -n "revid\|revId\|parentid\|lastrevid\|old_revid\|fromrevid\|torevid"` over the specs finds the `shouldBe` ones)
- [ ] **Step 5: Run** `sbt -Dsbt.color=false core/test extWikibase/test extWikimedia/test apidocs/test`; expected: pass (`TypedBindingsSpec`, `BindingsOracleSpec` and the oracle's offline specs included).
- [ ] **Step 6: Commit** (`The records and fields read RevisionId`)

### Task 4: The engine, the page conveniences and the writes hold `RevisionId`

**Files:**
- Modify: `core/.../query/PageSet.scala` (`RevIds(values: Seq[RevisionId])`), `QueryBuilder.scala`
  (`revIds(ids: Seq[RevisionId])`, sent as `_.value.toString`)
- Modify: `core/.../PageOps.scala` (`PageText.revId`, `PageRevision.revId: RevisionId`; the save's
  `.baserevid(page.revId.value)`), `model/EditResult.scala` (`Saved.oldRevId:
  Option[RevisionId]`, `newRevId: RevisionId`), `modules/Edit.scala` (reads them),
  `model/PurgeResult.scala` (`MissingRevision(revId: RevisionId)`), `modules/Purge.scala`,
  `modules/Compare.scala` (`revisions(from: RevisionId, to: RevisionId, fields)`, `.fromrev(from.value)`)
- Modify: `testkit/.../TestSession.scala` (`readText`'s `revId: RevisionId`), and `EditTesting` if
  it passes one
- Modify: `examples/.../QuickStart.scala` and the README block it mirrors (`_.value.toString`),
  `smoke/src/main/scala/smoke/Smoke.scala` (`Vector(Some(RevisionId(5001)))`, its import)
- Test: `QueryBuilderSpec`, `QueryRunSpec`, `PageOpsSpec` (or the spec of `save` and `edit`),
  `EditSpec`, `PurgeSpec`, `CompareSpec`, the adapters' specs in `integrations/` that read revision ids

**Interfaces:**
- Consumes: Tasks 2 and 3.
- Produces: `QueryBuilder.revIds(ids: Seq[RevisionId])`; `PageText(pageId, title, revId:
  RevisionId, timestamp, content)`; `PageRevision(pageId, title, revId: RevisionId, timestamp)`;
  `EditResult.Saved(pageId, title, oldRevId: Option[RevisionId], newRevId: RevisionId, timestamp,
  created)`; `PurgedPage.MissingRevision(revId: RevisionId)`; `Compare.revisions(from: RevisionId,
  to: RevisionId, fields)`; `TestSession.readText(…, revId: RevisionId, …)`.

- [ ] **Step 1: Pin the wire forms and the refusal**

  `QueryBuilderSpec` (in its request-inspection style):
  ```scala
  it should "send a typed revision set as its numbers" in {
    // wiki.query.revIds(Seq(RevisionId(7), RevisionId(8))) … params should contain ("revids" -> "7|8")
  }
  it should "refuse plain numbers as a revision set" in {
    typeCheckErrors("wiki.query.revIds(Seq(7L))") should not be empty
  }
  ```
  In the spec of `save`: a read of revision `RevisionId(5001)` is saved with `baserevid` `"5001"` in
  the scripted request (Review Focus 4), and `Saved`'s `newRevId` is `RevisionId(n)`.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "core/testOnly *QueryBuilderSpec"`; expected: compile failure.
- [ ] **Step 3: Change the engine, the conveniences, the writes, `Compare.revisions`, the test kit, the example and the README block, and smoke**
- [ ] **Step 4: Update the specs' expectations to `RevisionId`**
- [ ] **Step 5: Run** `sbt -Dsbt.color=false core/test extWikibase/test extWikimedia/test integrations/test examples/test cli/test`; expected: pass (`DocSnippetsSpec` included). Smoke is checked by CI's `smoke` job; `smoke/` compiles against the published artifacts, so run it locally as CLAUDE.md shows if the local publish is quick, else rely on CI and say so in the pull request.
- [ ] **Step 6: Commit** (`The engine, page conveniences and writes hold RevisionId`)

### Task 5: `RevisionDelete` typed per kind

**Files:**
- Modify: `core/.../model/RevisionDeleteResult.scala` (generic over the id), `core/.../modules/RevisionDelete.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/RevisionDeleteSpec.scala`
  (fixtures under `core/src/test/resources/revisiondelete/`; an `archive` answer is added if none
  exists, its items named by synthetic timestamps)

**Interfaces:**
- Consumes: `RevisionId` (Task 2).
- Produces:
  ```scala
  final case class RevDelItem[+Id](id: Id, ok: Boolean, errors: Vector[String],
      textHidden: Boolean, commentHidden: Boolean, userHidden: Boolean)
  enum RevisionDeleteResult[+Id]:
    case Done(items: Vector[RevDelItem[Id]])
    case DryRun(request: ApiRequest) extends RevisionDeleteResult[Nothing]
  object RevisionDelete:
    def apply(params: RevisionDeleteParams): ApiCall[RevisionDeleteResult[Long]]
    /** type=revision; `target` optional (the wiki finds the page from the ids). */
    def revisions(target: Option[String], ids: Seq[RevisionId], hide: Seq[RevisionDeleteParams.Hide],
        show: Seq[RevisionDeleteParams.Show], suppress: RevisionDeleteParams.Suppress,
        reason: String): ApiCall[RevisionDeleteResult[RevisionId]]
    /** type=archive: deleted revisions of `target`, named by their timestamps. */
    def archived(target: String, at: Seq[Instant], hide: Seq[RevisionDeleteParams.Hide],
        show: Seq[RevisionDeleteParams.Show], suppress: RevisionDeleteParams.Suppress,
        reason: String): ApiCall[RevisionDeleteResult[Instant]]
  ```
  `revisions` and `archived` set exactly the parameters they take (`tags` and the rest through
  `apply`), sharing `apply`'s error mapping and dry-run handling. `archived` sends each `Instant` in
  the `yyyyMMddHHmmss` UTC form and reads each answer item's id back through the same form (a
  number of 14 digits, as the answer sends it). The scaladoc keeps the existing note that every
  deleted revision of one second is one item.

- [ ] **Step 1: Write the specs**

  ```scala
  "RevisionDelete.revisions" should "send type=revision and give revision ids" in {
    // script: type=revision, ids=5001|5002, target=Example, hide=content|comment, suppress=yes, reason=r
    // answer items with "id": 5001 and 5002
    // result shouldBe RevisionDeleteResult.Done(Vector(RevDelItem(RevisionId(5001), true, …), …))
  }
  "RevisionDelete.archived" should "send timestamps and read the items back as instants" in {
    // at = Seq(Instant.parse("2026-12-01T12:00:00Z")) → ids=20261201120000, type=archive, target=Example
    // answer item "id": 20261201120000 → RevDelItem(Instant.parse("2026-12-01T12:00:00Z"), true, …)
  }
  it should "refuse revision ids where timestamps belong" in {
    typeCheckErrors("RevisionDelete.archived(\"Example\", Seq(RevisionId(1)), Nil, Nil, RevisionDeleteParams.Suppress.Yes, \"r\")") should not be empty
  }
  ```
  `apply(params)`'s existing tests now expect `RevDelItem[Long]` values (unchanged numbers).

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "core/testOnly *RevisionDeleteSpec"`; expected: compile failure (`revisions` not a member).
- [ ] **Step 3: Make the result generic and add the two entry points**
- [ ] **Step 4: Run** `sbt -Dsbt.color=false "core/testOnly *RevisionDeleteSpec *BindingStyleSpec *TypedBindingsSpec" apidocs/test`; expected: pass (`BindingStyleSpec`: no default arguments; `TypedBindings` needs no entry, the write keeps its `apply` form).
- [ ] **Step 5: Commit** (`RevisionDelete typed per kind: revisions and archived`)

### Task 6: Typed snippets write `RevisionId`

**Files:**
- Modify: `apidocs/.../TypedSnippet.scala` (`pageSetCall` for `revids`)
- Test: `apidocs/.../TypedSnippetSpec.scala` (its expectation at line 103, and the comment at line
  299: `baserevid` stays a number until step 2 of the design, the generated setter's type)
- Regenerate: `apidocs/src/test/.../generated/CoreTypedExamples.scala` (`sbt apidocsGen/run`; commit
  it if a core example sends `revids`)

**Interfaces:**
- Consumes: `QueryBuilder.revIds(Seq[RevisionId])` (Task 4).
- Produces: for `revids=7`, `.revIds(Seq(RevisionId(7)))` with the import
  `ua.org.wikimedia.mediawiki4s.id.RevisionId`.

- [ ] **Step 1: Change the expectation**

  ```scala
  call("action=query&prop=categories&revids=7") shouldBe
    "wiki.query.revIds(Seq(RevisionId(7))).prop(Categories()).pages.all"   // after its import line
  ```
  and, as for `PageId`, a test `"the written revision-id set compiles"` that holds the written
  expression as test code.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "apidocs/testOnly *TypedSnippetSpec"`; expected: FAIL, `Seq(7L)` written.
- [ ] **Step 3: Write `RevisionId(n)` and the import**
- [ ] **Step 4: Run** `sbt -Dsbt.color=false apidocsGen/run apidocs/test cli/test`, then `git status --short apidocs/src/test`; expected: pass; the generated file committed if it changed.
- [ ] **Step 5: Commit** (`Typed snippets write RevisionId`)

### Task 7: The oversight bot holds `RevisionId`; items keyed by `Kind[Id]`

**Files:**
- Modify (`bots/oversight/src/main/scala/.../bots/oversight/`): `Model.scala` (below),
  `Ports.scala` (`revisions(revIds: Seq[RevisionId])`, `content(revIds: Seq[RevisionId]):
  Map[RevisionId, Option[String]]`, `diff(from: RevisionId, to: RevisionId)`), `History.scala`
  (`Map[RevisionId, Carry]`), `Finder.scala` (`lastClean: Option[RevisionId]`, `taggedByBots:
  Set[RevisionId]`, `revIds: Set[RevisionId]`), `NearMisses.scala`, `FinderRun.scala`,
  `FinderItems.scala`, `PlannerSite.scala`, `Planner.scala`, `Applier.scala`, `Verifier.scala`,
  `Report.scala` (`base=${e.baseRevId.value}` and the ids of a kind), `Run.scala`,
  `ConsoleOperator.scala`, `WikiSiteReader.scala`, `WikiSiteWriter.scala` (suppression through
  `RevisionDelete.revisions` and `archived`; `Logging` through `apply(params)` with its `Long` ids;
  the archived revisions read by timestamp as today, the answer's `Instant`s mapped back to the
  planned revision ids)
- Test: `bots/oversight/src/test/...` (`FakeSite` follows the ports; `ApplierSpec`'s
  `spreadPlan.edit(title, rev)` takes the page id from the title map, as its `rev` helper does,
  instead of `PageId(rev)`, so no number serves as both a page id and a revision id), a new
  `KindSpec`

**Interfaces:**
- Consumes: Tasks 2 to 5.
- Produces (in `Model.scala`, replacing `ItemType`):
  ```scala
  enum Kind[Id]:
    case Revision extends Kind[RevisionId]
    case Archive extends Kind[RevisionId]
    case Logging extends Kind[Long]            // LogId in its pull request
  object Kind:
    given CanEqual[Kind[?], Kind[?]] = CanEqual.derived
    /** The item as one of `kind`, when it is one: the one checked narrowing. */
    def refine[Id](kind: Kind[Id], item: ItemRef[?]): Option[ItemRef[Id]]
  final case class ItemKey[Id](kind: Kind[Id], id: Id)
  final case class ItemRef[Id](site: Site, kind: Kind[Id], id: Id, pageId: Option[PageId],
      target: Option[String]):
    def key: ItemKey[Id]
  final case class Suppression[Id](site: Site, kind: Kind[Id], target: Option[String],
      ids: Vector[Id], hide: Set[Part], pageId: Option[PageId] = None)
  ```
  Code that holds items of every kind holds `ItemRef[?]` (`Finding.item`, `ItemOutcome.item`) and
  `Suppression[?]` (`SiteWriter.suppress(s: Suppression[?], reason)`), and reaches one kind's ids
  through a match on `kind` (which refines `Id` in each branch) or through `Kind.refine`; no other
  `asInstanceOf`. The guards that kept kinds apart by hand (`s.itemType == ItemType.Revision &&
  carryingIds(id)` in `Applier`, the timestamp turned back into a number in `WikiSiteWriter`) become
  matches on the kind. Revision ids become `RevisionId` in `Rev` (`revId`, `parentId`),
  `ArchivedRev.revId`, `Change.revId` and `oldRevId`, `CleanKind.Restore(revId)` and
  `Undo(revIds)`, `CleanEdit.baseRevId`, `CleanResult.saved` and `carrying`. `Log.logId`,
  `Change.logId`, `FileUpload.logId`, `abuseLog` and `blockEntry` stay `Long`.

- [ ] **Step 1: Write `KindSpec`** (Review Focus 5)

  ```scala
  "Kind.refine" should "give an item of its kind and nothing of another" in {
    val rev = ItemRef(site, Kind.Revision, RevisionId(5), None, None)
    Kind.refine(Kind.Revision, rev) shouldBe Some(rev)
    Kind.refine(Kind.Archive, rev) shouldBe None
    Kind.refine(Kind.Logging, rev) shouldBe None
  }
  "an ItemKey" should "not mix kinds" in {
    typeCheckErrors("ItemKey(Kind.Logging, RevisionId(5))") should not be empty
    typeCheckErrors("ItemKey(Kind.Revision, 5L)") should not be empty
  }
  ```
  and in `WikiPortsSpec` (the writer's archive suppression): two planned deleted revisions of one
  second, sent as one timestamp, both get the outcome of its one answer item.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "botsOversight/testOnly *KindSpec"`; expected: compile failure (no `Kind`; the bot does not compile against Tasks 3 to 5 yet either).
- [ ] **Step 3: Change the model, the ports, the engine and the adapters as above; `FakeSite` follows the ports**
- [ ] **Step 4: Update the specs' literals and expectations to `RevisionId` and `Kind`**
- [ ] **Step 5: Run** `sbt -Dsbt.color=false botsCommon/test botsOversight/test botsPopular/test`; expected: pass (`OversightContainerSpec` cancels without the containers).
- [ ] **Step 6: Commit** (`The oversight bot holds RevisionId; items keyed by Kind`)

### Task 8: Documents and the whole build

**Files:**
- Modify: `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` (the contract's
  signatures that hold a revision id: `PageText`, `PageRevision`, `RevisionRecord`, `PageRecord`,
  `revIds`, `EditResult`, `RevisionDelete` if named; `grep -n "revId\|revIds\|RevDel"` there)
- Modify: `docs/compatibility.md` (the id line names `RevisionId` beside `PageId`;
  `RevisionDelete.apply` keeps `Long` ids by design)
- Modify: `CLAUDE.md` (`id` holds `PageId` and `RevisionId`; the bindings paragraph: `RevisionDelete`'s
  `revisions` and `archived`, the generic result; `botsCommon` lists `Equality`; the bots compile
  under strict equality), `bots/README.md` only if it names an item's id type

- [ ] **Step 1: Write the document changes**
- [ ] **Step 2: Run the whole build as CI does**

  Run: `sbt -Dsbt.color=false -J-Xmx12g scalafmtAll scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`
  Expected: exit 0, the tree unchanged by the formatter. Then
  `git grep -n -E "revId: Long|revIds: Seq\[Long\]|parentId: Option\[Long\]|optionalId\[Long\]\(\"(revid|parentid|lastrevid|old_revid)\""`
  outside `*/generated/*` gives nothing.

- [ ] **Step 3: Commit** (`Documents: RevisionId and strict equality in the bots`), push the branch,
  open the pull request (title `RevisionId: an opaque revision id; strict equality in the bots`),
  report its checks; do not merge.
