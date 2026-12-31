# Poems and Pages of Disambiguation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the renderer reads `<poem>`, marks links to pages of disambiguation, and answers `mw.title`'s `isDisambiguationPage`.

**Architecture:** a poem is a tag of `PageTags` whose text is changed as `Poem.php` changes it and then read as any text of a tag. Whether a page is one of disambiguation is a new question of `PageSource`, which modules ask through `Templates` and links through `LinkHolders`; `LiveWiki` answers it from the request that it makes for links already.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the short design](../specs/2026-12-31-poem-disambiguation-design.md).

**When:** once the shorter documents of the wikitext modules are on `main`. Two pull requests: tasks 1–2 on the branch `wikitext-poem`, tasks 3–5 on `wikitext-disambiguation`, made from `main` after the first is merged. Each is merged only with the owner's word for it.

## Global Constraints

- MediaWiki 1.47.1 decides, with Poem as it is in the image `mediawiki:1.47` and Disambiguator at `b5b25b1611be34238906ff085206f17e2c97fd07` (`scripts/extension-source.sh`). Every new case is saved from it by `scripts/wikitext-truth.sh`; made-up texts only.
- The answers saved before stay as they are: what a wiki needs more is switched on by a flag that every line of a file has.
- A new method of `PageSource` has a default that knows nothing.
- What we do not know is a `Problem`. Work of modules is counted by `Meter`, held text by `holdBeside`.
- No regular expression of ours may take more than linear time on a page's text.
- Before a folder is changed, its `CLAUDE.md` is read. Decisions and gaps go in the module's `DECISIONS.md`, and the code style is that of `CONTRIBUTING.md`; warnings are fatal.

`{P}` stands below for `src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext`, `{T}` for `src/test/scala/ua/org/wikimedia/mediawiki4s/wikitext`.

## Facts read in the sources

| What | How |
|---|---|
| `Poem.php`, the order | 1. lines `/^(:++)(.+)$/m` become `<span class="mw-poem-indented" style="display: inline-block; margin-inline-start: {number of colons}em;">{rest}</span>`; 2. one newline at the start goes, then one at the end; 3. every other newline that does not follow a line of exactly `----` becomes `{mark}\n`; 4. spaces at the start of a line become `&#160;` each; 5. `recursiveTagParse` with the frame; 6. `<hr />{mark}` becomes `<hr />`; 7. `trim`; 8. a `<div>` around it with a newline inside at both ends, none with the attribute `compact` |
| its mark | one for the whole poem, `insertStripItem('<br />')`: of the general kind, put back before the paragraphs are made |
| its attributes | `validateTagAttributes($param, 'div')`; `class` becomes `poem {class}` in its place, or `poem` after the others |
| its patterns | without `u` and with PHP's lines, which end at `\n` alone: Java needs `UNIX_LINES` with `MULTILINE` |
| its tests | `tests/parser/parserTests.txt`, the commit `e9b878bf3ebe72bd12a7f7f68074de66b32895c5` of `REL1_47` |
| `GetLinkColours` of Disambiguator | for each page of a link that is there: ` mw-disambig` after a class that it has (`mw-redirect mw-disambig`), else `mw-disambig`. A redirect counts as what it leads to |
| `LuaDisambiguationAttributeResolver` | `false` without a count when the title cannot be a page (`canExist`: another wiki, a special page, `Media:`); else each question counts as expensive, the page is among the templates unless it is the page itself, and the answer is that of the page or of what it redirects to; `false` for a page that is not there |
| `mw.title.lua` | asks `getAttributeValue` for each field that it does not know, and keeps an answer that is not `nil` in that title's table, so the same table asks once |
| `inprop=linkclasses` | only for pages that are there; in 1.43 and 1.47, not in 1.35 |
| Disambiguator's `Lookup` | reads the tables `page`, `redirect` and `page_props`, while `Truth.php` keeps a case's pages in memory alone |

## Review Focus

- **A poem in a list, a table, a footnote, a caption or a template's argument, and one never closed**: MediaWiki's HTML. Cases of task 1.
- **`\r`, U+0085, U+2028 in a poem**: no new line there, as in PHP. Case and `PoemSpec` of task 1.
- **A mark or a quotation mark in `class` or `style`, or `style` with `url(…)`**: filtered as MediaWiki does, and no HTML gets out of the attribute. Cases and `HostilePages` of task 1.
- **A poem of 1,000,000 newlines or colons**: under a second, or the problem that its text is too much. `PoemSpec` of task 1.
- **What a page is kept from `protectionsOf`, without link classes, then asked for a link**: the class is there all the same. `LiveWikiSpec` of task 5.

