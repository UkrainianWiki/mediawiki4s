# Small Functions of Four More Wikis Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the functions that kept pages of German Wikivoyage and of the Dutch, Hindi and Spanish Wikipedias from being MediaWiki's: template styles from Lua, addresses of files, formatted dates, protection, revisions' times, the wiki's numbers.

**Architecture:** two are texts made of what we already have. The other three need facts that only a wiki has; `PageSource` learns one question for each kind of fact, and the functions that read the same fact come with it. Lua's own libraries for these facts read the same answers.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md).

**When:** on `main` once the image maps (branch `renderer-gaps`) and the small gaps (branch `wikitext-small-gaps`) are merged; both change `PageSource` and `LiveWiki`. One pull request.

## What was found

Ten random pages of each wiki, 2026-12-30, with the small gaps closed. Every page that was not MediaWiki's told a problem:

| Wiki | HTML the same | What the others lack |
| --- | --- | --- |
| German Wikivoyage | 1 of 10 | `mw.ext.TemplateStyles` (9), one of them also `{{REVISIONTIMESTAMP}}` |
| Dutch Wikipedia | 7 of 10 | `{{#formatdate:}}` (2), `{{filepath:}}` (1) |
| Hindi Wikipedia | 8 of 10 | `{{filepath:}}`, `{{NUMBEROFUSERS}}` |
| Spanish Wikipedia | 8 of 10 | `{{PROTECTIONEXPIRY:}}`; a timeline, which `renderer-gaps` has |

Ten pages are too few for a share. The counts of whole wikis (`parser-features/use/`) tell what matters: pages that name the function themselves or by a template, whether or not it is reached:

| Function | Highest | Its family |
| --- | --- | --- |
| `filepath` | trwiki 39%, bnwiki 18%, zhwiki 7.5% | |
| `formatdate` (`dateformat`) | enwiktionary 15%, zhwiktionary 3% | |
| `revisiontimestamp` | hewiki 0.8% | `revisionday2`, `revisionmonth`, `revisionyear`: dewikisource 13% |
| `protectionexpiry` | jawiki 0.9%, enwiki 0.8% | `protectionlevel`: ukwikisource 90% |
| `numberofusers` | fawiki 0.01% | `numberofarticles` and five more, on 21 of the wikis counted, always rare; 29 of Scribunto's own tests are of `mw.site.stats` |

## Decided here, for the owner to look at

1. **Each comes with its family.** `PROTECTIONLEVEL` reads the same answer as `PROTECTIONEXPIRY`, `REVISIONYEAR` the same as `REVISIONTIMESTAMP`, and so on; one alone would cost nearly as much.
2. **The numbers of a wiki change every minute**, so a page that shows them is never exactly the wiki's. `LiveWiki` keeps them for an hour, as MediaWiki does for these variables. A source that does not know them leaves the call as it is, with a problem, as now.
3. **Dates are formatted without a reader's preference**: we have no reader, so MediaWiki's `default` holds, and the function's own second argument.
4. **`{{PAGESINCATEGORY:}}` is not here**, though ukwiki has it on 31% of its pages and the English Wikivoyage on 92%: nearly all are in branches that no page reaches (199 of our 200 Ukrainian articles have no problem without it). It would be one more question to the source, and may follow.
5. **Not here:** formulas (`<math>`), the biggest gap left (srwiki 39%, enwiki 26%), which get a plan of their own.

## Global Constraints

- MediaWiki 1.47.1 with the extensions at `REL1_47` decides. Every new case is saved from the judge (`scripts/wikitext-truth.sh`); made-up texts only.
- What we do not know is told as a `Problem`; nothing new is silent. Nothing fails but by what the `PageSource` throws.
- A new method of `PageSource` has a default that knows nothing, so that a source written before keeps its answers and the functions stay problems with it.
- Where MediaWiki counts an expensive call, so do we; what a page asked for is in `Used` as MediaWiki lists it (`templates` of `action=parse`).
- The API in Lua's `mw.title` and `mw.site` gives the same facts as the functions, from the same answers.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in the module's `DECISIONS.md`; no wiki's page in the repository; never merge without the owner's word.

## Facts read in the sources (1.47.1; TemplateStyles at REL1_47)

