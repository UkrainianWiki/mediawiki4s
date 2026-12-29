# Maps (`<mapframe>` and `<maplink>`) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page's maps become the HTML that MediaWiki 1.47 with Kartographer makes of them. That completes the map in all 58 of 200 Ukrainian articles that have one, and leaves 7 of them without any problem.

**Architecture:** The tags are read where `<gallery>` and `<templatestyles>` are, in `PageTags`, by a new package `html.maps`. No port for outside data: the HTML needs none, the map server and the browser fetch it. What a wiki decides (its map server, styles, address) is a new `MapRules` in `PageRules`; a wiki without it keeps today's problem `NoTag`.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the note on maps](../../research/2026-12-29-wikitext-maps.md) and [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), which left maps out "until somebody needs one": task 5 puts that right.

**Two pull requests:** tasks 1–5 (both tags whole; all 58 articles), then task 6 (what `action=parse` tells of maps; no article more).

## For the owner to decide

1. **Whose pictures.** The HTML names pictures of `maps.wikimedia.org`, as MediaWiki's does. Sites outside Wikimedia may not show them without permission ([terms](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use_for_Wikimedia_Maps)). *Recommended:* the same address as MediaWiki, only where the caller gives `MapRules`; the documentation tells of the terms. The
   other way, no picture, would differ from MediaWiki on every map.
2. **Pictures without network** (offline copies, mwoffliner). *Recommended:* not now. Copies of single pictures are allowed with attribution, so a caller can keep them by the addresses in the HTML; that belongs to the plan for mwoffliner.
3. **The long list of schema errors.** MediaWiki shows every message of a PHP library, 23 lines for one missing key. *Recommended:* the error with its first sentence, without the list, and a problem that tells so. 7 pages of Ukrainian Wikipedia have a broken map of any kind.
4. **Groups of maps and coloured numbers**, which only Wikivoyage and mediawiki.org have on. *Recommended:* later, when somebody renders Wikivoyage.
5. **When.** The plan touches `PageTags`, `PageRun` and the judge's scripts, and nothing of the Wikidata modules. *Recommended:* it can go beside the work on Wikidata's values; whoever lands second merges `scripts/wikitext-truth.sh`. The coordinates of `{{#statements:}}` are a `<maplink>` and need tasks 1–4.

## Global Constraints

- MediaWiki 1.47.1 with Kartographer REL1_47 `f07cb83abaa84a4249204145085d597c3a790fa4` decides every disagreement. Where the live wiki differs, it goes to `DECISIONS.md`.
- **The id of a map's data is exact or the map is wrong without a sign:** the server then draws it without markers and outlines. What cannot be made exact is a `Problem`.
- `render` throws for no page. Data nests at most 512 deep, as in PHP, and is read without deep recursion; no regular expression whose time grows faster than its text.
- **What a page writes goes into a browser.** Every value in an attribute is escaped; an address is made only from checked numbers, known styles and encoded text; titles go through the same filter of tags as the page.
- No network: nothing is asked for a map but what the links in its titles ask, in the page's one question about links.
- A list with 239 markers takes at most 250 ms warm from its expanded text to HTML, the limit that lists have already.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in `wikitext/html/DECISIONS.md`. No wiki's page in the repository. Never merge without the owner's word.

## Facts read in the PHP and confirmed by the judge

| | what | where |
| --- | --- | --- |
| `width` | `/^(\d+\|([1-9]\d?\|100)%\|full)$/`; `100%` is `full`, any other share 300; 1 to 65535 | `MapTagArgumentValidator` |
| `height` | a whole number, 1 to 65535; with `width` required for `<mapframe>` | " |
| `latitude`, `longitude` | `/^-?[0-9]*\.?[0-9]+$/`; over 90 or 360 read as not given, without an error when both are; one without the other is an error | " |
| `zoom` | a whole number to 100 either way | " |
| `align` | `left`, `center`, `right`; else the end side of the language, `none` for `full` | " |
| `mapstyle`, `lang`, `class`, `alt`, `text`, `frameless` | a style of the wiki; an unknown language is left out; `class` is checked on both and shown only on `<maplink>`; `frameless` only without `text` | " |
| JSON | nothing or `0` is no data; comments out, then read, at most 511 brackets deep; on an error of syntax once more without last commas | `FormatJson::parse` |
| Order | attributes, JSON, `type` of each item, schema, outside data, keys with `_` out, titles parsed, markers numbered, id | `LegacyTagHandler::handle` |
| Titles | parsed only when `wfEscapeWikiText` would change them; then the whole parser, without the outer `<p>`, trimmed | `WikitextParser` |
| Id | `_` and SHA-1 of `json_encode` with `/` and Unicode plain; U+2028 and U+2029 stay escaped; `2.0` is `2`, `-0` is `0`, `-0.0` is `-0`; a number without an end (`1e400`) cannot be written, so its id is that of an empty text | `updateState` |
| Markers | inside a collection only until the first marker of its level is known, so the second of two collections is not numbered | `updateMarkerSymbolCounters` |

