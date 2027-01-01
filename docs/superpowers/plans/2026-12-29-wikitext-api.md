# An API like MediaWiki's: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tool that asks a wiki's API to render or expand wikitext gets the same answer from a server of ours by changing its address, the monument lists editor first.

**Architecture:** A module `wikitext/api` answers `action=parse` and `action=expandtemplates` as a function from parameters to JSON, without HTTP. An unpublished `wikitext/server` puts it behind the JDK's HTTP server, takes templates from the live wiki and passes other reads on to that wiki. The editor gets a preview that asks either address.

**Tech Stack:** Scala 3, ujson, `mediawiki4s-apidocs` (the recorded parameters), `mediawiki4s-cache`, Jetty 12.1 (first `com.sun.net.httpserver`), decline; Vue and TypeScript in the editor; Node 26 with MediaWiki's package `api-testing` for its tests.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), "An API like MediaWiki's". Who asks what: [the note](../../research/2026-12-29-wikitext-api-clients.md).

## Changes to the approved design

These need the owner's approval with this plan.

1. **Reads of `action=query` are passed on to the wiki**, anonymously; the design refuses every other action. Without them Pywikibot, mwclient, mwn and mwoffliner stop before their first page. `userinfo` is answered here as an anonymous user, so that the server's own address is not told, and `tokens` as an anonymous session's. Everything else stays refused.
2. **A page that we cannot render whole may be asked of the wiki** (`--ask-wiki`, off by default). It makes the server useful before Wikidata is there.

## Global Constraints

- MediaWiki 1.47.1 decides: names of fields, order, errors and their codes, warnings.
- It only reads. An action or a parameter that is known and not supported is refused with MediaWiki's form of an error; an unknown parameter gets MediaWiki's warning. Nothing is left out in silence.
- What was not rendered comes as warnings in the answer (`{kind}` and place, never the text of a page).
- It listens on 127.0.0.1 unless told otherwise and limits the pages rendered at once.
- No name of an account and no wiki's page in the repository. MediaWiki's tests are downloaded at a pinned commit, checked by SHA-256 and kept in the cache.
- CONTRIBUTING.md's code style, warnings fatal. Decisions and gaps in `wikitext/api/DECISIONS.md`, with only a pointer elsewhere.
- One pull request for each part below; each is merged only when the owner approves it.

## Review Focus

- **A page on the internet that asks the local server.** Any site a person visits can send requests to 127.0.0.1. Only the origins that were allowed get an `Access-Control-Allow-Origin`, and a foreign `Host` is refused (Task 6).
- **A client that sends the session's own parameters** (`assert`, `maxlag`, `curtimestamp`, `requestid`, `uselang`): the harmless are answered as MediaWiki does, `assert=user` fails with `assertuserfailed` (Task 2).
- **`formatversion=1` with an empty list or a false flag**: `[]` and an absent key, not `false` (Task 3).
- **A POST whose text is large or in several parts** (`multipart/form-data`, as mwclient sends): read up to 8 MiB, then 413 (Task 6).
- **The wiki does not answer while a page is rendered**: an error with a code and status 200 as MediaWiki has, no half page kept in the cache (Task 7).

---

## Part 1: The answers

### Task 1: What a skin adds to a page

**Files:** Create `wikitext/html/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/html/PageBox.scala`; modify `Rendered.scala`, `Heading.scala`, `Headings.scala`; test `PageBoxSpec.scala`.

`action=parse` puts in the contents box and the links for editing unless told not to. `Rendered` has neither.

**Interfaces:** Produces
- `final case class Section(tocLevel: Int, level: Int, line: String, number: String, index: String, fromTitle: Option[PageTitle], byteOffset: Option[Int], anchor: String, linkAnchor: String)` and `Rendered.sections: Vector[Section]`; `index` is `T-1` for a section of a template, as MediaWiki has it
- `PageBox.html(rendered: Rendered, options: BoxOptions): String`, `BoxOptions(contents: Boolean, editLinks: Boolean, wrapperClass: Option[String])`

