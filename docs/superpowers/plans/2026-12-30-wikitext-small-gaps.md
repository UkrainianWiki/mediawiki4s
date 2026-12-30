# Small Gaps of the Nine-Wiki Trial Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** close what the trial on nine wikis found beside languages, coordinates and page indicators: functions that write nothing, messages that we do not fetch, the maps of Wikivoyage, and the differences that no problem tells.

**Architecture:** `PageSource` learns to answer for messages when a page asks for one, so no list has to foresee them. What a wiki tells of its functions and switches decides which words are taken; one that we lack is told. Wikivoyage's maps are two settings of the maps that we have.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md); the findings are in the trial's note, `docs/research/2026-12-29-other-wikis-trial.md` (pull request 207).

**When:** on `main` once coordinates and indicators (branch `wikitext-coordinates`) are merged. It can be built beside the plan of image maps and timelines: both add to `PageSource`, `LiveWiki` and `DECISIONS.md`, and whichever is merged second takes the other in. One pull request.

## What it should give

Shares of the trial's pages (nine wikis) that have the gap:

| Gap | Expansion | HTML | Task |
| --- | --- | --- | --- |
| Functions that write nothing | 20% | 21% | 1 |
| Messages outside our list | 9% | 9% | 3 |
| Maps of Wikivoyage | – | 9% | 5 |
| Switches of extensions, untold | – | 11 pages | 2 |
| Labels of footnote groups, untold | – | 3 pages | 4 |
| `{{PAGEBANNER:}}` taken for a template | 2 pages, more behind other gaps | same | 1 |
| JSON pages by their content model, a picture's `link=fr:…`, `<nowiki>` in a citation | 1 or 2 pages each | | 6 |

`{{SHORTDESC:}}` alone is on 94% of the pages of the English Wikipedia (`parser-features/use/`), `{{#isin:}}` and `{{#assessment:}}` on 92 to 93% of the English Wikivoyage's.

## Decided here, for the owner to look at

1. **Messages are asked for when a page needs them**, not all fetched at the start: the German Wikipedia has 37,440 messages, 6.8 MB of JSON, of which a page needs a few. The usual ones are still fetched together, so most pages ask for nothing more. A message that a page needs beyond them costs one request, once in 5 minutes.
2. **A page asks for messages one at a time**, where its text comes to them. Labels of footnote groups are the exception: all groups of a page are asked for together.
3. **What the small functions tell the wiki is not kept** (the short description, the pages "is in", the assessments, the banner). It is no part of the text or its HTML: skins and other extensions show it. A caller who wants it has a follow-up, told in `DECISIONS.md`.
4. **Maps of Wikivoyage are its server's pictures and links**, as MediaWiki's HTML has them. The interactive map with its layers is a script of the wiki and not ours.

## Global Constraints

- MediaWiki 1.47.1 with the extensions at `REL1_47` decides. New cases are saved from the judge (`scripts/wikitext-truth.sh`), whose image gets the extensions of task 1 and Kartographer's settings of task 5; made-up texts only.
- What we do not know is told as a `Problem`; nothing new is silent. Nothing fails but by what the `PageSource` throws.
- A new method of `PageSource` has a default that knows nothing, so that a source written before keeps its answers.
- Texts of messages are wikitext or HTML by the same rule as today; a message is never taken as safe because the wiki sent it.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in the module's `DECISIONS.md`; no wiki's page or message in the repository; never merge without the owner's word.

## Facts read in the sources and on the wikis (2026-12-30)

