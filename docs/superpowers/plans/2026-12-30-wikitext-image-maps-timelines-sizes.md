# Image Maps, Timelines and Sizes of Pages Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `<imagemap>`, `<timeline>`, `{{PAGESIZE:}}` and `{{REVISIONSIZE}}` as MediaWiki gives them. They are what 12 of the 13 last articles of our 200 Ukrainian ones wait for (5 image maps, 5 timelines, 2 sizes), and two thirds of the Crimean Tatar Wikipedia's pages use image maps and `{{REVISIONSIZE}}`, mostly through templates.

**Architecture:** the two tags are read by `PageTags` of `wikitextHtml`, as maps and indicators are; an image map takes its picture from the package `files`. A timeline is not drawn here: its picture and its clickable areas lie at an address that follows from its text, and the `PageSource` tells what is there. The sizes are functions of `wikitextExpand`.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), which left the four out; task 4 corrects it.

**When:** on `main` once coordinates and indicators (branch `wikitext-coordinates`) are merged, since they change the same files. One pull request.

## Decided here, for the owner to look at

1. **Timelines follow the live wikis, not MediaWiki 1.47.** The wikis already run a newer version of the extension: SVG in place of PNG, no `<map>` without links, another address. By 1.47's rule the address would lead to nothing. This is an exception to "1.47 decides", told in `DECISIONS.md`.
2. **We do not draw timelines.** The new renderer of the extension is 6,500 lines of PHP under GPL-2.0-only, which a library under GPL-3.0-or-later cannot take over in translation.
3. **What a timeline needs of the network:** one question for its areas, only when its text has a link; one whether the picture is there. Without a network the picture's address is written and a `Problem` tells that nobody looked, or that the areas are missing.
4. **No script of image maps** (`ext.imagemap`, the small button that leads to the file): the classes are written, the page that shows our HTML decides.

## Global Constraints

- `<imagemap>` and the sizes: MediaWiki 1.47.1 with its own ImageMap decides. `<timeline>`: the extension at its commit `e4f3fc2d12838087d5aa3056c9f9b2ba7fe448c2`, compared with live answers of `action=parse` for made-up texts, saved once.
- Everything ends in a browser: attributes are escaped, an `href` only with a protocol that the wiki allows or a page of a wiki; the text of a `.map` file is hostile until read by the extension's own list of allowed attributes.
- Nothing fails but by what the `PageSource` throws. No regular expression whose time grows faster than its text.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in the module's `DECISIONS.md`; no wiki's page in the repository; never merge without the owner's word.

## Facts read in the sources

**Image maps** (`ImageMap.php`):

| what | how |
| --- | --- |
| Lines | trimmed; empty ones and those with `#` first are left out. The first is the picture with its options, which are read as wikitext; `none` is added unless it is there |
| `desc` | `top-right`, `bottom-right` (without the line), `bottom-left`, `top-left`, `none`, or the wiki's words of the message `imagemap_desc_types` |
| Areas | `rect` 4 numbers, `circle` 3, `poly` an even count, `default` none; numbers as PHP's `is_numeric`, to 1e9, negative only in `poly`. Too many are not told |
| Links | `[[page\|text]]`, `[[page]]`, `[address text]`, `[address]`; letters after the brackets are allowed |
| Scale | (width + height shown) / (width + height of the file), each number rounded as PHP's `round` |
| Name of the map | `ImageMap_` and the first 16 digits of the MD5 of the areas' HTML, so that HTML must be equal to the byte |
| The picture | its link is replaced by a `span`, or by the link of `default`; the class `noresize`; `mw-halign-none` taken away when only added; `mw-ext-imagemap-desc-…` except in a thumbnail; `resource` |
| The end | all line breaks are taken out of the result |
| Errors | `<p class="error">` with the wiki's message, of nine; the first ends the tag |
| Links and files of the page | pages of areas count as links, `Media:` ones as files, web ones as web links; special pages and other wikis do not |

**Timelines** (`Timeline.php`, and tried on uk.wikipedia on 2026-12-29 with two made-up texts):

| what | how |
| --- | --- |
| Address | `{uploads}/timeline/{hash}.svg`; the hash is the SHA-1 of PHP's `serialize` of the text, no options and version 5, in base 36, to 31 characters. Both made-up ones were right |
| Areas | `{hash}.map` beside it, 404 for a timeline without links |
| HTML | `<div class="timeline-wrapper">`, the `<map>` only when there are areas, `<img>` with `usemap` only then |
| Allowed in an area | `shape`, `coords`, `href`, `nohref`, `alt`, `tabindex`, `title`; another one, or an `href` of an unknown protocol, takes the whole area out (`<!-- illegal element removed -->`) |
| Errors | an error in the text gives a box in place of a picture; then there is no `.svg` |

**Sizes** (`CoreParserFunctions::pagesize`, `CoreMagicVariables`): `{{PAGESIZE:page}}` the bytes of the page's latest revision by the rules of the page's language, with `|R` plain; 0 for no page, a bad title, another wiki; it counts as an expensive function and is 0 over the limit. `{{REVISIONSIZE}}` the bytes of the revision shown, plain.

## Review Focus