- [ ] **Step 1:** Add the cases to `scripts/wikitext-truth.sh` (`save-api-boxes`): 20 made-up pages (no heading, 3, 4, `__TOC__`, `__NOTOC__`, `__FORCETOC__`, `__NOEDITSECTION__`, headings of a template, skipped levels, a heading with markup), each asked of the container with and without `disabletoc` and `disableeditsection`. Save to `wikitext/html/src/test/resources/html/boxes.jsonl`.
- [ ] **Step 2:** `PageBoxSpec`: "gives the box and the links for editing of MediaWiki" and "tells the sections as MediaWiki does", over all cases. Run `sbt "wikitextHtml/testOnly *PageBoxSpec"`. Expected: does not compile, `PageBox` is missing.
- [ ] **Step 3:** Implement. The words of the box and links are messages of the wiki (`toc`, `editsection`, `editsectionhint`): add their keys to `ExpansionSite.MessageKeys`.
- [ ] **Step 4:** Run the spec and `sbt wikitextHtml/test`. Expected: all pass, `SavedHtmlSpec` unchanged. Commit.

### Task 2: Reading a request

**Files:** Create the project `wikitextApi` in `build.sbt` (`wikitext/api`, `mediawiki4s-wikitext-api`, on `wikitextHtml`, `wikitextLua`, `apidocs`), added to the aggregates and to `compatCheck`'s list; `Question.scala`, `ApiFailure.scala`; test `QuestionSpec.scala`.

**Interfaces:** Produces
- `enum Question { case Parse(asked: ParseAsked); case Expand(asked: ExpandAsked) }`
- `Question.read(params: Vector[(String, String)]): Either[ApiFailure, Read]`, `Read(question: Question, form: AnswerForm, warnings: Vector[ApiWarning])`
- `AnswerForm(version: Int, errors: ErrorForm)`
- `ApiFailure(code: String, info: String)`, `ApiWarning(module: String, code: String, text: String)`

- [ ] **Step 1:** Write `QuestionSpec` with these cases and codes:

| request | answer |
| --- | --- |
| `action=edit`, or no `action` (MediaWiki shows its help there, a decision) | `badvalue`, with the actions that there are |
| `page` with `text`, `title` or `revid` | `invalidparammix` |
| `section=x` | `invalidsection` |
| `title=<>` with `text` | `invalidtitle` |
| `prop=nonsense` | a warning `unrecognizedvalues` |
| `nonsense=1` | a warning `unrecognizedparams` |
| `parser=parsoid`, `parsoid=1`, `contentmodel=json`, `generatexml`, `prop=parsetree`, `prop=limitreportdata` | refused, code `mediawiki4s-unsupported`, the parameter named |
| `format=xml` | refused the same way |
| `assert=user` / `assert=anon` / `maxlag=5` | `assertuserfailed` / accepted / accepted |

- [ ] **Step 2:** Run `sbt "wikitextApi/testOnly *QuestionSpec"`. Expected: does not compile.
- [ ] **Step 3:** Implement on `ApiDocs().module("parse")` and `Explain.check`, so that the known parameters are the recorded ones and none is listed by hand but the unsupported (`Unsupported.parameters`, each with its reason).
- [ ] **Step 4:** Run. Expected: pass. Commit.

### Task 3: `action=expandtemplates`, and both forms of an answer

**Files:** Create `WikitextApi.scala`, `ExpandAnswer.scala`, `AnswerJson.scala`; tests `ExpandAnswerSpec.scala`, `AnswerJsonSpec.scala`.

**Interfaces:**
- Consumes: Task 2's `Question.read`.
- Produces `final class WikitextApi(wiki: ServedWiki, scripting: Scripting, limits: Limits, clock: () => Instant)` with `answer(params: Vector[(String, String)]): ApiAnswer`; `ApiAnswer(json: ujson.Obj, errorCode: Option[String])`; the port `trait ServedWiki { def site: ExpansionSite; def rules: PageRules; def source: PageSource; def saved(page: PageAsked): Option[SavedPage] }`, `enum PageAsked { case Title(PageTitle); case Id(PageId); case Revision(RevisionId) }`, `SavedPage(id: PageId, revision: RevisionId, title: PageTitle, text: String)`

- [ ] **Step 1:** Add `save-api` to `scripts/wikitext-truth.sh`: it asks the container a file of requests, `wikitext/api/src/test/resources/requests.tsv`, and saves the whole answers in `answers.jsonl`. Begin with 25 requests of `expandtemplates`: every `prop`, none (the old form with its warning), `includecomments`, `revid`, both versions.
- [ ] **Step 2:** `ExpandAnswerSpec` "answers as MediaWiki does", over them, whole JSON compared. `AnswerJsonSpec` "writes a flag, an empty list and a text in version 1": `{"*": …}`, `""` for true, no key for false.
- [ ] **Step 3:** Run. Expected: fail. Implement. Run. Expected: pass. Commit.

### Task 4: `action=parse`

