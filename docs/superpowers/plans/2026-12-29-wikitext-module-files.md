# File Sizes for Modules Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A module that asks for the size of a file (`mw.title.new('File:…').file`) gets it, so that `{{Multiple image}}` and `{{Wide image}}` become the HTML that MediaWiki makes of them.

**Architecture:** The renderer already asks `PageSource.files` what a picture needs. The same answer goes to modules, with four facts more in `record.FileFacts`, all of which the wiki already sends with the size. A page asks about each file once: what a module was told, the pictures of the page use too.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md). This closes a gap that its step 5 left: [the plan of the pictures](2026-12-28-wikitext-files-refs.md) gave the facts to the renderer alone.

## Global Constraints

- MediaWiki 1.47.1 decides every disagreement, with Scribunto as the image `mediawiki:1.47` has it (`TitleLibrary::getFileInfo`). Scribunto's own `mw.title.lua` stays unchanged.
- Nothing is wrong in silence: what the source does not tell is a `Problem` with its place, never `nil` and never a size of 0.
- No network in the modules. No page or module of a wiki in the repository: cases are made up.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in the `DECISIONS.md` of the module they are in.
- A file of saved answers stays under 1,000,000 bytes. `modules/mediawiki-1.47.jsonl` is full, so the new cases have a file of their own.
- One pull request. Never merge without the owner's word.

## What modules ask

Counted in the 23,563 pages at hand and their modules (the Ukrainian Wikipedia, 2026-12-28):

