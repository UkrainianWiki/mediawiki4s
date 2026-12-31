# The Other Two Fields of a Title Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `mw.title`'s `pageImage` and `pageAssessments` give MediaWiki's answers.

**Architecture:** each is a question of `PageSource` that modules ask through `Templates`, as `isDisambiguation` is. `LiveWiki` answers the first by the binding `PageImages`, the second by a new binding whose parameters are generated from a set recorded from the English Wikipedia.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the short design](../specs/2026-12-31-title-fields-design.md).

**When:** after task 3 of [poems and pages of disambiguation](2026-12-31-wikitext-poem-disambiguation.md) is on `main`. Three pull requests, one a task, each from `main` after the one before is merged.

## Global Constraints

- MediaWiki 1.47.1 decides, with PageImages as it is in the image `mediawiki:1.47` and PageAssessments at `ab5421edffb9762c92656a5b02f2c9010732daf6` (`scripts/extension-source.sh`). Cases are saved by `scripts/wikitext-truth.sh`; made-up texts only.
- The answers saved before stay as they are.
- A new method of `PageSource` has a default that knows nothing. What we do not know is a `Problem`.
- Generated code and its set are in a pull request of their own. A snapshot is never edited by hand.
- Before a folder is changed, its `CLAUDE.md` is read; warnings are fatal.

`{P}` stands for `src/main/scala/ua/org/wikimedia/mediawiki4s`, `{T}` for `src/test/scala/ua/org/wikimedia/mediawiki4s`.

## Facts read in the sources

| What | How |
|---|---|
| `LuaPageImageResolver` | `nil` without a count when the title cannot be a page; else the call counts as expensive, the page itself makes the answer depend on its revision, and the answer is `getPrefixedText()` of the file. No template is noted |
| `PageImages::getImage` | a file's page is its own image, when the file is there; else `page_image` of the page, and `page_image_free` without it; `nil` for a page that is not there. A redirect is not followed |
| `prop=pageimages` | the default licence is `free`: `pilicense=any` chooses as `getImage` does. The name has underscores. It does not ask whether the file is there. A wiki without the extension does not know the module, and the binding fails with `ModuleUnavailable`: `LiveWiki` gives `None`, with a case in `LiveWikiSpec` |
| `LuaProjectsAttributeResolver` | an empty table without a count when the title or its talk page cannot be a page; else the talk page is among the templates, the call counts as expensive, and the answer is for the number of the title itself: `{project} = { class = …, importance = … }`. An empty table for a page that is not there |
| `getAllAssessments` | subprojects are always in it, so the API needs `pasubprojects=1`. A wiki without subprojects answers that with a warning alone (seen on the French Wikipedia) |
| `prop=pageassessments` | an object by project; `palimit` counts the rows of all pages, at most 500, so an answer may go on |

## Review Focus

- **A page that has both images, a free one and a better one that is not free**: the better one. Cases and `LiveWikiSpec` of task 1.
- **A redirect**: its own answer, never that of the page it leads to, unlike `isDisambiguationPage`. Cases of tasks 1 and 3.
- **More than 500 rows for one batch of pages**: every row, in the page's own table. `PageAssessmentsSpec` of task 3.
- **A project whose name is a number, has a `/` or an apostrophe**: the key that MediaWiki gives. Cases of task 3.
- **A wiki without the extension**: `nil`, no request and no problem for assessments; `nil` for the image. `TitleFieldsSpec` and `LiveWikiSpec`.

---

### Task 1: `pageImage`

**Files:**
- Modify: `wikitext/expand/{P}/wikitext/expand/{PageSource,Templates,Expansion,Scripting}.scala`, `wikitext/lua/{P}/wikitext/lua/scribunto/TitleFunctions.scala`, `wikitext/api/{P}/wikitext/api/LiveWiki.scala`, `build.sbt` (`wikitextApi` depends on `extWikimedia`), `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh`, `wikitext/expand/{T}/wikitext/expand/PageCase.scala`, `wikitext/lua/{T}/wikitext/lua/{SavedModulesSpec,TitleFieldsSpec}.scala`, `wikitext/api/{T}/wikitext/api/LiveWikiSpec.scala`, `wikitext/{lua,api}/DECISIONS.md`, `wikitext/api/README.md`
- Create: `wikitext/lua/src/test/resources/modules/page-images.jsonl`