---

## Pull request 1: `<poem>`

### Task 1: The tag

**Files:**
- Create: `wikitext/html/{P}/html/Poem.scala`, `wikitext/html/{T}/html/PoemSpec.scala`, `wikitext/html/src/test/resources/html/poems.jsonl`
- Modify: `wikitext/html/{P}/html/PageTags.scala`, `FirstSteps.scala`; `wikitext/expand/{P}/expand/TagsOfPage.scala`; `scripts/wikitext-truth.sh`; in `wikitext/html/{T}/html`: `HtmlCase.scala`, `SavedHtmlSpec.scala`, `RandomPages.scala`, `HostilePages.scala`, `HostileHtmlSpec.scala`

**Interfaces:**
- Produces:
  - `TagPage.item(html: String): String`, a mark of the general kind (`run.marks.item`), beside `aside`, whose mark is the last kind
  - `private[html] final class Poem(val inside: Passage, opening: String, closing: String, lineBreak: String)` with `def html(inside: String): String` (steps 6–8 of the table), a new part of `PageTags.Made`
  - `Poem.lines(text: String, lineBreak: String): String` (steps 1–4)
  - `HtmlCases.poems`, `RandomPages.poems(seed: Long, count: Int)`, the kind `poems` of `WritePages`

- [ ] **Step 1: let the judge have the extension.** In `scripts/wikitext-truth.sh` a flag `"poem":true` as `"imagemap":true` has: the comment on top, `POEMS=""`, `all_with poem` for `html | wikidata`, `wfLoadExtension('Poem')`.
- [ ] **Step 2: save the cases.** `poems.jsonl`, 60 or more, each with `"poem":true`: every line of the table; no content, `<poem/>`, only newlines, only colons; `----` with four and five dashes, first, last and twice; colons with and without text; spaces, tabs and `\r`; `compact`, also `compact=0` and through `#tag`; `class`, `class` empty, `class=poem`, `id`, `onclick`, `style` with `url(`, a `<nowiki>` in an attribute by `#tag`; bold over two lines; a list, a heading, a table, `<pre>`, `<nowiki>`, a comment, `<ref>`, a picture and another `<poem>` inside; a poem in `*`, in a cell, in a `<ref>`, in a gallery's caption, in a template with `{{{1}}}`; two `<ref name=a>` with one poem of different `{{{1}}}`; never closed.
  Run: `F=wikitext/html/src/test/resources/html/poems.jsonl; scripts/wikitext-truth.sh html $F $F`
- [ ] **Step 3: write the tests.** Add `" of poems" -> HtmlCases.poems` to `SavedHtmlSpec`, and `PoemSpec`:

```scala
"The lines of a poem" should "end at a newline alone" in:
  Poem.lines("a\r:b\u0085:c\u2028:d", "|") shouldBe "a\r:b\u0085:c\u2028:d"

it should "have a break but at the ends and after a rule" in:
  Poem.lines("\na\n----\nb\n\n", "|") shouldBe "a|\n----\nb|\n"

it should "stand as far in as they have colons" in:
  Poem.lines("::a", "|") shouldBe
    "<span class=\"mw-poem-indented\" style=\"display: inline-block; margin-inline-start: 2em;\">a</span>"

it should "be read in linear time" in:
  for one <- Vector("\n", ":", " ", ":a\n", "----\n") do
    failAfter(5.seconds)(Poem.lines(one * 1_000_000, "|").length should be > 0)
```

- [ ] **Step 4: see them fail.** Run: `sbt "wikitextHtml/testOnly *SavedHtmlSpec *PoemSpec"`. Expected: `Poem` is not found; with an empty `Poem.lines`, the pages of poems differ by `mw4s-unsupported`.
- [ ] **Step 5: read the tag.** In `PageTags`: `poem` among `BySource`, so in `Always` too, and `results.put(tag, orWritten(tag)(poem(tag, place)))`, not volatile. `poem` makes the text by `Poem.lines` with one `page.item("<br />")`, expands it by `inPlace`, and keeps a `Poem` after its passage in `state.made`. The attributes are `Attributes.of` with those of `place`, through `AttributeFilter.allowed(…, "div")`. In `FirstSteps`: `passages` puts `poem.html(htmlOf(poem.inside))` in `htmlOfMade`; `askForFiles` has nothing for it, since its passage is asked about by itself.
- [ ] **Step 6: see them pass.** Run the command of step 4. Expected: all pass. A case that is otherwise on purpose goes in `otherwise` with its reason, and in `DECISIONS.md`.
- [ ] **Step 7: random and hostile pages.** `RandomPages.poems` (half the pieces are poems, their lines and tags), five hostile poems in `HostilePages`, and "No poem should have one either" in `HostileHtmlSpec` with 2,000 pages. Then 20,000 pages of `WritePages {seed} 20000 {file} poems` against the judge, by `ComparePages`, in a folder of its own below `~/.cache/mediawiki4s/perf/`. Expected: only differences that `DECISIONS.md` tells; any other is mended, with a case.
- [ ] **Step 8: commit** `feat: <poem> in the renderer`.

