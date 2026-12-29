# Wikidata, step 2: Reading items: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Lua modules get items of Wikidata by `mw.wikibase` as on Wikimedia's wikis: statements, labels, descriptions, links to other wikis. What Wikibase writes out as text (`renderSnak` and its kin) is step 3 and is told as a problem.

**Architecture:** A new module `mediawiki4s-wikitext-wikidata` runs Wikibase's two Lua files over functions of ours, which ask a port, `EntitySource`. `LuaModules` gets a small port of its own for such an extension, in values of PHP (`Php`), so
that the new module never sees Lua's tables. An entity travels as the JSON that `wbgetentities` gives, as the tables of Commons do.

**Tech Stack:** Scala 3.9.0, no new library; ScalaTest; `scripts/wikitext-truth.sh wikidata` as the judge (step 1).

**Spec:** [the design](../specs/2026-12-29-wikitext-wikidata-design.md), with [the measurement of step 1](../../research/2026-12-29-wikitext-wikidata.md).

## Global Constraints

- Wikibase REL1_47 at the commit of `scripts/extension-source.sh`. What it does decides; a difference is looked up there first.
- The two Lua files are unchanged, written by a script alone, with a `NOTICE.md`. Their notices name their authors **with e-mail addresses**. The owner approved the notices; `CLAUDE.md`'s exception is extended to these two files in this pull request, and to nothing else.
- The renderer asks nobody by itself. What is not known is a `Problem`, never a silent gap.
- Nothing of a real item goes into the repository: items name people.
- Settings of Wikimedia's wikis: 500 entities a page (Commons 400), `mul` a language of labels, `allowArbitraryDataAccess`, the depth 4 and 50 visits of `getReferencedEntityId`.
- Style: scalafix and scalafmt of the repository, warnings fatal; no `var`, no `null`, no magic numbers. Decisions and gaps go to `wikitext/wikidata/DECISIONS.md` alone.

## Review Focus

1. **A module changes a table it was given** (`entity.claims.P31 = nil`): the next module of the page and the next page still get the whole item.
2. **A redirect, a redirect to a redirect, and a redirect to an item that is not there:** the target's data under the target's number; `nil`; `nil`.
3. **An item that the source does not know** beside one that is missing: the first leaves the call as written with `ItemNotKnown`, the second is `nil`.
4. **A page with 501 items**, and one that asks for the same item 1,000 times: the first gets Wikibase's error at the 501st, the second does not.
5. **A large item** (several MB of JSON) counts as work and memory of the page, and one read twice is not parsed twice.

---

### Task 1: The port of an extension in `wikitextLua`

**Files:**
- Create: `wikitext/lua/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/lua/LuaExtension.scala`
- Modify: `LuaModules.scala`, `scribunto/{ScriptRun,Host,Php,Exchange,LuaFiles}.scala`
- Test: `wikitext/lua/src/test/scala/ua/org/wikimedia/mediawiki4s/wikitext/lua/LuaExtensionSpec.scala`

**Interfaces, produced:**
```scala
/** Libraries that an extension of MediaWiki adds to `mw`. Only this library can make others. */
trait LuaExtension:
  private[mediawiki4s] def libraries: Vector[LuaExtension.Library]
  /** The functions of one page, by library. */
  private[mediawiki4s] def begin(page: ScriptPage, call: LuaExtension.Calls): Map[String, LuaExtension.Functions]

object LuaExtension:
  /** `name` as `mw.wikibase`; `isLoaded` with each page, else when a module requires it. */
  final case class Library(name: String, file: Chunk, isLoaded: Boolean)
  final case class Functions(functions: Vector[(String, Vector[Php] => Vector[Php])], options: Php)
  /** What a function may do beside giving values. */
  trait Calls:
    def fail(message: String): Nothing        // an error of Lua, which pcall catches
    def work(steps: Long): Unit
    def json(text: String): Php               // counted as work and memory

final class LuaModules:
  def having(extension: LuaExtension): LuaModules   // beside `without`
```
`Php` and `Chunk` become `private[mediawiki4s]`. A library that the extension has is no longer one of `Host.Elsewhere`.

