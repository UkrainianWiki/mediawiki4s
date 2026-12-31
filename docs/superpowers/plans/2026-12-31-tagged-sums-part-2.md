# Tagged sums, part 2 (pull requests 3 and 4) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A group of parameters that exclude each other gets one generated setter that takes a
tagged sum and sends exactly the parameters of its case. The single setters of the group go.
Pull request 3 brings the mechanism and the first cases; pull request 4 brings every other
recorded group.

**Architecture:** The generator reads the recorded `snapshots/{set}/groups.json` and a new
hand-kept table, `codegen/src/main/resources/sum-params.tsv`, and resolves them into a
`ScalaSum` for each group. `Renderer` writes a sum as an `apply` argument (for an `only` group)
or as a setter (otherwise), and writes an `own` sum as an enum in the companion. `DocsResource`
writes the groups into `docs.json`; `apidocs` reads them for `Explain` and `Snippet`. Shared sums
are hand-written types (`title.PageRef` in `model`; `DiffTo`, `Compare.Side`, `UserFilter` and
`PageSet` in `core`). The codegen knows their cases by name, as it knows `UserTarget`'s today.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalatest FlatSpec, ujson, the generator in `codegen`.

**Spec:** `docs/superpowers/specs/2026-12-31-tagged-sums-design.md` (on `main` with #252).
Part 1's plan is `docs/superpowers/plans/2026-12-31-tagged-sums-part-1.md`.

## Global Constraints

- Sums are tagged, never unions of opaque types; a setter takes a union of exactly the cases its
  parameter allows. There is no `String` or `Long` overload.
- The single setters of a group are removed; only the sum setter remains. `.param(…)` stays for
  an unusual combination.
- An `only` group is an `apply` argument in the position of its first member; a `max` or
  `conflict` group is a setter. A `least` set gets no sum.
- The setter first removes every member of its group, then sets the case's members.
- `ParamMeta` stays one per wire parameter.
- A snapshot file and a generated file are never edited by hand.
- Pull requests 3 and 4 hold the generator, the regenerated files and the hand-written call sites
  together; the owner granted that exception on 2026-12-31. Pull request 3 records it in the root
  `CLAUDE.md`'s "Pull requests". `DocumentsSpec` holds that file's size: never raise a limit.
- Code style (CONTRIBUTING.md#code-style): for-comprehensions instead of nested `flatMap`, no
  `_1`/`_2`, named constants, no fully qualified names in hand-written code; scalafix and fatal
  warnings must pass.
- No personal data or local paths in any file; neutral test data (`ExampleUser`, `example.org`).
- Never merge without the owner's explicit approval of that pull request.

## Review Focus

1. **A sum setter called after `.param(…)` set one of its members:** the member is removed with the
   rest, and the request sends only the case. A caller who mixes the raw and the typed tier gets
   the typed result, never two members. Pinned in Task 4 ("a sum setter removes a member set
   through param").
2. **A query submodule used as a generator** (`categorymembers` through `toGeneratorParams`): the
   sum's members are prefixed with `g` like every other parameter, and nothing else changes.
   Pinned in Task 4.
3. **A request that sets two members of one group, given to `Snippet`:** the pairs stay `.param(…)`
   calls, and the snippet compiles. It must not drop either value. Pinned in Task 7.
4. **`Explain` on a `least` set with several members, and on a `conflict` member sent without its
   trigger:** neither is a finding. Only a trigger sent with a member is `Refused`. Pinned in
   Task 6.
5. **`docs.json` written by a newer generator, with a group or case the reader does not know:** the
   read fails with the module and the name, never a half-read module. Pinned in Task 5.

---

## Pull request 3: the mechanism and the first cases

Branch `tagged-sums-mechanism`, from `origin/main` after #255 (the recording) has landed.

### Task 0: Take the recording

- [ ] **Step 1:** `git merge origin/main` once #255 is merged. Expected:
  `snapshots/core/groups.json` and `codegen/.../Groups.scala` are present, and
  `sbt "codegen/testOnly *GroupsSpec"` passes.

### Task 1: The shared sums of pull request 3

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/title/PageRef.scala`
- Create: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/DiffTo.scala`
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/Compare.scala` (add
  `Compare.Side` and `Compare.Relative`)
- Test: `model/src/test/scala/ua/org/wikimedia/mediawiki4s/title/PageRefSpec.scala`,
  `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/DiffToSpec.scala`

**Interfaces:**
- Produces:
  - `enum PageRef[+T <: PageTitle]` with `case Title(title: T)` and
    `case Id(id: PageId) extends PageRef[Nothing]`. The companion has
    `def page[A](value: A)(using PageForm[A]): PageRef[PageTitle]`,
    `def file[A](value: A)(using FileForm[A]): PageRef[FileTitle]` and
    `def category[A](value: A)(using CategoryForm[A]): PageRef[CategoryTitle]`, plus a
    `CanEqual` given. The title is converted when the value is built, so a setter needs no type
    parameter and no evidence: `PageRef.Id(PageId(7))` is a `PageRef[CategoryTitle]` too.
  - `enum DiffTo(val wire: String)`, with `case Revision(id: RevisionId)` (its wire is the number)
    and `Prev`, `Next`, `Cur`.
  - `Compare.Side`, with `Title(title: PageTitle)`, `Id(id: PageId)`, `Rev(id: RevisionId)` and
    `Relative(to: Compare.Relative)`; `enum Compare.Relative(val wire: String)` is `Prev`, `Next`,
    `Cur`.

- [ ] **Step 1: Write the failing tests.**
  - `PageRefSpec` "build a category's reference from either form":
    `PageRef.category(CategoryName("Example files"))` and
    `PageRef.category(CategoryTitle(...))` both give `PageRef.Title` of the same `CategoryTitle`.
  - "take an id where any title type is expected": `val r: PageRef[FileTitle] = PageRef.Id(PageId(7))`
    compiles (an `assertCompiles`).
  - "not take a page where a category is expected":
    `assertTypeError("val r: PageRef[CategoryTitle] = PageRef.page(PageTitle(\"X\"))")`.
  - `DiffToSpec` "send a revision as its number and the others as words": the wires `"7"`,
    `"prev"`, `"next"`, `"cur"`.
- [ ] **Step 2:** Run `sbt "model/testOnly *PageRefSpec" "core/testOnly *DiffToSpec"`. Expected:
  FAIL, `Not found: PageRef` / `DiffTo`.
- [ ] **Step 3:** Write the three types, each with scaladoc (what a case sends).
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat: page references, diff targets and compare sides as tagged sums`.

### Task 2: `sum-params.tsv` and its reader

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/SumParams.scala`
- Create: `codegen/src/main/resources/sum-params.tsv` (head only in this task)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/SumParamsReadSpec.scala`

**Interfaces:**
- Consumes: `GroupCheck` from `Groups.scala`; `TsvFile.entries(text, fields)` and `TsvFile.bad`
  from `NameFiles.scala`.
- Produces:
  - `enum SharedSum(val typeName: String)` with `PageRef`, `DiffTo` and `CompareSide`
    (`UserFilter` and `PageSet` come in Task 11), each named by its qualified type.
  - `enum SumType`: `Own` or `Shared(sum: SharedSum)`.
  - `enum CaseMember`:
    - `Field(wire: String, optional: Boolean, kind: Option[FieldKind])`;
    - `Fixed(wire: String, value: String)`;
    - `Nested(sum: SharedSum, members: Vector[String])`.
  - `final case class FieldKind(typeName: String, encoding: Option[String])`. The type names
    allowed are `RevisionId`, `PageId`, `LogId`, `FileArchiveId` and `Instant`; the only encoding
    is `yyyyMMddHHmmss`.
  - `enum SumLine`, each case carrying `module: String` and `number: Int`:
    - `Group(module, setter, sum: SumType, members: Vector[String], alone: Option[GroupCheck], reason: Option[String], number)`;
    - `Case(module, setter, name: String, sends: Vector[CaseMember], number)`;
    - `Php(module, check: GroupCheck, members, trigger: Option[String], source: String, reason: String, number)`;
    - `LeftOut(module, check, members, trigger, reason, number)`.
  - `final case class SumParams(lines: Vector[SumLine])`, with `object SumParams` providing
    `parse(text: String): SumParams` and `load(): SumParams`.

The format, five fields (`-` for an empty one), sorted by module and setter, with this head:

```text
# The sums of parameters that exclude each other (codegen/CLAUDE.md, "What is kept by hand").
# module	setter	line	what	reason
# group:    what = {sum} {members,…} [only|max]; the sum is `own` or a shared one (PageRef, DiffTo,
#           CompareSide, UserFilter, PageSet); a check is given only for a group no probe finds,
#           with its reason
# case:     what = {Case} {member} …; a member is `wire` or `wire?` (a field), `wire:Kind` or
#           `wire:Instant/yyyyMMddHHmmss` (a string member's kind), `wire=value` (fixed), or
#           `PageRef(wire,wire)` (a nested shared sum)
# php:      what = {check} {members,…}[<{trigger}] {file}:{line}; reason required
# left-out: what = {check} {members,…}[<{trigger}]; reason required (setter is `-`)
```

- [ ] **Step 1: Write the failing tests.** `SumParamsReadSpec`:
  - "read each kind of line": one line of each of the four kinds, compared field by field;
  - "read a case's members": `type=revision ids:RevisionId target?` and
    `ids:Instant/yyyyMMddHHmmss`;
  - "refuse a line with a reason missing where one is needed": a `left-out`, a `php` and a group
    with `only`, each failing with `TsvFile.bad`'s message and its line number;
  - "refuse an unknown shared sum, kind or encoding", naming the line;
  - "refuse unsorted lines".
- [ ] **Step 2:** Run `sbt "codegen/testOnly *SumParamsReadSpec"`. Expected: FAIL,
  `Not found: SumParams`.
- [ ] **Step 3:** Write `SumParams.scala` and the file's head.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(codegen): the table of sums and its reader`.

### Task 3: Resolving a module's sums

**Files:**
- Create: `codegen/src/main/scala/ua/org/wikimedia/mediawiki4s/codegen/ScalaSum.scala`
- Modify: `codegen/.../Snapshot.scala` (`SnapshotSet` gains `groups: Option[GroupsFile]`, read
  with `Groups.read(directory)`)
- Modify: `codegen/.../ApiModel.scala` (`ApiModule` gains `groups: Option[ModuleGroups]`)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ScalaSumSpec.scala`

**Interfaces:**
- Consumes: `SumParams` and `SumLine` from Task 2; `ModuleGroups` and `RecordedGroup` from
  `Groups.scala`; `ApiParam` (its `titleForm`, `idKind`, `userForms`, `kind`, `multi`).
- Produces:
  - `final case class ScalaSum(module: String, setter: String, check: GroupCheck, sum: SumType, members: Vector[ApiParam], cases: Vector[ScalaCase], covers: Vector[RecordedGroup], deprecated: Boolean)`.
  - `final case class ScalaCase(name: String, sends: Vector[ScalaSend])`.
  - `enum ScalaSend`:
    - `Field(param: ApiParam, field: String, optional: Boolean, kind: Option[FieldKind])`;
    - `Fixed(param, value)`;
    - `Nested(sum: SharedSum, params: Vector[ApiParam])`.
  - `object Sums`, with `def resolve(model: ApiModule, table: SumParams): Vector[ScalaSum]`.
    It throws `GenerationError` naming the module and the table's line.

The rules:
- A sum **covers** every recorded group (not `least`) whose members, and trigger, are all among
  its members. Its check is `only` when it covers an `only` group, else `max`. A standalone group
  (`alone`) takes the line's check.
- A shared sum's cases come from its members by kind:
  - `PageRef`: `Title` over the member with a title form, `Id` over the `PageId` member.
  - `CompareSide`: `Title`, `Id` and `Rev`, and `Relative` over the `torelative` enum.
  - `DiffTo`: one string member.
  A case whose member is missing is left out of the union. A title member of form `text` fails.
  The setter type is the union of the cases present, or the enum when all are.
- A field's type is the member's setter type, except:
  - a member with a kind takes that kind (`Seq[…]` when multi);
  - a title-form member takes its form's title type (`PageTitle`, `FileTitle`, `CategoryTitle`),
    so an `own` enum needs no type parameter.
- The sum is deprecated when every member is.
- The design's `GenerationError` list:
  - an unknown parameter;
  - a group neither recorded, `alone` nor a `php` line;
  - a parameter in two sums;
  - a kind on a member that is not a plain `string`, or on one that `id-params.tsv` or
    `title-params.tsv` names;
  - a shared sum whose members do not fit (for example, two title members for one `PageRef`).
  The clash of setter names is `Renderer.checkClassNames`' check, in Task 4.

- [ ] **Step 1: Write the failing tests.** `ScalaSumSpec`, over `TestModules`' sample module
  (extended in this step) with a sample `ModuleGroups`. The sample has every kind the design's
  "Tests" names: an `only`, a `max` and a `conflict` group, a `least` set, a `php` line, a
  left-out group, a shared sum, a nested shared sum, a member with its own kind and a fixed-value
  member. Tasks 4 to 7 reuse it.
  - "cover an only group with a PageRef": `edit`-like `title`/`pageid`, check `only`, cases
    `Title` and `Id`;
  - "fold a max and a conflict into one own sum": a `block`-like
    `only [id,user]`, `max [newblock,reblock]`, `conflict [newblock,reblock] < id`, with four case
    lines, giving one sum of check `only` that covers all three;
  - "take a standalone group with its check": `revisiondelete`-like `type`, `ids`, `target`, check
    `only`, with a `Fixed` member and an `ids:RevisionId` kind;
  - "leave out a CompareSide case whose member is missing": `from` has no `Relative`;
  - "make a group of deprecated members deprecated";
  - one test per error of the design's list, each asserting the module and the line number.
- [ ] **Step 2:** Run `sbt "codegen/testOnly *ScalaSumSpec"`. Expected: FAIL, `Not found: Sums`.
- [ ] **Step 3:** Write `ScalaSum.scala`, `SnapshotSet.groups` and `ApiModule.groups`.
- [ ] **Step 4:** Run `sbt "codegen/testOnly *ScalaSumSpec *SnapshotSpec"`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(codegen): a module's sums resolved over its recorded groups`.

### Task 4: Rendering the sums

**Files:**
- Modify: `codegen/.../ScalaParam.scala` (a member of a sum has no setter and no argument; it
  exposes `fieldType: String` and `fieldWire(x: String): String`)
- Modify: `codegen/.../Renderer.scala` (a sum's setter or `apply` argument; an `own` enum in the
  companion; the sum's names in `checkClassNames`; `Rendered.example: String` becomes
  `examples: Vector[String]`, one for each case beyond the first)
- Modify: `codegen/.../Generator.scala` (`Generator.generate` resolves sums with
  `Sums.resolve`; `examplesFile` writes one `ParamsExample` for each example)
- Modify: `codegen/src/test/resources/golden/` (a sample `groups.json` and `sum-params.tsv`, and
  the expected output)
- Test: `RendererSpec`, `GeneratorSpec`

**Interfaces:**
- Consumes: `ScalaSum` and `Sums.resolve` from Task 3.
- Produces: generated code in this shape (the names are the table's):

```scala
// an only group: an apply argument, in the position of its first member
def apply(page: PageRef[PageTitle], text: String): EditParams = …
// a max group: a setter that removes every member, then sends its case
def diffto(value: DiffTo): RevisionsParams =
  ParamsSupport.dropAll(underlying, Vector("rvdiffto")) … withParam("rvdiffto", ParamValue.Single(value.wire))
// an own sum in the companion
enum Items:
  case Revisions(ids: Seq[RevisionId], target: Option[PageTitle])
  …
```

  - `ParamsSupport.dropAll(params, names)` is added in `core`
    (`api/core/.../api/ParamsSupport.scala`) beside `drop`.
  - An `own` case field with an encoding calls `ParamsSupport.archiveTimestamp(at: Instant): String`.
    That helper throws `IllegalArgumentException` for a fraction of a second, with
    `RevisionDelete.archived`'s message moved there.

- [ ] **Step 1: Write the failing tests.**
  - `RendererSpec`, over the sample module:
    - "write an only group as one argument of apply";
    - "write a max group as one setter and no setter of its members";
    - "write an own sum as an enum of the companion";
    - "write each case's example";
    - "refuse a sum setter that clashes with another member".
  - `GeneratorSpec`'s goldens are regenerated by its usual procedure (`codegen/CLAUDE.md`, "Tests")
    and read.
  - In `core`, `ParamsSupportSpec`:
    - "drop every name given";
    - "refuse an instant with a fraction of a second".
  - Review Focus 1 and 2 are pinned on the generated sample in core's `GeneratedParamsSpec`,
    once Task 8 has regenerated: "a sum setter removes a member set through param" and "a sum's
    members are prefixed as a generator's".
- [ ] **Step 2:** Run `sbt "codegen/testOnly *RendererSpec *GeneratorSpec"`. Expected: FAIL.
- [ ] **Step 3:** Write the rendering.
- [ ] **Step 4:** Run `sbt "codegen/testOnly *RendererSpec *GeneratorSpec" "core/testOnly *ParamsSupportSpec"`.
  Expected: PASS. `sbt generateModules` does not run yet: the table has no line, so nothing
  generated changes. Check with `git status` that no generated file changed.
- [ ] **Step 5:** Commit `feat(codegen): a group's sum written as one argument or setter`.

### Task 5: The groups in `docs.json` and in `apidocs`

**Files:**
- Modify: `codegen/.../DocsResource.scala` (a `groups` list per module; `groups` in a member's
  parameter)
- Modify: `api/apidocs/.../ModuleDoc.scala` and the reader of `docs.json` beside it (`ApiDocs.scala`)
- Test: `DocsResourceSpec`, `api/apidocs/.../ApiDocsSpec.scala`

**Interfaces:**
- Produces:
  - The keys of `docs.json`. A module gets `"groups": [{"check", "members", "trigger", "recorded", "sum": null | {"setter", "argumentPosition", "type", "cases": [{"name", "sends": [...]}]}}]`.
    A send is one of these:
    - `{"wire", "field", "optional", "kind", "encoding"}`;
    - `{"wire", "value"}`;
    - `{"type", "members"}`.
    A parameter gets `"groups": [index, …]`.
  - In `apidocs`:
    - `final case class GroupDoc(check: GroupCheck, members: Vector[String], trigger: Option[String], recorded: Boolean, sum: Option[SumDoc])`;
    - `final case class SumDoc(setter: String, argumentPosition: Option[Int], typeName: String, cases: Vector[CaseDoc])`;
    - `final case class CaseDoc(name: String, sends: Vector[SendDoc])`;
    - `enum SendDoc`: `Field(wire, field, optional, kind: Option[String], encoding: Option[String])`, `Fixed(wire, value)` and `Nested(typeName, members)`;
    - `enum GroupCheck` (`apidocs`' own copy: `apidocs` does not depend on `codegen`);
    - `ModuleDoc.groups: Vector[GroupDoc]` and `ParamDoc.groups: Vector[Int]`.
  - Every recorded group is written: those with a sum, the left-out and `php` ones, and the
    `least` sets.

- [ ] **Step 1: Write the failing tests.**
  - `DocsResourceSpec`: "write each group with its sum, and each member's index", on the sample
    module.
  - `ApiDocsSpec`:
    - "read the groups back";
    - "fail on an unknown check or send, naming the module and the name" (Review Focus 5).
- [ ] **Step 2:** Run `sbt "codegen/testOnly *DocsResourceSpec" "apidocs/testOnly *ApiDocsSpec"`.
  Expected: FAIL.
- [ ] **Step 3:** Write both sides together, as the contract between them requires.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(apidocs): a module's groups in docs.json`.

### Task 6: `Explain` refuses a mix

**Files:**
- Modify: `api/apidocs/.../Explain.scala`
- Test: `api/apidocs/.../ExplainSpec.scala`

**Interfaces:**
- Produces: two new `Finding` cases, each with its line in `Finding.problem` and severity `Refused`:
  - `Finding.Mixed(wireName: String, path: String, group: GroupDoc, sent: Vector[String])`;
  - `Finding.MissingGroup(wireName: String, path: String, group: GroupDoc)`. Its `wireName` is
    the first member's.
  `Explain.check` gives them:
  - two members of an `only` or `max` group sent: `Mixed`;
  - a `conflict` trigger sent with a member: `Mixed`;
  - no member of an `only` group or of a `least` set: `MissingGroup`.
  An `only` group's members are no longer `MissingRequired` one by one.

- [ ] **Step 1: Write the failing tests** in `ExplainSpec`, over a sample `ApiDocs` with each
  kind of group:
  - "refuse two members of one group";
  - "refuse a trigger with a member of its conflict";
  - "refuse an only group with no member";
  - "refuse a least set with no member";
  - "find nothing in a least set with several members, nor in a conflict's member without its
    trigger" (Review Focus 4).
- [ ] **Step 2:** Run `sbt "apidocs/testOnly *ExplainSpec"`. Expected: FAIL.
- [ ] **Step 3:** Write the findings.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(apidocs): Explain refuses parameters of one group mixed`.

### Task 7: `Snippet` writes a case

**Files:**
- Modify: `api/apidocs/.../Snippet.scala` (a sum's call; `TypedSnippet` gets it through
  `paramsExpression`)
- Test: `SnippetSpec`, `TypedSnippetSpec`

**Interfaces:**
- Produces: when a request's pairs match exactly one case of a group, `Snippet` writes that one
  call:
  - `EditParams(PageRef.Id(PageId(7)), …)`;
  - `.diffto(DiffTo.Prev)`;
  - `RevisionDeleteParams(RevisionDeleteParams.Items.Logging(Seq(LogId(7))), …)`.
  When pairs match no case, or set two members of one group, they stay `.param(…)` calls, as a
  value that a setter would change does today. An `only` group with no member makes no typed
  snippet (`Segment.Raw`).

- [ ] **Step 1: Write the failing tests.** `SnippetSpec`:
  - "write a request's page id as the PageRef case";
  - "write a fixed member and a field as the own case";
  - "keep two members of one group as param calls" (Review Focus 3; its expression compiles
    through `TypedSnippetSpec`'s compile check).
- [ ] **Step 2:** Run `sbt "apidocs/testOnly *SnippetSpec *TypedSnippetSpec"`. Expected: FAIL.
- [ ] **Step 3:** Write it.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit `feat(apidocs): a group's case written as one call`.

### Task 8: The first cases land

**Files:**
- Modify: `codegen/src/main/resources/sum-params.tsv` (the lines below)
- Regenerated: `api/core/.../modules/generated/`, the examples, `docs.json`
- Modify: every call site that stops compiling (about 18 files, `grep -rn 'EditParams()\|\.pageid('`
  outside `generated/`); `RevisionDelete.scala`; `bots/oversight/.../WikiSiteWriter.scala`;
  core's `GeneratedSetBehaviours.scala`
- Test: `GeneratedSetBehaviours` (all sets), `RevisionDeleteSpec`, the specs of the call sites

The lines of pull request 3 (the setters' names are this plan's decision):

| Module | Setter | Sum | Members |
|---|---|---|---|
| `edit`, `delete`, `protect`, `rollback`, `changecontentmodel` | `page` | `PageRef` | `title`, `pageid` |
| `move` | `from` | `PageRef` | `from`, `fromid` |
| `mergehistory` | `from`, `to` | `PageRef` | `from`, `fromid`; `to`, `toid` |
| `query+backlinks`, `query+embeddedin` | `page` | `PageRef` | `title`, `pageid` |
| `query+categorymembers` | `category` | `PageRef` | `title`, `pageid` |
| `query+imageusage` | `file` | `PageRef` | `title`, `pageid` |
| `compare` | `from` | `CompareSide`, `max`, alone | `fromtitle`, `fromid`, `fromrev` |
| `compare` | `to` | `CompareSide`, `max`, alone | `totitle`, `toid`, `torev`, `torelative` |
| `query+revisions`, `query+allrevisions`, `query+deletedrevisions`, `query+alldeletedrevisions` | `diffto` | `DiffTo`, `max`, alone | `diffto` |
| `revisiondelete` | `items` | `own`, `only`, alone | `type`, `ids`, `target` |
| `setpagelanguage` | `page` | `PageRef`, with a `php` line (`only title,pageid`, `ApiSetPageLanguage.php`, switched off in the stock wiki by `$wgPageLanguageUseDB`) | `title`, `pageid` |

`revisiondelete`'s cases:
- `Revisions` with `type=revision ids:RevisionId target?`;
- `Archived` with `type=archive target ids:Instant/yyyyMMddHHmmss`;
- `OldFiles` with `type=oldimage target ids:Instant/yyyyMMddHHmmss` (`RevDelFileList` names an
  old version by its timestamp and the page: `{timestamp}!{name}`);
- `FileArchive` with `type=filearchive target ids:FileArchiveId`;
- `Logging` with `type=logging ids:LogId`.

`RevisionDelete`'s answers:
- `RevisionDelete(params)` answers `RevisionDeleteResult[RevisionDelete.ItemId]`.
  `enum ItemId` has `Revision(RevisionId)`, `Archived(Instant)`, `OldFile(Instant)`,
  `FileArchive(FileArchiveId)` and `Log(LogId)`, read by the `type` that `params` holds.
- The typed forms `revisions`, `archived` and `logEntries` keep their exact id types and build
  their case. They gain `oldFiles` and `fileArchives`.
- Each typed form builds its parameters by name, inside `F`, so that an instant with a fraction
  of a second is still refused there.
- The `Long` exception in `docs/compatibility.md` goes.

- [ ] **Step 1: Write the failing tests.**
  - `GeneratedSetBehaviours`:
    - "count an only group as one argument of apply" (replaces the width check's
      `argumentKind`);
    - "send every parameter through the examples together, each member of a group in its own
      case's example";
    - "send only the second case when a group's setter is called twice", run over every sum of
      every set from `docs.json`'s groups.
  - `RevisionDeleteSpec`: "read each kind's ids as its type", one stub answer for each case.
  - Review Focus 1 and 2 in `GeneratedParamsSpec` (Task 4).
- [ ] **Step 2:** Write the table's lines, run `sbt generateModules`, then `sbt compile`.
  Expected: the call sites fail to compile, and only they do.
- [ ] **Step 3:** Change the call sites, `RevisionDelete` and the bot. Each `.pageid(id)` becomes
  the `PageRef.Id` argument, and each `.title(t)` becomes `PageRef.page(t)`, `.file(t)` or
  `.category(t)`.
- [ ] **Step 4:** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`.
  Expected: PASS. Also run `sbt generateModules coverageReport` again; expected: no difference.
- [ ] **Step 5:** Commit `feat: the first tagged sums in the generated setters`, with the
  regenerated files and the call sites in one commit.

### Task 9: The container checks the items

**Files:**
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/RevisionDeleteContainerSpec.scala`,
  `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeder.scala`

- [ ] **Step 1:** In `RevisionDeleteContainerSpec`, add "hide and show each kind of item" over the
  five cases: a revision, a deleted revision, an old file version, a deleted file and a log
  entry. Each item reads back with its own id type.
- [ ] **Step 2:** The Seeder's four `RevisionDelete(params)` calls build `Items` cases.
- [ ] **Step 3:** Run `scripts/mediawiki-container.sh up`, then
  `MEDIAWIKI4S_CONTAINER=1 sbt "core/testOnly *RevisionDeleteContainerSpec *ResponseOracleSpec"`
  in a fresh sbt, with the container's `env` evaluated and never printed. Expected: PASS. A known
  failure that has nothing to do with this branch (part 1's `linkclasses` ruling) is recorded,
  not fixed. Then take the container down.
- [ ] **Step 4:** Commit `test: each kind of revision deletion against the container`.

### Task 10: Documents and pull request 3

**Files:** `CLAUDE.md` ("Pull requests"), `codegen/CLAUDE.md` ("What is kept by hand": a row for
`sum-params.tsv`), `codegen/CONTRIBUTING.md` (step 1 of "MediaWiki added or changed a parameter":
the table follows the recording), `api/core/CLAUDE.md` if it lists `RevisionDelete`'s forms,
`docs/compatibility.md`.

- [ ] **Step 1:** Write the lines. In the root `CLAUDE.md`, add the two pull requests of the
  tagged sums (`docs/superpowers/specs/2026-12-31-tagged-sums-design.md`) to the exceptions,
  shortening the paragraph so that its size does not grow beyond `DocumentsSpec`'s limit.
- [ ] **Step 2:** Run `sbt "examples/testOnly *DocumentsSpec *DocSnippetsSpec"`. Expected: PASS.
- [ ] **Step 3:** Commit, push, and open "Tagged sums, 3 of 4: the mechanism and the first cases",
  with this plan in it. Its body names the exception. Report its checks to the owner.

---

## Pull request 4: the other recorded groups

Branch `tagged-sums-other-groups`, from `origin/main` once pull request 3 has landed.

### Task 11: `UserFilter` and `PageSet`

**Files:**
- Create: `api/core/.../modules/UserFilter.scala`, `api/core/.../modules/PageSet.scala`
- Modify: `codegen/.../SumParams.scala` (`SharedSum.UserFilter`, `SharedSum.PageSet`) and
  `ScalaSum.scala` (their cases)
- Test: `UserFilterSpec`, `PageSetSpec` in core; `ScalaSumSpec`

**Interfaces:**
- Produces:
  - `enum UserFilter[+U]`, with `Only(user: U)` over `user` and `Except(user: U)` over
    `excludeuser`. `U` is the members' user union, and the two members' unions must be equal,
    else a `GenerationError`.
  - `enum PageSet`, with `Titles(titles: Seq[PageTitle])`, `Ids(ids: Seq[PageId])` and
    `Revisions(ids: Seq[RevisionId])`, over `titles`, `pageids` and `revids`. It has **no
    `Generator` case:** a generator stays its own setter and `toGeneratorParams`, which the query
    engine uses, and its `conflict` lines are left out ("the query engine's generators own it;
    `Explain` reports a mix"). The engine's private page set is unchanged. Ruling: the design
    leaves this to the builder; a case here would make the engine's generator a second way to
    set the same parameters.
- [ ] **Steps:** Same as Task 1, with `ScalaSumSpec` gaining "make a UserFilter of equal unions"
  and "refuse a UserFilter whose members' unions differ". Commit
  `feat: user filters and page sets as tagged sums`.

### Task 12: The rest of the table

**Files:** `codegen/src/main/resources/sum-params.tsv`, the regenerated files, the call sites.

The lines of pull request 4:

| Module | Setter | Sum: cases (members) |
|---|---|---|
| `block` | `target` (`only`) | own: `Change(id)`, `User(user)`, `Reblock(user, reblock=1)`, `Another(user, newblock=1)`; `userid` deprecated, no case (`UserTarget.Id` replaces it) |
| `unblock` | `target` (`only`) | own: `Change(id)`, `User(user)`; `userid` as for `block` |
| `userrights` | `user` (`only`) | own: `Name(user)`, `Id(userid)` |
| `patrol` | `change` (`only`) | own: `Change(rcid)`, `Revision(revid)` |
| `stashedit` | `content` (`only`) | own: `Stashed(stashedtexthash)`, `Text(text)` |
| `parse` | `source` | own: `Page(PageRef(page,pageid))`, `Revision(oldid)`, `Text(text, title?, revid?)` |
| `query+usercontribs` | `by` (`only`) | own: `Users(user)`, `Ids(userids)`, `Prefix(userprefix)`, `Range(iprange)` |
| `import` | `into` | own: `Namespace(namespace)`, `Root(rootpage)` |
| `query+revisions` | `start`, `end` | own: `At(start)`, `From(startid)`; `At(end)`, `To(endid)` |
| `query+blocks` | `whose` | own: `Users(users)`, `Ip(ip)` |
| `query+users` | `which` | own: `Names(users)`, `Ids(userids)` |
| `query+allusers` | `groups` | own: `In(group)`, `NotIn(excludegroup)` |
| `query+contributors` | `limitTo` | own: `Groups(group)`, `NotGroups(excludegroup)`, `Rights(rights)`, `NotRights(excluderights)` |
| `query+logevents` | `page` | own: `Title(title)`, `Prefix(prefix)`, `Namespace(namespace)` |
| `setnotificationtimestamp` | `pages`, `at` | `PageSet` (with `entirewatchlist` as an own case `All(entirewatchlist=1)`: the sum is `own` with `Nested(PageSet)` cases); `at`: own `Time(timestamp)`, `Before(torevid)`, `After(newerthanrevid)` |
| `query`, `purge`, `imagerotate` | `pages` | `PageSet` |
| `watch` | `pages` | `PageSet`; `title`'s conflicts left out (deprecated, the page set replaces it) |
| `query+allrevisions`, `query+deletedrevisions`, `query+recentchanges`, `query+revisions`, `query+watchlist` | `users` | `UserFilter` |

Left-out lines, each with the design's reason:
- `upload`;
- `query+random`'s `redirect` (deprecated; `filterredir` replaces it);
- `query+iwlinks` and `query+langlinks`' `url` with `prop`;
- `expandtemplates`' `prop` with `generatexml`;
- the four `slots` conflicts;
- `query+alldeletedrevisions`' `user` conflict;
- `compare`'s two `max` groups, whose members modify a side and stay setters;
- the `generator` conflicts of `watch` and `setnotificationtimestamp`.

The account steps get no line, since nothing of them is recorded.

- [ ] **Step 1: Write the failing test:** `SumParamsSpec`, beside `NameFilesSpec`, complete as the
  design says. It fails when:
  - a recorded group (not `least`) has no sum and no left-out line;
  - a module with `unreached` entries has no reason for each (module, step, code) in
    `SumParamsSpec.Unreached`, a hand-kept list with a reason for each;
  - a `php` line names a group the recording now has;
  - a table line matches nothing;
  - a parameter whose help says "Cannot be used together with" is in no recorded group and no
    `php` line.
  Run it before the lines exist. Expected: FAIL, listing the groups above.
- [ ] **Step 2:** Write the lines and `Unreached`'s reasons, run `sbt generateModules`, then
  `sbt compile`. Expected: the call sites fail to compile, and only they do.
- [ ] **Step 3:** Change the call sites. Each `.titles(…)` of the generated query parameters
  becomes `.pages(PageSet.Titles(…))`; the hand-written query engine sends by wire name and
  changes only where it calls a removed setter.
- [ ] **Step 4:** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`,
  then `sbt generateModules coverageReport`. Expected: PASS and no difference.
- [ ] **Step 5:** Commit `feat: every recorded group of core as a tagged sum`.

### Task 13: Pull request 4

- [ ] **Step 1:** In `codegen/CLAUDE.md`, write that `SumParamsSpec` is complete and that its
  `Unreached` list is kept by hand. Run `DocumentsSpec`.
- [ ] **Step 2:** Push and open "Tagged sums, 4 of 4: the other recorded groups". Its body names
  the exception and the `PageSet` ruling. Report its checks to the owner.

## What this plan leaves for later

- The packs' groups (`wikibase`, `wikimedia`, `wikisource`), recorded on a container with their
  extensions (the design's "Left out").
- Part 1's deferred minors (the probe's and the recent changes' small points). They are listed in
  part 1's final message and are not part of these two pull requests.