### Task 2: What told of it as unsupported, the extension's tests, the documents

**Files:**
- Modify: `wikitext/html/{T}/html/{HtmlRendererSpec,IndicatorsSpec,PageRunSpec}.scala`, `cite/ReferencesSpec.scala`, `suites/{ParserTests,ParserTestWiki,ParserTestsSpec}.scala`, `wikitext/html/src/test/scala/ua/org/wikimedia/caller/{RenderSpec,ArticleTextSpec}.scala`, `wikitext/core/{T}/suites/SuiteFiles.scala`, `suites/parser-tests.tsv`; `parser-features/` and `docs/parser-features.md` by their scripts; `wikitext/html/{CLAUDE,README,DECISIONS}.md`, `wikitext/CONTRIBUTING.md`

**Interfaces:**
- Consumes: `HtmlRenderer` with `<poem>` read (task 1)
- Produces: `SuiteFiles.Poem`, `Suite.gitHub(name = "poem", repository = "wikimedia/mediawiki-extensions-Poem", commit = "e9b878bf3ebe72bd12a7f7f68074de66b32895c5", folder = "tests/parser", sha256 = …)`

- [ ] **Step 1: another tag as the example.** Where these specs use `<poem>` for a tag that is not read, write `<score>`, with `NoTag("score")`; `HtmlRendererSpec` has `score` beside it already, so there its other one becomes `hiero`. Run `sbt wikitextHtml/test`. Expected: only `ParserTestsSpec` may still fail.
- [ ] **Step 2: the extension's own tests.** Add `SuiteFiles.Poem` (its `sha256` is the one that the failing test prints; the file is the same as in the image: compare them), read it in `ParserTests.cases`, add `poem` to `ParserTestWiki.Tags`, and raise `Cases` and `Viewed`. Expected: all of Poem's cases with classic HTML pass, and none is added to `parser-tests.tsv`.
- [ ] **Step 3: the comparison of parsers.** Run `sbt "wikitextTools/run answers parser-features"`, then `parser-features/make.py` as its README tells. Expected: `tag-poem-1` to `-3` are the same as MediaWiki's, and nothing else changes in the tables but counts.
- [ ] **Step 4: documents.** `<poem>` leaves the list of tags that are not read; README names it; CONTRIBUTING has `html/poems.jsonl` with its flag.
- [ ] **Step 5: real pages.** 20 pages with `<poem>` of each of the Ukrainian, Hebrew and English Wikipedias and of the Ukrainian Wikisource, by `LiveWiki`, compared with the wiki's own `action=parse` (`parser=classic` where it is asked for), one request at a time. A difference in a poem is mended or told in `DECISIONS.md`; the counts go in the pull request.
- [ ] **Step 6: check and commit.** `sbt scalafmtCheckAll scalafmtSbtCheck`, `sbt "scalafixAll --check"`, `sbt wikitextCore/test wikitextExpand/test wikitextLua/test wikitextHtml/test wikitextApi/test wikitextTools/test examples/test`. Expected: all pass. Then the review of the whole branch and the pull request "Poems in the renderer".

---

## Pull request 2: pages of disambiguation

### Task 3: The question, and modules

**Files:**
- Modify: `wikitext/expand/{P}/expand/{PageSource,Templates,Expansion,Scripting}.scala`, `wikitext/lua/{P}/lua/scribunto/TitleFunctions.scala`, `wikitext/api/{P}/api/ShownPage.scala`, `docker/wikitext/Truth.php`, `wikitext/expand/{T}/expand/PageCase.scala`, `wikitext/lua/{T}/lua/SavedModulesSpec.scala`
- Create: `wikitext/lua/src/test/resources/modules/disambiguation.jsonl`, `wikitext/lua/{T}/lua/TitleFieldsSpec.scala`