- An attribute that does not fit its form is an error for the whole tag; attributes that Kartographer does not know (`style`) are passed over in silence.
- Outside data inside a `FeatureCollection` stays as it is written; only that at the top or in the outer list becomes an address. `geomask` is asked as `geoshape`. The address of a page of `Data:` is one of the wiki itself, `/w/api.php?…`, without a host.
- A text that is not saved has no `revid` in its picture's address, and a real preview puts the picture in `<noscript>`. Ours are the first form: `PageState.Saved` with `revid`, `Unsaved` without.

## Review Focus

1. **The id.** A test for each way in which a written number, a string or an empty object could come out otherwise than in PHP: `1.0`, `1e2`, `-0`, 17 digits, whole numbers over 2^63, `\u` escapes, `/`, U+2028, `{}` against `[]`, a key twice, a key that is empty.
2. **Titles wait for links.** The id needs the finished HTML of titles, but the page asks about all its links in one question, after everything is read. Is there still one question, and is a red link in a title red in the id too?
3. **Escaping and size.** Quotes and tags in `class`, `alt`, `text`, ids and queries; JSON nested 100,000 deep; 10,000 markers.
4. **Counters over the page:** a tag in a template call that is given up and read again (`PageTags.undo`) counts once; one in a footnote counts in MediaWiki's order.
5. **A wiki without maps** gives the same bytes as before.

---

### Task 1: The judge has Kartographer

**Files:**
- Modify: `scripts/extension-source.sh` (`kartographer`: repository `mediawiki-extensions-Kartographer`, the commit above and the SHA-256 of its archive), `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`
- Create: `wikitext/html/src/test/resources/html/maps.jsonl`

- [ ] **Step 1:** Only for lines with `"maps":true`, in a run of its own, so that the other saved answers stay as they are: mount the source, `wfLoadExtension('Kartographer')`, `$wgKartographerMapServer = 'https://maps.example.org'`, and `Map.JsonConfig` beside `Tabular.JsonConfig` (namespace 486, pattern `/.\.map$/`, model `JsonConfig\JCMapDataContent`). Check first that the image's
  `vendor/justinrainbow/json-schema` is there.
- [ ] **Step 2:** `Truth.php` gives a case's revision id, as now, and with maps also `maps`: `modules`, `modulestyles` and `wgKartographerLiveData`.
- [ ] **Step 3:** Cases, all made up: each attribute right, wrong and at its limits; framed, frameless, `full`, each `align`; the five services by ids, by a list of ids and by a query, one inside a collection; the numbers and strings of Review Focus 1; titles with a link, a red link, a template, bold text, a
  picture, HTML, by languages; counters of two names over three tags, past 99 and past Z; empty tag, `<mapframe/>`, a last comma, comments; each error; a map in a table, a list, a footnote and a gallery's caption; the form that `{{#statements:}}` writes. About 120, in Ukrainian and 10 in English.
- [ ] **Step 4:** `scripts/wikitext-truth.sh html {cases} wikitext/html/src/test/resources/html/maps.jsonl`. Compare with the table above and correct the table. Expected: the point `[2.352222222222222,48.85666666666667]` has the id `_6292d7e91eb4a41ec45dc19d3fee252a51c68e06`, as on the live wiki.
- [ ] **Step 5:** `git diff --stat` shows no other saved answer changed. Commit.

### Task 2: JSON as PHP reads and writes it

**Files:**
- Create: `wikitext/expand/…/expand/PhpJson.scala`, `PhpJsonSpec.scala`
- Modify: `wikitext/lua/…/scribunto/Json.scala`, which takes `withoutLastCommas` and what else of its reader does not depend on Lua from there

**Interfaces, produced:**
```scala
// wikitextExpand
private[wikitext] enum PhpJson:
  case Null
  case Bool(is: Boolean)
  case Whole(number: Long)
  case Real(number: Double)
  case Text(text: String)
  case Items(all: Vector[PhpJson])
  case Record(fields: VectorMap[String, PhpJson])   // a key twice: its first place, its last value
private[wikitext] object PhpJson:
  enum Fault(val message: String)                   // the names of Json.Fault: "json-error-syntax", …
  def read(text: String): Either[Fault, PhpJson]
  def readFixing(text: String): Either[Fault, PhpJson]   // once more without last commas
  def withoutComments(text: String): String              // FormatJson::stripComments
  def write(value: PhpJson): String                      // ALL_OK
```
Real numbers are written by `PhpNumber.exact`, which is there.