**Interfaces:**
- Consumes: `getAttributeValue` with its match on the field, `isOfPages`, the rows that `Truth.php` writes for each case (task 3 of the plan before)
- Produces:
  - `PageSource.pageImages(titles: Vector[PageTitle]): Map[PageTitle, Option[FileName]]`, default `Map.empty`: `None` for a page that has none or is not there; one the source does not know about is left out
  - `Templates.pageImage(title: Title): Option[FileName]`, `ScriptPage.pageImage(title: Title): Option[FileName]`, else `notKnownTo`. The title of a file is answered by `filesExist`
  - `PageCase.pageImages: Map[PageTitle, FileName]`, from `"pageImages":{"{title}":"{file}"}` of a line

- [ ] **Step 1: the judge.** With `"silent":true` the wiki has PageImages too; `Truth.php` writes a row `page_image` of `page_props` for each of `"pageImages"`. Save `html/silent.jsonl` and `modules/disambiguation.jsonl` anew outside the repository. Expected: the same files.
- [ ] **Step 2: save the cases:** a page with an image, without, missing, the page itself, a redirect; the title of a file that is there and of one that is not; a special page, `Media:`, another wiki; a wiki in Ukrainian (`Файл:`); a name with spaces and apostrophes; the limit of expensive calls.
- [ ] **Step 3: write the tests.** `SavedModules.pageImages`; in `TitleFieldsSpec` `pageImage` leaves the vector of fields that are not here and gets `PageNotKnown`. `LiveWikiSpec`:

```scala
it should "tell the image of a page, the better one of two" in:
  // one step: prop=pageimages, piprop=name, pilicense=any, no redirects; A has "A_b.jpg", B none, C is missing
  asked.live.source.pageImages(names) shouldBe
    names.zip(Vector(Some(FileName("A b.jpg")), None, None)).toMap
  asked.isWhole()
```

- [ ] **Step 4: see them fail.** Run: `sbt "wikitextLua/testOnly *SavedModulesSpec *TitleFieldsSpec" "wikitextApi/testOnly *LiveWikiSpec"`. Expected: `pageImages` is not found.
- [ ] **Step 5: write it**, `LiveWiki` with a `Kept` of its own as `protections` has.
- [ ] **Step 6: see them pass**, with `sbt wikitextExpand/test wikitextLua/test wikitextApi/test`.
- [ ] **Step 7: documents, check, commit** `feat: mw.title's pageImage`: the gaps of the design in both `DECISIONS.md`; `sbt scalafmtCheckAll scalafmtSbtCheck`, `sbt "scalafixAll --check"`, `sbt compatCheck`, `sbt examples/test`; the review of the branch; the pull request.

### Task 2: The generated set

**Done** by task 1 of [the ratings of another wiki](2026-12-31-ratings-of-another-wiki.md). The set has three modules, not two: `query+projectpages` too.

**Files:**
- Create: `snapshots/assessments/` (`set.json` by hand, the rest by the crawl), `api/ext-wikimedia/{P}/wikimedia/assessments/generated/`, its test folder, `docs.json` of `apidocs/assessments`, `AssessmentsExamples.scala`
- Modify: `ApiDocs.Sets`, `ExamplesSpec`, `ExplainSpec`, `NameFilesSpec` or the name files where a parameter asks for it, `api/apidocs/CLAUDE.md`, `api/ext-wikimedia/CLAUDE.md`, `docs/coverage.md` by its script