**Interfaces:**
- Produces:
  - `PageSource.disambiguations(titles: Vector[PageTitle]): Map[PageTitle, Boolean]`, default `Map.empty`: whether each is a page of disambiguation or leads to one, `false` for a page that is not there; one the source does not know about is left out
  - `Templates.isDisambiguation(title: Title): Boolean`, asked once for each page, else `notKnownTo`
  - `ScriptPage.isDisambiguation(title: Title): Boolean`
  - `Used.disambiguations: Set[PageTitle]`, the pages that modules asked about
  - `ExpansionSite.hasDisambiguation: Boolean`, whether `site.syntax.words.switches` has `disambiguation`
  - `PageCase.disambiguations: Set[PageTitle]`, from `"disambiguations":["{title}"]` of a line, empty without it

- [ ] **Step 1: the judge.** In `Truth.php`, when Disambiguator is loaded, each case empties the tables `page`, `redirect` and `page_props` and writes a row of `page` for each of its pages under the number that it has in memory, one of `redirect` for each that redirects, and one of `page_props` (`disambiguation`) for each title of `"disambiguations"`. The comment on top tells of the field. The flag `"silent":true` loads the extension already.
- [ ] **Step 2: old answers stay.** Save `html/silent.jsonl` anew into a folder outside the repository. Expected: the same file.
- [ ] **Step 3: save the cases.** `modules/disambiguation.jsonl`, each line with `"silent":true`: the page itself; a page that is one, is none, is missing, redirects to one, redirects to a redirect to one; with a section; a special page, `Media:`, another wiki; `mw.title.new('')`; the same title table asked twice, two tables of one title, and one question more than the limit of expensive calls; `mw.title.getCurrentTitle()`; an unknown field.
- [ ] **Step 4: write the tests.** `SavedModules.disambiguation` compared as `facts` is, and `TitleFieldsSpec`:

```scala
"A field that an extension adds to a title" should "be a problem when it is not here" in:
  for field <- Vector("pageImage", "pageAssessments") do
    problemsOf(field, WithSwitch) shouldBe Vector(Kind.NoLuaFunction(s"mw.title.$field"))

it should "be a problem when the source does not know the page" in:
  problemsOf("isDisambiguationPage", WithSwitch) shouldBe Vector(Kind.PageNotKnown(PageTitle("A")))

it should "be nil, and ask for nothing, in a wiki without the extension" in:
  shown("isDisambiguationPage", WithoutSwitch) shouldBe "nil"

"Any other field" should "be nil" in:
  shown("nosuchfield", WithSwitch) shouldBe "nil"
```

  `shown` and `problemsOf` run a module that returns `tostring(mw.title.new('A')[field])` on a `PageSource.of` that has `A`.
- [ ] **Step 5: see them fail.** Run: `sbt "wikitextLua/testOnly *SavedModulesSpec *TitleFieldsSpec"`. Expected: `nil` where `true` or `false` is wanted, and no problem.
- [ ] **Step 6: answer.** `getAttributeValue` reads the title by `titleOf` and matches the field. `isDisambiguationPage`: `Nil` without the switch; `Bool.False` when `!isOfPages(title)`; else `countExpensive()` each time, then the answer. In `ShownPage` the pages of `Used.disambiguations` but the page itself are among `templates`; the page itself sets `readsItself`.
- [ ] **Step 7: see them pass**, with `sbt wikitextExpand/test wikitextLua/test wikitextApi/test`. The gap leaves `wikitext/lua/DECISIONS.md`; the two other fields go in.
- [ ] **Step 8: commit** `fix: a title's fields of extensions are answered or told, never silently nil`.

### Task 4: The class of links

**Files:**
- Modify: `wikitext/html/{P}/html/{LinkHolders,LinkHtml}.scala`, `wikitext/expand/{P}/expand/Problem.scala`, `wikitext/html/{T}/html/{HtmlCase,SavedHtmlSpec,LinksSpec}.scala`
- Create: `wikitext/html/src/test/resources/html/disambiguation.jsonl`

**Interfaces:**
- Consumes: `PageSource.disambiguations`, `ExpansionSite.hasDisambiguation`, `PageCase.disambiguations` (task 3)
- Produces: `Problem.Kind.DisambiguationNotKnown`, told once a page at the first link whose page the source did not know about; `HtmlCases.disambiguation`; the class in `LinkHtml.toPage`

- [ ] **Step 1: save the cases**, each with `"silent":true`: links to one, to none, to a redirect to one, to a missing page and to a missing page that `"disambiguations"` names; with a section, with other words, `[[:Категорія:…]]`, `[[:Файл:…]]` with and without a page here; to the page itself; in a footnote, a caption, a heading, an image map's message; `{{A}}` that is one itself.
- [ ] **Step 2: write the tests.** `" to pages of disambiguation" -> HtmlCases.disambiguation` in `SavedHtmlSpec`, and in `LinksSpec`:

