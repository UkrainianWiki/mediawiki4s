# Declared Answer Keys Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every id, namespace and title that a hand-written decoder reads is declared with its key and type, and `IdKeyCheck` holds it to `id-keys.tsv`.

**Architecture:** `DeclaredKey[A]` (the design's `AnswerKey`; `apidocs` has a public type of that name) is a key path, a reader and a `ValueKind`. Decoders read through it. A binding object declares its keys as `private[mediawiki4s]` members, which `IdKeyCheck` finds by reflection beside the selections. A scalafix rule refuses the old forms.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, ujson and upickle, scalafix 0.14 (rules in Scala 2.13 source), scalatest FlatSpec.

**Spec:** `docs/superpowers/specs/2027-01-01-declared-answer-keys-design.md`

## Global Constraints

- Two pull requests. PR 1 (Task 1, branch `declared-answer-keys`): the table's lines, the regenerated files and `Links.OtherWiki`. PR 2 (Tasks 2–5, branch `declared-answer-keys-code`, stacked on PR 1). Each is merged only when the owner approves it.
- What a decoder gives for a valid answer does not change. An error keeps its class; its text may now name the key. `null` for a required `pageid`, `ns` or `title`, and a value of the wrong type for a protection's `source`, a `blockid` or an optional `pageid`, were read and now fail.
- A key's path is its place in the answer object, as in `id-keys.tsv`: `[]` for an array's elements, `*` for an object's values under keys that vary.
- The model types, their constructors and their public givens keep their signatures (`sbt compatCheck`).
- The generated files are never edited by hand. Warnings are fatal; scalafix and scalafmt must pass. Use `SBT_OPTS=-Xmx5g`.

## Review Focus

- **An id of 0, `""` or `null` for none** (`block`'s `userID`, `edit`'s `oldrevid`, `wbsearchentities`' `pageid`, `userinfo`'s `id`) still reads as `None`. Tests in Tasks 2 and 3.
- **A number sent as text** (`block`'s `id`, GlobalUsage's and CentralAuth's numbers) still reads. Tests in Tasks 2 and 3.
- **A title of another wiki** (`parse`'s `langlinks[].title` and `iwlinks[].title`) makes no link. (A chain reads `parse`'s rows as whole responses, whose keys it does not know, so a path written there is sent on trust.) Test in Task 1.
- **A page's own `title` beside a prop's** (`query+links title`, `templates`, `images`): a chain's `{title}` over `prop=links` still means the page, and `{links[].title}` the link. Test in Task 1.
- **A declared key that reflection misses** (a `lazy val`, a key in a nested object) would go unchecked: the walk finds it, or fails. Test in Task 4.

---

## PR 1

### Task 1: the table's lines

**Files:**
- Modify: `codegen/src/main/resources/id-keys.tsv`
- Modify: `api/apidocs/src/main/scala/ua/org/wikimedia/mediawiki4s/apidocs/Links.scala` (`OtherWiki`)
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala` (`ReadOutside`, `Nested`)
- Regenerated: the five `docs.json`, by `sbt generateModules coverageReport`
- Test: `api/apidocs/…/LinksSpec.scala`, `api/cli/…/mwx/RowSourceSpec.scala` (or the spec that covers `RowSource`)

- [x] **Step 1: Write the failing tests**
  - `LinksSpec`: `links.feeds("parse", "langlinks[].title")` and `("parse", "iwlinks[].title")` are empty, and `otherWiki` is true for both; `links.feeds("query+links", "title")` holds the target `query` `titles`.
  - `RowSource`: over `prop=links` in pages mode, `title` is the page's own and `links[].title` is `query+links`'.
- [x] **Step 2: Run them to see them fail:** `sbt "apidocs/testOnly *LinksSpec" "cli/testOnly *RowSource*"`
- [x] **Step 3: Add these lines, sorted** (tabs between the fields):

```
block	id	BlockId
block	userID	UserId
delete	title	PageTitle
edit	newrevid	RevisionId
edit	oldrevid	RevisionId
edit	title	PageTitle
move	from	PageTitle
move	subpages-talk[].from	PageTitle
move	subpages-talk[].to	PageTitle
move	subpages[].from	PageTitle
move	subpages[].to	PageTitle
move	talkfrom	PageTitle
move	talkto	PageTitle
move	to	PageTitle
parse	categories[].category	CategoryName
parse	iwlinks[].title	PageTitle
parse	langlinks[].title	PageTitle
parse	links[].ns	Namespace
parse	links[].title	PageTitle
parse	sections[].fromtitle	PageTitle
parse	templates[].ns	Namespace
parse	templates[].title	PageTitle
parse	tocdata.sections[].fromTitle	PageTitle
protect	title	PageTitle
purge	title	PageTitle
query+allusers	blockid	BlockId
query+backlinks	redirlinks[].ns	Namespace
query+backlinks	redirlinks[].pageid	PageId
query+backlinks	redirlinks[].title	PageTitle
query+images	title	FileTitle
query+info	protection[].source	PageTitle
query+links	title	PageTitle
query+proofread	proofread.quality_text	CategoryName
query+proofreadinfo	proofreadnamespaces.index.id	Namespace
query+proofreadinfo	proofreadnamespaces.page.id	Namespace
query+proofreadinfo	proofreadqualitylevels[].category	CategoryName
query+siteinfo	general.mainpage	PageTitle
query+siteinfo	general.nofollownsexceptions[]	Namespace
query+siteinfo	namespacealiases[].id	Namespace
query+siteinfo	namespaces.*.id	Namespace
query+templates	title	PageTitle
query+userinfo	id	UserId
query+users	blockid	BlockId
undelete	title	PageTitle
upload	filename	FileName
wbsearchentities	search[].pageid	PageId
wbsearchentities	search[].title	PageTitle
```

  Keys with a shared line (`pageid`, `revid`, `logid`, `ns`, `userid`) need none at the top of an answer. A line found missing or wrong in Task 3 is corrected here, in PR 1's branch, and regenerated.
- [x] **Step 4:** Add the two `parse` titles to `Links.OtherWiki`, each with its comment. Give every new line an entry in `ReadOutside`, or in `Nested` for a path with `.` or `[]`, naming the decoder that reads it.
- [x] **Step 5: Regenerate and run:** `sbt generateModules coverageReport`, then `sbt codegen/test core/test apidocs/test cli/test extWikimedia/test extWikibase/test extWikisource/test` (project names from `sbt projects`). Expected: PASS; only `docs.json` files differ among the generated ones. A help text or chain that a spec pins may gain links: check that each is right before you update the spec.
- [x] **Step 6: Commit:** `feat(codegen): the answer keys that decoders read by hand`

---

## PR 2

### Task 2: `DeclaredKey`

**Files:**
- Create: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/query/DeclaredKey.scala`
- Test: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/query/DeclaredKeySpec.scala`

**Interfaces:**
- Produces:

```scala
private[mediawiki4s] final class DeclaredKey[A] private (val path: String, reader: FieldReader[A], val kind: Option[String]):
  /** The last part of the path, which the object read holds. */
  def key: String
  def required(obj: ujson.Obj): A
  def optional(obj: ujson.Obj): Option[A]                       // absent or null: None
  def optionalId(obj: ujson.Obj)(using IdNumber[A]): Option[A]  // and 0: None
  def read(value: ujson.Value): A                               // an array's element, a path ending in []
  /** The same key at its place in a larger answer: `PageLink`'s `title` at `links[]`. */
  def at(prefix: String): DeclaredKey[A]                        // "links[].title"

private[mediawiki4s] object DeclaredKey:
  def apply[A](path: String)(using FieldReader[A])(using ValueKind[A]): DeclaredKey[A]
```

- [x] **Step 1: Write the failing tests:**
  - `required` gives the value, and for an absent, `null` or wrongly typed one fails with `IllegalArgumentException` whose message has the whole path;
  - `optional` and `optionalId` by the comments above;
  - a reader given explicitly, `DeclaredKey[BlockId]("id")(using BindingSupport.wholeNumber.map(BlockId(_)))`, reads `7` and `"7"` and keeps the kind `BlockId`;
  - `DeclaredKey[UserId]("merged[].id")` reads `id` of the object given;
  - `at` changes the path, not the key read;
  - `kind` is `Some("PageId")` for a `PageId`.
- [x] **Step 2: See them fail; Step 3: implement; Step 4: see them pass** (`sbt "core/testOnly *DeclaredKeySpec"`).
- [x] **Step 5: Commit:** `feat(core): DeclaredKey, a key of an answer with the type read from it`

### Task 3: the decoders read through declared keys

**Files:**
- Modify, `core` `modules/`: `AllDeletedRevisions`, `AllPages`, `AllRevisions`, `Backlinks`, `Block`, `CategoryMembers`, `Delete`, `Edit`, `EmbeddedIn`, `Images`, `Info`, `Links`, `Move`, `Parse`, `Protect`, `Purge`, `RecentChanges` (`changeOf`), `SiteInfo`, `Templates`, `Undelete`, `Upload` (`filename`), `Users`
- Modify, `core` `model/`: `Backlink`, `CategoryMember`, `EmbeddedInPage`, `PageEntry`, `PageLink`, `ParsedCategory`, `ParsedLanguageLink`, `ParsedLink`, `ParsedSection`, `ParsedWikiLink`, `Protection`; `session/UserInfo`
- Modify, packs: `GlobalUserInfo` (`merged[].id`), `WbSearchEntities`, `ProofreadInfo`, `assessments/ProjectPages`
- Test: each binding's existing spec

**Interfaces:**
- Consumes: `DeclaredKey`.
- Produces: on each binding object, `private[mediawiki4s]` vals of type `DeclaredKey[…]` or `Vector[DeclaredKey[?]]`. A model that a binding reads holds its keys relative to its row in `private[mediawiki4s] val keys: Vector[DeclaredKey[?]]`, and the binding declares them at their place: `Parse` has `ParsedLink.keys.map(_.at("links[]"))` and the same at `templates[]`.

- [x] **Step 1: Pin what the specs do not.** For each decoder, add to its spec the cases of the Review Focus that it lacks (none as 0, `""`, `null` or absent; a number as text), and see them pass on the old code. `Block`'s ids take a number or a text and read anything not above 0 as `None`; `AllDeletedRevisions`' `pageid` and `userinfo`'s `id` are 0 for none.
- [x] **Step 2: Move `core`'s writes** (`Block`, `Delete`, `Edit`, `Move`, `Protect`, `Purge`, `Undelete`, `Upload`), run `core/test`, commit.
- [x] **Step 3: Move `core`'s reads and models,** the seven id-holding `macroR` readers replaced by written ones that ignore unknown keys and keep the defaults of `redirect` and `via`, run `core/test`, commit.
- [x] **Step 4: Move the packs,** run their tests, commit.

These stay as they are, each with the rule's exception and its reason in Task 5: `PageResult`, `TitleMap`, `QueryRun`; `Revisions.pagesOf`'s page header; `RevisionDelete.ItemId.read`; `Upload`'s warnings; `AbuseLog`'s `filter_id` and `revid`.

### Task 4: the check sees declared keys

**Files:**
- Modify: `api/core/src/test/scala/ua/org/wikimedia/mediawiki4s/modules/IdKeyCheck.scala`, `IdKeyCheckSpec.scala`, the spec that runs it on core's objects, and the packs' (`WikimediaBindingsSpec`, `AssessmentsBindingsSpec`, `WikibaseBindingsSpec`, wikisource's)

**Interfaces:**
- Produces: `IdKeyCheck.declared(module: String, binding: AnyRef): Vector[Keyed]`, the public (in bytecode) zero-argument members that give a `DeclaredKey` or a `Vector` of them, `Keyed.key` being the whole path. `fields(objects)` includes them.

- [x] **Step 1: Write the failing tests** in `IdKeyCheckSpec`, on sample objects: a declared key of another kind than its line, one without a line, a line that nothing declares, and a nested path each give one problem that names the module and the path; a key held in a `lazy val` and one in a `Vector` are found; a shared line (`*`) matches `pageid` at the top of an answer and not `links[].pageid`.
- [x] **Step 2: See them fail; Step 3: implement.** A nested line is now read by a declared key as a plain one is by a field. Remove from `ReadOutside` and `Nested` every entry that names a reader; those of modules without a binding stay. Run `session.UserInfo`'s keys as the module `query+userinfo`.
- [x] **Step 4: Run** `sbt core/test extWikimedia/test extWikibase/test extWikisource/test`. Expected: PASS. A problem it finds in a real decoder is a finding: report it, do not only silence it.
- [x] **Step 5: Mutation check.** Change `Edit`'s `newrevid` key to read a `PageId` with the decoder adapted, see the check fail with `edit` and `newrevid` in its message, and put it back.
- [x] **Step 6: Commit:** `test(core): IdKeyCheck holds the decoders' declared keys to id-keys.tsv`

### Task 5: the rule, and the documents

**Files:**
- Create: `scalafix-rules/NoHandReadId.scala`, `api/.scalafix.conf` (includes the root's, adds the rule, as `bots/.scalafix.conf` does)
- Modify: `build.sbt` (an `apiChecks` setting like `botsChecks`, for `core` and the packs), `docs/code-style-tooling.md` (the local rules), `api/core/CLAUDE.md` (the adding-a-binding step and the `IdKeyCheck` item, which ask a review for these reads today), `codegen/CLAUDE.md` if its `id-keys.tsv` row no longer holds

The rule is syntactic. For the names of `ValueKind.Names` it flags:
- `T(arg)` where `arg` selects `num`, `numOpt`, `str` or `strOpt`, or calls `requiredKey`, `optionalKey` or `wholeNumber`;
- `x.map(T(_))` and `x.map(v => T(…))` where `x` or the function's body holds one of those;
- `requiredKey[T]` and `optionalKey[T]`;
- upickle's `read[T]`, and a derived reader (`macroR`) in a file that imports `IdCodecs`. The import alone is no sign: a selection's fields and a `DeclaredKey` need it.

What stands in a `using` clause is left alone: it is the reader of a field or a key.

Its message: "an id, namespace or title read by hand: declare it with DeclaredKey, so that IdKeyCheck sees it".

- [x] **Step 1: Write the rule and try it** on a scratch file with the lines `PageId(x("pageid").num.toLong)`, `y.map(_.num.toLong).map(RevisionId(_))`, `PageTitle(x("title").str)` and `requiredKey[LogId](o, "delete", "logid")` (each flagged), and `PageId(5)` and `pages.map(PageId(_))` (neither). Remove the file; the local rules have no spec of their own.
- [x] **Step 2: Run** `sbt "core/scalafix --check"` and the packs'. Every hit is moved to `DeclaredKey`, or is one of Task 3's exceptions and gets `// scalafix:ok NoHandReadId` with its reason.
- [x] **Step 3: Write the documents,** within `DocumentsSpec`'s sizes.
- [x] **Step 4: Check the whole build:** `sbt scalafmtAll scalafmtSbt "scalafixAll --check" test compatCheck`, and `sbt generateModules coverageReport` leaves no difference. Expected: all pass.
- [x] **Step 5: Commit:** `build: a rule against ids read by hand from an answer`

### Before each pull request

A fresh reviewer reads the branch; then it is pushed and opened, and reported when its checks are green.