**Interfaces:**
- Produces: `PageAssessmentsParams` with `limit`, `limitMax`, `subprojects`, `continue`, in `ua.org.wikimedia.mediawiki4s.wikimedia.assessments.generated`; also `ProjectsParams`

- [x] **Step 1: write `set.json`:** `source` `en.wikipedia.org`, `moduleSources` `["PageAssessments"]`, `registry` `AssessmentsRegistry`, `package`, `output`, `testOutput` and `docsOutput` as above, `enumsAsString` `[]`.
- [x] **Step 2: record it, once:** `sbt "snapshotParamInfo assessments https://en.wikipedia.org/w/api.php"`. Expected: three modules, `query+pageassessments`, `query+projectpages` and `query+projects`. Read the manifest and the diff for names, as `codegen/CLAUDE.md` tells.
- [x] **Step 3: generate and register the set** as "a new set" of `codegen/CONTRIBUTING.md` tells, then `sbt generateModules coverageReport`. Expected: only new files and the lists that name the sets change.
- [x] **Step 4: check, commit** `feat: the parameters of PageAssessments' modules`: `sbt codegen/test apidocs/test extWikimedia/test` and the checks of task 1; the pull request.

### Task 3: `pageAssessments`

**Files:**
- Create: `api/ext-wikimedia/{P}/wikimedia/assessments/PageAssessments.scala`, its spec; `wikitext/lua/src/test/resources/modules/assessments.jsonl`
- Modify: the files of task 1 but `build.sbt`; `docs/coverage.md` by its script

**Interfaces:**
- Consumes: `PageAssessmentsParams` (task 2)
- Produces:
  - `final case class ProjectAssessment(project: String, quality: String, importance: String)` in the pack's `model` (`Assessment` is that of `ProjectPages`); `quality` is the key `class`
  - `PageAssessments(): PropModule` with fixed rows: the label `pageassessments`, a `Vector[ProjectAssessment]`, `pasubprojects=1`, `palimit=max`
  - `PageSource.assessments(titles: Vector[PageTitle]): Map[PageTitle, Vector[PageAssessment]]`, default `Map.empty`, empty for a page that is not there; `PageAssessment(project, quality, importance)` is `expand`'s own, which has no API client
  - `ExpansionSite.hasAssessments: Boolean`, whether the wiki has the function `assessment`
  - `PageCase.assessments`, from `"assessments":{"{title}":[["{project}","{class}","{importance}"]]}`

- [ ] **Step 1: the binding's test.** `PageAssessmentsSpec`: two projects are read in order; a page without the key has none; rows that go on in a second answer are joined for the same page; the request has the parameters above.
- [ ] **Step 2: see it fail, write the binding, see it pass:** `sbt "extWikimedia/testOnly *PageAssessmentsSpec"`.
- [ ] **Step 3: the judge and the cases.** `Truth.php` empties and fills `page_assessments` and `page_assessments_projects`, a subproject with its parent. Cases: a page with none, one and three projects; a subproject; `importance` empty; a project `2000`, one with an apostrophe; the page itself, its talk page, a redirect, a missing page, a special page, another wiki; the number of keys by `pairs`; the limit of expensive calls.
- [ ] **Step 4: the tests of the source.** `TitleFieldsSpec`: `PageNotKnown` with the function `assessment`, `nil` without it and nothing asked. `LiveWikiSpec`: one request, a missing page is empty.
- [ ] **Step 5: see them fail, write it, see them pass:** `sbt wikitextExpand/test wikitextLua/test wikitextApi/test`. In `ShownPage` the talk page of each title asked about is among `templates`.
- [ ] **Step 6: the real wiki.** `mw.title.new('Sun').pageAssessments` of the English Wikipedia through `LiveWiki`, compared with the wiki's own `action=parse` of the same `{{#invoke:}}` (`Module:Page assessment raw`). Expected: the same projects, classes and importances.
- [ ] **Step 7: documents, check, commit** `feat: mw.title's pageAssessments`, as step 7 of task 1; the pull request.
