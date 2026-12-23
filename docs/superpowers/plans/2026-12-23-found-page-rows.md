# Found Pages Read Plain Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The query engine decodes each page once, from its merged JSON, when the page ends `Found`, so a field MediaWiki always sends for an existing page (`Info.default`'s `touched`, `lastrevid`, `length`, `contentmodel`, `pagelanguage`) is plain; `Known` pages and `fragments` carry a slice row.

**Architecture:** `PropModule[Name, R, P]` gets a third type, the slice row `P`, with `decode` (a found page's merged JSON, may require keys) and `decodeSlice` (one answer's page or a `Known` page, tolerates every absence); `merge` goes, since `QueryRun.mergeRaw` already joins a page's answers. `PageResult[+R, +P]` carries `R` on `Found` and `P` on `Known`; `fragments` gives `PageFragment[P]`. Only `Info` has a slice row different from its row (`SliceOf[N, V]`, every cell wrapped in `Option`); every other module's `P` is its `R`.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle/ujson, scalatest.

**Spec:** `docs/superpowers/specs/2026-12-23-found-page-rows-design.md`

## Global Constraints

- A field made plain is plain only if MediaWiki's PHP source writes it for every existing page in every branch from REL1_35 to master (`docs/compatibility.md`: `core` supports 1.35 and later); its scaladoc names the method (`ApiQueryInfo::extractPageInfo`).
- The slice row of a `Fields` selection is `SliceOf[N, V] = RowOf[N, Tuple.Map[V, Option]]`: every cell `Option`, a field already `Option` becomes `Option[Option[A]]` (`None`: not in this slice; `Some(None)`: carried as none). A match type that left `Option` fields alone does not reduce on the opaque ids (`PageId`, `RevisionId` are not provably disjoint from `Option`), so this is the form (a ruling against the design's "stays so", recorded in the design by Task 1).
- A slice cell is `None` when none of the field's keys is present and non-null, else `Some(read(obj))`; a `computed` field (no key) is always `Some(read(obj))`.
- `CategoryInfo`, `PageImages`, `Extracts` and every array-row module (`Revisions`, `ImageInfo`, `Categories`, `LangLinks`, `Redirects`, `Links`, `Templates`, `Images`, `GlobalUsage`) have `P = R` and `decodeSlice = decode`; their fields do not change.
- When pages are emitted, continuation tokens (`mediawiki4s-batch`, `/partial`) and the per-chunk duplicates are unchanged.
- A decode failure surfaces at `batchcomplete` as `DecodeError("prop {name} could not decode page \"{title}\", pageid {id}: …")`, inside `F`.
- No release exists: breaking `PageResult`, `QueryBatch`, `QueryBuilder` and `PropModule` is allowed (record it in `docs/compatibility.md` only if that document lists such changes).
- Code style: no `var`, `null`, `return`, tuple accessors, fully qualified names, magic numbers, default arguments, val patterns; for-comprehensions over nested `flatMap`; warnings fatal; scalafmt column 100.
- Commits end with `Co-Authored-By: Claude {the model you run on} <noreply@anthropic.com>` and `Claude-Session: https://claude.ai/code/session_01HvCCHNoZpXBfkwmiybuQcz`. No local paths or personal names in any file or commit. Never bypass a hook.

## Review Focus

1. A `Found` page whose merged JSON lacks a key made plain (an answer cut short, a wiki that differs): the step fails inside `F` with a `DecodeError` naming the module and page, never a bare exception and never a `Found` with a made-up value. Test: Task 3, step 1, `fail a found page without touched`.
2. A batch holding missing, invalid and special pages beside found ones: none of them is decoded with `decode`, so they never fail on absent keys. Test: Task 1, step 1, `decode only found pages`.
3. A page whose `info` came in the first answer and whose `revisions` continue in a second answer that lacks every `info` key: one `Found`, its `info` plain from the first answer, its revisions from both. Test: Task 3, step 1, `read info plain when a later answer lacks it`.
4. `fragments` over the same two answers: two `PageFragment`s, the second's `info` cells `None`, no failure. Test: Task 3, step 1, `give a continuation answer's info as None in fragments`.
5. A file on a shared repository (`missing`, `known`, an `imageinfo` array): `Known` with typed `imageinfo` rows and `info` slice cells `None` for `touched`, `lastrevid`, `length`. Test: Task 3, step 1, `read a shared file as Known with its imageinfo`.

---

### Task 1: The engine decodes once; `PropModule` gets its slice row

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/PropModule.scala`, `Row.scala`, `Fields.scala`, `PageResult.scala`, `QueryRun.scala`, `QueryBuilder.scala`
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/Wiki.scala:74`, `PageOps.scala`
- Modify: every prop module of `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/` (`BindingSupport.scala` `SelectedRows`/`FixedRows`/`optionalBy`, `Info`, `CategoryInfo`, `Revisions`, `ImageInfo`, `Categories`, `LangLinks`, `Redirects`, `Links`, `Templates`, `Images`)
- Modify: `docs/superpowers/specs/2026-12-23-found-page-rows-design.md` (the slice-row ruling and `P = R` for `PageImages`, from Global Constraints)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/query/QueryRunSpec.scala`, `FieldsSpec.scala`, `PageResultSpec.scala`, `QueryTestKit.scala`; create `core/src/test/scala/ua/org/wikimedia/mediawiki4s/query/SingleJoinSpec.scala`; every core test that names `PropModule[`, `PageResult[`, `QueryBatch[`, `QueryBuilder[` or calls `merge`

**Interfaces:**
- Produces:
  - `trait PropModule[Name <: String & Singleton, R, P]` with `name`, `params`, `decode(page: ujson.Obj): R`, `decodeSlice(page: ujson.Obj): P`, `pageLimit`, `declinedContinuation`; no `merge`.
  - `type SliceOf[N <: Tuple, V <: Tuple] = RowOf[N, Tuple.Map[V, Option]]` (Row.scala).
  - `Fields[N, V]`: `type Slice = SliceOf[N, V]`; `def decodeSlice(obj: ujson.Obj): Slice`; `merge` removed; `Fields.Spec(label: String, gate: Gate, read: ujson.Obj => Any, keys: Vector[String])` (empty `keys` for `computed`).
  - `sealed trait PageResult[+R, +P]`; `Found[+R](pageId, ns, title0, props: R, raw) extends PageResult[R, Nothing]`; `Known[+P](ns, title0, props: P, raw) extends PageResult[Nothing, P]`; `Missing`, `Invalid`, `Special`, `Interwiki` extend `PageResult[Nothing, Nothing]`; `def map[B](f: R => B): PageResult[B, P]` (maps `Found` only); `fromPage[R, P](page: ujson.Obj)(found: => R, known: => P): PageResult[R, P]`.
  - `final case class PageFragment[+P](page: PageResult[P, P])` (PageResult.scala).
  - `final case class QueryBatch[+R, +P](pages: Vector[PageResult[R, P]], titles: TitleMap)`.
  - `final class QueryBuilder[F[_], N <: Tuple, V <: Tuple, S <: Tuple]`; `prop[Name <: String & Singleton, R, P](module: PropModule[Name, R, P])(using Fields.Distinct[N, Name *: EmptyTuple]): QueryBuilder[F, Tuple.Append[N, Name], Tuple.Append[V, R], Tuple.Append[S, P]]`; `pages: Pager[F, PageResult[RowOf[N, V], RowOf[N, S]]]`; `fragments: Pager[F, PageFragment[RowOf[N, S]]]`; `batches: Pager[F, QueryBatch[RowOf[N, V], RowOf[N, S]]]`; `Wiki.query: QueryBuilder[F, EmptyTuple, EmptyTuple, EmptyTuple]`.
  - `PageOps.texts: Pager[F, PageResult[PageText, Nothing]]`.
  - `Info`'s entry points return `PropModule["info", RowOf[N, V], SliceOf[N, V]]` (`Info()`: `PropModule["info", default.Row, default.Slice]`); every other module `PropModule[name, R, R]`.

- [ ] **Step 1: Write the failing tests**

In `QueryRunSpec` (with a recording test module in `QueryTestKit`: `decode` and `decodeSlice` each append the page JSON they get to a list and return a marker naming which ran):

```scala
"pages" should "decode a found page once, from all the answers of its batch" in {
  // answer 1: page 1 with key "a" and continue; answer 2: page 1 with key "b" and batchcomplete
  val found = run(twoAnswers).pages.all
  module.decoded shouldBe Vector(obj("pageid" -> 1, "ns" -> 0, "title" -> "A", "a" -> 1, "b" -> 2))
  module.sliced shouldBe empty
}

it should "decode only found pages" in {
  // one answer: page 1 found; "B" missing; "C" invalid; "Special:D" special; none has key "a"
  run(mixed).pages.all.map(_.title) shouldBe Vector(Some("A"), Some("B"), Some("C"), Some("Special:D"))
  module.decoded.map(_("title").str) shouldBe Vector("A")
}

it should "read a known page with decodeSlice" in {
  run(knownFile).pages.all shouldBe Vector(PageResult.Known(6, "File:Shared.png", Tuple1(Sliced), raw))
  module.decoded shouldBe empty
}

it should "fail the step inside F when decode fails at batchcomplete" in {
  // module.decode throws IllegalArgumentException("x is absent") for page "A", pageid 1
  val error = intercept[DecodeError](run(failing).pages.all)
  error.getMessage shouldBe "prop recording could not decode page \"A\", pageid 1: x is absent"
}

"fragments" should "give each answer's pages as PageFragments read with decodeSlice" in {
  run(twoAnswers).fragments.all.map(_.page.title) shouldBe Vector(Some("A"), Some("A"))
  module.decoded shouldBe empty
  module.sliced.size shouldBe 2
}

it should "not compile where a PageResult is expected" in {
  typeCheckErrors("""val p: PageResult[Any, Any] = PageFragment(PageResult.Missing(None, None))""") should not be empty
}
```

In `FieldsSpec`:

```scala
"decodeSlice" should "give None for an absent key and Some for a present one" in {
  val f = Fields.required[Int]("a") ++ Fields.optional[String]("b") ++
    Fields.optionalId[PageId]("c") ++ Fields.flag("d", Gate.Always)
  val none = f.decodeSlice(obj())
  (none.a, none.b, none.c, none.d) shouldBe (None, None, None, None)
  val some = f.decodeSlice(obj("a" -> 1, "b" -> "x", "c" -> 0, "d" -> true))
  (some.a, some.b, some.c, some.d) shouldBe (Some(1), Some(Some("x")), Some(None), Some(true))
}

it should "type every cell as an Option, ids included" in {
  val s = Fields.required[RevisionId]("r").decodeSlice(obj("r" -> 7))
  val r: Option[RevisionId] = s.r
  r shouldBe Some(RevisionId(7))
}
```

Create `SingleJoinSpec`: one case per core prop module (`Revisions`, `Categories`, `Links`, `Templates`, `Images`, `LangLinks`, `Redirects`, `ImageInfo`, `CategoryInfo`, `Info`), each a scripted query of two answers for one page: answer 1 holds the module's first row (or, for `Info` and `CategoryInfo`, its object) and a `continue` with the module's continue key; answer 2 holds the rest (for `Info` and `CategoryInfo`: the page without the module's keys) and `batchcomplete`. Each asserts the `Found` row written out in full: rows of both answers in order; the object of answer 1. Named `"{Module}" should "join two answers of one page into one row"`.

- [ ] **Step 2: Run them to verify they fail**

Run: `sbt -Dsbt.color=false "core/testOnly *QueryRunSpec *FieldsSpec *SingleJoinSpec"`
Expected: compilation fails (`decodeSlice`, `PageFragment`, `PropModule`'s third type are missing).

- [ ] **Step 3: Implement the interfaces above**

- `QueryRun[F[_], R, P](wiki, plan, modules: Vector[PropModule[?, ?, ?]], row: Vector[Any] => R, slice: Vector[Any] => P)`. `Entry` holds only the merged raw JSON; `addPage` only merges it (`mergeRaw`). For `pages` and `batches`, `results` classifies each merged page with `fromPage` and builds `row` from each module's `decode` and `slice` from each `decodeSlice`, each call wrapped in `inModule(module, "decode", raw)`. `fragments` classifies each answer's page and builds `PageFragment(fromPage(raw)(slice(…), slice(…)))` from `decodeSlice` alone.
- `QueryBuilder.run` gives `QueryRun` a `slice` that builds `RowOf[N, S]` with the same labels; `titleMap` builds `QueryBuilder[F, EmptyTuple, EmptyTuple, EmptyTuple]`.
- `Fields.Spec` drops `merge` and gains `keys`; `Define.apply` and `flag` pass their key, `computed` passes none, `BindingSupport.optionalBy` passes its key.
- Each prop module: drop `merge`, add `decodeSlice` (`= decode`, but `Info`'s `= fields.decodeSlice(page)`), add the third type to its signatures.
- Update the design's "The slice row of a selection" with the ruling from Global Constraints, and say that `PageImages` keeps `P = R` (all its fields mean absence).
- Fix the remaining core tests and test kits that name the changed types or call `merge` (`InfoSpec`'s merge cases become `SingleJoinSpec`'s; delete them).

- [ ] **Step 4: Run core's tests**

Run: `sbt -Dsbt.color=false core/test "core/scalafix --check" "core/Test/scalafix --check" scalafmtCheckAll`
Expected: all pass. Other projects do not compile yet (Task 2).

- [ ] **Step 5: Commit**

```bash
git add -A core docs/superpowers/specs/2026-12-23-found-page-rows-design.md
git commit -m "The query engine decodes a page once, from its merged answers; PropModule has a slice row"
```

### Task 2: The packs and every caller compile on the new engine types

**Files:**
- Modify: `ext-wikimedia/src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/PageImages.scala`, `Extracts.scala`, `GlobalUsage.scala`
- Modify: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/BindingRuns.scala` and any other file of `apidocs`, `cli`, `examples`, `bots/*`, `integrations/*` that names `PropModule[`, `PageResult[`, `QueryBatch[` or `QueryBuilder[`
- Test: `ext-wikimedia/src/test/scala/ua/org/wikimedia/mediawiki4s/wikimedia/WikimediaBindingsSpec.scala`

**Interfaces:**
- Consumes: Task 1's `PropModule[Name, R, P]`, `PageResult[R, P]`, `PageFragment`, `QueryBatch[R, P]`, `QueryBuilder[F, N, V, S]`.
- Produces: `PageImages` entry points return `PropModule["pageimages", RowOf[N, V], RowOf[N, V]]`; `Extracts`: `PropModule["extracts", Option[String], Option[String]]`; `GlobalUsage`: `P = R`.

- [ ] **Step 1: Write the failing tests**

In `WikimediaBindingsSpec`, three cases as in `SingleJoinSpec` (Task 1): `"GlobalUsage" should "join two answers of one page into one row"` (rows of both answers), `"PageImages"` and `"Extracts"` (answer 2 without the module's keys; the row is answer 1's).

- [ ] **Step 2: Run them to verify they fail**

Run: `sbt -Dsbt.color=false "extWikimedia/testOnly *WikimediaBindingsSpec"`
Expected: compilation fails (the pack's modules still declare `merge` and two types).

- [ ] **Step 3: Give the three modules `decodeSlice = decode`, drop `merge`, add the third type; fix every other caller**

- [ ] **Step 4: Run every project's tests**

Run: `sbt -Dsbt.color=false Test/compile extWikimedia/test extWikibase/test apidocs/test cli/test examples/test botsCommon/test botsOversight/test botsPopular/test "scalafixAll --check" scalafmtCheckAll`
Expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "The Wikimedia pack and the engine's callers follow the slice row"
```

### Task 3: `Info` reads plain what MediaWiki always sends for an existing page

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/Info.scala`
- Modify: `examples/src/main/scala/ua/org/wikimedia/mediawiki4s/examples/QuickStart.scala:20`, `README.md:69`, `smoke/src/main/scala/smoke/Smoke.scala:30-31`, `bots/oversight/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/WikiSiteReader.scala:214`, any other reader of the changed fields
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Claims.scala:85-90`, `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/TypedExamplesSpec.scala` (`MinimalAnswers`)
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/InfoSpec.scala`, `core/src/test/scala/ua/org/wikimedia/mediawiki4s/query/QueryRunSpec.scala`

**Interfaces:**
- Consumes: Task 1's `SliceOf`, `PageResult`, `PageFragment`.
- Produces: `Info.default` cells `contentmodel: String`, `pagelanguage: String`, `touched: Instant`, `lastrevid: RevisionId`, `length: Int`, `redirect: Boolean`, `newpage: Boolean`; `Info.toRecord(pageId: PageId, ns: Int, title: String, info: default.Row): PageRecord` with `latestRevId = Some(info.lastrevid)`, `length = Some(info.length.toLong)`, `contentModel = Some(info.contentmodel)`, `touched = Some(info.touched)`.

- [ ] **Step 1: Write the failing tests**

In `InfoSpec`:

```scala
"Info.default" should "read plain what every existing page has" in {
  val row = onePage(infoFixture).info   // a Found page of the existing fixture
  val touched: Instant = row.touched
  val lastrevid: RevisionId = row.lastrevid
  val length: Int = row.length
  val model: String = row.contentmodel
  val language: String = row.pagelanguage
  (touched, lastrevid, length, model, language) shouldBe (/* the fixture's values */)
}

it should "fail a found page without touched" in {
  val error = intercept[DecodeError](onePage(infoWithout("touched")))
  error.getMessage should startWith("prop info could not decode page \"Example page\", pageid ")
}
```

In `QueryRunSpec` (Review Focus 3 to 5):

```scala
it should "read info plain when a later answer lacks it" in {
  // answer 1: page 101 with info keys and revisions [r1], continue rvcontinue
  // answer 2: page 101 with revisions [r2] only, batchcomplete
  val Vector(PageResult.Found(_, _, _, props, _)) = run(infoThenRevisions).pages.all
  (props.info.lastrevid, props.revisions.map(_.revid)) shouldBe (RevisionId(5002), Vector(RevisionId(5001), RevisionId(5002)))
}

it should "give a continuation answer's info as None in fragments" in {
  val Vector(_, second) = run(infoThenRevisions).fragments.all
  val PageFragment(PageResult.Found(_, _, _, props, _)) = second
  props.info.touched shouldBe None
}

it should "read a shared file as Known with its imageinfo" in {
  // one answer: "File:Shared.png" with missing, known, imagerepository: shared, imageinfo [one row]
  val Vector(PageResult.Known(_, _, props, _)) = run(sharedFile).pages.all
  (props.info.touched, props.info.lastrevid, props.imageinfo.map(_.size)) shouldBe (None, None, Vector(/* the row's size */))
}
```

(The patterns are written as `match` expressions if scalafix's val-pattern rule refuses them.)

- [ ] **Step 2: Run them to verify they fail**

Run: `sbt -Dsbt.color=false "core/testOnly *InfoSpec *QueryRunSpec"`
Expected: compilation fails (`row.touched` is an `Option[Instant]`).

- [ ] **Step 3: Read MediaWiki's `ApiQueryInfo::extractPageInfo` in REL1_35, REL1_39, REL1_43 and master** (`https://github.com/wikimedia/mediawiki/blob/{branch}/includes/api/ApiQueryInfo.php`)

Confirm that for an existing page every branch writes `contentmodel`, `pagelanguage`, `touched`, `lastrevid` and `length` unconditionally. Then check `url`'s `fullurl`, `editurl`, `canonicalurl`, `protection`'s `protection` and `restrictiontypes`, and `displaytitle`: each becomes plain (`required`) only if every branch writes it for an existing page whenever its prop is asked. `talkid` stays `Option` (a talk page has `subjectid` instead). Record each finding, with the branch and line, in the task report.

- [ ] **Step 4: Implement**

The five fields of `Info.default` (and any field step 3 confirmed) become `Fields.required`, each scaladoc citing `ApiQueryInfo::extractPageInfo` and the branches read. `toRecord` as in Interfaces. Callers: `QuickStart.scala` and `README.md` print `row.info.lastrevid.value` (the two stay identical: `DocSnippetsSpec`); `Smoke.scala` expects `Vector(RevisionId(5001))`; `WikiSiteReader` compares `props.info.lastrevid == r.revid`. `Claims.pages(module)` classifies each page as the engine does (`PageResult.fromPage`) and reads a page that is not `Found` with `decodeSlice`. `MinimalAnswers`' `query+info` answer carries the plain keys (`contentmodel`, `pagelanguage`, `touched`, `lastrevid`, `length`).

- [ ] **Step 5: Run the tests**

Run: `sbt -Dsbt.color=false core/test apidocs/test examples/test botsOversight/test botsPopular/test "scalafixAll --check" scalafmtCheckAll`
Expected: all pass.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Info reads plain what MediaWiki sends for every existing page"
```

### Task 4: Documents and the full build

**Files:**
- Modify: `CLAUDE.md` (Layering 8, the query engine: `pages`, `fragments`, `batches` with their element types, the decode at `batchcomplete`, `Known`'s slice row; "A `prop=` module" under "Adding a New API Action": `decode` reads a found page's merged JSON and may require a key the server always sends, `decodeSlice` tolerates every absence, no `merge`; the known gap on `Info.default` removed)
- Modify: `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` ("Cross-project contract": `PropModule`, `PageResult`, `pages`, `fragments`, `batches`)
- Modify: `docs/compatibility.md` (what "plain on a found page" promises: present for every existing page on MediaWiki 1.35 and later; a slice row's cells are `Option`)

- [ ] **Step 1: Update the three documents** in their existing plain style; every statement true of the code (grep it).

- [ ] **Step 2: Run the full build**

Run: `sbt -Dsbt.color=false -J-Xmx12g scalafmtAll scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`
Expected: exit 0, no failed test.

- [ ] **Step 3: Build `smoke/` against the published artifacts**

Run: `sbt 'set ThisBuild / version := "0.0.0-SMOKE"' publishLocal && (cd smoke && sbt -Dsmoke.scala=3.9.0 -Dsmoke.version=0.0.0-SMOKE run); status=$?; rm -rf ~/.ivy2/local/ua.org.wikimedia; test "$status" -eq 0`
Expected: exit 0 (the status of the publish and the smoke run, kept across the cleanup).

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "Documents: found pages read plain, the slice row"
```

### Task 5: Verify against MediaWiki 1.47 and 1.35, then open the pull request

Run by the controller (Docker, long runs); no code changes unless a run finds a field that is not always sent, which goes back to Task 3's field as `optional` with the finding in its scaladoc.

- [ ] **Step 1: The response oracle on 1.47**

Start the Docker daemon. Run: `scripts/mediawiki-container.sh up && container_env="$(scripts/mediawiki-container.sh env)" && eval "$container_env" && sbt -Dsbt.color=false "core/testOnly *ResponseOracleSpec"; status=$?; unset container_env; scripts/mediawiki-container.sh down; test "$status" -eq 0` (never print the `env` output; a failed `env` stops the line before sbt, which would otherwise skip the `Container` specs without `MEDIAWIKI4S_CONTAINER`).
Expected: exit 0; `target/response-oracle/summary.md` lists no finding on `query+info`'s plain fields and no stale entry.

- [ ] **Step 2: The version scan's response layer on 1.35**

Run: `scripts/version-scan.sh response 1.35`
Expected: `target/version-scan/1.35/response.json` reports no field of `query+info` made plain as absent on a found page.

- [ ] **Step 3: Push and open the pull request**

Push the branch `engine-found-rows` and open a pull request titled "Found pages read plain: decode once on the merged page, a slice row for Known and fragments", whose description lists the two runs' results, the field findings of Task 3 step 3, and ends with the PR attribution lines. Report its checks; never merge it without the owner's approval.