- [ ] **Step 1: Failing tests** with a made-up extension `mw.example` whose file is four lines of Lua: a function gets and gives a text, a whole number, a table with the keys 1 to 3 and `nil`; `fail` is caught by `pcall`; a library with `isLoaded = false` is there only
  after `require`; two pages do not share its state; without `having`, `mw.example` is `nil` and `mw.wikibase` still a `NoLuaLibrary`.
- [ ] **Step 2:** Run `sbt "wikitextLua/testOnly *LuaExtensionSpec"`. Expected: does not compile.
- [ ] **Step 3:** Write it. `Host.setUpLibrary` does the work for both, Scribunto's libraries and an extension's.
- [ ] **Step 4:** `sbt wikitextLua/test wikitextHtml/test`. Expected: all pass, the saved answers unchanged. Commit.

### Task 2: The module, its Lua files and the port of items

**Files:**
- Create: `wikitext/wikidata/` with `DECISIONS.md`, `src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/wikidata/EntitySource.scala`; `model`'s `id/EntityId.scala`; `scripts/wikibase-files.sh`; the resources `wikitext/wikidata/lua/{mw.wikibase.lua,mw.wikibase.entity.lua,COPYING,NOTICE.md}`
- Modify: `build.sbt` (project `wikitextWikidata` on `wikitextLua`, in both lists of published modules), `smoke/`, `README.md`, `docs/compatibility.md`, `CLAUDE.md` (the privacy exception, one entry under "Modules"), `Used` and `Problem` of `wikitextExpand`
- Test: `model`'s `EntityIdSpec`, `EntitySourceSpec`

**Interfaces, produced:**
```scala
// model
opaque type EntityId = String            // "Q42", "P31"; EntityId.parse(text): Option[EntityId], capitals and blanks as Wikibase reads them; isProperty

// wikitextWikidata
enum EntityAnswer:
  case Found(json: String)               // as wbgetentities writes it, with the id asked or that of the redirect's target
  case Redirect(to: EntityId)
  case Missing
trait EntitySource:                      // asked by the thread that expands; what it throws passes on; unknown is left out
  def itemsOf(titles: Vector[PageTitle]): Map[PageTitle, Option[EntityId]]
  def entities(ids: Vector[EntityId]): Map[EntityId, EntityAnswer]
  def terms(ids: Vector[EntityId], languages: Vector[String]): Map[EntityId, Terms]    // by default read from `entities`
  def itemWith(site: String, title: String): Map[(String, String), Option[EntityId]]
  def property(label: String): Map[String, Option[EntityId]]
final case class Terms(labels: Map[String, String], descriptions: Map[String, String])
object EntitySource:
  def of(entities: Vector[String], site: String): EntitySource      // a map; the rest is missing

// wikitextExpand
Problem.Kind.ItemNotKnown(id: String)
Used.entities: Set[EntityUse]            // EntityUse(entity: EntityId, aspect: String), aspects written as Wikibase does: "C.P31", "L.uk"
ScriptPage.uses(entity: EntityId, aspect: String): Unit
```
- [ ] **Step 1: Failing tests:** `EntityId.parse` of `Q42`, `q42`, ` Q42 `, `P31`, `L7` (`None`, a lexeme), `Q0` (`None`), `Q042` (`None`), `Q2147483648` (`None`), and a map's answers for an item, a redirect, a missing one, a link of a site. The cases of `EntityId` are first asked of the judge by `mw.wikibase.isValidEntityId`.
- [ ] **Step 2:** Run them; expected: they do not compile.
- [ ] **Step 3:** Write `wikibase-files.sh` like `scribunto-files.sh`, then the types and the project.
- [ ] **Step 4:** `sbt model/test wikitextWikidata/test compatCheck` and the check of private strings. If that check finds an address in the two files, stop and ask the owner. Commit.

### Task 3: The functions that give data

**Files:**
- Create: `wikidata/{Wikidata,EntityFunctions,KeptEntities,EntityTables,References}.scala`
- Test: `WikidataSpec`

**Interfaces, produced:** `Wikidata(source: EntitySource, settings: WikidataSettings): LuaExtension`; `WikidataSettings(site, entitiesOfPage, repository)` with `WikidataSettings.wikimedia(site)`.