| what | how |
| --- | --- |
| `shortdesc`, `isin`, `assessment`, `related`, `insider`, `PAGEBANNER` | give an empty text always. `shortdesc` and `PAGEBANNER` are called without `#`, the others with it |
| Which wiki has which | `siprop=functionhooks`: a wiki lists only what it has. All wikis asked have the magic words of all, so the word alone proves nothing: the German Wikipedia knows the word `SHORTDESC` and has no such function |
| Whether a function needs `#` | no wiki tells it. `FunctionsWithoutHash` of `modules.SiteInfo` is kept by hand and lacks `PAGEBANNER` |
| Switches | `siprop=doubleunderscores` lists the names of all, those of extensions with them: `disambiguation`, `notalk`, `archivedtalk`, `noglobal`, `nomediaviewercarousel`, `expectedUnconnectedPage`. The three wikis asked have the same 22 |
| A message that is not there | `allmessages` answers `missing`; `{{int:…}}` then writes `⧼Dot-separator⧽`. The German Wikipedia has no `dot-separator`, the Polish one has `cite_link_label_group-infobox` |
| Kartographer on Wikivoyage and mediawiki.org | `wgKartographerWikivoyageMode` and `wgKartographerUseMarkerStyle` are on ([the settings](https://noc.wikimedia.org/conf/InitialiseSettings.php.txt)); no other wiki may turn them on |
| Its groups | `group` matches `/^[\w ]+$/u`; `show` is a list of such names with commas. The shown ones are those of `show`, then `group`, then the map's own when it has data without a `group`; each once. All go into `data-overlays` and the picture's `groups` |
| Its colours | a `<maplink>` whose first marker has `marker-color` gets the class `mw-kartographer-autostyled` and `background-color: #…; color: …`, dark or light by the luminance of the background |

## Review Focus

- An argument of a function that writes nothing has a footnote, a category or a template in it: it counts as in MediaWiki, though its text goes away.
- A wiki has a page `PAGEBANNER:…` or a template of the name, and not the function: the call stays a template's.
- A message's key comes from the page and is hostile: `|`, a line break, `../`, 300 bytes, a first letter in capitals. It asks for one message or for none, never for another request.
- A message that asks for itself (`{{int:a}}` in `a`): the wiki's own limit of depth ends it.
- A `group` or `show` with a quote, `&` or a letter of another script: escaped in the attribute, encoded in the address.

---

### Task 1: Functions that write nothing, and functions that we lack

**Files:** Create `wikitext/expand/…/Silent.scala`. Modify `Functions.scala`, `core/…/modules/SiteInfo.scala`, `docker/wikitext/Truth.php`. Test: `SilentSpec`, `SiteInfoSpec`, `SavedExpansionsSpec`.

**Interfaces:** Produces `Silent.ById: Map[String, PlainCall => Result]` for the six ids of the table. In `SiteInfo`, `FunctionsWithHash: Set[String]` beside `FunctionsWithoutHash`; a function in neither gets both words, `#name` and `name`.

- [ ] **Step 1:** saved cases of each of the six: empty, with several arguments, with a footnote, a category, `<nowiki>` and a call in an argument, `{{SHORTDESC:a|noreplace}}`, a call on a line of its own (which line breaks stay).
- [ ] **Step 2:** see them fail; implement; equal to the byte.
- [ ] **Step 3:** tests of `SiteInfo`: `PAGEBANNER` has the word without `#`; a made-up `examplehook` has both; `if` only `#if`. Test of the expansion: `{{examplehook:a}}` and `{{#examplehook:a}}` stay as written with `NoFunction("examplehook")`, and on a wiki that does not list it the first is a template's call.
- [ ] **Step 4:** see them fail; implement. `FunctionsWithHash` is made from what the ten wikis of `MarkupWordsIntegrationSpec`'s list and the English Wikivoyage list, each word called both ways once by hand; that spec asks two wikis again.
- [ ] **Step 5:** commit.

### Task 2: Switches of extensions

**Files:** Modify `model/…/title/MarkupWords.scala`, `core/…/modules/SiteInfo.scala`, `wikitext/html/…/Switches.scala`. Test: `SwitchesSpec`, `SiteInfoSpec`, `PassSpec`.

**Interfaces:** `MarkupWords` gains `switches: Set[String]`, MediaWiki's ids. `Switches` reads those of the wiki; `Rendered.switches` tells them.

- [ ] **Step 1:** tests: `a __DISAMBIG__ b` on a wiki with `disambiguation` gives `a  b` and the id, on one without it the text stays; the order of MediaWiki's passes holds with the new ones.
- [ ] **Step 2:** see them fail; implement. A wiki that does not know `doubleunderscores` (it answers with a warning) gets MediaWiki's own 16, as today.
- [ ] **Step 3:** `markupUsed` and `parser-features` still name the switches as before.
- [ ] **Step 4:** commit.

### Task 3: Any message that a page asks for

**Files:** Modify `PageSource.scala`, `Run.scala`, `Templates.scala`, `Texts.scala`, `lua/…/MessageFunctions.scala`, `api/…/LiveWiki.scala`. Test: `MessagesSpec` (new, in `expand`), `MessageFunctionsSpec`, `LiveWikiSpec`.

**Interfaces:**

```scala
/** What a source knows of messages; one that is left out it does not know about. */
def messages(@unused keys: Vector[String]): Map[String, MessageAnswer] = Map.empty

enum MessageAnswer:
  case Found(text: String)
  case Missing
```

`Run.messageOf(key: String): Option[MessageAnswer]`: `ExpansionSite.messages` first, then the source, each key asked for once a page. All places that read `site.messages` today go through it.

- [ ] **Step 1:** tests of `{{int:Dot-separator}}` for each answer: found, with `$1` and with a call in it; missing, `⧼Dot-separator⧽`; not known, the call as written with `MessageNotKnown`. The same for `{{MediaWiki:…}}`, `mw.message.new(…):plain()`, `:exists()`, and a list of keys of which the first is missing (`mw.message.newFallbackSequence`), which today cannot go on.
- [ ] **Step 2:** see them fail; implement.
- [ ] **Step 3:** a scripted `LiveWiki`: a key of the usual ones asks for nothing; another is asked for once and kept for 5 minutes, a missing one too; a key with `|` is sent in MediaWiki's form for such values (U+001F) and one over 255 bytes is `Missing` without a request; a wiki that does not answer leaves it out.
- [ ] **Step 4:** the hostile keys of the Review Focus.
- [ ] **Step 5:** commit.

### Task 4: Labels of footnote groups

**Files:** Modify the package `html.cite`, `CiteMessages.scala`. Test: `cite` specs, `SavedHtmlSpec`.

**Interfaces:** Consumes `Run.messageOf`, `PageSource.messages`.

- [ ] **Step 1:** cases: `<ref group="infobox">` with labels, more footnotes than labels (MediaWiki's error), a group without a message (numbered plainly, no problem), one that the source does not know about (numbered plainly, `MessageNotKnown`), a group named by a number.
- [ ] **Step 2:** see them fail; implement. The groups of a page are asked for in one question before the first label is written.
- [ ] **Step 3:** the line on six usual groups in `html/DECISIONS.md` goes. Commit.

### Task 5: Maps of Wikivoyage

**Files:** Modify `MapRules.scala`, `maps/MapArguments.scala`, `MapData.scala`, `MapTags.scala`, `MapHtml.scala`, `api/…/MapsOfWikis.scala`. Test: the `maps` specs, `html/maps` cases saved with both settings on.

**Interfaces:** `MapRules` gains `groups: Boolean` and `markerColours: Boolean`; `MapRules.ofWikimedia(domain, specialPage)` sets both for Wikivoyage and mediawiki.org. `MapsOfWikis` no longer leaves these out.

- [ ] **Step 1:** saved cases with both on: `group` alone, `show` with three names and spaces, both with one name twice, data with a `group` and without, two tags of one group (numbers of the markers go on), wrong names (MediaWiki's errors), the same text with both off.
- [ ] **Step 2:** saved cases of colours: `#abc`, `ABCDEF`, a wrong one, one at each side of the luminance limit, the second marker coloured and the first not.
- [ ] **Step 3:** see them fail; implement by the table; equal to the byte.
- [ ] **Step 4:** hostile group names in `HtmlCheck`'s pages. Commit.

### Task 6: Three small ones

**Files:** `PageSource.scala`, `lua/…/Host.scala`, `LiveWiki.scala`; `files/FileOptions.scala`, `LooseLinks.scala`; the hidden data of citations. Each with its spec.

- [ ] **Step 1: JSON pages.** `PageSource.models(titles: Vector[PageTitle]): Map[PageTitle, String]`, asked only for a page that `mw.loadJsonData` names and whose title does not already say that it is JSON. `json` is read; another model fails as MediaWiki's; not known is a `Problem`, where today nothing is told. `LiveWiki` keeps the model with the page's text, so it costs no request.
- [ ] **Step 2: a picture's `link=fr:Exemple` on the French wiki** leads to its own page: the prefix of the wiki itself (`isLocal`, `isThisWiki`) is dropped as for a link in the text. Cases with the wiki's own prefix, another's, and `:fr:`.
- [ ] **Step 3: `<nowiki>` in a citation's title:** first find in MediaWiki's source where the tag goes from the hidden data (`COinS`), with a small case for the judge; then fix it there.
- [ ] **Step 4:** a commit for each.

### Task 7: Real pages and documents

- [ ] **Step 1:** the trial's 225 pages again (`./ours.sh`, `scripts/better.py`): shares before and after in percent for each wiki; no page worse. These pages have been studied, so the figures show progress and are no score.
- [ ] **Step 2:** 10 new random pages of each of four wikis that were not in the trial (Spanish, Dutch and Hindi Wikipedia, German Wikivoyage), written down before anything is run: only whether the gaps of this plan are gone, and what new ones are told or silent.
- [ ] **Step 3:** the 200 Ukrainian articles: none worse, and no more requests for a page than before, but for messages outside the usual ones.
- [ ] **Step 4:** `DECISIONS.md` of the modules, `docs/parser-features.md` made again, CLAUDE.md, a part of the trial's note that tells what is closed. All checks. Commit.

## Not in this plan

- `mw.date` and other parts of 1.48, on 4 of the 225 pages: they come with the judge's next version.
- `{{#language:}}` and Arabic's digits: the plan of the languages. `<poem>`, `{{PAGESINCATEGORY:}}`: on 1% of the pages or fewer.
- Asking for many pages at once when modules look only for redirects: with the performance task.
- What the small functions tell the wiki (decision 3).