```scala
"Links whose pages may be of disambiguation" should "tell once that nobody knows it" in:
  val page = rendered("[[A]] [[B]] [[A]]", WithSwitch) // a source that has A and B, and no answer
  page.problems.map(_.kind) shouldBe Vector(Problem.Kind.DisambiguationNotKnown)
  page.html should not include "mw-disambig"

it should "not be asked about in a wiki without the extension" in:
  rendered("[[A]]", WithoutSwitch).problems shouldBe empty
```

- [ ] **Step 3: see them fail.** Run: `sbt "wikitextHtml/testOnly *SavedHtmlSpec *LinksSpec"`. Expected: the class is lacking, and the new kind is not found.
- [ ] **Step 4: write it.** `LinkHolders.Known.ask` asks `disambiguations` after `linkedFrom`, in one question, only with the switch and only for the pages that are `Page` or `Redirect`. The class is `mw-disambig` or `mw-redirect mw-disambig`.
- [ ] **Step 5: see them pass**, with all of `sbt wikitextHtml/test wikitextApi/test wikitextTools/test`. A test on a wiki with the switch that now has the new problem gets a source that answers; no test is made to ignore it.
- [ ] **Step 6: commit** `feat: the class of links to pages of disambiguation`.

### Task 5: The live wiki, and the documents

**Files:**
- Modify: `api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/Info.scala`, `InfoSpec.scala`, `docs/coverage.md`; `wikitext/api/{P}/api/LiveWiki.scala`, `wikitext/api/{T}/api/LiveWikiSpec.scala`; `wikitext/{html,api,lua}/DECISIONS.md`, `wikitext/{html,api}/README.md`, `wikitext/CONTRIBUTING.md`

**Interfaces:**
- Produces: `Info.linkclasses: Fields["linkclasses" *: EmptyTuple, Option[Vector[String]] *: EmptyTuple]`, `optional`, since 1.35 has it not; `LiveWiki`'s source answers `disambiguations`

- [ ] **Step 1: write the tests.** `InfoSpec`: `["mw-redirect","mw-disambig"]` is read, a page without the key gives `None`, and the request has `inprop=linkclasses`. `LiveWikiSpec`:

```scala
it should "tell pages of disambiguation from the answer about the links" in:
  // one step: prop=info, inprop=linkclasses, titles=A|B|C; A has ["mw-disambig"], B [], C is missing
  asked.live.source.linkedFrom(PageTitle("Example"), names): Unit
  asked.live.source.disambiguations(names) shouldBe names.zip(Vector(true, false, false)).toMap
  asked.isWhole()

it should "tell them of a page whose protections were asked first" in:
  // one step: inprop has both protection and linkclasses
  asked.live.source.protections(Vector(PageTitle("A"))): Unit
  asked.live.source.disambiguations(Vector(PageTitle("A"))) shouldBe Map(PageTitle("A") -> true)
  asked.isWhole()

it should "not know them when the wiki does not tell classes" in:
  // the answer has no linkclasses
  asked.live.source.disambiguations(Vector(PageTitle("A"))) shouldBe empty
```

- [ ] **Step 2: see them fail.** Run: `sbt "core/testOnly *InfoSpec" "wikitextApi/testOnly *LiveWikiSpec"`. Expected: `linkclasses` and `disambiguations` are not found.
- [ ] **Step 3: write it.** The fields that `statesOf`, `keepLinksOf` and `protectionsOf` ask for are one value of `LiveWiki`'s companion, `Info.default ++ Info.linkclasses`; `State` gets `isDisambiguation: Option[Boolean]`, `Some(false)` for a page that is not there.
- [ ] **Step 4: see them pass**, with `sbt core/test wikitextApi/test`.
- [ ] **Step 5: the real wiki.** `MEDIAWIKI4S_INTEGRATION=1 sbt "wikitextApi/testOnly *LiveWikiIntegrationSpec"`, with one page more there, a link to a page of disambiguation. Then the 100 real pages of the HTML's measurements anew. Expected: no page differs by `mw-disambig` alone, and no request more than before; the counts go in the pull request.
- [ ] **Step 6: documents.** The gap leaves both `DECISIONS.md`; in their place: who knows it, that 87,764 of 87,777 pages have the switch from a template, and the one problem a page. The READMEs tell a caller with a source of their own of `disambiguations`.
- [ ] **Step 7: check and commit** as in step 6 of task 2, with `core/test` and `sbt compatCheck`; then the review of the whole branch and the pull request "Pages of disambiguation in the renderer and in modules".