The functions: `getEntity`, `getEntityStatements`, `entityExists`, `getEntityId`, `getLabel`, `getLabelByLanguage`, `getDescription`, `getDescriptionByLanguage`, `getSiteLinkPageName`, `getBadges`, `getEntityUrl`, `isValidEntityId`, `resolvePropertyId`, `getPropertyOrder`,
`orderProperties` (from the wiki's page `MediaWiki:Wikibase-SortedProperties`), `getReferencedEntityId`, `getEntityModuleName`, `incrementExpensiveFunctionCount`, `addStatementWithQualOrRefUsage` and the usage functions of `mw.wikibase.entity`. `incrementStatsKey` does nothing.
Those of step 3 (`renderSnak`, `renderSnaks`, `formatValue`, `formatValues`, `formatStatements`, `formatPropertyValues`) throw `Unsupported(NoLuaFunction("mw.wikibase.renderSnak"))` and so on.

- `EntityTables` makes of an entity's JSON what `EntityAccessor` gives: `datatype` in each snak, labels and descriptions with the language chain's answer for the wiki's language, only languages that Wikibase knows, empty tables left out, lists counted from 1, `schemaVersion` 2.
- `getEntityStatements` for `best` gives the preferred statements, or else the normal ones, never the deprecated.
- `KeptEntities` keeps the parsed entities of one page and counts the 500; labels do not count.

- [ ] **Step 1: Failing tests**, one for each function with the made-up items of `docker/wikitext/wikidata-cases.jsonl`, for the five points of "Review Focus", and that each function of step 3 leaves its call as written with its problem.
- [ ] **Step 2:** Run; expected: they do not compile. **Step 3:** Write them. **Step 4:** Run; all pass. Commit.

### Task 4: Held against Wikibase

**Files:**
- Modify: `scripts/wikitext-truth.sh` (`save-wikidata {out.jsonl}`), `CONTRIBUTING.md`, `SuiteFiles` (Wikibase's Lua tests, by commit and SHA-256)
- Create: `wikitext/wikidata/src/test/resources/wikidata/{cases,answers}.jsonl`, `suites/wikibase.tsv`; `SavedWikidataSpec`, `WikibaseSuiteSpec`

- [ ] **Step 1:** Write about 80 cases for `cases.jsonl`: each function with an item, a redirect, a missing one, a wrong number and `nil`; ranks; statements without a value and with an unknown one; qualifiers; labels by `uk`, `mul`, `en` and none; `pairs` over each table, since its
  order shows; `mw.dumpObject` of a whole entity; the limit of 500 with `entityAccessLimit` made small.
- [ ] **Step 2:** `save-wikidata` writes `answers.jsonl` from the judge; `SavedWikidataSpec` compares text **and usage**. Expected: each difference is mended or gets a line in `DECISIONS.md` and in the table of exceptions, with its reason.
- [ ] **Step 3:** `WikibaseSuiteSpec` runs Wikibase's own 208 Lua tests; what needs step 3 has its line in `suites/wikibase.tsv`, and a line no longer needed fails. Commit.

### Task 5: Real pages, and the pull request

- [ ] **Step 1:** In the experiment's folder, load the items into the judge again (about 25 minutes, in the background) and render the 200 articles by both. Count: pages that no longer have a problem of Wikidata; pages whose only problem is a function of step 3; pages where words
  differ, each explained by kind. Expected: the usage of pages without a problem is that of the judge.
- [ ] **Step 2:** The time and memory of the 200 articles, before and after, by single pages on a quiet machine.
- [ ] **Step 3:** Update the note, `docs/parser-features.md`'s answers (`OurAnswersSpec` tells which), the design's status.
- [ ] **Step 4:** Whole-build `scalafixAll --check`, `scalafmtCheckAll`, all tests, `compatCheck`, private strings; one review of the whole branch by a fresh reviewer with "Review Focus". Open the pull request; it is merged only when the owner approves it.

## After this plan

Step 3 is the largest: values as text. Of the 200 articles, task 5 tells how many already come out whole by modules that format values themselves, and so how much of step 3 is urgent.