| module | reads |
| --- | --- |
| [`Multiple image`](https://uk.wikipedia.org/wiki/Модуль:Multiple_image), [`Wide image`](https://uk.wikipedia.org/wiki/Модуль:Wide_image) | `width`, `height` |
| [`Listen`](https://uk.wikipedia.org/wiki/Модуль:Listen) | `width`, `height`, `length` |
| [`Spoken Wikipedia`](https://uk.wikipedia.org/wiki/Модуль:Spoken_Wikipedia) | `exists`, `length` |
| three others | `exists` alone |

About 50 of the pages call the first two by these names. No module at hand reads `mimeType`, `size`, `pages`, `metadata` or `languages`.

| field | after this plan |
| --- | --- |
| `exists`, `width`, `height`, `mimeType`, `size`, `length` | as MediaWiki has them |
| `pages` of a file without pages | `nil`, as there |
| a file with pages (PDF, DjVu, TIFF) | the call stays as written, with a problem: MediaWiki's table has the size of every page, which [the API](https://www.mediawiki.org/wiki/API:Imageinfo) does not tell |
| `metadata`, `languages` | the call stays as written, with a problem, as today |

The whole call and not only a read of `pages` stops for a file with pages, since Scribunto's Lua puts a metatable of its own on the table, by which a late question could not be told.

## Review Focus

1. A source that has `filesExist` but not `files`: a missing file still gives `exists = false`, and one that exists a problem, never a size of 0.
2. A file asked for by a redirect, by `Media:`, by the wiki's own word for `File:`, or with `_`: one file, and the facts of the one it leads to.
3. A missing file: the table has `exists` alone. `Multiple image` reads its width as `nil` and goes on.
4. A sound, whose width and height are 0, and a drawing.
5. A page over the limit of expensive questions: each reading of `.file` of a new title object counts, also of a file asked before.

---

### Task 1: More facts of a file

**Files:**
- Modify: `model/src/main/scala/…/record/FileFacts.scala`; `core/src/main/scala/…/modules/ImageInfo.scala`
- Modify, for the new fields of the selection: `apidocs`' `TypedBindings`; `core`'s `OracleTable` if the response oracle needs a reason for a field never sent
- Modify, where a `FileFacts` is built: `PageCase`, `HtmlRendererSpec`, `RandomPages`, `ParserTestWiki`, `FileRepoInfoSpec`, `FileRulesSpec`
- Test: `FileRepoInfoSpec` (it has the test of `ImageInfo.facts()`), `ImageInfoSpec`

**Interfaces — produces:**
- `final case class FileFacts(name: FileName, repository: String, width: Int, height: Int, mime: String, bytes: Long, seconds: Double, pageCount: Option[Int], languages: Set[String])`, with `def kind: FileKind = FileKind.ofMime(mime)` in place of the field `kind`
- `ImageInfo.pagecount: Option[Int]` and `ImageInfo.duration: Option[Double]`, two selections, each brought by `iiprop=size`. The selection `size` stays as it is

- [ ] **Step 1: Write the failing tests.** Of `ImageInfo.facts()`, by scripted answers:

| the answer has | `mime` | `bytes` | `seconds` | `pageCount` |
| --- | --- | --- | --- | --- |
| `"size":1000,"width":172,"height":178,"mime":"image/jpeg"` | `image/jpeg` | 1000 | 0.0 | `None` |
| `"size":5000,"width":0,"height":0,"duration":12.5,"mime":"application/ogg"` | `application/ogg` | 5000 | 12.5 | `None` |
| `"size":9000,"width":600,"height":800,"pagecount":3,"mime":"application/pdf"` | `application/pdf` | 9000 | 0.0 | `Some(3)` |

  The request is the same as before: `iiprop=canonicaltitle|size|mime`. An answer without `size` fails, as one without `width` does.
- [ ] **Step 2: Run** `sbt "core/testOnly *FileRepoInfoSpec *ImageInfoSpec"`. Expected: they do not compile for want of `bytes`.
- [ ] **Step 3: Implement.** The reasons for the two `Option`s are `ApiQueryImageInfo::getInfo`: `pagecount` is sent when the file has pages, `duration` when it is not 0.
- [ ] **Step 4: Run** the tests of `model`, `core`, `apidocs`, `wikitextExpand` and `wikitextHtml`. Expected: all pass; the saved pages of pictures are unchanged.
- [ ] **Step 5: Commit** "More facts of a file: its type, bytes, length and pages".

### Task 2: `mw.title.file`

**Files:**
- Modify: `Templates.scala`, `Scripting.scala` (`ScriptPage`), `PageSource.scala` (scaladoc of `files`: modules read it too), `Expansion.scala` and `Run.scala` of `wikitext/expand`; `TitleFunctions.scala` of `wikitext/lua`; `wikitext/lua/DECISIONS.md`
- Modify: `docker/wikitext/Truth.php`: a file of a case may have `size`, `length` and `pages`. A file with a `length` is of a subclass of `LocalFile` that gives it, since the image has no extension for sound
- Create: `wikitext/lua/src/test/resources/modules/files.jsonl`, written by `scripts/wikitext-truth.sh expand`; `ModuleFilesSpec` in `wikitext/lua`

**Interfaces:**
- Consumes: `FileFacts` of Task 1.
- Produces: `ScriptPage.file(title: Title): Option[FileFacts]`, `None` for a missing file, in place of `ScriptPage.fileExists`
- Produces: `private[wikitext] val files: Vector[(FileName, FileAnswer)]` of `Expansion`: every file that a module asked about, by the name it asked by, in that order, each once, with the answer

**What is asked of the source, in this order:** `files`; when that leaves the file out, `filesExist`. Told missing by either, the file is missing. Else the call stays as written with `PageNotKnown(Media:…)`, the kind that `{{#ifexist:Media:…}}` has. The answer is kept for the page, so `{{#ifexist:Media:…}}` after it asks nothing.

- [ ] **Step 1: Write the cases** with a generator kept in the cache folder: for each file of a wiki that has a picture, a drawing, a sound of 12.5 s, a file of the shared repository, a redirect and no `Missing.jpg`:
  - each of the six fields, and `pairs` over the table in its order;
  - `file` of a title by `File:`, `Media:`, `Файл:`, with `_`, with a small first letter, with a fragment;
  - `file` of a page that is no file (`false` becomes `nil`), of a title of another wiki, and `fileExists`;
  - the count of expensive questions: `file` read twice of one title object, of two objects of one file, and past the limit, with the text of the error;
  - a module that writes to the table, and a second `{{#invoke:}}` that reads the file anew.

  Ask MediaWiki: `scripts/wikitext-truth.sh expand {cases} wikitext/lua/src/test/resources/modules/files.jsonl`.
- [ ] **Step 2: Write `ModuleFilesSpec`:** the saved cases by `SavedModules.difference(answer, others)`, and by a source of its own:

| the source tells | gives |
| --- | --- |
| nothing of the file | as written, `PageNotKnown(Media:Example.jpg)`, the name in `used.notKnown` |
| by `filesExist` alone that it is there | the same |
| by `filesExist` alone that it is missing | `exists` is `false`, `width` is `nil` |
| a file with `pageCount = Some(3)` | as written, `NoLuaFunction("mw.title.file.pages")` |
| `.file.metadata` or `.file.languages` read of a picture | as written, `NoLuaFunction("mw.title.file.metadata")` |

  Also: two modules and one `{{#ifexist:Media:…}}` that ask about one file ask the source once, and `used.askedFor` has `Media:Example.jpg`.
- [ ] **Step 3: Run** `sbt "wikitextLua/testOnly *ModuleFilesSpec"`. Expected: FAIL, the calls stand as written with `NoLuaFunction(mw.title.file)`.
- [ ] **Step 4: Implement.** The table has the fields in the order of `getFileInfo`.
- [ ] **Step 5: Run** the tests of `wikitextExpand` and `wikitextLua`. Expected: all pass, Scribunto's own tests among them.
- [ ] **Step 6: Write** the decisions in `wikitext/lua/DECISIONS.md`: the order of the questions, files with pages, `metadata` and `languages`.
- [ ] **Step 7: Commit** "What modules ask of a file: mw.title.file".

### Task 3: The files of modules in a page

**Files:**
- Modify: `files/PageFiles.scala`, `FirstSteps.scala`, `PageRun.scala` and `Rendered.scala` (scaladoc of `files`) of `wikitext/html`; `HtmlCase.scala` (a renderer with modules)
- Create: `wikitext/html/src/test/resources/html/module-files.jsonl`, written by `scripts/wikitext-truth.sh html`; `ModuleFilesHtmlSpec`

**Interfaces:**
- Consumes: `Expansion.files` of Task 2.
- Produces: `Rendered.files` begins with the files that modules found, by the names under which they lie. MediaWiki counts them among the page's too (`ParserOutput::addImage`), but not a missing one, nor the redirect's own name.

- [ ] **Step 1: Write the cases,** about 40 pages with a module of our own that does what `Multiple image` does: it reads the sizes of two or three files, makes them equally high within a total width and writes a `<div>` with `[[File:…|{n}px]]` and a caption for each. With: a missing file among them, a drawing, a file of the shared repository, a redirect, a footnote in a caption, a module that reads a file and shows none, and one that shows another file. Ask MediaWiki by `scripts/wikitext-truth.sh html`.
- [ ] **Step 2: Write `ModuleFilesHtmlSpec`:** the saved pages (HTML, links, files), and with a source that counts its questions: a file that a module read and the page shows is asked about once, by `files`.
- [ ] **Step 3: Run it.** Expected: FAIL for the files of a module that shows none, and for the number of questions.
- [ ] **Step 4: Implement:** `PageFiles` begins with the answers of the expansion.
- [ ] **Step 5: Run** the tests of `wikitextHtml`. Expected: all pass.
- [ ] **Step 6: Commit** "The files that modules read are the page's too".

### Task 4: Real pages, documents, pull request

**Files:**
- Modify: `docs/research/2026-12-28-wikitext-html.md`, `CONTRIBUTING.md` (the new files of answers), `README.md` (the example's `files`, if it says what they are for)

- [ ] **Step 1: Compare the pages that ask for a file** with MediaWiki 1.47 in the container, as in the last comparison (tools copied from `2026-12-28-cite-pages` of the cache folder to one of their own), both sides with the same made-up sizes. The pages are those with the problem `mw.title.file` before this branch. Expected: every difference is explained, and none is in a picture that a module placed.
- [ ] **Step 2: Compare all 23,563 pages** between this branch and the one before it, ours alone. Expected: only the pages of Step 1 change. MediaWiki need not be asked about the rest again.
- [ ] **Step 3: Compare with the wiki itself:** the calls of `{{Multiple image}}` and `{{Wide image}}` of those pages against `action=parse` of the Ukrainian Wikipedia, with real facts by `ImageInfo.facts()`. One request at a time.
- [ ] **Step 4: Write** the results in the research note, and bring the documents up to date.
- [ ] **Step 5: Run** `sbt test`, `scalafixAll --check`, `scalafmtCheckAll`, `scalafmtSbtCheck`, `compatCheck` and the smoke build. Expected: all pass.
- [ ] **Step 6: One independent review** of the branch, one pass of fixes, then the pull request.

## Not in this plan

- `metadata`, `languages` and the pages of a file: no module at hand reads them.
- Styles of `{{Multiple image}}` that the source does not have: its template's sheet is a page like any other.
- Players of sound and video: a sound still shows as step 5 shows it, though `Listen` now gets its length.
