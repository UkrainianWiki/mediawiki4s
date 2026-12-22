# Opaque PageId Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every hand-written public signature that holds a MediaWiki page id holds an
`id.PageId`, defined once in `model`, from the records through `core`, the packs and both bots.

**Architecture:** `pageviews.PageId` moves to `model` as `ua.org.wikimedia.mediawiki4s.id.PageId`
(an opaque type over `Long`) with a upickle `ReadWriter`, so readers of rows and models derive
without a word. `Fields.optionalId` becomes generic over the id types through a small type class
in `core`. Each layer then takes the type: records, fields of the selections, models and the query
engine, the typed snippets, the oversight bot. The generated request classes are untouched: a
binding unwraps with `.value` at the one generated setter it fills.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle 4.4.1, ScalaTest (FlatSpec).

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (pull request 1 of step 1).

## Global Constraints

- Typed literals only: no entry point keeps a `Long` overload beside the `PageId` one.
- No implicit conversion from `Long`, no arithmetic on `PageId`; only `apply`, `value`, an
  `Ordering` and the `ReadWriter`.
- The wire is unchanged: a page id is sent and read as the number it is.
- Arrays that store ids for speed (`PageTable`'s) stay `Array[Long]` inside, typed at their methods.
- Not in this pull request: revision, user, log ids and namespaces, the generated classes and
  `RevisionDelete`'s entry points (their own pull requests). The oversight bot's `ItemRef`/`ItemKey`
  `id` and `Suppression.ids` stay `Long` here; only its page-id fields change.
- Code rules (CLAUDE.md): no default arguments in new signatures, no `var`/`null`/`return`, no
  tuple accessors, no fully qualified names, named constants, fatal warnings; the bots' main code
  also has `-Wtostring-interpolated`, so a `PageId` goes into a string as `id.value` (never `$id`).
- Tests write their expected values typed (`PageId(3)`, `Some(PageId(7))`), never `3L`: ScalaTest's
  `shouldBe` compares as `Any`, so an untyped expectation passes whatever the type.
- Fixtures and examples keep synthetic ids and the neutral accounts; nothing personal in files or
  commit messages; the private-strings hook is never bypassed.
- Every commit message ends with the two attribution lines of this session; a commit on this
  branch only, never on `main`; the pull request is opened, never merged without the owner's
  approval.

## Review Focus

1. A page id the server sends as a string of digits (GlobalUsage's `pageid`, from the database
   unconverted) still reads, as a `PageId` (test in Task 3).
2. A page id of 0 meaning none (a log entry's `pageid` in `recentchanges` and `logevents`, a
   parse of text without a page) reads as `None` through the generic `optionalId` (Task 3).
3. A typed page set goes out on the wire as the plain numbers, `pageids=1|2`, and a stored
   continuation resumes it (Task 4).
4. The typed snippet for `pageids=` writes `PageId(…)` and the import it needs, and the code it
   writes compiles (Task 5).
5. The oversight bot's worker assignment by page (`Dealing.worker`) gives the same worker for the
   same page as before (Task 6).

---

### Task 1: `id.PageId` in `model`, `pageviews` and the popular bot moved onto it

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/id/PageId.scala`
- Delete: `pageviews/src/main/scala/ua/org/wikimedia/mediawiki4s/pageviews/PageId.scala`
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/PageIdSpec.scala` (`model` has no
  test sources; its types are tested in `core`'s, as `record/RecordsSpec` is)
- Modify: every file that imports `pageviews.PageId` (`grep -rl "pageviews.PageId\|PageId" pageviews bots/popular benchmarks`;
  inside package `pageviews` the type was found without an import, so those files gain one)

**Interfaces:**
- Produces:
  ```scala
  package ua.org.wikimedia.mediawiki4s.id
  opaque type PageId = Long
  object PageId:
    def apply(id: Long): PageId
    extension (id: PageId) def value: Long
    given Ordering[PageId]                       // Ordering.Long
    given upickle.default.ReadWriter[PageId]     // reads and writes the number
    private[mediawiki4s] def all(ids: Array[Long]): ArraySeq[PageId]  // no copy, as today
  ```
  The scaladoc of today's `pageviews.PageId` moves with it, widened from views to the whole
  library.

- [ ] **Step 1: Write `PageIdSpec`**

  ```scala
  "PageId" should "read and write the number" in {
    upickle.default.read[PageId]("7") shouldBe PageId(7)
    upickle.default.write(PageId(7)) shouldBe "7"
  }
  it should "sort as its number" in {
    Vector(PageId(9), PageId(3), PageId(5)).sorted shouldBe Vector(PageId(3), PageId(5), PageId(9))
  }
  it should "not be taken for a Long, nor a Long for it" in {
    typeCheckErrors("val n: Long = PageId(5)") should not be empty
    typeCheckErrors("val p: PageId = 5L") should not be empty
    typeCheckErrors("PageId(1) == 1L") should not be empty
  }
  ```

- [ ] **Step 2: Run it to see it fail**

  Run: `sbt -Dsbt.color=false "core/testOnly ua.org.wikimedia.mediawiki4s.id.PageIdSpec"`
  Expected: compile error, `PageId` not found in `ua.org.wikimedia.mediawiki4s.id`.

- [ ] **Step 3: Create `id/PageId.scala`; delete `pageviews.PageId`; point `pageviews`, the popular bot and `benchmarks` at `id.PageId`**

  The `ReadWriter` is `upickle.default.readwriter[Long].bimap[PageId](_.value, PageId(_))`.

- [ ] **Step 4: Run the spec and the moved projects' tests**

  Run: `sbt -Dsbt.color=false "core/testOnly ua.org.wikimedia.mediawiki4s.id.PageIdSpec" pageviews/test botsPopular/test benchmarks/compile`
  Expected: all pass; no file names `pageviews.PageId`.

- [ ] **Step 5: Commit** (`PageId moves to model as id.PageId`)

### Task 2: The shared records hold `PageId`

**Files:**
- Modify: `model/.../record/PageRecord.scala` (`pageId: PageId`), `RevisionRecord.scala`
  (`pageId: Option[PageId]`), `FileSummary.scala` (`pageId: Option[PageId]` in the class and in
  `fromVersions`)
- Modify: their producers in `core`: `modules/Info.scala` (`toRecord(pageId: PageId, …)`),
  `modules/Revisions.scala` (both `toRecord` forms, `pageId: Option[PageId]`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/record/RecordsSpec.scala` and the specs
  that build records (`InfoSpec`, `RevisionsSpec`)

**Interfaces:**
- Consumes: `id.PageId` (Task 1).
- Produces: `PageRecord.pageId: PageId`, `RevisionRecord.pageId: Option[PageId]`,
  `FileSummary.pageId: Option[PageId]`, `Info.toRecord(pageId: PageId, ns: Int, title: String, info)`,
  `Revisions.toRecord(row, pageId: Option[PageId])`. The existing default arguments of these
  records stay as they are (not new signatures).

- [ ] **Step 1: In `RecordsSpec`, write the records' expectations typed and add the refusal**

  ```scala
  it should "hold a page id, not a number" in {
    typeCheckErrors("PageRecord(5L, Title(…))") should not be empty   // with the spec's existing Title value
  }
  ```
  and change every expected `pageId` there to `PageId(n)` / `Some(PageId(n))`.

- [ ] **Step 2: Run `RecordsSpec`**; expected: compile failure on the typed expectations.
- [ ] **Step 3: Change the three records and their producers in `core`**
- [ ] **Step 4: Run** `sbt -Dsbt.color=false "core/testOnly *RecordsSpec *InfoSpec *RevisionsSpec"`; expected: pass.
- [ ] **Step 5: Commit** (`The shared records hold PageId`)

### Task 3: Fields read page ids; `optionalId` generic over the id types

**Files:**
- Modify: `core/.../query/Fields.scala`: `optionalId`; `FieldReader` gains `map`
- Create: `core/.../query/IdNumber.scala`
- Modify (page-id fields to `PageId` / `Option[PageId]`): `modules/RecentChanges.scala` (`pageid`),
  `LogEvents.scala` (`pageid`, `logpage`), `Parse.scala` (`pageid`), `Info.scala` (`talkid`),
  `Compare.scala` (`fromid`, `toid`), `UserContribs.scala` (`pageid`), `Search.scala` (`pageid`),
  `Redirects.scala` (`pageid`); `ext-wikibase/.../WbGetEntities.scala` (`pageid`),
  `ext-wikimedia/.../GlobalUsage.scala` (`pageid`)
- Modify: every other `optionalId` call site gains the explicit type `optionalId[Long]` (they are
  revision and user ids, typed in later pull requests)
- Test: `core/.../query/FieldsSpec.scala`; the binding specs whose expectations hold page ids;
  `ext-wikimedia`'s `GlobalUsage` spec

**Interfaces:**
- Consumes: `id.PageId` (Task 1).
- Produces:
  ```scala
  package ua.org.wikimedia.mediawiki4s.query
  /** The number of an id, so that 0 can be read as none. */
  trait IdNumber[A]:
    def number(id: A): Long
  object IdNumber:
    given IdNumber[Long]     // the number itself
    given IdNumber[PageId]   // its value; later pull requests add a line per id type here
  // in Fields:
  def optionalId[A](using id: IdNumber[A]): Define[A, Option[A]]  // None for absent, null and 0
  // in FieldReader:
  def map[B](f: A => B): FieldReader[B]
  ```
  Call sites name the type: `optionalId[PageId]("pageid", Gate.anyOf("ids"))`.
  GlobalUsage reads `required[PageId]("pageid", …)(using wholeNumber.map(PageId(_)))`.

- [ ] **Step 1: In `FieldsSpec`, write the generic reading**

  ```scala
  "optionalId" should "read a page id, 0 and null as none" in {
    val f = Fields.optionalId[PageId]("pageid", Gate.Always)
    f.decode(ujson.Obj("pageid" -> 7)).pageid shouldBe Some(PageId(7))
    f.decode(ujson.Obj("pageid" -> 0)).pageid shouldBe None
    f.decode(ujson.Obj("pageid" -> ujson.Null)).pageid shouldBe None
    f.decode(ujson.Obj()).pageid shouldBe None
  }
  ```
  (use the spec's existing way of decoding one row if `decode` is named otherwise there), and in the
  `GlobalUsage` spec a row whose `pageid` is the string `"12"` reading `PageId(12)`.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "core/testOnly *FieldsSpec"`; expected: compile failure (`optionalId` takes no type).
- [ ] **Step 3: Add `IdNumber` and `FieldReader.map`, make `optionalId` generic, type the page-id fields listed above and name `Long` at the other call sites**
- [ ] **Step 4: Update the expectations of the binding specs to `PageId`**; the compiler finds most (`Option[Long]` against `Option[PageId]` in a typed `val`), and `grep -n "pageid\|pageId\|logpage\|talkid\|fromid\|toid" ` over the specs of the files above finds the `shouldBe` ones it cannot.
- [ ] **Step 5: Run** `sbt -Dsbt.color=false core/test extWikibase/test extWikimedia/test apidocs/test`; expected: pass (`TypedBindingsSpec` and the oracle's offline specs included).
- [ ] **Step 6: Commit** (`Fields read page ids; optionalId over the id types`)

### Task 4: The query engine, the models and the writes hold `PageId`

**Files:**
- Modify: `core/.../query/QueryBuilder.scala` (`pageIds(ids: Seq[PageId])`, sent as
  `_.value.toString`), `PageResult.scala` (`Found.pageId: PageId`, `Missing.pageId: Option[PageId]`),
  `QueryRun.scala` (only if it builds a `PageResult` from a raw number)
- Modify: `core/.../model/` `CategoryMember`, `EmbeddedInPage`, `PageEntry`, `Backlink` (both
  classes), `PageRevisions`, `DeletedPage`, `EditResult` (`Saved` and `Unchanged`), `PurgeResult`
  (`MissingId`); `core/.../PageOps.scala` (`PageText`, `PageRevision`);
  `core/.../modules/` `Revisions.scala` (`historyById`, `historyWithPageById` take `PageId`;
  `pagesOf` reads it), `AllRevisions.scala`, `AllDeletedRevisions.scala`, `Edit.scala`, `Purge.scala`;
  `ext-wikibase/.../model/WbSearchPage.scala` and `WbSearchEntities.scala`
- Modify: `examples/.../Migration.scala` and `docs/migration-from-legacy.md` (`ids: Seq[PageId]`)
- Test: `QueryBuilderSpec`, `QueryRunSpec`, `RevisionsSpec`, `BindingsOracleSpec`, the models' and
  writes' specs, the adapters' specs in `integrations/` that read `PageResult`

**Interfaces:**
- Consumes: Tasks 1 to 3.
- Produces: `QueryBuilder.pageIds(ids: Seq[PageId])`; `PageResult.Found[+R](pageId: PageId, …)`,
  `PageResult.Missing(title0, pageId: Option[PageId])`; `Revisions.historyById(pageId: PageId, …)`
  and `historyWithPageById(pageId: PageId, …)`; every model field named above a `PageId` (an
  `Option[PageId]` where it is an `Option[Long]` today). A raw number read from a response becomes
  `PageId(…)` at the one place it is read.

- [ ] **Step 1: In `QueryBuilderSpec`, pin the wire form and the refusal**

  ```scala
  it should "send a typed page set as its numbers" in {
    wiki.query.pageIds(Seq(PageId(1), PageId(2))).requests(50).head.params should contain ("pageids" -> "1|2")
  }   // in the spec's existing request-inspection style
  it should "refuse plain numbers as a page set" in {
    typeCheckErrors("wiki.query.pageIds(Seq(1L))") should not be empty
  }
  ```
  and make `QueryBuilderSpec`'s 51-page split (`1L to 51L`) `(1L to 51L).map(PageId(_))`.

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "core/testOnly *QueryBuilderSpec"`; expected: compile failure.
- [ ] **Step 3: Change the engine, the models, the writes, `Revisions`' history forms and the Wikibase search page; then the migration example and its document**
- [ ] **Step 4: Update the specs' expectations to `PageId`** (the continuation tests of `QueryRunSpec` resume a typed page set unchanged)
- [ ] **Step 5: Run** `sbt -Dsbt.color=false core/test extWikibase/test extWikimedia/test integrations/test examples/test`; expected: pass (`DocSnippetsSpec` included).
- [ ] **Step 6: Commit** (`The query engine, models and writes hold PageId`)

### Task 5: Typed snippets write `PageId`

**Files:**
- Modify: `apidocs/.../TypedSnippet.scala` (`pageSetCall`)
- Test: `apidocs/.../TypedSnippetSpec.scala` (the expectation at its line 92)
- Regenerate: `apidocs/src/test/.../generated/CoreTypedExamples.scala` through `sbt apidocsGen/run`
  (expected unchanged today: no core example sends `pageids`; commit it only if it changed)

**Interfaces:**
- Consumes: `QueryBuilder.pageIds(Seq[PageId])` (Task 4).
- Produces: for `pageids=1|2`, the call `.pageIds(Seq(PageId(1), PageId(2)))` and the import
  `ua.org.wikimedia.mediawiki4s.id.PageId` in `Written.imports`; `revids` keeps `Seq(…L)` (its own
  pull request).

- [ ] **Step 1: Change the expectation in `TypedSnippetSpec`**

  ```scala
  "// import ua.org.wikimedia.mediawiki4s.id.PageId\n" +   // in the order the header writes imports
    "wiki.query.pageIds(Seq(PageId(1), PageId(2))).prop(Info()).pages.all"
  ```
  No core example sends `pageids`, so `TypedExamplesSpec` never compiles this form. Add, in
  `TypedSnippetSpec`, a test `"the written page-id set compiles"` that holds the same expression
  as test code, with the written import:
  ```scala
  val written: Wiki[Identity] => Any =
    wiki => wiki.query.pageIds(Seq(PageId(1), PageId(2))).prop(Info()).pages.all
  ```
  (the check of Review Focus 4: it fails to compile if `pageIds` or the import were wrong).

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "apidocs/testOnly *TypedSnippetSpec"`; expected: FAIL, the old `Seq(1L, 2L)` written.
- [ ] **Step 3: Write `PageId(n)` for `pageids` and add the import**
- [ ] **Step 4: Run** `sbt -Dsbt.color=false apidocsGen/run apidocs/test cli/test` then `git status --short apidocs/src/test`; expected: tests pass; the generated file unchanged (or changed and committed with this task).
- [ ] **Step 5: Commit** (`Typed snippets write PageId`)

### Task 6: The oversight bot holds `PageId`

**Files:**
- Modify (`bots/oversight/src/main/scala/.../bots/oversight/`): `Model.scala` (every `pageId`
  field: `Option[PageId]` or `PageId`; `PageRef.pageId: PageId`), `Ports.scala`
  (`history(pageId: PageId, since)`, `existing(pageIds: Seq[PageId]): Set[PageId]`), `Finder.scala`
  (`FileUpload.pageId: Option[PageId]`), `Operator.scala` (`CleanView.pageId: PageId`),
  `Vocabulary.scala` (`deletePage`, `history` take `PageId`; `curid=${pageId.value}`),
  `Dealing.scala` (`worker(pageId: PageId, workers: Int)`, `floorMod` of `pageId.value`),
  `NearMisses.scala`, `WikiSiteReader.scala`, `WikiSiteWriter.scala`, `FinderRun.scala`,
  `FinderItems.scala`, `PlannerSite.scala`, `Planner.scala`, `Applier.scala`, `Verifier.scala`,
  `Report.scala`, `Run.scala`, `ConsoleOperator.scala`
- Test: `bots/oversight/src/test/...` (`FakeSite` takes and returns `PageId` at the port and keys
  its own data as it likes), `DealingSpec` or the spec that covers `Dealing`

**Interfaces:**
- Consumes: Tasks 1 to 4 (the bindings now give `PageId`).
- Produces: the port signatures above. Unchanged here: `ItemRef.id`, `ItemKey.id`,
  `Suppression.ids` (`Long`, the RevisionId and LogId pull requests type them).

- [ ] **Step 1: Pin the worker assignment**

  ```scala
  "Dealing.worker" should "give a page the worker its number gave before" in {
    Dealing.worker(PageId(7), 3) shouldBe 1
    Dealing.worker(PageId(9), 3) shouldBe 0
  }
  ```
  (in the spec that covers `Dealing`; values from `floorMod(7, 3)` and `floorMod(9, 3)`)

- [ ] **Step 2: Run** `sbt -Dsbt.color=false "botsOversight/testOnly *Dealing*"`; expected: compile failure.
- [ ] **Step 3: Change the bot's page-id signatures and fields; `FakeSite` follows the ports**
- [ ] **Step 4: Update the specs' literals and expectations to `PageId`**
- [ ] **Step 5: Run** `sbt -Dsbt.color=false botsOversight/test botsCommon/test`; expected: pass (`OversightContainerSpec` cancels without the containers).
- [ ] **Step 6: Commit** (`The oversight bot holds PageId`)

### Task 7: Documents and the whole build

**Files:**
- Modify: `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` (the contract's
  `PageResult.Found`/`Missing`, `PageText`, `PageRevision`, `PageRecord`, `RevisionRecord`,
  `FileSummary` and `fromVersions` signatures: `PageId`)
- Modify: `docs/compatibility.md` (one line: the id types are opaque over the number; their wire
  form is the number; `PageId` first, the others to follow)
- Modify: `CLAUDE.md` (`model` holds packages `id`, `title` and `record`; the `pageviews` entry
  names `id.PageId`; layering 10 lists `id`; `Fields.optionalId` named with its type)
- Modify: `README.md` only if a block names a page id (DocSnippetsSpec compiles every block)

- [ ] **Step 1: Write the document changes**
- [ ] **Step 2: Run the whole build as CI does**

  Run: `sbt -Dsbt.color=false -J-Xmx12g scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`
  Expected: exit 0. Then `git grep -n "pageId: Long\|pageId: Option\[Long\]\|pageid: Long"` outside
  `*/generated/*` and the oversight bot's item ids gives nothing.

- [ ] **Step 3: Commit** (`Documents: PageId`), then push the branch and open the pull request
  (title `PageId: an opaque page id across the library and the bots`); report its checks; do not
  merge.