**Files:** Create `ParseAnswer.scala`, `PageSections.scala` (cuts a text by `section`), `SavedForm.scala` (`pst`: signatures are refused, `subst:` and trailing blanks are done); tests beside them.

**Interfaces:** Consumes `PageBox`, `ServedWiki`. `prop` answered: `text`, `wikitext`, `langlinks`, `categories`, `categorieshtml`, `links`, `templates`, `images`, `externallinks`, `sections`, `tocdata`, `revid`, `displaytitle`, `subtitle`, `iwlinks`, `properties`, `parsewarnings`, `modules`, `jsconfigvars`, `indicators`. `headhtml` and `useskin` are refused in this plan; mwoffliner's plan adds them, and with them the VS Code extension's setting `getCss` works.

- [ ] **Step 1:** Add 80 requests to `requests.tsv`: each `prop` alone, the default ones, `page`, `pageid`, `oldid`, `redirects`, a missing page (`missingtitle`), a missing revision (`nosuchrevid`), `section` 0, 1, `new`, one that is not there (`nosuchsection`), `sectiontitle`, `summary`, `pst`, `onlypst`, `disabletoc`, `disableeditsection`, `wrapoutputclass` empty, `preview`, both versions, the requests of the tools in the note word for word.
- [ ] **Step 2:** `ParseAnswerSpec` "answers as MediaWiki does". HTML is compared as a tree without the report of limits. A case that differs for good stands in `differs.tsv` with its reason, and an entry no longer needed fails.
- [ ] **Step 3:** Run, see it fail, implement, run. Expected: pass, `differs.tsv` holds only what `DECISIONS.md` tells.
- [ ] **Step 4:** `BindingsReadSpec`: the answers of version 2 read by our `Parse` and `ExpandTemplates` with every field. Expected: pass. Commit.
- [ ] **Step 5:** README, `docs/compatibility.md`, CLAUDE.md and CONTRIBUTING.md (pointers), whole checks, one review, pull request.

## Part 2: The server

### Task 5: A live wiki as the source

**Files:** Create `LiveWiki.scala` in `wikitext/api`; replace the hand-written sources in `examples/…/ExpandingWikitext.scala` and the README by it; tests `LiveWikiSpec.scala` (scripted), `LiveWikiIntegrationSpec.scala` (`Integration`).

**Interfaces:** Produces `LiveWiki(wiki: Wiki[Identity], commons: Wiki[Identity], zone: ZoneId): ServedWiki`. It asks for titles in batches (`multiValueLimit`), keeps templates by title for `LiveWiki.KeptFor` (5 minutes), and site info once.

- [ ] **Step 1:** Specs: "asks for the templates of a page in one request", "asks again after the time is over", "tells a missing page and a page it could not ask apart". Run, fail, implement, pass. Commit.

### Task 6: HTTP

**Files:** Create the unpublished project `wikitextServer` (`wikitext/server`, on `wikitextApi`, `cache`, `cli`): `ApiServer.scala`, `HttpQuestion.scala`, `Main.scala`; tests over a real loopback socket.

**Interfaces:** Produces `ApiServer.start(api: WikitextApi, passOn: PassOn, options: ServerOptions): ApiServer`; `ServerOptions(address, port, origins: Set[String], atOnce: Int, waiting: Int)`.

- [ ] **Step 1:** `ApiServerSpec`: "answers GET, a form and a form of several parts alike"; "tells an error in `MediaWiki-API-Error` with status 200"; "refuses a foreign Host with 421"; "names only an allowed origin" (`origin=*` gives `*` only when all were allowed); "answers a preflight request"; "refuses more than 8 MiB with 413"; "answers `concurrency-limit` when `waiting` is full"; "stops a page after `Limits`' time".
- [ ] **Step 2:** Run, fail, implement, pass. The command: `wikitext-server --wiki uk.wikipedia.org [--port 8100] [--listen 127.0.0.1] [--allow-origin …] [--at-once n] [--ask-wiki]`. `sbt wikitextServer/assembly` writes the jar; CI's build job builds and starts it. Commit.

### Task 7: Passing reads on, and asking the wiki for what we cannot

**Files:** Create `PassOn.scala`, `AskWiki.scala`; tests beside them.