- A hostile `.map` file, or one for another timeline: nothing of it reaches the page but allowed areas.
- An image map whose picture is missing, is no picture, has size 0, or comes from Commons: MediaWiki's message, never a broken `usemap`.
- Two equal image maps on a page, one in a template with arguments, one in a gallery or in a footnote: names equal, footnotes of a caption counted once.
- Thousands of areas or of timelines: bounded time, and one question for all timelines of a page, not one each in turn.
- A wiki without the extension (no tag in `site.markupWords`): the tag stays text or the problem `NoTag`, as today.
- `{{PAGESIZE:}}` of a page that a module has also loaded: no second question; over the limit of expensive calls 0, not a problem.

### Task 1: Sizes

**Files:** Modify in `wikitext/expand`: `PageSource.scala`, the functions of pages and of the revision; `wikitext/api`: `LiveWiki` and what answers for it. Test: `PageFunctionsSpec` or its kin, saved cases `size-*`.

**Interfaces:** Produces `PageSource.sizes(titles: Vector[PageTitle]): Map[PageTitle, Long]`, 0 for a page that is not there; one the source does not know about is left out, as everywhere there, and its call is a problem. By default from the texts of `pages`, in UTF-8 bytes. `{{REVISIONSIZE}}` needs nothing new: it is the bytes of the text given to `expand`.

- [x] **Step 1:** cases for the judge: a page, a missing one, a special one, a redirect, one of another wiki, a bad title, an empty name, `|R`, a number that is grouped, over the limit, the page itself; `{{REVISIONSIZE}}` of a saved page and of a preview. Save MediaWiki's answers.
- [x] **Step 2:** see them fail; implement; see them pass. `LiveWiki.sizes` asks `Info`'s `length` for all at once and keeps it as other facts.
- [x] **Step 3:** commit.

### Task 2: Image maps

**Files:** Create `wikitext/html/…/files/ImageMaps.scala` (reading the lines), `ImageMapHtml.scala`. Modify `PageTags.scala`, `Pictures` where the picture's HTML is made, the list of messages. Test: `ImageMapsSpec`, `html/image-maps.jsonl`.

**Interfaces:** Consumes `TagPlace`, `Pictures`. Produces no public type; `Rendered.links`, `files`, `webLinks` have the map's.

- [x] **Step 1:** about 150 cases for the judge, a few for each row of the table, each error among them, with `thumb`, `frame`, `frameless`, `none`, a caption with a link and a footnote, `desc` in the wiki's language, rounding at .5 and negative numbers in `poly`.
- [x] **Step 2:** see them fail; implement; every case equal to the byte or in `DECISIONS.md` with its reason.
- [x] **Step 3:** hostile and random pages of `HtmlCheck` get the tag; MediaWiki's own tests of ImageMap (`imageMapParserTests.txt`) join `ParserTestsSpec`, downloaded at the commit of 1.47 as the others are.
- [x] **Step 4:** commit.

### Task 3: Timelines

**Files:** Create `wikitext/html/…/Timelines.scala`. Modify `PageSource.scala`, `PageTags.scala`, `Problem.scala`, `LiveWiki`. Test: `TimelinesSpec`, `html/timelines.jsonl` (live answers for made-up texts, saved once by a script beside the others, one request at a time).

**Interfaces:** Produces `PageSource.timelines(names: Vector[String]): Map[String, TimelineFile]`, where `TimelineFile` is `Drawn(areas: Option[String])` or `NotDrawn` and a name that is left out was not looked at (the default); `Problem.Kind.TimelineNotSeen`, `TimelineNotDrawn`.

- [x] **Step 1:** a test of the hash with the two texts tried, one with letters of other scripts and one of nothing; see it fail; implement `Timelines.nameOf(text: String): String`.
- [x] **Step 2:** tests of the areas: allowed, forbidden attribute, `javascript:`, broken XML, entities, a file of 5 MB, empty; see them fail; implement by the table.
- [x] **Step 3:** the tag as a whole against the live answers, and each of the three states (not looked at, not drawn, drawn).
- [x] **Step 4:** `LiveWiki.timelines` asks the host of uploads for the picture (`HEAD`) and the areas only of a text with `[[` or `link:`, all of a page at once but at most 3 together, with the project's User-Agent, 10 s and 5 MB at most, and keeps them for good, since the text gives the name. Only for a wiki whose uploads lie on `upload.wikimedia.org`. A failure is `TimelineNotSeen`, not an exception.
- [x] **Step 5:** commit.

### Task 4: Real pages and documents

- [x] **Step 1:** the 200 Ukrainian articles again. Expected: 199 without a problem, or the reason of each other one; image maps equal to the judge's to the byte, timelines to the live wiki's.
- [x] **Step 2:** 100 random pages of the Crimean Tatar Wikipedia that have an image map, against the judge. (There are 13; 100 random Ukrainian articles stand in for the rest: [the note](../../research/2026-12-30-wikitext-image-maps-timelines.md).)
- [x] **Step 3:** time of a page with neither tag: no change beyond noise.
- [x] **Step 4:** `DECISIONS.md` of the three modules, the design, `docs/parser-features.md` made again, CLAUDE.md, a note in `docs/research/`. All checks. Commit.

## Not in this plan

The drawing of timelines; `{{PAGESIZE:}}` for other wikis; the message `Wikibase-SortedProperties`, which the last of the 13 articles lacks.
