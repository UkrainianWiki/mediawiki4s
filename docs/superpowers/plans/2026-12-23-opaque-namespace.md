# Opaque Namespace Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every hand-written public signature that holds a namespace holds a `title.Namespace`, an
opaque type over `Int`, from the shared model through `core`, the packs, `tables`, `dumps` and both
bots; today's case class of that name becomes `title.NamespaceInfo`, so `Namespace.File` is a typed
literal and a namespace is never taken for a plain number or an id.

**Architecture:** `title.Namespace` takes the shape of the ids (companion: `apply`, `value`,
`unapply`, `Ordering`, `CanEqual`) over `Int`, and its companion keeps the core constants (`Media` to
`CategoryTalk`) and `CanonicalNames`, now `Map[Namespace, String]`. The wiki's description of one
namespace (local and canonical names, case rule, subpages, content) is `NamespaceInfo`, its `id` a
`Namespace`. The codec is a given of `core`'s `json.IdCodecs`. `Title`, `TitleCodec`, `SiteInfo`,
`PageResult`, the rows of every binding, the models, `tables`' page links, `dumps`' rows and the bots'
model and ports take the type. The generated setters still take `Int` (step 2a of the design): a
hand-written call writes `.namespace(Namespace.File.value)` until then.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle 4.4.1, ScalaTest (FlatSpec).