- [ ] **Step 1: Failing tests:** Review Focus 1, with the ids of `maps.jsonl` where a case has them; `//` and `/* */` in and out of strings; a comma before a bracket at the end of a line and in the middle of one; depth 512 and 513; 100,000 open brackets.
- [ ] **Step 2:** `sbt "wikitextExpand/testOnly *PhpJsonSpec"`. Expected: does not compile.
- [ ] **Step 3:** Write it. Modules keep their own values (`Php`); only what works on text is shared.
- [ ] **Step 4:** `sbt wikitextExpand/test wikitextLua/test`. Expected: all pass, Lua's saved answers unchanged. Commit.

### Task 3: A tag's attributes and data

**Files:** create `wikitext/html/…/html/{MapRules.scala, maps/MapArguments.scala, maps/MapData.scala, maps/MapSchema.scala, maps/MapMessages.scala}` and a spec for the first three of `maps`; modify `PageRules.scala`, `ExpansionSite.MessageKeys`

**Interfaces, produced:**
```scala
/** How a wiki shows maps, the settings of its extension Kartographer. */
final case class MapRules(server: String, styles: Vector[String], domain: String, specialPage: String)
object MapRules:
  /** Those of Wikimedia's wiki at `domain`, `uk.wikipedia.org`; its page `Special:Map` as its language calls it. */
  def ofWikimedia(domain: String, specialPage: String): MapRules
final case class PageRules(links: LinkRules, references: ReferenceRules, files: FileRules, styles: StyleRules, maps: Option[MapRules])

private[html] enum MapError:             // each with its message and values
  case MissingAttribute(name: String); case BadAttribute(name: String); case HalfPlace
  case BadJson(fault: String); case NoObject; case NoType; case NotGeoJson; case BadTitle(title: String)
private[html] object MapArguments:
  def of(tag: Tag, rules: MapRules, language: String): Either[Vector[MapError], MapArguments]
/** The data of a tag, its titles still wikitext. */
final private[html] class MapData(val items: Vector[PhpJson]):
  def numbered(counters: Map[String, Int]): (MapData, Map[String, Int], Option[String])   // the first marker's text
  def titles: Vector[String]                              // those that are parsed, in MediaWiki's order
  def withTitles(html: Vector[String]): MapData
  def id: String
private[html] object MapData:
  def read(text: String, rules: MapRules, script: String, language: String): Either[MapError, MapData]
private[html] object MapSchema:
  def isValid(items: Vector[PhpJson]): Boolean            // schemas/geojson.json, by hand
```
`PageRules` keeps its four-value constructor, with no maps, so callers compile as before.

- [ ] **Step 1: Failing tests** from the table and `maps.jsonl`: each attribute; each service's address; each of the 20 definitions of the schema once right and once wrong; `titles` in order, by languages too; counters in collections.
- [ ] **Step 2:** `sbt "wikitextHtml/testOnly *maps*"`. Expected: does not compile.
- [ ] **Step 3:** Write it. `MapSchema` tells yes or no only (choice 3).
- [ ] **Step 4:** The tests pass. In the judge, 2,000 random changes of right data (a key out, a value of another type): the same yes or no for each; the script and its result stay in the experiment's folder. Commit.

### Task 4: The HTML

**Files:**
- Create: `wikitext/html/…/html/maps/{PageMap,MapHtml,MapPlace}.scala`, `MapPlaceSpec`, `MapsSpec`
- Modify: `PageTags.scala`, `Places.scala` (whether a tag is read depends on `rules.maps`), `FirstSteps.scala`, `PageRun.scala`, `LinkHolders.scala`, `HtmlRenderer.scala`, `Problem.scala`, `SavedHtmlSpec`

**Interfaces, produced:**
```scala
/** A map of a page: `text` is its caption or its words, `titles` those of its markers. */
final private[html] class PageMap(val arguments: MapArguments, val data: MapData, val text: Option[Passage], val titles: Vector[Passage])
type Made = Passage | Gallery | PageMap
private[html] object MapPlace:
  def words(latitude: Double, longitude: Double, messages: …): String     // 48°51′24″N 2°21′8″E
// Problem.Kind
case MapErrors          // the map's data is no GeoJSON; the wiki lists there what is wrong
```

