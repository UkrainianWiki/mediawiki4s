# Coordinates (`{{#coordinates:}}`) and Page Indicators (`<indicator>`) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page's coordinates and indicators are read as MediaWiki 1.47 reads them, and a caller gets both as values. With maps this should take the 200 Ukrainian articles from 133 without a problem to 187.

**Architecture:** `{{#coordinates:}}` is a function like the others, in `wikitextExpand`; the page's coordinates are kept with its other facts, so a module that is given up takes its own back. `<indicator>` is a tag that `PageTags` of `wikitextHtml` reads; its text goes the way of a map's title and leaves the page for `Rendered.indicators`.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md). It left both out; task 3 corrects its list.

**When:** on top of `main` once the branches of special pages and of maps are merged: it changes the same files as both (`PageTags`, `PageRun`, `FirstSteps`, the judge's scripts). One pull request.

## Decided here, for the owner to look at

1. **A caller gets the coordinates** (`Expansion.coordinates`, `Rendered.coordinates`), though the HTML needs only that the call gives nothing. They are read anyway, and MediaWiki keeps them for a page too.
2. **Indicators are not put into the page's HTML, nor by `viewed`.** MediaWiki's skins show them beside the title, outside of the text. A caller puts them where its own title is.
3. **No tracking categories** (`geodata-broken-tags-category`), as for every other extension (`wikitext/api/DECISIONS.md`).
4. **No search by coordinates** and nothing of GeoData's API: that is a database's work.

## Global Constraints

- MediaWiki 1.47.1 with GeoData REL1_47 `f25cffb0661892a25a64a6ce0fca5c8f887a6a16` decides every disagreement. GeoData is only mounted into the judge's container; none of its files comes into the repository.
- A wiki without GeoData does not have the function: there the call stays what it is today.
- An expansion fails only by what the `PageSource` throws. No regular expression whose time grows faster than its text.
- An indicator's HTML goes into a browser: it passes the same filters and repair as the page.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in the `DECISIONS.md` of the module. No wiki's page in the repository. Never merge without the owner's word.

## Facts read in the PHP

Of the coordinates (`CoordinatesParserFunction`, `Globe`, `CoordinatesOutput`):

| what | how |
| --- | --- |
| Arguments | Trimmed. One with a `=` is named. Of the others, in this order: the magic word `primary` makes the coordinates primary; one with a `:` after a character that is no blank is GeoHack's (`type:city_region:UA`), and of several the last counts; an empty one is dropped; the rest are numbers |
| GeoHack's | `_` is a blank, cut at blanks, then at the first `:`; a named argument wins over them. `primary=` with any value, an empty one too, is primary |
| Globe | `globe` in lower case, `earth` when empty or `0`. 27 known ones; Earth and the Moon −180 to 180, the rest 0 to 360; for 16 of them east is negative. An unknown one goes from −360 to 360 |
| Numbers | An even count from 2 to 8, the first half the latitude (−90 to 90) |
| One half | degrees, minutes, seconds, and a last part that may be `N`, `S`, `E`, `W` in any case. A number that PHP does not read (`is_numeric`) is read by the language (`50,45`). Minutes and seconds are 0 to 59.99999999; after a fraction only an empty or `0` part may follow; a negative number takes no letter; where the globe begins at 0, a negative result gets 360 added |
| A quirk to keep | the sign of the minutes is that of the sum before them, so `-0`, `30` is +0.5 |
| Size (`dim`) | 1000; by the type (`TypeToDim`); then `scale` / 10; then `dim` (`5km`, `300m`, `300`). A type loses what follows a `(` with its `)` and is in lower case |
| Region | `UA-46` is a country and a region; another form is left out without a word |
| Result | nothing; else `<span class="error">`, the wiki's message, `</span>`, read again as wikitext, so its `<nowiki>` and `{{PLURAL:}}` work |
| Errors | `geodata-bad-input`, `-bad-latitude`, `-bad-longitude`, `-multiple-primary`, `-limit-exceeded`. The first call over the limit tells it, the later ones give nothing. The checks come in this order: numbers, limit, primary |
| Wikimedia's settings | at most 2000 on a page, where GeoData alone has 500; the warnings of unknown types, globes and regions are off ([its configuration](https://github.com/wikimedia/operations-mediawiki-config/blob/master/wmf-config/CommonSettings.php)) |

Of the indicators (`ParserCoreTagHooks::indicator`, `ParserOutput::setIndicator`, `ApiParse`):

| what | how |
| --- | --- |
| Name | the attribute `name` without the marks of tags, trimmed. Missing or blank: `<span class="error">`, the message `invalid-indicator-name` as HTML, `</span>` |
| Text | parsed whole, **with the arguments of the template in which the tag stands**, then without the one `<p>` around it |
| Two of one name | the later text in the earlier one's place; footnotes and links of both count |
| The page | the tag leaves nothing |
| `action=parse` | `indicators`: name to HTML, in the order of the page, without the `<div class="mw-parser-output">` that a skin adds |

What no tag of ours has today is the third line: `TagPage.expanded` reads a tag's text as if it stood in no template. Kartographer passes the frame too (`PartialWikitextParser`), so a map's `text="{{{1}}}"` depends on the same thing. Task 2 makes it, unless the branch of maps has by then.

## Review Focus

1. **A module that is given up** after it gave a primary coordinate or an indicator: neither may stay, else the next coordinate is told as a second primary one. Test in tasks 1 and 2.
2. **A template without arguments called twice:** MediaWiki runs it once, so its coordinates count once. Case in task 1.
3. **An indicator with a footnote, a table, a link to a missing page or an unclosed tag:** the page's numbers and its one question about links stay right, and nothing of the tag leaks out. Cases in task 2.
4. **Hostile indicators:** `<script>`, a name with quotes or markup, 100,000 of them on a page, an indicator in an indicator. `HtmlCheck` passes for their HTML; a name is given as text, and the documentation says so. Test in task 2.
5. **Numbers that only PHP reads:** `1e1`, `.5`, `+5`, `" 5"`, `1e999`, `0x10`, `５`, `50,45` on a Ukrainian and an English wiki. Cases in task 1.

---

### Task 1: Coordinates

**Files:**
- Create: `wikitext/expand/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/expand/{Coordinates,CoordinatesFunction,CoordinateMessages,Globe}.scala`
- Modify: there, `Functions.scala`, `Run.scala` (`Facts`), `Expansion.scala`, `Limits.scala`; `wikitext/html/…/Rendered.scala`, `PageRun.scala`
- Modify: `scripts/extension-source.sh`, `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`
- Test: `wikitext/expand/src/test/resources/expansions/coordinates.jsonl`, `SavedExpansionsSpec`, `CoordinatesSpec`

**Interfaces, produced:**
```scala
/** A place that a page tells by `{{#coordinates:}}`. */
final case class Coordinates(
    latitude: Double, longitude: Double, globe: String, isPrimary: Boolean,
    dim: Option[Long], kind: Option[String], name: Option[String],
    country: Option[String], region: Option[String])
// Expansion and Rendered: the primary one first, then the others in the order of the page
val coordinates: Vector[Coordinates]
// Limits: how many coordinates a page may have; 2000 in both `Default` and `Large`
val coordinates: Int
```

- [ ] **Step 1:** `scripts/extension-source.sh geodata`, pinned to the commit above with its SHA-256. The judge loads it only for cases with `"coordinates": true`, as it does maps, with `$wgMaxCoordinatesPerPage = 2000`, and answers with the text and `CoordinatesOutput::getAll()`.
- [ ] **Step 2:** Cases, all made up: each row of the table right, wrong and at its limits; the numbers of Review Focus 5 on both languages; every globe with `E`, `W` and without; a second primary; 2001 and 2002 coordinates; a call from a template, from a module (`callParserFunction`), in a template called twice; own and English messages. Save the answers.
- [ ] **Step 3: Failing tests.** `SavedExpansionsSpec` over the new file, and in `CoordinatesSpec`: "a module that is given up leaves no coordinates", "a wiki without the function keeps the call", "the primary ones come first".
- [ ] **Step 4:** `sbt "wikitextExpand/testOnly *SavedExpansionsSpec *CoordinatesSpec"`. Expected: the new cases fail with `NoFunction(coordinates)`.
- [ ] **Step 5:** Write it. Numbers go through `PhpNumber`, then `Numbers.read`; the result is a `Result.Wikitext`; the found places are a field of `Run.Facts`. `dim` over a `Long` is `None`, told in `DECISIONS.md`. The messages join `ExpansionSite.MessageKeys`.
- [ ] **Step 6:** The same command, then `sbt wikitextExpand/test wikitextLua/test`. Expected: all pass. Commit.

### Task 2: Indicators

**Files:**
- Modify: `wikitext/expand/…/{TagsOfPage,Run,Frame}.scala`; `wikitext/html/…/{PageTags,PageRun,Rendered}.scala`; `wikitext/api/…/ShownPage.scala`; `docker/wikitext/Truth.php` (`indicators` in the answers of whole pages)
- Test: `wikitext/html/src/test/resources/html/indicators.jsonl`, `SavedHtmlSpec`, `IndicatorsSpec`; `wikitext/api/src/test/resources/api/answers.jsonl`

**Interfaces, produced:**
```scala
/** Where a tag stands: its text read with the arguments of that template. */
private[mediawiki4s] trait TagPlace:
  def expanded(text: String, tagAt: Int => Option[Tag]): Expanded
// TagsOfPage
def read(tag: Tag, place: TagPlace): Boolean

/** What a skin shows beside the title of the page. `name` is text, `html` is ready. */
final case class Indicator(name: String, html: String)
// Rendered, in the order of the page
val indicators: Vector[Indicator]
```

- [ ] **Step 1:** Cases: a name missing, blank, with blanks, a number, with markup; empty and self-closed; two of one name; in a template with `{{{1}}}`, also nested and with a default; those of Review Focus 3; made by `{{#tag:indicator}}` and by a module; a map in a template with `text="{{{1}}}"`. For the API: none, one, two, names `0` and `1`, in both format versions.
- [ ] **Step 2: Failing tests.** `SavedHtmlSpec` over them, comparing the indicators too, and in `IndicatorsSpec` "a module that is given up leaves no indicator", "one question about links for the page and its indicators", and the hostile ones.
- [ ] **Step 3:** `sbt "wikitextHtml/testOnly *SavedHtmlSpec *IndicatorsSpec" "wikitextApi/testOnly *ParseAnswerSpec"`. Expected: the new cases fail with `NoTag(indicator)`.
- [ ] **Step 4:** Write it. The text is a `Passage`, finished by itself as a map's title is, and kept in the `State` of `PageTags`, which `undo` restores. Footnotes, galleries and styles go on reading without a frame, as their extensions do.
- [ ] **Step 5:** `HtmlRendererSpec` takes `<score>` as its unsupported tag instead of `<indicator>`. `sbt wikitextHtml/test wikitextApi/test`. Expected: every other saved answer as before. Commit.

### Task 3: Articles, table, documents

**Files:** `parser-features/`, `docs/parser-features.md`, `wikitext/{expand,html,api}/DECISIONS.md`, the design's list, `docs/research/2026-12-29-wikitext-wikidata.md`, `CONTRIBUTING.md`, `CLAUDE.md`, `OurAnswersSpec`

- [ ] **Step 1:** The 200 articles again, with GeoData and Kartographer in the judge. Expected: no `NoFunction(coordinates)`, no `NoTag(indicator)`; 187 without a problem; each of those equal to MediaWiki in HTML, coordinates and indicators, or its difference explained in the note. If fewer are without a problem, the note tells by what.
- [ ] **Step 2:** Their coordinates against what Ukrainian Wikipedia has (`prop=coordinates`, at most four requests, one after another). An article edited since is left out and counted.
- [ ] **Step 3:** Speed: the longest monument list before and after, warm. Expected: no difference beyond the runs' own.
- [ ] **Step 4:** The table of parser features made again: `coordinates` and `indicator` read `yes`. `OurAnswersSpec` takes another name that we lack.
- [ ] **Step 5:** Documents. `sbt test`, `sbt scalafmtCheckAll scalafmtSbtCheck`, `sbt "scalafixAll --check"`, `sbt compatCheck`. Commit, a fresh review, the pull request.

## What each part completes, of 200 articles

| | without a problem |
| --- | ---: |
| special pages merged, wiki without `#coordinates` in the count | 133 |
| the same wiki with it, as the real one is | 131 |
| maps too | 136 |
| **coordinates and indicators too** | **187** |

Counted from the saved lists of problems. A call that stays as written may hide what comes after it, so 187 is the most to expect. The 13 left: 5 image maps, 5 timelines, 3 small functions.

## After the review of maps (2026-12-29)

The review confirmed that a map's text and titles need the arguments of the template. The branch of maps makes `TagPlace` and the new `TagsOfPage.read` as task 2 names them; task 2 then only uses them.

As built, `TagPlace` has one more member: `attributes`, those that `#tag` gave, with marks for the tags in them, so that a footnote in one counts once. An indicator's `name` is read there too.

After special pages and maps were merged there, the 58 articles with maps stand so: 11 without a problem, 43 with `<indicator>` alone, 4 with a timeline too (with a stand-in for `#coordinates`). So indicators hold back 43 articles and not 6.
