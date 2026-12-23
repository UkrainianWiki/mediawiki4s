# Generated id setters take the id types (step 2b) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The generated setters of id parameters take `PageId`, `RevisionId`, `UserId`, `GlobalUserId` or `LogId` instead of `Long`, from a hand-kept name file, and the snippets and generated examples write `PageId(123)`.

**Architecture:** A snapshot types an id only as `integer`, so `codegen/src/main/resources/id-params.tsv` says which parameter holds which id. `IdParams` reads it; `ApiModel` puts the kind on the parameter (`ApiParam.idKind`). `ScalaParam` renders the type, the docs resource carries it (`idType`), and `apidocs`' `Snippet` writes it. One pull request holds the generator, the regenerated files and the call sites the types force to change: the owner's exception, already recorded in CLAUDE.md.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalatest, ujson; the generator (`codegen`), `apidocs`.

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` ("Step 2", item 2b, and "Left to the builder")

## Global Constraints

- One pull request: generator, regenerated files, and hand-written call sites limited to the edits the new types force (`.pageids(1L)` becoming `.pageids(PageId(1))`, a `.value` dropped), with no new logic.
- Typed literals only: no `Long` overload beside a typed setter.
- `ParamMeta`'s type name stays `integer`, and the docs resource's `kind` stays `integer`; the id is an extra fact (`idType`), so `Explain`'s range checks and `mwx` (whose words are the wire's) are unchanged.
- `id-params.tsv`: `{module path or *}<TAB>{unprefixed parameter name}<TAB>{id type}`, sorted, read for every set (core and both packs). A line that matches no parameter of any set, matches a parameter that is not `integer`, or matches a parameter another line matches too fails the generation with a `GenerationError` before anything is written.
- Kinds left out (no line, named in the guard spec's `LeftOut` table): block ids, recent-change ids (`rcid`), filearchive ids (`fileids`), AbuseFilter log ids and filter ids.
- Regenerate on Temurin 21; `sbt generateModules` run twice writes nothing the second time.
- CLAUDE.md code style: no `var`, `null`, `return`, tuple accessors, fully qualified names, magic numbers or default arguments in main code; for-comprehensions; column 100; tests write expected values typed.
- The whole build is the proof: `scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`.

## Review Focus

1. A `*` line whose name a future snapshot also gives to a non-`integer` parameter (as `fromid`, `toid`, `id` and `ids` already are `string` in some modules) must fail the generation naming the line and the module, never generate a `Long` or a wrong type silently (Task 1).
2. A parameter matched by both a `*` line and a module line must fail as a conflict, whatever the two types are (Task 1).
3. A snippet value that is not one whole number (`pageids=x`, `pageids=07`, `pageids=1|x`) must still go through `.param(…)` unchanged, with no id import (Task 4).
4. A multi-value (`pageids=1|2`) must give `.pageids(PageId(1), PageId(2))` with one import; a request with two id types imports both, each once (Task 4).
5. A pack's generated class with an id parameter (`wbeditentity`'s `baserevid`, `query+globaluserinfo`'s `id`), and its pack's examples file, must compile with the imports (Task 2's regeneration, compiled in Task 3).

---

### Task 1: The name file `id-params.tsv` and its reader

**Files:**
- Create: `codegen/src/main/resources/id-params.tsv`
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFiles.scala` (add `IdParams`)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ApiModel.scala` (add `IdKind`)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/Main.scala` (`generate` loads and checks it)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/NameFilesSpec.scala`

**Interfaces:**
- Produces:
  - `enum IdKind(val modelName: String)` in `ApiModel.scala`: `Page("PageId")`, `Revision("RevisionId")`, `User("UserId")`, `GlobalUser("GlobalUserId")`, `Log("LogId")`; `IdKind.byModelName(name: String): Option[IdKind]`.
  - `final class IdParams` in `NameFiles.scala`: `def kindOf(modulePath: String, parameterName: String): Option[IdKind]` and `def problems(sets: Seq[SnapshotSet]): Vector[String]` (one message per bad line or parameter, naming the line's text and the module path: a line that matches nothing; a matched parameter that is not `integer`, naming its type; a parameter two lines match).
  - `object IdParams`: `final case class Rule(module: String, parameter: String, kind: IdKind)`, `val Empty: IdParams`, `def parse(text: String): IdParams`, `def load(): IdParams` (resource `/id-params.tsv`).

- [ ] **Step 1: Write the failing tests** in `NameFilesSpec`:
  - "IdParams should read a module line and a `*` line": `IdParams.parse("*\tpageids\tPageId\nquery+revisions\tstartid\tRevisionId\n")` gives `kindOf("query", "pageids") == Some(IdKind.Page)`, `kindOf("query+revisions", "startid") == Some(IdKind.Revision)` and `kindOf("query+revisions", "endid") == None`.
  - "refuse an unknown type, a glob in the module, and an unsorted or short line": `parse("*\tpageids\tPageID")` throws `IllegalArgumentException` whose message includes `line 1` and `PageID`. `parse("query+*\tpageid\tPageId")` throws, because the module is a path or `*` alone. The `TsvFile` errors (field count, order) still name the line.
  - "find a line that matches nothing, a non-integer match and a conflict", on a small `SnapshotSet` the spec builds (two modules: `query` with an `integer` `pageids` and a `string` `ids`; `move` with an `integer` `fromid`), checking `problems` for each case:
    - `*\tnothing\tPageId` gives one message, which includes `*\tnothing\tPageId` shown as the line.
    - `query\tids\tLogId` gives one message naming `query` and `string`.
    - `*\tfromid\tPageId` with `move\tfromid\tPageId` gives one message naming `move` and `fromid`.
    - `*\tpageids\tPageId` alone gives none.
  - "have no problem against every snapshot set": `IdParams.load().problems(allSets) shouldBe empty`, with `allSets` read as the open-enums case reads them (share that read in a private helper).
  - "name every id-like integer parameter, or leave it out with a reason": every `integer` parameter of every set whose name ends in `id` or `ids` has `kindOf` defined or is in a private `LeftOut: Vector[(String, String, String)]` table of `(module path, name, reason)`. Every `LeftOut` entry names a parameter that exists and has no `kindOf` (a stale entry fails). The table is exactly:
    - `block id`, `unblock id`, `query+blocks ids`: block ids;
    - `patrol rcid`, `tag rcid`, `abusefiltercheckmatch rcid`: recent-change ids;
    - `undelete fileids`: filearchive ids;
    - `abusefiltercheckmatch logid`, `abuselogprivatedetails logid`, `query+abuselog logid`: AbuseFilter log ids, not `logging` ids;
    - `query+abusefilters startid`, `query+abusefilters endid`: AbuseFilter filter ids.
- [ ] **Step 2: Run** `sbt "codegen/testOnly *NameFilesSpec"`. Expected: compile failure (`IdParams`, `IdKind` not found).
- [ ] **Step 3: Implement** `IdKind`, and `IdParams` beside `OpenEnums` on `TsvFile.entries(text, 3)`. The module field is `*` or a text without `*` or `?`, compared exactly; the parameter field is compared exactly. `problems` checks `module.parameters ++ module.templated`, and gives a non-integer match as `{line}: {module path} has {name} of type {type}`. Then write `id-params.tsv`: the header comment line in `open-enums.tsv`'s style (`# {module path or *}<TAB>{unprefixed parameter name}<TAB>{id type}, sorted. These integer parameters take an id type of the shared model.`), then these lines, tab-separated, in this order:

  ```
  *	baserevid	RevisionId
  *	pageid	PageId
  *	pageids	PageId
  *	revid	RevisionId
  *	revids	RevisionId
  *	userids	UserId
  block	userid	UserId
  compare	fromid	PageId
  compare	fromrev	RevisionId
  compare	toid	PageId
  compare	torev	RevisionId
  edit	undo	RevisionId
  edit	undoafter	RevisionId
  globaluserrights	userid	GlobalUserId
  mergehistory	fromid	PageId
  mergehistory	toid	PageId
  move	fromid	PageId
  parse	oldid	RevisionId
  query+globaluserinfo	id	GlobalUserId
  query+globalusers	centralids	GlobalUserId
  query+logevents	ids	LogId
  query+revisions	endid	RevisionId
  query+revisions	startid	RevisionId
  setnotificationtimestamp	newerthanrevid	RevisionId
  setnotificationtimestamp	torevid	RevisionId
  tag	logid	LogId
  unblock	userid	UserId
  userrights	userid	UserId
  ```

  `globaluserrights`' `userid` and `globalusers`' `centralids` are CentralAuth global ids: `ApiGlobalUserRights::getCentralAuthUser` reads `userid` through `getCentralAuthUserByIdFromPrimary` (https://raw.githubusercontent.com/wikimedia/mediawiki-extensions-CentralAuth/master/includes/Api/ApiGlobalUserRights.php), and `ApiQueryGlobalUsers` filters `centralids` on `gu_id` (https://raw.githubusercontent.com/wikimedia/mediawiki-extensions-CentralAuth/master/includes/Api/ApiQueryGlobalUsers.php). In `Main.generate`, after the sets are read and before anything is written, load `IdParams` and throw `GenerationError(problems.mkString("id-params.tsv: ", "; ", ""))` when `problems(read)` is non-empty.
- [ ] **Step 4: Run** `sbt codegen/test`. Expected: PASS, the new cases among them.
- [ ] **Step 5: Commit** `id-params.tsv: which integer parameters hold which id`.

### Task 2: The generator writes the id types

**Files:**
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ApiModel.scala` (`ApiParam.idKind`, `module` overloads)
- Modify: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScalaParam.scala`, `Renderer.scala`, `Generator.scala`, `DocsResource.scala`, `Main.scala`
- Modify: the golden files under `codegen/src/test/resources/golden/expected/` and `golden/expected-without-help/` (those that change)
- Test: `RendererSpec.scala`, `GeneratorSpec.scala`, `LocaleSpec.scala`, `ApiModelSpec.scala`, `DocsResourceSpec.scala`
- Regenerate: `*/generated/*` of the three sets and the three `docs.json`

**Interfaces:**
- Consumes: Task 1's `IdKind`, `IdParams`.
- Produces:
  - `ApiParam.idKind: Option[IdKind]`, set only for an `integer` parameter that `IdParams.kindOf` names.
  - `ApiModel.module(snapshot, open, ids: IdParams, help: Option[ModuleHelp])`. The existing `module(snapshot, open)` and `module(snapshot, open, help)` keep their signatures and mean `IdParams.Empty`, so the existing tests do not change.
  - `Generator.generate(set, names, open, ids, linked)` and `Generator.links(set, names, open, ids)`. The existing overloads mean `IdParams.Empty`, and `Main` passes the loaded file.
  - A generated id setter: `def pageids(values: PageId*): XParams` sending `values.map(_.value.toString)`, or `def startid(value: RevisionId): XParams` sending `value.value.toString`; a required id argument of `apply` likewise.
  - Each class imports exactly the id types it uses, in the api/modules import group in sorted position: one type as `import ua.org.wikimedia.mediawiki4s.id.PageId`, several as `import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}`, in the same form as the `modules` line.
  - The examples call an id setter with `PageId(7)` (`ScalaParam.sampleValue`). Each rendered class reports the imports its example needs (`exampleImports: Set[String]`: an id type, `Namespace`), and the examples file imports their union in that group. This replaces the substring check for `Namespace`; the `Instant` check stays as it is.
  - The docs resource: each parameter gains the key `idType`: the model name (`"PageId"`) or `null`. Add it to `DocsResource`'s contract scaladoc.

- [ ] **Step 1: Write the failing tests**:
  - `RendererSpec`, on a `SnapshotModule` with a multi-value `integer` parameter `ids`, rendered with `IdParams.parse("{its path}\tids\tPageId\n")` through the spec's `render` helper (which gains an overload taking the `IdParams`; the existing one passes `IdParams.Empty`): the class contains `def ids(values: PageId*): XParams`, `withParam("xxids", ParamValue.Multi(values.map(_.value.toString)))` and `import ua.org.wikimedia.mediawiki4s.id.PageId`.
    - A second case has two id parameters of two kinds; it expects the braced import `import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}`.
    - A third case renders a class with an `integer` parameter that no line names: still `Long`, with no `id` import.
  - `ApiModelSpec`: `ApiModel.module(snapshot, open, IdParams.parse(…), None)` gives `idKind == Some(IdKind.Revision)` for the named parameter and `None` for the others; the old overload gives `None` throughout.
  - `DocsResourceSpec`: the parameter's object has `"idType": "PageId"` for a named one and `null` for any other.
  - `GeneratorSpec` and `LocaleSpec` generate the golden set with `IdParams.parse("query+samples\tpageid\tPageId\nsampleedit\tids\tRevisionId\n")` (both are `integer` in the sample set: `pageid` single, `ids` multi). Update the golden files by hand, never by copying the output unread:
    - `SamplesParams` gets `def pageid(value: PageId)` and its import.
    - `SampleeditParams`' required argument becomes `apply(text: String, ids: Seq[RevisionId])`, sending `ids.map(_.value.toString)`, with its import.
    - `SampleRegistryExamples` gets `.pageid(PageId(7))`, `RevisionId(7)` in the `sampleedit` entry, and the import of both.
- [ ] **Step 2: Run** `sbt codegen/test`. Expected: FAIL on the new cases and the golden comparisons only.
- [ ] **Step 3: Implement** the Interfaces above. In `ScalaParam`, `valueType`, `single`, `multi` and `sampleValue` check `api.idKind` before `api.kind`; `usesNamespace` becomes part of a `def imports: Set[String]` (`ScalaParam.NamespaceImport` and `ScalaParam.idImport(kind)`). `Renderer` writes the class's import lines from the params' `imports`, and `Generator` the examples file's from `exampleImports`. The type line of the setter's scaladoc keeps saying `integer`, and adds `; a {model name}` after the constraints.
- [ ] **Step 4: Run** `sbt codegen/test`. Expected: PASS.
- [ ] **Step 5: Regenerate** with `sbt "codegen/run generate"` (not `generateModules`: the examples as code follow in Task 4) and read the diff's shape. The setters named in `id-params.tsv` change in `core` and both packs, each class gains its import, and `docs.json` gains `idType`. `core`'s main code may now fail to compile at the hand-written call sites; Task 3 fixes them.
- [ ] **Step 6: Commit** `The generator writes the id types for the parameters id-params.tsv names`.

### Task 3: Hand-written callers pass the ids

**Files:**
- Modify: the hand-written callers the compiler reports. Known today, in main code: `core/.../modules/Compare.scala` (`fromrev`/`torev` of `Compare.revisions`), `core/.../PageOps.scala`, `bots/oversight/.../WikiSiteWriter.scala`. In tests: `BindingsOracleSpec`, `PageContentSpec`, `PageManagementSpec`, `EditSpec`, `RevisionsSpec`, `oracle/OracleModules.scala`, `WikimediaBindingsSpec` and others the compiler names.
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/GeneratedParamsSpec.scala`

**Interfaces:**
- Consumes: Task 2's generated setters.

- [ ] **Step 1: Write the failing test** in `GeneratedParamsSpec`: "refuse a plain number where a setter takes an id or a namespace". Each of these has non-empty `typeCheckErrors`:
  - `QueryParams().pageids(1L)` and `QueryParams().pageids(1)`
  - `RevisionsParams().startid(1L)`
  - `LogEventsParams().ids(1L)`
  - `CategoryMembersParams().namespace(6)` (also pins step 2a)

  The typed forms `QueryParams().pageids(PageId(1))` and `CategoryMembersParams().namespace(Namespace.File)` have none.
- [ ] **Step 2: Run** `sbt "core/testOnly *GeneratedParamsSpec"`. Expected: the build fails to compile at the hand-written call sites (Task 2's regeneration), or, once those are fixed, the new case passes at once. Either way, record what you saw in the ledger.
- [ ] **Step 3: Fix every call site** the compiler reports, mechanically:
  - wrap a literal in its type (`PageId(101)`, as CLAUDE.md writes ids built from a number);
  - drop a `.value` where the caller already holds the id;
  - no new logic, no `Long` overload.

  Run `sbt Test/compile` until it is clean; apidocs' generated examples may still fail (Task 4 regenerates them): leave them.
- [ ] **Step 4: Run** `sbt core/test extWikibase/test extWikimedia/test botsCommon/test botsOversight/test botsPopular/test`. Expected: PASS.
- [ ] **Step 5: Commit** `Callers pass the id types to the generated setters`.

### Task 4: Snippets and examples write the id types

**Files:**
- Modify: `apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/ModuleDoc.scala` (`IdType`, `ParamDoc.idType`), `ApiDocs.scala` (where `ParamDoc` is read from `docs.json`), `Snippet.scala`
- Test: `SnippetSpec.scala`, `TypedSnippetSpec.scala`, the docs reader's spec, `TypedExamplesSpec.scala` if its expectations name an id setter
- Regenerate: `apidocs/src/test/scala/ua/org/wikimedia/mediawiki4s/apidocs/generated/*` (`sbt apidocsGen/run scalafmtAll`)

**Interfaces:**
- Consumes: Task 2's `idType` key.
- Produces:
  - `enum IdType`: `PageId`, `RevisionId`, `UserId`, `GlobalUserId`, `LogId`, read from the key's text. An unknown text fails the read with an `IllegalArgumentException` naming it, as an unknown role does.
  - `ParamDoc.idType: Option[IdType]`, the last field.
  - `Snippet` writes an `Integer` parameter with an `idType` as `PageId(123)` (the number without `L` when it fits an `Int`, `PageId(3000000000L)` otherwise, so the literal always compiles), with the import line `// import ua.org.wikimedia.mediawiki4s.id.PageId`.

- [ ] **Step 1: Write the failing tests**:
  - `SnippetSpec` "write an id as its type, each type imported once":
    - `action=query&pageids=1|2` contains `QueryParams().pageids(PageId(1), PageId(2))`, and the import line exactly once.
    - `action=query&pageids=3000000000` contains `PageId(3000000000L)`.
    - `action=query&prop=revisions&revids=7&rvstartid=5` imports `RevisionId` once.
    - `action=query&pageids=7&list=logevents&leids=9` imports both `PageId` and `LogId`.
  - `SnippetSpec` "keep an id that is not one whole number as written": each of `pageids=x`, `pageids=07` and `pageids=1|x` gives `.param("pageids", …)` as today, with no `id` import.
  - The docs reader's spec: a parameter with `"idType": "RevisionId"` reads `Some(IdType.RevisionId)`, `null` reads `None`, and `"idType": "Rev"` fails naming `Rev`.
  - `TypedSnippetSpec`: one typed request whose params carry an id gives a whole text (not only its last line) that includes the id's import line. Also assert the import line of step 2a's `rcnamespace=0` case, `// import ua.org.wikimedia.mediawiki4s.title.Namespace`: step 2a's deferred minor.
  - Update the existing expectations that write an id as a number (`SnippetSpec`, `TypedSnippetSpec`: the call sites Task 3's grep found).
- [ ] **Step 2: Run** `sbt "apidocs/testOnly *SnippetSpec *TypedSnippetSpec"`. Expected: FAIL on the new cases. (If the old generated examples do not compile, patch them only for this run, as step 2a's ledger records; Step 4 overwrites them.)
- [ ] **Step 3: Implement**:
  - In `Snippet.one`, `ParamKind.Integer` with `doc.idType` gives `Value({type}({literal}), Set(idImport(type)))` under the same whole-number round-trip check, the literal as in the Interfaces above.
  - Correct the scaladoc at the top of `Snippet` (lines ~56-58) that still shows a namespace as `0`: say what a namespace and an id are written as (step 2a's deferred minor).
- [ ] **Step 4: Regenerate** with `sbt apidocsGen/run scalafmtAll`, then run `sbt apidocs/test apidocsGen/test`. Expected: PASS; `CoreExamples` and `CoreTypedExamples` write the ids typed, with their imports.
- [ ] **Step 5: Commit** `Snippets and examples write the id types`.

### Task 5: Documents, step 2a's other minors, the whole build, the pull request

**Files:**
- Modify: `CLAUDE.md`:
  - layering 6: "`integer` is `Long`" becomes "`integer` is `Long`, or the id type `id-params.tsv` names";
  - the `codegen` bullet: `generate` reads `id-params.tsv` beside `open-enums.tsv`, with the failure rule;
  - the `apidocs` bullet: `ParamDoc.idType` and the snippet's `PageId(n)`;
  - Testing: `NameFilesSpec`'s id guard.
- Modify: `CONTRIBUTING.md`, where it describes `open-enums.tsv`: add `id-params.tsv` and the guard's `LeftOut` table.
- Modify: `docs/compatibility.md`, where it says generated setters take `Namespace`: add the ids.
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/GeneratedNamesSpec.scala` and `bots/oversight/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/oversight/OversightContainerSpec.scala`: put the `title.Namespace` import in its sorted place (step 2a's deferred minor).
- Modify: the spec `docs/superpowers/specs/2026-12-22-opaque-ids-design.md`: in "Left to the builder", one line each saying how the snippet learns the id type (the docs resource's `idType`) and where the exact list lives (`id-params.tsv`, the guard's `LeftOut`).

- [ ] **Step 1: Edit** the files above.
- [ ] **Step 2: Run** the whole build: `sbt scalafmtAll scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`. Expected: PASS, zero failures.
- [ ] **Step 3: Run** `sbt generateModules`, then `git status --short`. Expected: no change. Then run `git grep -n -E "\.(pageids|revids|startid|endid|baserevid|userids|fromrev|torev)\([0-9]" -- '*.scala' ':!*/generated/*'`. Expected: no hits.
- [ ] **Step 4: Commit** `Documents for the generated id setters; step 2a's remaining minors`.
- [ ] **Step 5: Push** the branch and open the pull request "Generated id setters take the id types", whose body names the exception (CLAUDE.md "Pull requests"), the name file and its `LeftOut` kinds, and the checks. Do not merge without the owner's explicit approval.