- [ ] **Step 1: Failing test:** `SavedHtmlSpec` over `maps.jsonl`, and `MapsSpec`: one question about links for a page with links in its text and in titles; a tag given up counts once; without `MapRules` the page is as before.
- [ ] **Step 2:** `sbt "wikitextHtml/testOnly *SavedHtmlSpec *MapsSpec"`. Expected: the cases of maps fail with `NoTag(mapframe)`.
- [ ] **Step 3:** `PageTags.read` makes the `PageMap` at the tag's turn, so counters and footnotes keep MediaWiki's order, and keeps the counters in its `State`. Its titles and text are passages like any other.
- [ ] **Step 4:** The id comes last. `LinkHolders` asks once, at the first `filled`, after all texts are read, and keeps the answer. `PageRun` then finishes each title by itself (what is set aside, `Blocks`, links, `Tidy`, the outer `<p>` out), takes the id and writes the map's HTML; only then the page's own text is filled.
- [ ] **Step 5:** `sbt wikitextHtml/test`. Expected: all of `maps.jsonl` equal but the cases of the long list of errors, each of which has the problem `MapErrors`; every other saved answer unchanged; `HtmlCheck` passes for random pages with maps in them.
- [ ] **Step 6:** Time the list with 239 markers before and after, warm. Commit.

### Task 5: Whole pages, suites and documents

**Files:** `wikitext/html/src/test/scala/…/suites/{ParserTests,ParserTestsSpec}.scala`, `suites/parser-tests.tsv`, `SuiteFiles`, `wikitext/api/…/LiveWiki.scala`, `parser-features/`, `docs/parser-features.md`, `wikitext/html/DECISIONS.md`, the design's list of what is left out, `CONTRIBUTING.md`, `CLAUDE.md`, `smoke/`

- [ ] **Step 1:** Kartographer's own 23 parser tests run as Cite's do, downloaded at the pin; those with Wikivoyage's settings get a line `exception` in `parser-tests.tsv`.
- [ ] **Step 2:** `LiveWiki` gives `MapRules` for a wiki whose extensions name Kartographer, on Wikimedia's hosts only.
- [ ] **Step 3:** The 58 articles again, by the harness of the experiment, against the judge with maps. Expected: no `NoTag(mapframe)`, every map equal byte for byte, 7 articles without any problem. Five live pages, asked once each: the same ids.
- [ ] **Step 4:** The table of parser features made again (`parser-features/README.md`): `mapframe` and `maplink` read `yes` where they read `no, says so`.
- [ ] **Step 5:** `DECISIONS.md`: the pictures and their terms, the list of errors, groups, previews, what master does otherwise. `sbt test`, `sbt scalafmtCheckAll`, `sbt "scalafixAll --check"`. Open the pull request.

### Task 6 (second pull request): What `action=parse` tells of maps

**Files:** `Rendered.scala`, `wikitext/api/…/{ShownPage,ExpandAnswer}.scala`, `api/answers.jsonl`, `api/differs.tsv`

**Interfaces, produced:**
```scala
/** What the maps of a page need in a browser. */
final case class PageMaps(hasFrames: Boolean, hasLinks: Boolean, dataOfFrames: Vector[(String, String)])   // id, JSON
// Rendered
val maps: PageMaps
// MapRules
isStatic: Boolean     // $wgKartographerStaticMapframe: which module is told; on for Wikipedias
```
- [ ] **Step 1: Failing tests:** answers of the judge in the mode `api` for a page with a frame, a link, both, neither and an error: `modules`, `modulestyles`, `jsconfigvars`, `encodedjsconfigvars`.
- [ ] **Step 2:** `sbt "wikitextApi/testOnly *ParseAnswerSpec"`. Expected: the new lines fail.
- [ ] **Step 3:** Write it; the data of `<maplink>`s is not in the variable, as in MediaWiki. Tests pass. Open the pull request.

## What each part completes

| | articles of the 58 whose map is right | articles of the 58 without any problem |
| --- | ---: | ---: |
| now | 0 | 0 |
| tasks 1–5 | 58 | 7 |
| task 6 | 58 | 7 |

Links to special pages, such as the edit links of navigation boxes, stand in 51 of the 58. With maps and those links both done, 52 of the 58 would have no problem, against 7 with maps alone. So that is the next thing to do for these articles; it is not part of maps and needs a plan of its own.

## Not in this plan

- **Fetching outlines, places and pictures**, and drawing maps ourselves: the HTML does not need them (choice 2).
- **The long list of schema errors** (choice 3), **groups (`group`, `show`) and coloured numbers** (choice 4). On a wiki with them on, `MapRules` tells so nowhere yet; `DECISIONS.md` says it.
- **The form of a real preview** (`<noscript>`): nobody asks for one.
- **Tracking categories:** they are told for no extension (`wikitext/api/DECISIONS.md`).
- **Parsoid's form of the tags**, whose HTML differs.
- **The API `prop=mapdata`**, by which the map server asks a wiki for a map's data: it asks the live wiki.