| what | how |
| --- | --- |
| `mw.ext.TemplateStyles.link(title)` | calls the parser function `#tag:templatestyles` with an empty content and `src` = `title`; the Lua file is 20 lines, loaded with every module (`package.loaded` too). It gives a strip marker, so in `expandtemplates` the tag itself |
| `filepath` | `(name, a, b)`: `a` is a size and `b` may be `nowiki`, or the other way round when `a` is `nowiki`. The size is read by `parseWidthParam` (`200`, `200px`, `200x100px`, `x100`). A file that is not there gives an empty text; one that cannot be scaled its whole address. The original's address is `getFullUrl`, the thumbnail's is expanded protocol-relative |
| `formatdate` | seven forms are recognised by the months' names and abbreviations of the page's language (`j F Y`, `Y, j F`, `F j, Y`, `Y F j`, `j F`, `F j`, `y-m-d`), any case, a space or `_` between; the text must be the date alone. `default` changes nothing in the order but writes the month's full name; `dmy`, `mdy`, `ymd`, `ISO 8601` as second argument choose one. The result is `<span class="mw-formatted-date" title="{ISO}">…</span>`; years `BC`; what is no date stays as it is |
| `protectionexpiry`, `protectionlevel` | `(action, title)`, the page itself without a title; expensive for another page whose restrictions are not loaded. A page's own protection only, not what it has from a cascading page |
| `revisiontimestamp` and its parts | for the page itself the time of the revision that is rendered or, unsaved, the time now; for another page its last revision's, which is expensive and lists the page among the templates. In the wiki's time zone. `revisionday` is without a leading zero, `revisionday2` with one; `revisionmonth` the same with `revisionmonth1` without |
| `numberof…` | written by the page's language, plain with `R`; `numberingroup` takes a group's name, and the wiki tells it by `siprop=usergroups` with `numberingroup` |
| `mw.site.stats` | `loadStats` is asked as Scribunto's Lua file loads; `users`, `activeUsers`, `edits`, `articles`, `files`, `pages`, `admins`, and `pagesInCategory`, `pagesInNamespace`, `usersInGroup` |

## Review Focus

- `{{filepath:}}` of a name with `Файл:` before it, `?`, quotes, a size of 0, over the original, not a number, a drawing with a language, a file of a kind we do not show (`.ogg`, `.pdf`): the address as MediaWiki writes it, or a problem, never an invented one.
- `{{#formatdate:}}` in a language whose month names have a point or a capital in the middle (Turkish `İ`), in the genitive, or are equal to their abbreviations; the 31st of February; year 0; a date with a link; ten thousand dates.
- A page that asks for its own revision's time while it is only previewed: MediaWiki gives the time now.
- `{{PROTECTIONEXPIRY:edit}}` of a page that is not protected, not there, protected from creation, or protected by cascade.
- `mw.ext.TemplateStyles.link` with a title that is not there, no style sheet, `nil` or a number; twice for the same sheet in one page.

---

### Task 1: Template styles from Lua

**Files:**
- Create: `wikitext/lua/src/main/resources/…/lua/scribunto/mw.ext.TemplateStyles.lua` (MediaWiki's file unchanged, GPL-2.0-or-later, named in the folder's NOTICE)
- Modify: `ScriptRun` and what gives its libraries; `scripts/scribunto-files.sh`; `wikitext/html/DECISIONS.md` line on the library
- Test: `modules/template-styles.jsonl` (saved), a page of it in `SavedHtmlSpec`

**Interfaces:**
- Consumes: the way in which `frame:extensionTag` makes a tag
- Produces: `mw.ext.TemplateStyles.link(title: string): string`, there when the wiki has the tag `templatestyles`; else `NoLuaLibrary` as now

- [x] Save cases from the judge: a sheet with and without `Шаблон:`, one missing, no style sheet, `nil`, a number, `require 'mw.ext.TemplateStyles'`, the same sheet by the tag and by the module
- [x] See `SavedModulesSpec` fail with `NoLuaLibrary(mw.ext.TemplateStyles)`
- [x] Add the file and `makeTag`, by the code that `extensionTag` uses
- [x] Specs of `wikitextLua` and `wikitextHtml` pass; commit

### Task 2: Addresses of files

**Files:**
- Create: `wikitext/expand/src/main/scala/…/expand/FileAddress.scala`
- Modify: `Templates.scala`; `ExpansionSite` or `Expander` gets the wiki's `FileRules` as an option
- Test: `expansions/file-paths.jsonl`

**Interfaces:**
- Consumes: `PageSource.files(names): Map[FileName, FileAnswer]`, `title.FileRules.thumbnail`
- Produces: the function `filepath`; a problem `NoFunction(filepath)` without `FileRules`

- [x] Save cases: each form of the arguments, sizes as in the review focus, a drawing, a photo, missing, redirected, a file of the wiki and one of Commons, `nowiki`
- [x] See them fail; write `FileAddress`; the files of a page are asked for in one question where they are known beforehand
- [x] Specs pass; commit

### Task 3: Formatted dates

