# Tagged sums, part 2 (pull requests 3 and 4) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A group of parameters that exclude each other gets one generated setter that takes a
tagged sum and sends exactly the parameters of its case. The single setters of the group go.
Pull request 3 brings the mechanism and the first cases; pull request 4 brings every other
recorded group.

**Architecture:**
- The generator reads the recorded `snapshots/{set}/groups.json` and a new hand-kept table,
  `codegen/src/main/resources/sum-params.tsv`, and resolves them into a `ScalaSum` for each group.
- `Renderer` writes a sum as an `apply` argument (for an `only` group) or as a setter (otherwise),
  and writes an `own` sum as an enum in the companion.
- `DocsResource` writes the groups into `docs.json`, and `apidocs` reads them for `Explain` and
  `Snippet`.
- Shared sums are hand-written types: `title.PageRef` in `model`, and `DiffTo`, `Compare.Side`,
  `UserFilter` and `PageSelection` in `core`. The codegen knows their cases by name, as it knows
  `UserTarget`'s today.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, scalatest FlatSpec, ujson, the generator in `codegen`.

**Spec:** `docs/superpowers/specs/2026-12-31-tagged-sums-design.md`. Part 1's plan is
`docs/superpowers/plans/2026-12-31-tagged-sums-part-1.md`. This plan was reviewed independently
twice on 2026-12-31; the findings of both rounds are folded in.

## Global Constraints

- Sums are tagged, never unions of opaque types; a setter takes a union of exactly the cases its
  parameter allows. There is no `String` or `Long` overload.
- The single setters of a group are removed; only the sum setter remains. `.param(…)` stays for
  an unusual combination.
- An `only` group is an `apply` argument in the position of its first member; a `max` or
  `conflict` group is a setter. A `least` set gets no sum.
- The setter first removes every member of its group, then sets the case's members.
- `ParamMeta` stays one per wire parameter, and a member's enum (`RevisionDeleteParams.Type`,
  `CompareParams.Torelative`) is still generated.