**Spec:** `docs/superpowers/specs/2026-12-22-opaque-ids-design.md` (pull request 5 of step 1; "The
namespace's name" under "The types"), as amended by
`docs/superpowers/specs/2026-12-23-json-free-model-design.md` (codecs in `core`).

## Global Constraints

- The equality policy stands (owner, 2026-12-23): a `CanEqual[Namespace, Namespace]` given in the
  companion, no `strictEquality`. `Namespace.File == 6` and `Namespace.File == PageId(6)` do not
  compile.
- Typed literals only (owner): a caller writes `Namespace.File` or `Namespace(100)`; no entry point
  keeps an `Int` overload beside the typed one.
- The companion has exactly `apply`, `value`, `unapply`, `given Ordering`, `given CanEqual`, the
  eighteen core constants (`val File: Namespace = Namespace(6)`, …) and `CanonicalNames`; no implicit
  conversion, no arithmetic (no `isTalk`, no `+ 1`); the codec in `core`'s `json.IdCodecs`, never in
  `model`.
- No `IdNumber` given: 0 is the main namespace, never "none".
- The wire is unchanged: a namespace is sent and read as its number.
- Not in this pull request: the generated setters (`CategoryMembersParams().namespace(…)` keeps
  `Int`, step 2a), `apidocs`' `ParamKind.Namespace` and `Snippet` (they describe the wire), `mwx`'s
  words, the response oracle's maps read from raw JSON.
- Code rules (CLAUDE.md): no default arguments in new signatures (`NamespaceInfo` keeps the two
  defaults the case class has today), no `var`/`null`/`return`, no tuple accessors, no fully
  qualified names, named constants (namespaces from `title.Namespace`), fatal warnings; in the bots a
  namespace goes into a string as `ns.value` (`-Wtostring-interpolated`).
- Tests write their expected values typed (`Namespace(100)`, `Namespace.File`), never `100`:
  `shouldBe` compares as `Any`.
- Between tasks, the projects downstream of a changed signature do not compile; each task's test
  command names those that do.
- Synthetic data and neutral accounts; nothing personal in files or commit messages; the
  private-strings hook is never bypassed. Commits on branch `opaque-namespace`, each ending with
  the session's two attribution lines; the pull request is opened, never merged without the owner's
  approval.

## Review Focus

1. Negative and wiki-defined namespaces: `ns` of `-1`, `-2` and `100` read as `Namespace.Special`,
   `Namespace.Media` and `Namespace(100)`, and `GlobalUsage`'s `"ns": "6"` (a string) as
   `Namespace.File` (Task 2).
2. `siteinfo`: namespaces keyed `"-2"` to `"100"` and an alias of `100` read into
   `NamespaceInfo(Namespace(100), …)` and `NamespaceAlias(Namespace(100), …)`; `TitleCodec.parse`
   keeps the 512-byte limit for `Special:`, gives an alias its namespace and leaves an unknown
   prefix in the main namespace (Task 1).
3. `WikiTable`: a page link into `Namespace.Category` or `Namespace.File` gets the leading `:`, one
   into `Namespace.Main` or `Namespace(100)` does not (Task 3).
4. `dumps`: `PageIndex` finds a page row of namespace 0 by `(Namespace.Main, title)`, and a redirect
   row into `Namespace.Special` ends its path there (Task 3).
5. The oversight bot: `Vocabulary` still recognises the account's pages in `Namespace.User` and
   `Namespace.UserTalk`, and `WikiSiteReader.unprefixed(Namespace.User, "User:X")` cuts the prefix
   (Task 4).

---

### Task 1: `title.Namespace`, `title.NamespaceInfo`, titles and pages

**Files:**
- Modify: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/title/Namespace.scala` (the opaque type)
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/title/NamespaceInfo.scala` (the case
  class, with `Case` and `Case.fromWire` moved into its companion)
- Modify: `title/Title.scala`, `title/TitleCodec.scala`, `title/SiteInfo.scala` (model)
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/json/IdCodecs.scala`,
  `modules/SiteInfo.scala`, `query/PageResult.scala`, `modules/Info.scala` (`toRecord`)
- Create: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/title/NamespaceSpec.scala`
- Modify: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/title/{SiteInfoSpec,TitleCodecSpec}.scala`
  and every core spec that the compiler names

**Interfaces:**
- Produces: `opaque type Namespace = Int`; `Namespace(n: Int)`, `ns.value: Int`, `Namespace.unapply:
  Some[Int]`; `Namespace.Media` … `Namespace.CategoryTalk: Namespace`;
  `Namespace.CanonicalNames: Map[Namespace, String]`;
  `final case class NamespaceInfo(id: Namespace, name: String, canonical: Option[String], caseRule:
  NamespaceInfo.Case, subpages: Boolean = false, content: Boolean = false)`;
  `Title(ns: Namespace, …)`, `Title.fromPrefixed(ns: Namespace, prefixed)`;
  `TitleCodec.namespace(id: Namespace): Option[NamespaceInfo]`,
  `TitleCodec.namespaceId(name): Option[Namespace]`, `TitleCodec(namespaces: Vector[NamespaceInfo],
  …)`; `SiteInfo.namespaces: Vector[NamespaceInfo]`, `SiteInfo.General.caseRule: NamespaceInfo.Case`,
  `SiteInfo.NamespaceAlias(id: Namespace, alias)`; `given ReadWriter[Namespace]` in `json.IdCodecs`;
  `PageResult.Found.ns` and `Known.ns: Namespace`; `Info.toRecord(pageId, ns: Namespace, title, row)`.

- [ ] **Step 1: Write the failing spec**, following `LogIdSpec`: `Namespace(100).value shouldBe 100`;
  `Namespace.File.value shouldBe 6`, `Namespace.Special.value shouldBe -1`, `Namespace.Media.value
  shouldBe -2`; `upickle.default.read[Namespace]("-1") shouldBe Namespace.Special` and `write(
  Namespace(100)) shouldBe "100"` (under `json.IdCodecs.given`); `Vector(Namespace(14),
  Namespace.Main, Namespace(-2)).sorted shouldBe Vector(Namespace.Media, Namespace.Main,
  Namespace.Category)`; `Namespace(100) match case Namespace(n) => n` gives `100`;
  `Namespace.CanonicalNames(Namespace.UserTalk) shouldBe "User talk"` and it has no entry for
  `Namespace.Main`; `typeCheckErrors` not empty for `"Namespace.File == 6"`, `"Namespace.File ==
  PageId(6)"`, `"val n: Int = Namespace.File"`, `"Title(6, \"x\")"`. `SiteInfoSpec` and
  `TitleCodecSpec` write their expectations typed (Review Focus 2: a codec over namespaces `-1`,
  `0`, `6` and `100` with an alias of `100`; `parse("Special:" + 300 ASCII letters)` is `Right` with
  `ns == Namespace.Special`, 600 is `TooLong`; an alias prefix gives `Namespace(100)`;
  `parse("Nowhere:X").map(_.ns) shouldBe Right(Namespace.Main)`).
- [ ] **Step 2: Run** `sbt "core/testOnly *NamespaceSpec"`. Expected: compilation fails (the
  constants are `Int`, `Namespace(100)` is the case class).
- [ ] **Step 3: Implement** the files above. `PageResult`'s private reader gives `Namespace(n.toInt)`.
- [ ] **Step 4: Run** `sbt core/test extWikibase/test extWikimedia/test apidocs/test`. Expected:
  PASS (`tables`, `cli`, `dumps` and the bots do not compile until Tasks 3 and 4).
- [ ] **Step 5: Commit** `title.Namespace and NamespaceInfo; titles and pages hold Namespace`.

### Task 2: The bindings' rows, the models and the packs

**Files:**
- Modify (core, `modules/`): `Search`, `Redirects`, `UserContribs`, `RecentChanges`, `LogEvents`,
  `AllRedirects`, `Categories`, `Compare` (`fromns`, `tons`), `Purge`, `AllDeletedRevisions`
  (`ofPage(ns: Namespace, title, fields)`, its rows' `ns`), `AllPages` and `AllDeletedRevisions`'
  generated setter calls (`.value`)
- Modify (core, `model/`): `Backlink`, `PageLink`, `PageEntry`, `CategoryMember`, `EmbeddedInPage`,
  `DeletedPage`, `PageRevisions`, `ParsedLink`, `PurgeResult` (with `json.IdCodecs.given` where a
  `macroR` reader derives)
- Modify (packs): `wikimedia/GlobalUsage.scala` (`required[Namespace]("ns", …)(using
  wholeInt.map(Namespace(_)))`), `wikimedia/AbuseLog.scala`, `wikibase/WbGetEntities.scala` (`info`)
- Test: the specs of those bindings and models, written typed; `SelectedListsSpec`,
  `GlobalUsage`'s and `AbuseLog`'s specs

**Interfaces:**
- Consumes: Task 1's `Namespace` and its codec.
- Produces: every `ns` field of a binding's selection and of a model is `Namespace` (`Option[
  Namespace]` where it is optional today); `AllDeletedRevisions.ofPage(ns: Namespace, title: String,
  fields)`.

- [ ] **Step 1: Write the failing tests.** Expectations typed across the specs above. Review Focus 1:
  a `Search` hit with `"ns": -1` reads `Namespace.Special`, a `Categories` row with `"ns": 100` reads
  `Namespace(100)`, `GlobalUsage` with `"ns": "6"` reads `Namespace.File`. `typeCheckErrors` not
  empty for `"AllDeletedRevisions.ofPage(6, \"File:X\", AllDeletedRevisions.default)"` (or the
  selection the binding offers).
- [ ] **Step 2: Run** `sbt core/Test/compile`. Expected: compilation fails on the typed
  expectations.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `sbt core/test extWikibase/test extWikimedia/test apidocs/test`. Expected: PASS.
- [ ] **Step 5: Commit** `The bindings' rows, the models and the packs hold Namespace`.

### Task 3: `tables` and `dumps`

**Files:**
- Modify: `tables/core/src/main/scala/ua/org/wikimedia/mediawiki4s/tables/{Cell,Column,WikiTable}.scala`
  (`Cell.PageLink(namespace: Namespace, …)`, `Column.pageIn(header)(namespace: R => Namespace,
  title)`)
- Modify: `dumps/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/{PageDump,RedirectDump,PageIndex}.scala`
  (`PageRow.namespace`, `RedirectRow`'s namespace, `PageIndex`'s key and lookups)
- Modify: `cli` wherever the compiler names a page link
- Test: `WikiTableSpec`, the other format specs that build a `PageLink`, `PageDumpSpec`,
  `RedirectDumpSpec`, `PageIndexSpec`

**Interfaces:**
- Consumes: Task 1's `Namespace`.
- Produces: `Cell.PageLink(namespace: Namespace, title: String, label: Option[Cell])`;
  `PageRow(id: PageId, namespace: Namespace, title: String, redirect: Boolean)`; `RedirectRow`'s
  namespace a `Namespace`; `PageIndex`'s lookups by `(Namespace, String)`.

- [ ] **Step 1: Write the failing tests.** Review Focus 3: `WikiTable` writes `[[:Category:X]]` for
  `PageLink(Namespace.Category, "Category:X", None)`, `[[:File:X]]` for `Namespace.File`, and no colon
  for `Namespace.Main` and `Namespace(100)`. Review Focus 4: a `PageIndex` built from a page row of
  namespace 0 finds it by `(Namespace.Main, "X")`; a redirect row into `Namespace.Special` ends the
  path at the special page. `typeCheckErrors` not empty for `"Cell.PageLink(6, \"File:X\", None)"`.
- [ ] **Step 2: Run** `sbt tablesCore/Test/compile dumps/Test/compile`. Expected: compilation fails.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `sbt tablesCore/test tablesCsv/test tablesJson/test dumps/test pageviews/test
  cli/test`. Expected: PASS.
- [ ] **Step 5: Commit** `tables and dumps hold Namespace`.

### Task 4: The bots

**Files:**
- Modify (oversight, main): `Model.scala` (`Rev`, `ArchivedRev`, `Log`, `Change`, `PageRef`,
  `TitleRef`: `ns: Namespace`), `Ports.scala` (`deletedOf(ns: Namespace, title)`, `subpages(ns:
  Namespace, prefix)`), `NearMisses.scala`, `Vocabulary.scala`, `FinderItems.scala`,
  `FinderRun.scala`, `Verifier.scala`, `WikiSiteReader.scala` (its generated setter calls `.value`),
  and whatever else the compiler names
- Modify (oversight, test): `FakeSite.scala` (`ns: Namespace = Namespace.Main` keeps its default as
  test code) and the specs
- Modify (popular): `WikiPageDirectory.scala` and whatever else the compiler names (its generated
  setter calls `.value`), and its specs

**Interfaces:**
- Consumes: Tasks 1 to 3.
- Produces: the oversight bot's model and ports hold `Namespace`.

- [ ] **Step 1: Write the typed expectations.** Review Focus 5: `Vocabulary`'s account pages for
  `ExampleVandal` contain `(Namespace.User, "User:ExampleVandal")` and `(Namespace.UserTalk,
  "User talk:ExampleVandal")`; `WikiSiteReader.unprefixed(Namespace.User, "User:X") shouldBe "X"`.
  `typeCheckErrors` not empty for `"TitleRef(2, \"User:X\")"`.
- [ ] **Step 2: Run** `sbt botsOversight/Test/compile botsPopular/Test/compile`. Expected:
  compilation fails until Step 3.
- [ ] **Step 3: Implement** the files above.
- [ ] **Step 4: Run** `sbt botsCommon/test botsOversight/test botsPopular/test`. Expected: PASS.
- [ ] **Step 5: Commit** `The bots hold Namespace`.

### Task 5: Documents and the whole build

**Files:**
- Modify: `docs/compatibility.md` (the ids paragraph: namespaces are `title.Namespace`, read and
  written as the number; a generated setter still takes the number, `.namespace(Namespace.File.value)`,
  until step 2a; drop "Namespaces are planned to become an opaque type")
- Modify: `CLAUDE.md` (layering 10: `title` holds `Namespace`, an opaque type over `Int` with the core
  constants, and `NamespaceInfo`; `tables`' `PageLink(namespace, …)` takes a `Namespace`; the
  generated classes' "`namespace` is `Int`" unchanged)
- Modify: `docs/superpowers/specs/2026-11-30-api-client-architecture-design.md` (the package table's
  `title/` row names `NamespaceInfo` beside `Namespace`; its "Cross-project contract" only where
  `git grep -n "Namespace\|ns: Int"` on the file finds a changed signature)

- [ ] **Step 1: Write the document changes.**
- [ ] **Step 2: Run the whole build as CI does**: `sbt -Dsbt.color=false -J-Xmx12g scalafmtAll
  scalafmtSbt scalafmtCheckAll scalafmtSbtCheck Test/compile "scalafixAll --check" test compatCheck`.
  Expected: success. Then `git grep -n -E "ns: (Option\[)?Int\b|namespace: Int\b|\[Int\]\(\"ns\"" --
  ':!*/generated/*' ':!docs/superpowers/plans/*'`. Expected: no hit in main code but the generated
  setters' callers' `.value`.
- [ ] **Step 3: Commit** `Documents: Namespace`, push, open the pull request (`Namespace: an opaque
  namespace across the library and the bots`); report its checks, never merge without approval.