- [ ] **Step 1:** `PassOnSpec`: "passes on `action=query`"; "answers `userinfo` and `tokens` itself and joins them with what the wiki answers" (`{"id":0,"name":"127.0.0.1","anon":true}`, `csrftoken` `+\`); "sends no cookie, no `Authorization` and no origin of the client's"; "refuses a request that `ApiRequest.isSecret` names"; "gives the wiki's own error through".
- [ ] **Step 2:** `AskWikiSpec`: with `--ask-wiki` a page with a problem is the wiki's answer to the same request; without it our answer with the warnings; a wiki that fails gives ours.
- [ ] **Step 3:** Run, fail, implement, pass. Commit.
- [ ] **Step 4:** By hand, in the experiment's folder with the scripts kept: Pywikibot's `expand_text` and `get_parsed_page`, mwclient's `parse` and `expandtemplates`, mwn's `parseWikitext`, each against the server and against the wiki. Expected: the same results. 100 monument lists by `page` against the live wiki, compared as before. Findings in the note.
- [ ] **Step 5:** Docs, whole checks, one review, pull request.

## Part 3: The editor's preview

Agreed with the session that works on the editor before it begins, since its section tools (#173) touch the same screens.

### Task 8: A preview of a list and a row

**Files:** Create `apps/monument-lists/editor/wiki/rendering.ts`, `editor/ui/PagePreview.vue`; modify `ListEditor.vue`, the texts of `i18n`, the README; tests beside them.

**Interfaces:** Produces `rendered(api: WikiApi, title: string, text: string): Promise<Rendering>` with `Rendering { html, styles, warnings }`, and the setting `previewApi`, empty for the wiki's own.

- [ ] **Step 1:** Tests: "sends the unsaved text by POST" (`action=parse`, `prop=text|modulestyles`, `preview`, `disableeditsection`, `disablelimitreport`); "shows a row in a table of its list's head"; "drops an answer to a text that has changed since"; "tells what was not rendered"; "falls back to the wiki when `previewApi` does not answer"; "links open in a new tab and nothing in the preview runs".
- [ ] **Step 2:** Run `npm test`, fail, implement, `npm run check && npm test`. Expected: pass. The HTML goes into a sandboxed `iframe` without scripts, since `previewApi` may be any address.
- [ ] **Step 3:** Try the gadget on the wiki's page against the local server in Chromium and Firefox and write down what the browsers allow. If they refuse, the gadget keeps the wiki's API and `previewApi` is for the dev page and the later site.
- [ ] **Step 4:** Whole checks, review, pull request.

## Part 4: MediaWiki's tests

### Task 9: `Parse.js`, as it is

**Files:** Create `wikitext/server/src/test/scala/…/TestWikiServer.scala` (accounts, tokens, `edit` and `userrights` in memory; test code only), `scripts/api-testing.sh`, `wikitext/server/src/test/resources/suites/parse-js.tsv`; modify CI's `web` job, which has Node.

- [ ] **Step 1:** The script downloads `Parse.js` and the package `api-testing` at pinned versions, starts `TestWikiServer` on a free port and runs Mocha. Run it before `TestWikiServer` answers `edit`. Expected: its set-up fails.
- [ ] **Step 2:** Implement until 13 of 14 pass. The one with `parser=parsoid` stands in `parse-js.tsv` with that reason; a case that passes and stands there fails the run. Commit.

### Task 10: `ApiParseTest.php`, carried over

**Files:** Create `wikitext/api/src/test/resources/suites/api-parse-test.tsv` (each of its 62 functions: the requests of `requests.tsv` that ask the same, or the reason why it has no meaning here), `ApiParseTestSpec.scala`.

- [ ] **Step 1:** The spec reads the names of the functions from the pinned file in the cache. Tests: "has a line for every function", "names only requests that there are". Expected: fail with the missing names.
- [ ] **Step 2:** Add the requests that are missing, save the container's answers, fix what differs. Reasons that are allowed: PHP hooks, hidden revisions, Parsoid, skins, the report of limits. Expected: pass. Commit.
- [ ] **Step 3:** Numbers in the note, whole checks, review, pull request.

## After this plan

1. **Wikidata** (`mw.wikibase`, `{{#property:}}`), the second part of the design's step 6, a plan of its own.
2. **mwoffliner**, a plan of its own once Wikidata is there: pages from a dump (`mediawiki4s-dumps-pages`) in place of the live wiki, `headhtml`, `useskin` and `load.php`. It begins with the version without pictures, since [the text is what takes days](../../research/2026-12-29-wikitext-api-clients.md#why-kiwixs-files-are-old). First a small wiki, timed with and without us, then the Ukrainian Wikipedia. Kiwix's developers are asked before that, as they may get finished HTML from Wikimedia; the owner writes to them.
