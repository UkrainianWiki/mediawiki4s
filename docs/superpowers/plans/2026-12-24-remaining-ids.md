# The remaining id kinds Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `RecentChangeId`, `BlockId`, `AbuseLogId`, `AbuseFilterId` and `FileArchiveId` as opaque
ids on both sides of the wire, and the AbuseFilter log's `filter_id` as a tagged `FilterRef`.

**Architecture:** Five opaque types beside `LogId` in `model`'s `id` package, with their codecs,
`IdNumber` and `ValueKind` givens in `core`; the generator's `IdKind` and `apidocs`' `IdType` gain
the five, `id-params.tsv` names the twelve parameters, and the generated set is regenerated in the
same pull request with the call sites the new setters force (the owner's exception). The bindings
then read the new types, and the Wikimedia pack reads `filter_id` as `FilterRef`.

**Tech Stack:** Scala 3.9.0, scalatest (FlatSpec), upickle, sbt 1.13.1.

**Spec:** `docs/superpowers/specs/2026-12-24-remaining-ids-design.md` (approved 2026-12-24).

## Global Constraints

- Each type in #63's shape, as `model/src/main/scala/ua/org/wikimedia/mediawiki4s/id/LogId.scala`
  is: `opaque type X = Long`, `apply(id: Long)`, `extension (id: X) def value: Long`,
  `unapply(id): Some[Long]`, `given Ordering[X] = Ordering.Long`, `given CanEqual[X, X]`, a
  scaladoc naming its MediaWiki column (`recentchanges.rc_id`, `block.bl_id`,
  `abuse_filter_log.afl_id`, `abuse_filter.af_id`, `filearchive.fa_id`) and what it is not.
- `model` depends on no library: the codecs go in `core`'s `json.IdCodecs`, never in `model`.
- `FilterRef` lives in `ext-wikimedia`'s `wikimedia.model`: `Local(id: AbuseFilterId)`,
  `Global(id: AbuseFilterId)`, written `global-{id}` for a global filter; a global filter's number
  names a filter of the central wiki.
- No `Long` overload on a generated setter of an id parameter.
- Out of scope: Wikibase entity ids, the generated `aflfilter` setter (stays `String`),
  `revisiondelete`'s `ids`, `dumps`.
- One pull request: the generator, the regenerated files and the forced call sites together
  (owner's exception, 2026-12-24); CLAUDE.md "Pull requests" records it.
- Regeneration on Temurin 21 (CI's JDK) through `sbt generateModules`; generated files are never
  edited by hand.
- Code style (CONTRIBUTING.md): no tuple accessors, no nested `flatMap`, named constants, no fully
  qualified names; `scalafmtCheckAll`, `scalafmtSbtCheck` and `scalafixAll --check` pass; warnings
  are fatal.
- No personal data or local paths; commits end with
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- `filter_id` in every form the server may send: `"3"`, `"global-3"`, `""` (hidden: `None`), a
  JSON number `3` (read as `Local`), and text in neither form (`"global-"`, `"global-x"`, `"-3"`,
  `"x"`) failing the decode with a message naming `filterId`. Pinned in Task 4.
- `FilterRef.of(ref.wire)` gives back `ref` for both cases, so a value read can be sent on. Pinned
  in Task 4.
- A multi-value id setter (`BlocksParams().ids(BlockId(1), BlockId(2))`) sends `1|2`, and the
  plain-number form no longer compiles. Pinned in Task 2.
- A user's block whose `blockid` is `null` or absent still reads `None`, and a number reads
  `Some(BlockId(n))`. Pinned in Task 3.
- A docs resource naming a new type (`"idType":"BlockId"`) reads, and a snippet writes
  `RecentChangeId(7)` with its import. Pinned in Task 2.

---

### Task 1: the five types, their codecs, numbers and kinds

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/id/RecentChangeId.scala`,
  `BlockId.scala`, `AbuseLogId.scala`, `AbuseFilterId.scala`, `FileArchiveId.scala`
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/json/IdCodecs.scala`,
  `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/IdNumber.scala`,
  `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/ValueKind.scala` (givens and `Names`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/id/IdKindsSpec.scala`

**Interfaces:**
- Produces: the five types in package `ua.org.wikimedia.mediawiki4s.id`;
  `given ReadWriter[X]` in `IdCodecs`; `given IdNumber[X]`; `given ValueKind[X]` named as the type
  (`"RecentChangeId"`, …), and `ValueKind.Names` holding all eleven names.

- [ ] **Step 1: Write the failing tests** in `IdKindsSpec`, for each of the five (shown for
  `BlockId`; write the same for each, or loop over a table of the five where a `typeCheckErrors`
  string can be built per type):

```scala
"BlockId" should "hold, read, write and sort as its number" in {
  BlockId(7).value shouldBe 7L
  upickle.default.write(BlockId(7)) shouldBe "7"
  upickle.default.read[BlockId]("7") shouldBe BlockId(7)
  Vector(BlockId(3), BlockId(1)).sorted shouldBe Vector(BlockId(1), BlockId(3))
  (BlockId(5) match { case BlockId(5L) => true; case _ => false }) shouldBe true
}

it should "not be taken for a Long nor for another id, and compare with its own kind only" in {
  typeCheckErrors("val n: Long = BlockId(5)") should not be empty
  typeCheckErrors("val b: BlockId = 1L") should not be empty
  typeCheckErrors("val b: BlockId = LogId(1)") should not be empty
  typeCheckErrors("BlockId(1) == BlockId(1)") shouldBe empty
  typeCheckErrors("BlockId(1) == LogId(1)") should not be empty
  typeCheckErrors("BlockId(1) == 1L") should not be empty
}

it should "name its kind and give its number to optionalId" in {
  Fields.required[BlockId]("blockid").specs.head.kind shouldBe Some("BlockId")
  Fields.optionalId[BlockId]("blockid").decode(ujson.Obj("blockid" -> 0)).blockid shouldBe None
}
```

Also: `ValueKind.Names should contain allOf("RecentChangeId", "BlockId", "AbuseLogId",
"AbuseFilterId", "FileArchiveId")`, and `RecentChangeId(1)` against `AbuseLogId(1)` and
`AbuseLogId(1)` against `LogId(1)` (`typeCheckErrors` of `==` non-empty): the confusions the
design names.

- [ ] **Step 2: Run them to see them fail**

Run: `timeout 1800 sbt -J-Xmx6G -Dsbt.server.forcestart=false "core/testOnly ua.org.wikimedia.mediawiki4s.id.IdKindsSpec"`
Expected: compilation fails, `BlockId` not found.

- [ ] **Step 3: Implement** the five files and the givens.

- [ ] **Step 4: Run them, with the checks**

Run: `timeout 3000 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtAll "core/testOnly ua.org.wikimedia.mediawiki4s.id.* ua.org.wikimedia.mediawiki4s.query.FieldsSpec" Test/compile "scalafixAll --check"`
Expected: four `[success]`.

- [ ] **Step 5: Commit** — `Ids: recent change, block, AbuseFilter log and filter, file archive`.

### Task 2: the generated setters, the docs and the forced call sites

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ApiModel.scala` (`IdKind`),
  `codegen/src/main/resources/id-params.tsv`,
  `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFilesSpec.scala` (`LeftOut`),
  `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/DocsResource.scala` (scaladoc list),
  `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ModuleDoc.scala` (`IdType`)
- Regenerate: `sbt generateModules` (core and Wikimedia generated classes, examples, the docs
  resources, `apidocs`' generated examples)
- Modify (forced): `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/BindingsOracleSpec.scala`
  (`.fileids(1L)`), and any other call site the build names
- Test: `NameFilesSpec`, `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/GeneratedParamsSpec.scala`,
  `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/ApiDocsSpec.scala`,
  `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/SnippetSpec.scala`

**Interfaces:**
- Consumes: Task 1's types.
- Produces: `IdKind.RecentChange("RecentChangeId")`, `Block("BlockId")`, `AbuseLog("AbuseLogId")`,
  `AbuseFilter("AbuseFilterId")`, `FileArchive("FileArchiveId")` (so `IdKeys.Kinds` follows);
  `IdType.RecentChangeId`, `BlockId`, `AbuseLogId`, `AbuseFilterId`, `FileArchiveId`.
- `id-params.tsv` gains, sorted into the file:

```
abusefiltercheckmatch	logid	AbuseLogId
abusefiltercheckmatch	rcid	RecentChangeId
abuselogprivatedetails	logid	AbuseLogId
block	id	BlockId
patrol	rcid	RecentChangeId
query+abusefilters	endid	AbuseFilterId
query+abusefilters	startid	AbuseFilterId
query+abuselog	logid	AbuseLogId
query+blocks	ids	BlockId
tag	rcid	RecentChangeId
undelete	fileids	FileArchiveId
unblock	id	BlockId
```

  and `NameFilesSpec.LeftOut` becomes empty (keep the table and its check, with a comment that
  every id-like integer parameter now has a type).

- [ ] **Step 1: Write the failing tests**

```scala
// GeneratedParamsSpec
"A generated id setter of the new kinds" should "take its type and refuse a plain number" in {
  typeCheckErrors("generated.PatrolParams().rcid(1L)") should not be empty
  generated.PatrolParams().rcid(RecentChangeId(5)).toParams shouldBe
    Vector("rcid" -> ParamValue.Single("5"))
  generated.BlocksParams().ids(BlockId(1), BlockId(2)).toParams shouldBe
    Vector("bkids" -> ParamValue.Multi(Vector("1", "2")))
}
// ApiDocsSpec: idTypeOf(withIdType(ujson.Str("BlockId"))) shouldBe Some(IdType.BlockId)
// SnippetSpec: the snippet of `action=patrol&rcid=7` includes "RecentChangeId(7)" and its import
//   line ends with "id.RecentChangeId"
// NameFilesSpec: IdParams.load().kindOf("query+blocks", "ids") shouldBe Some(IdKind.Block)
```

(Match `toParams`' real shape as `GeneratedParamsSpec`'s `RevisionsParams().startid` case writes
it, and the snippet's shape as `SnippetSpec`'s `startid(RevisionId(5))` case does.)

- [ ] **Step 2: Run them to see them fail**

Run: `timeout 1800 sbt -J-Xmx6G -Dsbt.server.forcestart=false "codegen/testOnly ua.org.wikimedia.mediawiki4s.codegen.NameFilesSpec" "apidocs/testOnly ua.org.wikimedia.mediawiki4s.apidocs.ApiDocsSpec"`
Expected: compilation fails (`IdKind.Block`, `IdType.BlockId` not found).

- [ ] **Step 3: Implement** `IdKind`'s and `IdType`'s cases, the lines, the empty `LeftOut`.

- [ ] **Step 4: Regenerate**

Run: `timeout 3000 sbt -J-Xmx6G -Dsbt.server.forcestart=false generateModules`
Expected: `[success]`; `git status` shows the core generated classes `PatrolParams`, `TagParams`,
`BlockParams`, `UnblockParams`, `BlocksParams`, `UndeleteParams`, the Wikimedia
`AbuseFilterCheckMatchParams`, `AbuseLogPrivateDetailsParams`, `AbuseFiltersParams`,
`AbuseLogParams`, their examples, the docs resources and `apidocs`' generated examples changed, and
nothing else under a generated folder.

- [ ] **Step 5: Fix the forced call sites** the compiler names (`BindingsOracleSpec`'s
  `.fileids(FileArchiveId(1))` among them): only mechanical edits.

- [ ] **Step 6: Run the tests and the checks**

Run: `timeout 5400 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtCheckAll Test/compile "scalafixAll --check" codegen/test apidocs/test "core/testOnly ua.org.wikimedia.mediawiki4s.modules.*" extWikimedia/test`
Expected: every task `[success]`; a second `generateModules` writes nothing (`git status` clean
after it).

- [ ] **Step 7: Commit** — `Generated setters: the new id kinds, regenerated, with the call sites they force`.

### Task 3: the core response side

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/RecentChanges.scala` (`ids`'
  `rcid`), `core/src/main/scala/ua/org/wikimedia/mediawiki4s/model/User.scala` (`UserBlock.id`),
  `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/Users.scala` (`readBlock`),
  `core/src/main/scala/ua/org/wikimedia/mediawiki4s/model/BlockResult.scala` (`blockId`) and the
  `Block` decoder that builds it, `codegen/src/main/resources/id-keys.tsv`,
  `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala` (`LeftOut`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/SelectedListsSpec.scala`,
  `UserModulesSpec.scala`, the `Block` spec, `IdKeyCheckSpec`

**Interfaces:**
- Consumes: Task 1's types.
- Produces: `RecentChanges.ids: Fields["rcid" *: "pageid" *: "revid" *: "old_revid" *:
  EmptyTuple, RecentChangeId *: …]`; `UserBlock.id: Option[BlockId]`;
  `BlockResult.Blocked.blockId: Option[BlockId]`; `id-keys.tsv` line
  `query+recentchanges	rcid	RecentChangeId`; `IdKeyCheck.LeftOut` without the `rcid` entry.

- [ ] **Step 1: Change the tests to the new types**: `SelectedListsSpec`'s `edit.rcid` and
  `hidden.rcid` expect `RecentChangeId(…)`; `UserModulesSpec` expects `Some(BlockId(n))` for a
  numbered `blockid` and `None` for `"blockid": null` and for no `blockid` (add the two `None`
  cases if they are missing); the `Block` spec expects `Some(BlockId(n))`.

- [ ] **Step 2: Run them to see them fail**

Run: `timeout 1800 sbt -J-Xmx6G -Dsbt.server.forcestart=false "core/testOnly ua.org.wikimedia.mediawiki4s.modules.SelectedListsSpec ua.org.wikimedia.mediawiki4s.modules.UserModulesSpec"`
Expected: compilation fails (a `Long` where `RecentChangeId` or `BlockId` is expected).

- [ ] **Step 3: Implement**: `required[RecentChangeId]("rcid", …)`; the block id read through
  `BindingSupport.wholeNumber` into `BlockId` (no bare `.num.toLong`); the table line and the
  `LeftOut` entry removed; fix whatever else the compiler names (the response oracle's `Seeder`
  keys rows by `rcid`).

- [ ] **Step 4: Run them, the id check and the checks**

Run: `timeout 3000 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtAll "core/testOnly ua.org.wikimedia.mediawiki4s.modules.*" Test/compile "scalafixAll --check"`
Expected: four `[success]`, `IdKeyCheckSpec` among the passing suites.

- [ ] **Step 5: Commit** — `Recent changes and blocks: their ids read as RecentChangeId and BlockId`.

### Task 4: `FilterRef`, `AbuseLog` and the oversight bot

**Files:**
- Create: `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/model/FilterRef.scala`
- Modify: `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/AbuseLog.scala`
  (`ids`), `codegen/src/main/resources/id-keys.tsv`, `IdKeyCheck.LeftOut`, the oversight bot's
  `Ports.scala`, `Finder.scala`, `Vocabulary.scala`, `WikiSiteReader.scala`, `NearMisses.scala`,
  `PlannerSite.scala` and its tests' `FakeSite.scala`, `Forwarding.scala`, `FinderSpec.scala`,
  `PlannerSpec.scala`, `WikiPortsSpec.scala`
- Test: `ext-wikimedia/src/test/scala/ua/org/wikimedia/mediawiki4s/wikimedia/WikimediaBindingsSpec.scala`

**Interfaces:**
- Consumes: Task 1's `AbuseLogId` and `AbuseFilterId`.
- Produces:
  - `enum FilterRef { case Local(id: AbuseFilterId); case Global(id: AbuseFilterId) }` with
    `def wire: String` (`"3"`, `"global-3"`) and `object FilterRef` with
    `val GlobalPrefix: String = "global-"` and `def of(text: String): Option[FilterRef]` (digits
    only after the optional prefix, within a `Long`; anything else `None`).
  - `AbuseLog.ids: Fields["id" *: "filterId" *: EmptyTuple, AbuseLogId *: Option[FilterRef] *:
    EmptyTuple]`: `filterId` is `None` for an absent, `null` or `""` `filter_id`, `Local` for a JSON
    number, `of(text)` for a string, and a decode failure naming `filterId` for text `of` refuses.
  - `id-keys.tsv` line `query+abuselog	id	AbuseLogId`; `IdKeyCheck.LeftOut` keeps only
    `("wbgetentities", "id", …)`.
  - The bot's `SiteReader.abuseLog(name): Vector[AbuseLogId]`, `Found.abuseLog:
    Vector[AbuseLogId]`, `Vocabulary.abuseLog(id: AbuseLogId)` (still `Special:AbuseLog/{n}`).

- [ ] **Step 1: Write the failing tests**

```scala
"FilterRef" should "read a local and a global filter and give back their wire form" in {
  FilterRef.of("3") shouldBe Some(FilterRef.Local(AbuseFilterId(3)))
  FilterRef.of("global-3") shouldBe Some(FilterRef.Global(AbuseFilterId(3)))
  Seq(FilterRef.Local(AbuseFilterId(3)), FilterRef.Global(AbuseFilterId(3)))
    .foreach(ref => FilterRef.of(ref.wire) shouldBe Some(ref))
  Seq("", "global-", "global-x", "-3", "x", "3x", "global--3").foreach(FilterRef.of(_) shouldBe None)
}

"AbuseLog.ids" should "read the entry's id and its filter as a local, a global or a hidden one" in {
  // the existing case at WikimediaBindingsSpec:549-561, its expectation now
  // Vector((AbuseLogId(9), Some(FilterRef.Local(AbuseFilterId(12)))),
  //        (AbuseLogId(8), None),
  //        (AbuseLogId(7), Some(FilterRef.Global(AbuseFilterId(3)))))
}

it should "read a filter sent as a number, and fail naming the field for text in neither form" in {
  // {"id":6,"filter_id":12} reads Some(FilterRef.Local(AbuseFilterId(12)));
  // {"id":6,"filter_id":"global-x"} fails the step with a DecodeError whose message includes "filterId"
}
```

and in the bot's specs the `Long` ids become `AbuseLogId` (`FinderSpec`'s `Vector(7L)` is
`Vector(AbuseLogId(7))`, `PlannerSpec`'s `Vector(5, 6)` is `Vector(AbuseLogId(5), AbuseLogId(6))`).

- [ ] **Step 2: Run them to see them fail**

Run: `timeout 1800 sbt -J-Xmx6G -Dsbt.server.forcestart=false "extWikimedia/testOnly *WikimediaBindingsSpec"`
Expected: compilation fails, `FilterRef` not found.

- [ ] **Step 3: Implement** `FilterRef`, the `ids` selection (the filter as a computed field, its
  failure through `Fields.computed`'s message), the table line, the `LeftOut` entry removed, and
  the bot's types.

- [ ] **Step 4: Run them and the checks**

Run: `timeout 3000 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtAll extWikimedia/test botsOversight/test "core/testOnly ua.org.wikimedia.mediawiki4s.modules.IdKeyCheckSpec" Test/compile "scalafixAll --check"`
Expected: every task `[success]`.

- [ ] **Step 5: Commit** — `AbuseLog: its ids as AbuseLogId and its filter as a local or global FilterRef`.

### Task 5: the documents and the whole build

**Files:**
- Modify: `CLAUDE.md` ("Pull requests": the exception now also covers the remaining-ids pull request
  of the opaque-ids design's continuation; the `model` and shared-model paragraphs, the generated
  setters' id list, `apidocs`' `IdType` list, the AbuseLog paragraph's `filterId`, `UserBlock`
  and `BlockResult`, the testing paragraph's `LeftOut` lists), `docs/compatibility.md` (the id
  list), `CONTRIBUTING.md` (`id-params.tsv`'s type list and its `LeftOut` sentence), the spec's
  status line (built), `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (its non-goals'
  "Other ids" line: done for all but Wikibase's)

- [ ] **Step 1: Write the documents** as listed.

- [ ] **Step 2: Run the whole build**

Run: `timeout 5400 sbt -J-Xmx6G -Dsbt.server.forcestart=false scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`
Expected: every task `[success]`, no `OutOfMemoryError`.

- [ ] **Step 3: Check private strings and commit**

Run: `python3 -I scripts/check-private-strings.py --range origin/main..HEAD`
Expected: exit 0. Commit — `Documents: the remaining id kinds and FilterRef`.