- `Explain` and `Snippet`'s "two members" rule go by the **recorded** groups and the `php` lines
  only. A standalone group (`alone` in the table: `revisiondelete`, `compare`'s sides, `diffto`)
  only defines a sum's cases, since its members are sent together or taken by the server's own
  order. Its required members stay `MissingRequired`.
- A snapshot file and a generated file are never edited by hand. Each task that changes what the
  generator writes runs `sbt generateModules` and commits what it writes, since CI's `generated`
  job fails on any difference.
- Pull requests 3 and 4 hold the generator, the regenerated files and the hand-written call sites
  together; the owner granted that exception on 2026-12-31. Pull request 3 records it in the root
  `CLAUDE.md`'s "Pull requests". That file is at 19,805 of `DocumentsSpec`'s 20,000 bytes, so the
  sentence replaces text and is not added.
- Code style (CONTRIBUTING.md#code-style): for-comprehensions instead of nested `flatMap`, no
  `_1`/`_2`, named constants, no fully qualified names. Generated code is checked too
  (`NoQualifiedName`). Scalafix and fatal warnings must pass.
- No personal data or local paths in any file; neutral test data (`ExampleUser`, `example.org`).
- Never merge without the owner's explicit approval of that pull request.

## Review Focus

1. **MediaWiki's own `revisiondelete` examples** (`type`, `ids` and `target` sent together) are
   accepted by `Explain` and written by `Snippet` as one `Items.Revisions` call. A standalone
   group must never be read as exclusive. Pinned on the sample in Tasks 6 and 7, and on the real
   example in Task 8.
2. **A sum setter called after `.param(…)` set one of its members:** the member is removed with the
   rest, and the request sends only the case. Pinned in Task 8, on the regenerated classes.
3. **An old file version is named by the time it was replaced**, the timestamp of its archive name
   (`oi_archive_name`, `RevDelFileItem.php:77-80`), not its own upload time (`oi_timestamp`). A
   caller who passes the upload time from `imageinfo` hides the older version instead. The
   scaladoc of `OldFiles` and `oldFiles` says so, and the container test builds the id from
   `imageinfo`'s `archivename`. Pinned in Task 9.
4. **`MergeHistoryParams(from, to)` takes two `PageRef[PageTitle]`**, so a rewrite that swaps them
   compiles. Each argument sends its own pair (`from`/`fromid`, `to`/`toid`), and the rewritten
   call sites keep the order. Pinned in Task 8.
5. **A fixed member of a boolean parameter** (`reblock`, `entirewatchlist`) is sent as a flag
   (`ParamValue.Flag`, empty on the wire) and matched by presence. MediaWiki's example
   `entirewatchlist=` matches its case. Pinned in Task 4 and in Task 12's `ExamplesSpec` run.

## Rulings (decisions the design left open or that depart from it)

1. **`PageRef[+T <: PageTitle]` converts the title when it is built**, so a setter has no type
   parameter and no evidence. This is the design's "exact form of `PageRef.Title`", which it left
   to the builder. Every title member of the plan's groups is of form `page`, `file-title` or
   `category-title` (`title-params.tsv`); a member of a name form or `text` fails the generation.
2. **`PageSelection` has no `Generator` case (the owner's decision, 2026-12-31).** A generator is
   not one of the page set's exclusive choices. With a generator, `titles`, `pageids` or `revids`
   become the generator's input: `ApiPageSet::executeInternal` hands them to a temporary page set
   (`ApiPageSet.php:259`). Their exclusivity is checked only when there is no generator
   (`:286-312`). So a generator stays its own setter, as the query engine uses it through
   `toGeneratorParams`. The recorded `generator` conflicts of `watch` and
   `setnotificationtimestamp` are left out.
3. **A group line lists its members.** The design says the members come from the recording.
   Explicit members let one sum fold several recorded groups (`block`, `parse`) and let a
   standalone group exist. `Sums.resolve` checks that every recorded group the line names exists.
4. **`RevisionDelete(params)` answers `RevisionDeleteResult[RevisionDelete.ItemId]`**, read by the
   `type` that `params` holds at run time. The typed forms give the exact id type statically. The
   design asked for each case to name its id type; a match type over a generated enum would tie
   `core`'s answers to the generator's names.
5. **A raw-tier caller who builds `Items.Archived` or `OldFiles` with a fraction of a second gets
   the `IllegalArgumentException` at the call**, not inside `F`. The typed forms build their
   parameters by name and keep the refusal inside `F`.
6. **Deprecated members get no case:**
   - `block`'s and `unblock`'s `userid`, and `userrights`' `userid`: `user` takes `#id`
     (`UserTarget.Id`), as the design says for `block`. `userrights` then has a single case, so its
     group is left out and `user` keeps its setter.
   - `compare`'s `fromtext`, `fromsection` and their `to` twins. Their recorded `max` groups with
     `{side}slots` are left out for the design's reason "against a deprecated parameter".
   - `query+random`'s `redirect`.
   - `watch`'s `title`. `watch`'s recorded groups all mix in `title`, so they are left out as a
     whole, and `watch`'s page set is a standalone `max` group like `query`'s.
7. **`parse`'s `Text(text, title?, revid?)`** follows the design. A `title` with `summary` and no
   `text`, which MediaWiki accepts, stays reachable through `.param`.
8. **The public shared sum is named `PageSelection`**, since `query.PageSet` is the engine's
   private type.
9. **`stashedit` is left out:** it is an internal module with no generated class
   (`ApiModel.isGenerated`).
10. **`Snippet` writes no typed snippet (`Segment.Raw`)** for an `only` group whose pairs match no
    case or set two members. The design keeps such pairs as `.param(…)`, but an `only` group is an
    `apply` argument, and `apply` has no argument for them.
11. **`FileArchive` takes a `target`.** The design writes `FileArchive(ids)`, but MediaWiki needs a
    target for every type but `revision` and `logging` (`RevDelList.php:98-100`).
12. **Pull request 3 has no `SumParamsSpec`.** Its lines are checked by `Sums.resolve`'s errors and
    by `ScalaSumSpec`. The completeness test comes with pull request 4, when every recorded group
    has its line.
13. **`RevisionDelete(params)` reads `ItemId` by the `type` the request sends**, also when
    `.param("type", …)` replaced the case's type.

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
  - `enum PageRef[+T <: PageTitle]`, with `case Title(title: T)` and
    `case Id(id: PageId) extends PageRef[Nothing]`. The companion has
    `page[A](value: A)(using PageForm[A]): PageRef[PageTitle]`,
    `file[A](value: A)(using FileForm[A]): PageRef[FileTitle]` and
    `category[A](value: A)(using CategoryForm[A]): PageRef[CategoryTitle]`, plus a `CanEqual`
    given.
  - `enum DiffTo(val wire: String)`: `case Revision(id: RevisionId)` (its wire is the number),
    `Prev`, `Next` and `Cur`.
  - `Compare.Side`: `Title(title: PageTitle)`, `Id(id: PageId)`, `Rev(id: RevisionId)` and
    `Relative(to: Compare.Relative)`, with
    `Compare.Side.page[A](value: A)(using PageForm[A]): Compare.Side.Title`, so that a `FileName` or
    a `CategoryName` is still taken. The declared result type matters: `from` takes
    `Title | Id | Rev`, and an inferred `Compare.Side` would not fit it. `enum Compare.Relative(val wire: String)`
    has `Prev`, `Next` and `Cur`.

- [ ] **Step 1: Write the failing tests.**
  - `PageRefSpec` "build a category's reference from either form":
    `PageRef.category(CategoryName("Example files"))` and
    `PageRef.category(Category("Example files"))` give the same `PageRef.Title`.
  - "take an id where any title type is expected": `val r: PageRef[FileTitle] = PageRef.Id(PageId(7))`.
  - "not take a page where a category is expected":
    `typeCheckErrors("val r: PageRef[CategoryTitle] = PageRef.page(PageTitle(\"X\"))")` is not
    empty (core's convention, `api/core/CLAUDE.md`, "Tests").
  - `DiffToSpec` "send a revision as its number and the others as words": `"7"`, `"prev"`,
    `"next"`, `"cur"`.
  - A `CompareSideSpec` (in core): "give a side built from a file name the type from takes":
    `val side = Compare.Side.page(FileName("Example.png"))` and then
    `val t: Compare.Side.Title | Compare.Side.Id | Compare.Side.Rev = side` compile.
- [ ] **Step 2:** Run `sbt "model/testOnly *PageRefSpec" "core/testOnly *DiffToSpec"`. Expected:
  FAIL, `Not found: PageRef` / `DiffTo`.
- [ ] **Step 3:** Write the three types, each with scaladoc saying what a case sends.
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
  - `enum SharedSum(val typeName: String)`: `PageRef`, `DiffTo`, `CompareSide` (with `UserFilter`
    and `PageSelection` added in Task 11), each named by its qualified type.
  - `enum SumType`: `Own` or `Shared(sum: SharedSum)`.
  - `enum CaseMember`:
    - `Field(wire: String, optional: Boolean, kind: Option[FieldKind])`;
    - `Fixed(wire: String, value: String)`;
    - `Flag(wire: String)`;
    - `Nested(sum: SharedSum, members: Vector[String])`.
  - `final case class FieldKind(typeName: String, encoding: Option[String])`. The type names
    allowed are `RevisionId`, `PageId`, `LogId`, `FileArchiveId` and `Instant`; the only encoding
    is `yyyyMMddHHmmss`.
  - `enum SumLine`, each case carrying `module: String` and `number: Int`:
    - `Group(module, setter, sum: SumType, members: Vector[String], alone: Option[GroupCheck], reason: Option[String], number)`;
    - `Case(module, setter, name, sends: Vector[CaseMember], number)`;
    - `Php(module, check, members, trigger: Option[String], source: String, reason: String, number)`;
    - `LeftOut(module, check, members, trigger, reason, number)`.
  - `final case class SumParams(lines: Vector[SumLine])`, with `object SumParams` providing
    `parse(text): SumParams` and `load(): SumParams`.

  The format has five fields (`-` for an empty one) and is sorted by module and setter. Its head:

```text
# The sums of parameters that exclude each other (codegen/CLAUDE.md, "What is kept by hand").
# module	setter	line	what	reason
# group:    what = {sum} {members,…} [only|max]; the sum is `own` or a shared one (PageRef, DiffTo,
#           CompareSide, UserFilter, PageSelection); a check is given only for a group no probe
#           finds (`alone`), and then a reason is required
# case:     what = {Case} {member} …; a member is `wire` or `wire?` (a field), `wire:Kind` or
#           `wire:Instant/yyyyMMddHHmmss` (a string member's kind), `wire=value` (a fixed value),
#           `wire!` (a boolean sent as a flag), or `PageRef(wire,wire)` (a nested shared sum); a
#           member of the group in no case has no setter and is reached through `.param`
# php:      what = {check} {members,…}[<{trigger}] {file}:{line}; reason required; it is then a
#           recorded group like the others: a sum covers it or a left-out line names it
# left-out: what = {check} {members,…}[<{trigger}]; reason required (setter is `-`)
```

- [ ] **Step 1: Write the failing tests.** `SumParamsReadSpec`:
  - "read each kind of line": one of each of the four kinds, field by field;
  - "read a case's members": `type=revision ids:RevisionId target?`,
    `ids:Instant/yyyyMMddHHmmss`, `reblock!` and `PageRef(page,pageid)`;
  - "refuse a line with a reason missing where one is needed": a `left-out`, a `php` and an
    `alone` group, each failing with `TsvFile.bad`'s message and its line number;
  - "refuse an unknown shared sum, kind or encoding", naming the line;
  - "refuse unsorted lines". `TsvFile.entries` sorts whole lines (`NameFiles.scala:23-39`), so a
    group's cases come in the order of their names, and the first by name is the module's main
    example (`revisiondelete`'s is `Archived`).

  A `php` line's setter field is the setter of the sum that covers it, or `-`.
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
- Modify: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/TestModules.scala` (the
  sample below)
- Test: `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/ScalaSumSpec.scala`

**Interfaces:**
- Consumes: `SumParams` and `SumLine` from Task 2; `ModuleGroups` and `RecordedGroup` from
  `Groups.scala`; `ApiParam` (its `titleForm`, `idKind`, `userForms`, `kind`, `multi`,
  `deprecated`).
- Produces:
  - `final case class ScalaSum(module: String, setter: String, check: GroupCheck, alone: Boolean, sum: SumType, members: Vector[ApiParam], uncased: Vector[ApiParam], cases: Vector[ScalaCase], covers: Vector[RecordedGroup], deprecated: Boolean)`;
  - `final case class ScalaCase(name: String, sends: Vector[ScalaSend])`;
  - `enum ScalaSend`:
    - `Field(param: ApiParam, field: String, optional: Boolean, kind: Option[FieldKind])`;
    - `Fixed(param, value)`;
    - `Flag(param)`;
    - `Nested(sum: SharedSum, params: Vector[ApiParam])`;
  - `object Sums`, with `def resolve(model: ApiModule, table: SumParams): Vector[ScalaSum]`. It
    throws `GenerationError` naming the module and the table's line.

The rules:

- **Coverage.** A sum covers every recorded group (not `least`) whose members, and trigger, are all
  among its members. Its check is `only` when it covers an `only` group, else `max`. An `alone`
  group takes the line's check.
- **A shared sum's cases come from its members by kind:**
  - `PageRef`: `Title` over the member with a title form, `Id` over the `PageId` member;
  - `CompareSide`: `Title`, `Id`, `Rev`, and `Relative` over the `torelative` enum;
  - `DiffTo`: one string member, its `Revision` a field and its words fixed values.
  A case whose member is missing is left out of the union. The setter takes the union of the cases
  present, or the enum when all are.
- **A field's type** is the member's setter type (a `Seq` for a multi member), with two
  exceptions:
  - a member with a kind takes that kind (`Seq[…]` when multi);
  - a title-form member takes its form's title type (`PageTitle`, `FileTitle` or `CategoryTitle`),
    so that an `own` enum needs no type parameter.
- **A case's name** may not equal an unqualified type name that any field of the enum's cases uses
  (`Namespace`, `PageTitle`, `Instant`, …). Inside the enum, such a case shadows the type for every
  case. The companion's own types are written qualified (`ContributorsParams.Rights`), as
  `ScalaEnum` does, so they do not count. A case may also not share its enum's name.
- **`CompareSide`'s `Relative`:** `Compare.Relative`'s words must equal `torelative`'s recorded
  values.
- **Deprecation.** A sum is deprecated when every member is.
- **The design's `GenerationError` list.** Generation stops on:
  - an unknown parameter;
  - a group that is neither recorded, `alone` nor a `php` line;
  - a parameter in two sums;
  - a kind on a member that is not a plain `string`, or on one that `id-params.tsv` or
    `title-params.tsv` names;
  - a shared sum whose members do not fit, such as two title members, or a title member of form
    `text` or of a name form;
  - a case name that shadows a field's type or its enum;
  - a fixed value outside its member's enumeration, and a `!` on a member that is not a boolean.

- [ ] **Step 1: Write the failing tests.** `ScalaSumSpec`, over a sample module in `TestModules`
  with a sample `ModuleGroups`. The sample has every kind the design's "Tests" names: an `only`, a
  `max` and a `conflict` group, a `least` set, a `php` line, a left-out group, a shared sum, a
  nested shared sum, a member with its own kind, a fixed-value member, a flag member, a case with
  only fixed members, and a deprecated member with no case. Tasks 4 to 7 reuse it. The tests:
  - "cover an only group with a PageRef";
  - "fold a max and a conflict into one own sum" (a `block`-like target, check `only`, covering all
    three groups);
  - "take an alone group with its check" (a `revisiondelete`-like group);
  - "leave out a CompareSide case whose member is missing";
  - "keep a deprecated member with no case as uncased";
  - "make a group of deprecated members deprecated";
  - one test for each error of the list, asserting the module and the line number.
- [ ] **Step 2:** Run `sbt "codegen/testOnly *ScalaSumSpec"`. Expected: FAIL, `Not found: Sums`.
- [ ] **Step 3:** Write `ScalaSum.scala`, `SnapshotSet.groups` and `ApiModule.groups`.
- [ ] **Step 4:** Run `sbt "codegen/testOnly *ScalaSumSpec *SnapshotSpec"`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(codegen): a module's sums resolved over its recorded groups`.

### Task 4: Rendering the sums

**Files:**
- Modify: `codegen/.../ScalaParam.scala`:
  - a member of a sum has no setter and no argument;
  - it exposes `fieldType: String` and `fieldWire(x: String): String`.
- Modify: `codegen/.../Renderer.scala`:
  - a sum's setter or `apply` argument;
  - an `own` enum in the companion, its name in `checkCompanionNames` and the setter's in
    `checkClassNames`;
  - `Rendered.example` gains `extraExamples: Vector[String]`, one for each case beyond the first
    of each sum, each changing only that sum from the main example;
  - `Rendered` gains `sums: Vector[ScalaSum]`.
- Modify: `codegen/.../Generator.scala`:
  - `Generator.generate` takes `SumParams` through its overload chain, as it takes the id and
    title params;
  - `examplesFile` writes a module's extra examples and its `SumExample`s.
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/ModuleMeta.scala`
  (`ParamsSupport.dropAll(params, names)` beside `drop`; `ParamsSupport.archiveTimestamp(at:
  Instant): String`, which throws `IllegalArgumentException` for a fraction of a second, with
  `RevisionDelete.archived`'s message moved there)
- Modify: core's `ParamsExample` (gains `extra: Vector[…params…]` and `uncased: Vector[String]`)
  and a new `SumExample(path: String, setter: String, only: Boolean, members: Vector[String], twice: Option[Vector[(String, ParamValue)]], second: Vector[(String, ParamValue)])`
  in the same file:
  - `twice` holds the pairs after the setter is called with one case and then another. It is
    `None` for an `only` sum, which is an argument.
  - `second` holds the pairs the second case sends, with their values.

  The examples object of each set (`{Set}Examples`) gains `sums: Vector[SumExample]`.
  `GeneratedSetBehaviours` reads them where it reads the examples today; a pack's set spec changes
  only if its argument list does.
- Modify: `codegen/src/test/resources/golden/` (a sample `groups.json` and `sum-params.tsv`, and the
  expected output)
- Test: `RendererSpec`, `GeneratorSpec`, core's `ParamsSupportSpec`

**Interfaces:**
- Consumes: `ScalaSum` and `Sums.resolve` from Task 3.
- Produces generated code in this shape:

```scala
// an only group: an apply argument, in the position of its first member
def apply(page: PageRef[PageTitle]): EditParams = …
// a max group: one setter that removes every member, then sends its case
def diffto(value: DiffTo): RevisionsParams = …
// an own sum in the companion; a flag member sends ParamValue.Flag
enum Target:
  case Change(id: BlockId)
  case Reblock(user: UserName | UserTarget)   // sends user and reblock as a flag
```

- [ ] **Step 1: Write the failing tests.**
  - `RendererSpec`, over the sample:
    - "write an only group as one argument of apply";
    - "write a max group as one setter and no setter of its members";
    - "write an own sum as an enum of the companion";
    - "send a fixed boolean member as a flag" (Review Focus 3);
    - "write a case with only fixed members as a case without fields";
    - "write one extra example for each case beyond the first";
    - "refuse a sum setter or enum that clashes with another member".
  - `GeneratorSpec`'s goldens are regenerated by its procedure (`codegen/CLAUDE.md`, "Tests") and
    read.
  - `ParamsSupportSpec`: "drop every name given" and "refuse an instant with a fraction of a second".
- [ ] **Step 2:** Run `sbt "codegen/testOnly *RendererSpec *GeneratorSpec"`. Expected: FAIL.
- [ ] **Step 3:** Write the rendering.
- [ ] **Step 4:** Run `sbt "codegen/testOnly *RendererSpec *GeneratorSpec" "core/testOnly *ParamsSupportSpec"`,
  then `sbt generateModules`. Expected: PASS. The table has no line yet, so only the examples files
  change, in their shape (`extra = Vector.empty`). Then run
  `sbt "core/testOnly *GeneratedParamsSpec"`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(codegen): a group's sum written as one argument or setter`, with
  the regenerated examples.

### Task 5: The groups in `docs.json` and in `apidocs`

**Files:**
- Modify: `codegen/.../DocsResource.scala`
- Modify: `api/apidocs/.../ModuleDoc.scala` and the reader in `ApiDocs.scala`
- Modify: `api/apidocs/CLAUDE.md` (the new keys and that an absent `groups` reads as empty)
- Test: `DocsResourceSpec`, `ApiDocsSpec`

**Interfaces:**
- Produces:
  - **The keys of `docs.json`.**
    - A module gets `"groups"`. Each group has `"check"`, `"members"`, `"trigger"`, `"recorded"`
      and `"sum"`, the index of its sum in the module's `"sums"`, or `null`. A sum is an object with
      `"setter"`, `"argumentPosition"`, `"type"` and `"cases"`. Each case has `"name"` and
      `"sends"`, and a send is one of:
      - `{"wire", "field", "optional", "kind", "encoding"}`;
      - `{"wire", "value"}`;
      - `{"wire", "flag": true}`;
      - `{"type", "members"}`.
    - A shared sum's cases are written from the codegen's knowledge of them; for example,
      `DiffTo`'s words are fixed values and its `Revision` is a field.
    - Every recorded group and `php` line is written, with `"recorded": true`, and so is every
      `alone` group, with `"recorded": false`.
  - **A sum member's parameter:** `"role": "member"`, `"setter": null`, `"argumentPosition": null`
    and `"groups": [index, …]`. A sum's `argumentPosition` counts among `apply`'s arguments.
  - **A sum is written once**, in the module's `"sums"`, and named by the index in each group it
    covers, so a sum that folds several groups (`block`'s three, `parse`'s three) is written once.
  - **In `apidocs`:**
    - `ParamRole.Member`;
    - `final case class GroupDoc(check: GroupCheck, members: Vector[String], trigger: Option[String], recorded: Boolean, sum: Option[Int])`;
    - `final case class SumDoc(setter: String, argumentPosition: Option[Int], typeName: String, cases: Vector[CaseDoc])`;
    - `final case class CaseDoc(name: String, sends: Vector[SendDoc])`;
    - `enum SendDoc`: `Field(wire, field, optional, kind: Option[String], encoding: Option[String])`, `Fixed(wire, value)`, `Flag(wire)` and `Nested(typeName, members)`;
    - its own `enum GroupCheck` (`apidocs` does not depend on `codegen`);
    - `ModuleDoc.groups: Vector[GroupDoc]`, `ModuleDoc.sums: Vector[SumDoc]` and
      `ParamDoc.groups: Vector[Int]`;
    - `ParamDoc.setter` becomes an `Option[String]` (`ModuleDoc.scala:198`, read at
      `ApiDocs.scala:123`), a change to a published type, made before the first release.
    An absent `groups` reads as empty, as `userTypes` does.

- [ ] **Step 1: Write the failing tests.**
  - `DocsResourceSpec`: "write each group with its sum, and each member as a member".
  - `ApiDocsSpec`:
    - "read the groups back";
    - "read an absent groups key as none";
    - "fail on an unknown check, role or send, naming the module and the name".
- [ ] **Step 2:** Run `sbt "codegen/testOnly *DocsResourceSpec" "apidocs/testOnly *ApiDocsSpec"`.
  Expected: FAIL.
- [ ] **Step 3:** Write both sides together, as the contract requires.
- [ ] **Step 4:** Run the same command, then `sbt generateModules` (only `docs.json` changes: every
  module gains its recorded groups, none with a sum yet), then `sbt "apidocs/test"`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(apidocs): a module's groups in docs.json`.

### Task 6: `Explain` refuses a mix

**Files:**
- Modify: `api/apidocs/.../Explain.scala`
- Modify: `api/apidocs/README.md` (its `cmtitel` example: with `categorymembers`' `only` group the
  refusals are no longer empty; say what they are), `api/apidocs/DECISIONS.md:11` (these rules are
  now checked)
- Create: a hand-written test set with groups in `api/apidocs/src/test/resources/` beside `bare` and
  `explain` (`ExplainSpec.scala:25-28`). `apidocs` does not depend on `codegen`, so codegen's sample
  cannot be reused. Tasks 6 and 7 use this set.
- Test: `api/apidocs/.../ExplainSpec.scala`; the tests the change breaks: `cli`'s
  `RunSpec.scala:1652-1670` ("only warn of cmtitel let through" now gets a refused `MissingGroup`)
  and `ExplainSpec.scala:166-167` (`findings should have size 1`)

**Interfaces:**
- Produces two new `Finding` cases, each with its line in `Finding.problem` and severity `Refused`:
  - `Finding.Mixed(wireName: String, path: String, group: GroupDoc, sent: Vector[String])`;
  - `Finding.MissingGroup(wireName: String, path: String, group: GroupDoc)`, whose `wireName` is
    the first member's.

  `Explain.check` gives them for recorded groups only (`recorded: true`):
  - two members of an `only` or `max` group: `Mixed`;
  - a `conflict` trigger with a member: `Mixed`;
  - no member of an `only` group or of a `least` set: `MissingGroup`.

  A required member keeps `MissingRequired`. `invalidparammix` joins `ValidationCodes`
  (`Explain.scala:262-293`), so `Explain(error, …)` explains a mixed error.

- [ ] **Step 1: Write the failing tests** in `ExplainSpec`, over the hand-written set:
  - "refuse two members of one group";
  - "refuse a trigger with a member of its conflict";
  - "refuse an only group with no member";
  - "refuse a least set with no member";
  - "find nothing in a least set with several members, nor in a conflict's member without its
    trigger" (Review Focus 4);
  - "find nothing in an alone group's members sent together" (Review Focus 1, on the sample);
  - "explain an invalidparammix error by the group".
- [ ] **Step 2:** Run `sbt "apidocs/testOnly *ExplainSpec"`. Expected: FAIL.
- [ ] **Step 3:** Write the findings, and change `RunSpec`'s and `ExplainSpec:166`'s expectations to
  the new finding.
- [ ] **Step 4:** Run `sbt "apidocs/test" "cli/test"`. Expected: PASS, "accept every compiled
  example of MediaWiki's help" included.
- [ ] **Step 5:** Commit `feat(apidocs): Explain refuses parameters of one group mixed`.

### Task 7: `Snippet` writes a case

**Files:**
- Modify: `api/apidocs/.../Snippet.scala` (a sum's call; `TypedSnippet` gets it through
  `paramsExpression`)
- Test: `SnippetSpec`, `TypedSnippetSpec`

**Interfaces:**
- Produces: a request's pairs that match exactly one case of a sum are written as that one call:
  - `EditParams(PageRef.Id(PageId(7)), …)`;
  - `.diffto(DiffTo.Prev)`;
  - `RevisionDeleteParams(RevisionDeleteParams.Items.Revisions(Seq(RevisionId(7)), Some(PageTitle("x"))), …)`.

  When pairs match no case, or set two members of one recorded group:
  - a `max` group's pairs stay `.param(…)` calls;
  - an `only` group gives no typed snippet (`Segment.Raw`), since `apply` has no argument for
    them.

- [ ] **Step 1: Write the failing tests.** `SnippetSpec`:
  - "write a request's page id as the PageRef case";
  - "write an alone group's members as one case" (Review Focus 1, on the hand-written set);
  - "keep two members of compare's from side as param calls" (its expression compiles in
    `TypedSnippetSpec`'s compile check);
  - "give no typed snippet for an only group set twice".
- [ ] **Step 2:** Run `sbt "apidocs/testOnly *SnippetSpec *TypedSnippetSpec"`. Expected: FAIL.
- [ ] **Step 3:** Write it.
- [ ] **Step 4:** Run the same command, then `sbt generateModules` (`Snippet` writes the generated
  examples). Expected: PASS, and no difference, since no sum exists yet.
- [ ] **Step 5:** Commit `feat(apidocs): a group's case written as one call`.

### Task 8: The first cases land

**Files:**
- Modify: `codegen/src/main/resources/sum-params.tsv` (the lines below)
- Regenerated: `api/core/.../modules/generated/`, the examples, `docs.json`
- Modify the call sites below, `RevisionDelete.scala`, core's `GeneratedSetBehaviours.scala`, and
  the tests that assert a snippet's text.

The lines of pull request 3:

| Module | Setter | Sum | Members |
|---|---|---|---|
| `edit`, `delete`, `protect`, `rollback`, `changecontentmodel` | `page` | `PageRef` | `title`, `pageid` |
| `move` | `from` | `PageRef` | `from`, `fromid` |
| `mergehistory` | `from`, `to` | `PageRef` | `from`, `fromid`; `to`, `toid` |
| `query+backlinks`, `query+embeddedin` | `page` | `PageRef` | `title`, `pageid` |
| `query+categorymembers` | `category` | `PageRef` | `title`, `pageid` |
| `query+imageusage` | `file` | `PageRef` | `title`, `pageid` |
| `compare` | `from` | `CompareSide`, `max`, alone ("`ApiComparePages` takes the first side set; sending two is a mistake") | `fromtitle`, `fromid`, `fromrev` |
| `compare` | `to` | the same | `totitle`, `toid`, `torev`, `torelative` |
| `query+revisions`, `query+allrevisions`, `query+deletedrevisions`, `query+alldeletedrevisions` | `diffto` | `DiffTo`, `max`, alone ("one parameter of several kinds") | `diffto` |
| `revisiondelete` | `items` | `own`, `only`, alone ("`type` decides what `ids` name") | `type`, `ids`, `target` |
| `setpagelanguage` | `page` | `PageRef`, over a `php` line (`only title,pageid`, `ApiSetPageLanguage.php:66` through `ApiBase.php:1161`, switched off in the stock wiki by `$wgPageLanguageUseDB`) | `title`, `pageid` |

`revisiondelete`'s cases:
- `Revisions` with `type=revision ids:RevisionId target?`;
- `Archived` with `type=archive target ids:Instant/yyyyMMddHHmmss`;
- `OldFiles` with `type=oldimage target ids:Instant/yyyyMMddHHmmss`. `RevDelFileList` names an old
  version by its archive name, `{timestamp}!{name}` (`RevDelFileList.php:90-94`). That timestamp is
  when the version was replaced, not its upload time (Review Focus 3); the scaladoc says so;
- `FileArchive` with `type=filearchive target ids:FileArchiveId`;
- `Logging` with `type=logging ids:LogId`.

`RevisionDelete`:
- `RevisionDelete(params)` answers `RevisionDeleteResult[RevisionDelete.ItemId]` (ruling 4).
  `enum ItemId` has `Revision(RevisionId)`, `Archived(Instant)`, `OldFile(Instant)`,
  `FileArchive(FileArchiveId)` and `Log(LogId)`.
- The typed forms `revisions`, `archived` and `logEntries` keep their exact id types and gain
  `oldFiles` and `fileArchives`. Each builds its case by name, inside `F`.

The call sites. A regeneration breaks every constructor of a class with an `only` sum and every
removed setter. The files found on `main` (2026-12-31) are listed below; `grep -rn` with
`EditParams(\|DeleteParams(\|ProtectParams(\|RollbackParams(\|ChangeContentModelParams(\|MoveParams(\|MergeHistoryParams(\|BacklinksParams(\|EmbeddedInParams(\|CategoryMembersParams(\|ImageUsageParams(\|RevisionDeleteParams(\|SetPageLanguageParams(\|\.fromtitle(\|\.fromid(\|\.fromrev(\|\.totitle(\|\.toid(\|\.torev(\|\.torelative(\|\.diffto(`
outside `generated/` finds them again.
- **Main code:**
  - `api/core/.../modules/`: `Backlinks.scala`, `CategoryMembers.scala`, `Compare.scala`,
    `Delete.scala`, `EmbeddedIn.scala`, `Move.scala` (`MoveParams(to).from(from)` becomes
    `MoveParams(from, to)`), `Protect.scala` and `RevisionDelete.scala`;
  - `api/core/.../PageOps.scala`;
  - `bots/metrics/core/.../LiveReads.scala`, `bots/oversight/.../WikiSiteWriter.scala` and
    `bots/popular/core/.../publish/LivePublishing.scala`;
  - `examples/.../Migration.scala`.
- **Tests:**
  - apidocs' `ExamplesSpec`, `ExplainSpec`, `SnippetSpec`, `TypedBindingsSpec` and
    `TypedSnippetSpec`;
  - core's `CategoryPagingContainerSpec`, `EditContainerSpec`, `PageManagementContainerSpec`,
    `PageOpsPacingSpec`, `RevisionDeleteContainerSpec`, `BindingsOracleSpec`, `BindingStyleSpec`,
    `BindingSupportSpec`, `CategoryMembersSpec`, `EditSpec`, `EmbeddedInSpec`,
    `GeneratedNamesSpec`, `GeneratedParamsSpec`, `ListModulesIntegrationSpec`, `PageContentSpec`,
    `PageManagementSpec`, `ReadListsSpec`, `RevisionDeleteSpec`, `oracle/OracleModules`,
    `oracle/Seeder` (its four `RevisionDelete(params)` calls, `Seeder.scala:315`, `381`, `406`,
    `465`), `query/FlagshipIntegrationSpec`, `query/FlagshipSpec` and
    `session/SessionEffectBehaviours`;
  - `bots/oversight/.../OversightContainerSpec.scala` and
    `bots/popular/core/.../RedirectChangesContainerSpec.scala`;
  - `database/replicas/.../WikiAnswers.scala`.
- **Documents:** `docs/migration-from-legacy.md:129` (a block `DocSnippetsSpec` compiles),
  `api/apidocs/README.md` and `docs/compatibility.md:23`.
- **What fails at run time, not at compile time:** the snippet texts asserted in `SnippetSpec`,
  `TypedSnippetSpec` (`:379` among them) and `BindingStyleSpec:467` (`typeCheckErrors` now
  failing with another error). Read each failure and change the expected text to the new call.

- [ ] **Step 1: Write the failing tests.**
  - `GeneratedSetBehaviours`:
    - "count an only sum as one argument of apply": from the `SumExample`s, the width is the
      required arguments minus the sum's members plus one;
    - "send every parameter through a module's examples together, but its uncased members" (the
      check at `GeneratedSetBehaviours.scala:253-280` reads `ParamsExample.extra` and `uncased`;
      "list exactly the snapshot's generated modules" stays one `ParamsExample` a module);
    - "send only the second case when a group's setter is called twice", over every
      `SumExample` with a `twice`, comparing names and values with `second`;
    - the value check (`GeneratedSetBehaviours.scala:253-280`, `expected` at `:70-81`) skips a sum
      member, whose value is its case's (`"7"`, `"prev"`, `"20260102030405"`), not `"x"`; the
      `SumExample`s check those values.
  - `GeneratedParamsSpec`:
    - "a sum setter removes a member set through param" (Review Focus 2);
    - "a sum's members are prefixed as a generator's".
  - `RevisionDeleteSpec`:
    - "read each kind's ids as its type", one stub answer for each case;
    - "refuse a deleted revision's instant with a fraction inside F".
  - `GeneratedParamsSpec`: "send mergehistory's from and to each as its own pair" (Review Focus 4).
  - `ExplainSpec`: "accept MediaWiki's revisiondelete examples", and `SnippetSpec`: "write
    MediaWiki's revisiondelete example as one Items call" (Review Focus 1, on the real
    `docs.json`).
- [ ] **Step 2:** Write the table's lines, run `sbt generateModules`, then `sbt Test/compile`.
  Expected: the files listed above fail to compile, and no others. A file not on the list is
  read before it is changed.
- [ ] **Step 3:** Change the call sites, `RevisionDelete` and the documents:
  - `.pageid(id)` becomes the `PageRef.Id` argument;
  - `.title(t)` becomes `PageRef.page(t)`, `PageRef.file(t)` or `PageRef.category(t)`;
  - the `compare` sides become `.from(Compare.Side…)` and `.to(…)`.
- [ ] **Step 4:** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`.
  Expected: PASS, with the run-time failures above fixed. Then run
  `sbt generateModules coverageReport`. Expected: no difference.
- [ ] **Step 5:** Commit `feat: the first tagged sums in the generated setters`, with the
  regenerated files and the call sites in one commit.

### Task 9: The container checks the items

**Files:** `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/RevisionDeleteContainerSpec.scala`,
`api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/oracle/Seeder.scala`

- [ ] **Step 1:** In `RevisionDeleteContainerSpec`, add "hide and show each kind of item" over the
  five cases: a revision, a deleted revision, an old file version, a deleted file and a log
  entry. Each item reads back with its own id type.
- [ ] **Step 2:** The old-file case's id is built from `imageinfo`'s `archivename`, as the Seeder
  already does (`Seeder.scala:450-466`), and the test asserts that the hidden version is the one
  named (Review Focus 3). The Seeder's calls were changed in Task 8.
- [ ] **Step 3:** Start the container with `scripts/mediawiki-container.sh up`. In a fresh sbt, with
  the container's `env` evaluated and never printed, run
  `MEDIAWIKI4S_CONTAINER=1 sbt "core/testOnly *RevisionDeleteContainerSpec *ResponseOracleSpec"`.
  Expected: PASS. Part 1's known `linkclasses` failure is recorded, not fixed. Take the container
  down.
- [ ] **Step 4:** Commit `test: each kind of revision deletion against the container`.

### Task 10: Documents and pull request 3

**Files:**
- the root `CLAUDE.md` ("Pull requests");
- `codegen/CLAUDE.md` (a row for `sum-params.tsv` in "What is kept by hand");
- `codegen/CONTRIBUTING.md` (step 1 of "MediaWiki added or changed a parameter": the table
  follows the recording; `SumParamsSpec` is described in Task 13, when it exists);
- `api/core/CLAUDE.md` if it lists `RevisionDelete`'s forms;
- `docs/compatibility.md` (the `Long` exception goes; the examples of `EditParams().pageid` become
  `PageRef`).

- [ ] **Step 1:** Write the lines. The exception for the tagged sums' pull requests 3 and 4 goes
  where the owner decides. The root `CLAUDE.md` has 195 bytes left (19,805 of 20,000), so the
  sentence either replaces some of the owner's wording of the earlier exceptions, with the owner's
  approval, or goes in `codegen/CLAUDE.md` with a pointer. *Put to the owner before Task 10.*
- [ ] **Step 2:** Run `sbt "examples/testOnly *DocumentsSpec *DocSnippetsSpec"`. Expected: PASS.
- [ ] **Step 3:** Commit, push, and open "Tagged sums, 3 of 4: the mechanism and the first cases",
  with this plan in it. The body names the exception and the rulings. Report its checks to the
  owner.

---

## Pull request 4: the other recorded groups

Branch `tagged-sums-other-groups`, from `origin/main` once pull request 3 has landed.

### Task 11: `UserFilter` and `PageSelection`

**Files:**
- Create: `api/core/.../modules/UserFilter.scala`, `api/core/.../modules/PageSelection.scala`
- Modify: `codegen/.../SumParams.scala` (`SharedSum.UserFilter`, `SharedSum.PageSelection`),
  `ScalaSum.scala` (their cases)
- Test: `UserFilterSpec`, `PageSelectionSpec` in core; `ScalaSumSpec`

**Interfaces:**
- Produces:
  - `enum UserFilter[+U]`: `Only(user: U)` over `user` and `Except(user: U)` over `excludeuser`.
    `U` is the members' user union; when the two members' unions differ, generation stops with a
    `GenerationError`.
  - `enum PageSelection`: `Titles(titles: Seq[PageTitle])`, `Ids(ids: Seq[PageId])` and
    `Revisions(ids: Seq[RevisionId])`, over `titles`, `pageids` and `revids`. It has no
    `Generator` case (ruling 2).
    `PageSelection.titles[A](values: A*)(using PageForm[A]): PageSelection.Titles` keeps the forms
    that today's `titles` setter takes.
- [ ] **Steps:** As for Task 1, with `ScalaSumSpec` gaining "make a UserFilter of equal unions" and
  "refuse a UserFilter whose members' unions differ". Commit
  `feat: user filters and page selections as tagged sums`.

### Task 12: The rest of the table

**Files:**
- `codegen/src/main/resources/sum-params.tsv`
- `codegen/src/test/scala/ua/org/wikimedia/mediawiki4s/codegen/SumParamsSpec.scala`
- the regenerated files and the call sites

The lines of pull request 4:

| Module | Setter | Sum: cases (members) |
|---|---|---|
| `block` | `target` (`only`) | own: `Change(id)`, `User(user)`, `Reblock(user reblock!)`, `Another(user newblock!)`; `userid` uncased (ruling 6) |
| `unblock` | `target` (`only`) | own: `Change(id)`, `User(user)`; `userid` uncased |
| `patrol` | `target` (`only`) | own: `RecentChange(rcid)`, `Revision(revid)` |
| `parse` | `source` | own: `Page(PageRef(page,pageid))`, `Revision(oldid)`, `Text(text title? revid?)` (ruling 7) |
| `query+usercontribs` | `by` (`only`) | own: `Users(user)`, `Ids(userids)`, `Prefix(userprefix)`, `Range(iprange)` |
| `import` | `into` | own: `InNamespace(namespace)`, `Root(rootpage)` |
| `query+revisions` | `start`, `end` | own: `At(start)`, `From(startid)`; `At(end)`, `To(endid)` |
| `query+blocks` | `whose` | own: `Users(users)`, `Ip(ip)` |
| `query+users` | `which` | own: `Names(users)`, `Ids(userids)` |
| `query+allusers` | `groups` | own: `In(group)`, `NotIn(excludegroup)` |
| `query+contributors` | `limitTo` | own: `InGroups(group)`, `NotInGroups(excludegroup)`, `HasRights(rights)`, `LacksRights(excluderights)` (not `Rights`, the companion's enum) |
| `query+logevents` | `page` | own: `Title(title)`, `Prefix(prefix)`, `InNamespace(namespace)` |
| `setnotificationtimestamp` | `pages` | own: `All(entirewatchlist!)`, `Selected(PageSelection(titles,pageids,revids))` |
| `setnotificationtimestamp` | `at` | own: `Time(timestamp)`, `Before(torevid)`, `After(newerthanrevid)` |
| `query`, `purge`, `imagerotate` | `pages` | `PageSelection` |
| `watch` | `pages` | `PageSelection`, `max`, alone (ruling 6) |
| `query+allrevisions`, `query+deletedrevisions`, `query+recentchanges`, `query+revisions`, `query+watchlist` | `users` | `UserFilter` |

Left-out lines, each with its reason:
- `upload`: the hand-written upload flow owns it (design).
- `userrights`: `userid` is deprecated and uncased, so one case would be left (ruling 6).
- `stashedit`: internal, no generated class (ruling 9).
- `query+random`'s `redirect`: deprecated, and `filterredir` replaces it.
- `query+iwlinks` and `query+langlinks`' `url` with `prop`, and `expandtemplates`' `prop` with
  `generatexml`: conflicts on a value of a multi-valued parameter (design).
- The four `slots` conflicts and `compare`'s two `max` groups: against a deprecated parameter
  (design, ruling 6).
- `query+alldeletedrevisions`' `user` conflict: two modes of four optional parameters (design).
- The `generator` conflicts of `watch` and `setnotificationtimestamp` (ruling 2), and `watch`'s
  groups with `title` (ruling 6).

The account steps get no line, since nothing of them is recorded.

`SumParamsSpec` keeps two hand-kept lists, each line with its reason:

- **`Unreached`: a reason per (module, code) of `groups.json`'s `unreached`**, one of these classes:
  - **No such row:** the probe's values name nothing the wiki has (`nosuchpageid`, `nosuchrevid`,
    `nosuchuser`, `nosuchuserid`, `nosuchblockid`, `nosuchrcid`, `missingtitle`,
    `changecontentmodel-missingtitle`, `nofile`, `invalidsection`).
  - **Checked against the values:** the action's own check of the values (`selfmove`,
    `mergehistory-fail-self-merge`, `articleexists`, `nochanges`, `protect-invalidaction`,
    `tags-activate-not-found`, `invalidsha1hash`, `badparams`, `emailnotarget`).
  - **A parameter without a sample:** password, upload, or an enum recorded without values
    (`missingparam`).
  - **The account's state:** `notloggedin`, `tempuserdisabled`.
  - **Not readable:** `not-json` (`rsd`), `cspreport-wrongformat`, `badmodule`, `warnings`.
  - **Switched off in the stock wiki:** `pagelang-disabled`.

  The codes above are examples. The recording also has `missingtext`, `alreadyrolled`,
  `bad_image_title`, `cantunblock`, `invalidcategory`, `invalidiprange`, `param_ip`,
  `undelete-no-results`, the `uploadstash-…` and `passwordreset-…` codes, `invalid-file-key`,
  `missingresult`, the `badurl_…` codes and `notloggedin`. Read the final `groups.json` of #255
  (recorded again after its review) and give every entry a class. A class that fits no entry is
  not kept.
- **`ValueConflicts`: help mentions that are conflicts of values, not groups.** For example,
  `query+allimages`' `user` with `filterbots` other than `all` (`ApiQueryAllImages.php:187-191`).
  It is the only help mention outside the recorded groups and the `php` line.

- [ ] **Step 1: Write the failing test:** `SumParamsSpec`, beside `NameFilesSpec`, complete as the
  design says. It fails when:
  - a recorded group (not `least`) has no sum and no left-out line;
  - an `unreached` entry has no line in `Unreached`;
  - a `php` line names a group the recording now has;
  - a table line matches nothing (an `alone` line is exempt: `Sums.resolve` checks it);
  - a parameter whose help says "Cannot be used together with" is in no recorded group, no `php`
    line and no `ValueConflicts` line.

  Run it before the lines exist. Expected: FAIL, listing the groups above.
- [ ] **Step 2:** Write the lines and the two lists, run `sbt generateModules`, then
  `sbt Test/compile`.
  Expected: the call sites fail to compile, and no others. Find them with the same `grep` for the
  constructors of `BlockParams`, `UnblockParams`, `PatrolParams`, `ParseParams`,
  `UserContribsParams` and `ImportParams`, and for the removed setters (`.titles(`, `.pageids(`,
  `.revids(`, `.user(`, `.excludeuser(`, `.users(`, `.userids(`, `.start(`, `.startid(`, `.end(`,
  `.endid(`, `.group(`, `.excludegroup(`, `.rights(`, `.excluderights(`, `.ip(`, `.namespace(`,
  `.rootpage(`, `.prefix(`, `.title(`, `.timestamp(`, `.torevid(`, `.newerthanrevid(`,
  `.entirewatchlist(`, `.page(`, `.oldid(`, `.text(`, `.revid(`, `.id(`, `.rcid(`). Expect about 35
  files: among them `UserContribs.scala`, `Users.scala`, `Purge.scala`, `Revisions.scala`,
  `LogEvents.scala`, the oversight bot's `WikiSiteReader.scala`, `wikitext/api/LiveWiki.scala`,
  `RevisionsSpec` and the packs' specs. Read each before changing it. What fails at run time or in
  a document: `TypedSnippetSpec.scala:375-379` (`ParseParams().page`), `BindingStyleSpec.scala:467`
  and `docs/compatibility.md:23` (`QueryParams().pageids`, `RevisionsParams().user`).
- [ ] **Step 3:** Change the call sites. A generated query parameters' `.titles(…)` becomes
  `.pages(PageSelection.Titles(…))`. The hand-written query engine sends by wire name and changes
  only where it calls a removed setter.
- [ ] **Step 4:** Run `sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test`, then
  `sbt generateModules coverageReport`. Expected: PASS and no difference. `ExamplesSpec` passes on
  `setnotificationtimestamp`'s `entirewatchlist=` example (Review Focus 3).
- [ ] **Step 5:** Commit `feat: every recorded group of core as a tagged sum`.

### Task 13: Pull request 4

- [ ] **Step 1:** In `codegen/CLAUDE.md` and `codegen/CONTRIBUTING.md`, write that
  `SumParamsSpec` is complete, what a new recording's failure of it asks, and that its
  `Unreached` and `ValueConflicts` lists are kept by hand. Run `DocumentsSpec`.
- [ ] **Step 2:** Push and open "Tagged sums, 4 of 4: the other recorded groups". The body names
  the exception and the rulings. Report its checks to the owner.

## What this plan leaves for later

- The packs' groups (`wikibase`, `wikimedia`, `wikisource`), recorded on a container with their
  extensions (the design's "Left out").
- Part 1's deferred minors (the probe's and the recent changes' small points). They are listed in
  part 1's final message and are not part of these two pull requests.