**Files:**
- Create: `wikitext/expand/src/main/scala/…/expand/DateForms.scala`
- Test: `DateFormsSpec`, `expansions/date-forms.jsonl`, and a group `formatdate` in the cases of all languages

**Interfaces:**
- Consumes: `LanguageRules` (the names and abbreviations of months)
- Produces: `DateForms(rules).written(text: String, preference: Option[String]): String`; the function `formatdate` with its other name `dateformat`

- [x] Save cases: each of the seven forms with each preference, `BC`, wrong months and days, spaces and `_`, text around a date, and one date in every language (`save-languages`)
- [x] See them fail; read a date without a regular expression built of a page's text; write the span
- [x] Specs pass, a hostile text of 1,000,000 characters under a second; commit

### Task 4: Protection

**Files:**
- Modify: `PageSource.scala`, `PageFacts.scala`, `lua/scribunto/TitleFunctions.scala`, `api/LiveWiki.scala`
- Test: `expansions/protection.jsonl`, `modules/protection.jsonl`, `LiveWikiSpec`

**Interfaces:**
- Produces: `PageSource.protections(titles: Vector[PageTitle]): Map[PageTitle, Vector[OwnProtection]]` with `OwnProtection(action: String, level: String, expiry: Option[Instant])` (`None`: without an end), default empty; functions `protectionlevel`, `protectionexpiry`; `mw.title`'s `protectionLevels`

- [x] Save cases on pages that the judge protects (edit, move, create; with and without an end; by cascade), of the page itself and of another, and one over the limit of expensive calls
- [x] See them fail; the source's question, the functions, Lua; `LiveWiki` asks `prop=info` with `inprop=protection` and leaves out those with a `source`
- [x] Specs pass; commit

### Task 5: Times of revisions, and who made them

**Files:**
- Modify: `PageFacts.scala`, `PageSource.scala`, `api/ShownPage.scala`, `api/LiveWiki.scala`
- Test: `expansions/revisions.jsonl`, `api/answers.jsonl`

**Interfaces:**
- Consumes: `PageState`, and the size and number of a page's revision that `renderer-gaps` keeps for `REVISIONSIZE`
- Produces: `PageSource.revisions(titles: Vector[PageTitle]): Map[PageTitle, LastRevision]` with `LastRevision(at: Instant, user: Option[UserTarget.Actor])` (`None`: hidden), default empty; functions `revisiontimestamp`, `revisionday`, `revisionday2`, `revisionmonth`, `revisionmonth1`, `revisionyear`, `revisionuser`, each also as a variable without a title

- [x] Save cases: the page itself saved, previewed and at an older revision, another page, one missing, in a wiki whose time zone is not UTC
- [x] See them fail; write; `REVISIONUSER` of an unsaved page is a problem, as `REVISIONID` is
- [x] Specs pass; commit

### Task 6: The wiki's numbers

**Files:**
- Create: `wikitext/expand/src/main/scala/…/expand/WikiNumbers.scala`
- Modify: `PageSource.scala`, `lua/scribunto/SiteFunctions.scala`, `api/LiveWiki.scala`; `api/core/…/modules/SiteInfo.scala` (a request of its own, as `markupWords` is)
- Test: `expansions/numbers-of-wiki.jsonl`, `SiteInfoSpec`, `ScribuntoSuiteSpec`

**Interfaces:**
- Produces: `PageSource.numbers: Option[WikiNumbers]`, default `None`; `WikiNumbers(pages, articles, edits, files, users, activeUsers, admins: Long, inGroups: Map[String, Long])`; `wiki.site.numbers`; functions `numberof…` and `numberingroup`; `mw.site.stats` but for `pagesInCategory` and `pagesInNamespace`, which stay `NoLuaFunction`

- [x] Save cases with the judge's numbers given to the case, plain and with `R`, in Ukrainian, Hindi and Arabic; a group that is not there
- [x] See them fail; write; Lua's file asks for the numbers as it loads, so a page whose modules never use them must not cost a request: they are fetched at the first use
- [x] The tests of `SiteLibrary` in `suites/` lose their exceptions as far as they pass; commit

### Task 7: Real pages and documents

- [x] Compare the four wikis' pages again, before and after, with the scripts of the trial; 20 new random pages of German Wikivoyage and of the Turkish Wikipedia, drawn before anything is run on them
- [x] The 200 Ukrainian articles: nothing changes, and the source is asked no more than before
- [x] `DECISIONS.md` of `expand`, `lua`, `html`; `parser-features` made anew; the trial's note gets a paragraph
- [x] All tests under `wikitext/` and of `core`, scalafmt, scalafix, `compatCheck`, `make.py --check`, private strings; then the independent review and the pull request
