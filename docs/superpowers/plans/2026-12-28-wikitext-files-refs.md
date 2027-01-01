# References, Files and Styles Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page's references, pictures, galleries and template styles become the HTML that MediaWiki 1.47 makes of them, so that a monument list is shown whole.

**Architecture:** The expansion tells a reader of tags about each tag at the moment MediaWiki would run it, so references are numbered in MediaWiki's order. Their HTML is made later, by the passes that `mediawiki4s-wikitext-html` has. Facts of files come from the caller, addresses of thumbnails from a pure function, and styles go through a filter of CSS whose grammar is a table and not code.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), its step 5.

## Global Constraints

- MediaWiki 1.47.1 decides every disagreement, with the extensions Cite and TemplateStyles and `wikimedia/css-sanitizer` 6.2.1 of the image `mediawiki:1.47`.
- Nothing is wrong in silence. What is not known or not supported is a `Problem` with its place; a file that the source does not know about is never shown as missing.
- `render` throws for no page, but for what the `PageSource` throws. No recursion as deep as the page nests, and no regular expression whose stack or time grows with the page.
- **The HTML goes into a browser, and CSS that anybody may write goes with it.** The filter of CSS lets through nothing that MediaWiki's stops. It may stop more, and then it is a problem.
- No network: `PageSource` and the caller's rules are all that is asked.
- The longest list, warm, takes at most 250 ms from its expanded text to HTML with its pictures, references and styles (150 ms today without them), and at most 1 s with its expansion.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in the `DECISIONS.md` of the module they are in. No wiki's page in the repository; the suites are downloaded at a pin, checked by SHA-256 and kept in the cache.
- Three pull requests: Tasks 1–3, 4–7, 8–10. Never merge without the owner's word.

## What real pages need

Counted on the 21,913 articles and 1,650 lists of step 4, with their templates expanded:

| | articles with it | lists with it | uses |
| --- | ---: | ---: | ---: |
| files | 19,574 | 1,650 | 312,696 |
| `<templatestyles>` | 21,414 | 1,650 | 186,314 |
| `<ref>` | 14,425 | 1,495 | 201,998 |
| `<references>` | 16,008 | 1,613 | 18,621 |
| `<gallery>` | 1,025 | 0 | 1,244 |

- Of the files, over 99.9 % are SVG, PNG, JPEG or GIF.
- Of the references in the lists, 133 of 51,547 call `Cite …`; of those in articles more than half do. A reference's text is expanded only when its list is made, so such a call runs as any other. Where its module needs Wikidata, that one reference stands as it is written.
- The 67 style pages at hand use 83 of the filter's 381 properties, `@media` and `@supports`.

## Where the wiki differs from MediaWiki 1.47

uk.wikipedia ran 1.48.0-wmf.9 on 2026-12-28. Its public source was compared with 1.47.1's in the folders `Linker`, `Parser`, `Media`, `Gallery` and `FileRepo/File`, and in Cite and TemplateStyles. Patches that Wikimedia
keeps private cannot be seen.

| where from | what | what we do |
| --- | --- | --- |
| **The version** | Nothing found that changes the HTML of references, pictures or styles; mostly deprecated code taken out. One change in reading: 1.47.1 limits how deep brackets nest, and that branch has no such limit | 1.47.1 decides. With 1.48 the pin moves, after the same comparison of sources and all saved answers made again |
| **Settings** ([public](https://github.com/wikimedia/operations-mediawiki-config/tree/master/wmf-config)) | Widths of thumbnails and their host, drawings up to 4,096 pixels and not 5,120, responsive lists off by default, sub-references on, other addresses allowed in styles, `utm_…` | A value in `PageRules`, with MediaWiki's own as `Default` and Wikimedia's as `Wikimedia`; what the API tells is read from it. `utm_…` is left out |
| **The wiki's own texts** | The label `а` of a back link in bold italics | The messages that the caller gives |
| **Other extensions** | `mw-disambig` on a link, the marks of DiscussionTools | Not imitated, told in `DECISIONS.md` |

So each difference from the live wiki is put in one of these four rows, or it is a fault of ours. The container is asked twice, with `Default` and with `Wikimedia`, so both are compared byte for byte without the live wiki.

## Not in this plan

- **Other tags:** `<timeline>` (1,118 articles), `<imagemap>` (681), `<math>` (169), `<mapframe>` (21 lists), `<poem>`, `<syntaxhighlight>`. They stay `NoTag`.
- **`Cite web` compared with the wiki, and Wikidata:** step 6.
- **Keeping what did not change** after an edit of one row: a plan of its own, before the editor moves to this module.
- Files other than SVG, PNG, JPEG, GIF and WebP (sound, video, PDF, TIFF, DjVu): the problem `NoFile`, shown as written, as today.
- Sub-references (`<ref details=…>`): Wikimedia has them on, but none of the pages counted uses one. Such a reference is a problem, `NoTag`. The wiki's list of bad images.
- The parameters `utm_…` that Wikimedia adds to addresses of pictures.

## Four choices to look at

1. **References are run by the expansion, not after it.** A `<ref>` in the condition of an `{{#if:}}` takes a number though it is never shown, and a list's texts are expanded in the middle of the page. Reading the finished text would number such pages wrongly. The price is a second port in `Expander`, like that of the modules.
2. **We work out the addresses of thumbnails.** The caller gives a file's size, kind and repository, which a dump has too. The other way, asking the wiki for each address at each width, needs the network for every new width. What no API tells (the widths that Wikimedia makes: 20, 40, 60, 120, 250, 330, 500, 960, …) is in `FileRules.Wikimedia…`, copied from its public settings.
3. **The grammar of CSS is a table.** MediaWiki's filter has about 4,000 lines of PHP that build a matcher for each property. The CSS standards write the same in one line (`[ <length> | <percentage> | auto ]{1,4}`), so we keep 381 such lines and one matcher that reads them. Each line is compared with MediaWiki's answers.
4. **`<gallery>` is in, as the last part of the pictures.** No list has one, and 1 in 21 articles does. It can be left out without touching the rest (Task 6).

## Review Focus

1. A name of a reference, a caption, `alt`, `link=` or a style that gets out of its attribute or its `<style>`: quotes, `</style>`, codes, marks, `javascript:` (Tasks 2, 5 and 9).
2. A reference in a template that is called twice, in a call that was given up, or in text that never reaches the page (Task 1).
3. A page made to be slow: 100,000 references of one name, references that nest through `#tag`, a style of 100 KB of open brackets or of `||` with many parts (Tasks 2 and 8).
4. A file of size 0, of 1 by 30,000 pixels, asked at `99999999px` or `x1px`, or with a name of quotes, `?`, `%` and Cyrillic letters (Tasks 4 and 5).
5. A source that knows nothing of a file or of a style page: a problem, and the page around it stands (Tasks 5 and 9).

## File Structure

`H` is `wikitext/html/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/html`, `T` the same under `src/test/scala`, `R` is `wikitext/html/src/test/resources`, `X` the expansion module's package, `M` the package of `model`.

| file | what it holds |
| --- | --- |
| `X/TagReader.scala`; `X/{Expander,Run,Frame,PageSource,ExpansionSite}.scala` | the port for tags; where it is called; the question about files; the messages worth asking for |
| `H/PageRules.scala` | what the wiki decides beside its messages: links, files, references |
| `H/PageTags.scala` | the reader of a page's tags, which gives each to one of the next three |
| `H/cite/{References,ReferenceLists,ReferenceHtml,ReferenceErrors}.scala` | references numbered; the lists; their HTML; what is wrong in them |
| `H/files/{FileOptions,FileHtml,Galleries}.scala` | what stands after the `\|` of a file; its HTML; galleries |
| `H/styles/{CssTokens,CssTree,ValueGrammar,CssValues,Selectors,StyleSheetFilter,TemplateStyles}.scala` | the filter of CSS from its characters up; the tag |
| `H` resources `styles/{properties,types}.tsv` | the grammar of each property and of the types they share |
| `M/record/FileFacts.scala`, `M/title/FileRules.scala` | a file's size and kind; a wiki's repositories and widths |
| `core`: `modules/FileRepoInfo.scala`, `SiteInfo`, `SiteOps`, `ImageInfo` | the same read from a wiki |
| `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh` | files with made-up sizes in the mode `html`; the mode `css` |

---

## Pull request 1: References

### Task 1: Tags told while the page is expanded

**Files:** create `X/TagReader.scala`. Modify `X/{Expander,Run,Frame}.scala`, `wikitext/expand/DECISIONS.md`. Test: `TagReaderSpec` in the expansion module.

**Interfaces — produces**

```scala
trait TagReader:
  private[mediawiki4s] def begin(page: TagPage): TagsOfPage
object TagReader:
  val None: TagReader

private[mediawiki4s] trait TagsOfPage:
  /** Reads `tag`, whose mark was just made. Tells whether a template that holds it is expanded again at each call. */
  def read(tag: Tag): Boolean
  /** Gives what forgets everything read after this moment. */
  def undo(): () => Unit
  /** The page was expanded to its end. */
  def ended(): Unit

private[mediawiki4s] final class TagPage:
  /** `text`, written in `tag`, expanded without the arguments of the template around it, with marks for its tags. */
  def expanded(text: String, tag: Tag): String
  def source(title: Title): Option[PageAnswer.Found]
  def notice(key: String, values: String*): String
  def note(kind: Problem.Kind): Unit
```

`Expander(site, source, limits, scripting, tags: TagReader)`; the shorter forms take `TagReader.None`, and with that nothing changes.

- `Frame.mark` and `{{#tag:}}` call `read` for every tag, also for one whose text is then dropped.
- A template without arguments is kept for its next call (`Frame.keptBare`) only when no tag in it said `true` (`PPFrame::setVolatile`).
- In `expanded` each call stands for itself, as an outermost one: one that needs what is not here is left as written there, with a problem at the call that holds the tag. It does not undo the list around it.
- `Run.outermost` takes `undo()` before a call and runs it when the call is given up.

- [ ] **Step 1: Write the failing test,** with a reader that records:

```scala
"A reader of tags" should "hear a tag that the page drops" in {
  read("{{#if:<ref>a</ref>||}}<ref>b</ref>") shouldBe Vector("a", "b")
}
it should "hear a tag of a template at each call" in {
  read("{{R}}{{R}}", "R" -> "<ref>a</ref>") shouldBe Vector("a", "a")
}
it should "forget the tags of a call that was given up" in {
  standing("{{G}}<ref>b</ref>", "G" -> "<ref>a</ref>{{#property:P1}}") shouldBe Vector("b")
}
it should "expand the text of a tag without the arguments around it" in {
  expandedIn("{{A|x}}", "A" -> "<ref>{{{1|none}}}</ref>") shouldBe "none"
}
```

  Also: a call in a reference's text that is not supported leaves the rest of the list standing.
- [ ] **Step 2: Run it:** `sbt "wikitextExpand/testOnly *TagReaderSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the tests of the expansion, Lua and HTML modules.** Expected: pass, with no saved answer changed.
- [ ] **Step 5: Commit.** `Tags told to a reader while a page is expanded`

### Task 2: References numbered and listed

**Files:** create `H/{PageRules,PageTags}.scala`, `H/cite/{References,ReferenceLists,ReferenceHtml}.scala`. Modify `H/{HtmlRenderer,PageRun,SetAside,CoreTags}.scala`, `X/ExpansionSite.scala`; `Truth.php` and the script (Cite loaded). Test: `T/cite/ReferencesSpec.scala`, cases `ref-…` of `SavedHtmlSpec`, each asked with both sets of settings (`html … [en] [wikimedia]`).

**Interfaces — consumes** `TagReader`. **Produces**

- `final case class PageRules(links: LinkRules, references: ReferenceRules)`; the constructors of `HtmlRenderer` take it in place of `LinkRules`. Task 4 adds `files`, Task 9 `styles`.
- `final case class ReferenceRules(responsive: Boolean, legacyLabels: Boolean)`, `ReferenceRules.Default` with Cite's own settings, both `true`, and `ReferenceRules.Wikimedia` with `responsive = false`, the default there; some 20 named Wikipedias, en.wikipedia among them, and all Wiktionaries, Wikiquotes and Wikivoyages have `true`. No API tells them.
- `References`, immutable, so that `undo` is only the older value:

```scala
final case class Reference(id: Int, group: String, name: Option[String], number: Int, uses: Int, text: Option[String])
References.empty.used(name: Option[String], group: String, text: Option[String]): (References, Use)
References.listed(group: String): (References, Vector[Reference])   // empties the group
```

- `PageTags` is the `TagReader` of the module: it remembers what each `Tag` became, and `SetAside` asks it.

What the implementer cannot guess:

- `<references>` expands the text of its references at once, in the list's order, and empties its group. References inside `<references>…</references>` are taken back and read again as definitions, which give a text and are no uses.
- A `<ref>` in the text of a `<ref>` is not run where it stands but when the list is made.
- The passes over the texts of references run before those over the page, in the order of the lists, since links to the web without words are numbered through all of them (`[1]`).
- At the end of the page the group without a name gets its list by itself, and any other group an error.
- The HTML comes from the wiki's messages (`cite_reference_link`, `cite_references_link_one`, `cite_references_link_many` and those beside them), read as wikitext. `MessageKeys` gets their names, and those of the errors.
- Over 10 references in a responsive list add the class `mw-references-columns`.

- [ ] **Step 1: Write the failing test:** about 120 cases: names (figures only, blanks, `_`, quotes, codes, Cyrillic, letters that differ by capitals), groups (`lower-alpha`, Cyrillic, one with its own `cite_link_label_group-…`), one name with two texts, a text given after its first use, `#tag:ref`, a reference in a reference, in a heading, a table, a link and a caption, two lists, a list with definitions, a list in a template, over 10 and over 100 references, 30 uses of one. And:

```scala
"A reference that is dropped" should "take its number" in {
  html("{{#if:<ref>a</ref>||}}x<ref>b</ref>") should include("id=\"cite_ref-2\"")
}
it should "keep its name in its attribute" in {
  HtmlCheck.of(html("""<ref name='"><img onerror=x'>a</ref>""")) shouldBe Vector.empty
}
"100,000 uses of one name" should "take 10 s at most" in {
  within(10.seconds)(html("<ref name=a>b</ref>" + "<ref name=a/>" * 100_000)) should endWith("</ol>")
}
```

- [ ] **Step 2: Save MediaWiki's answers** (`scripts/wikitext-truth.sh html …`) **and run it.** Expected: does not compile. If a line of the test above is not what MediaWiki answers, its answer wins.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again, and compare 20,000 random pages of references** (names, groups, lists, templates and `#tag` in random order). Expected: pass; `0 differ`, or a ruling for each kind that differs.
- [ ] **Step 5: Commit.** `References of a page`

### Task 3: What is wrong in references, and Cite's own tests

**Files:** create `H/cite/ReferenceErrors.scala`; modify `T/suites/*`, `R/suites/parser-tests.tsv`, both `DECISIONS.md`, `docs/research/2026-12-28-wikitext-html.md`. Test: `ReferenceErrorsSpec`, `ParserTestsSpec`.

**Interfaces — produces** `ReferenceErrors.of(…): Vector[CiteError]`, `CiteError(key: String, values: Vector[String])`, written as `<span class="error mw-ext-cite-error" lang="…" dir="ltr">` by the message `cite_error`.

The rules and their order are those of `Validator.php` and `ReferenceListFormatter.php`: no text and no name, a name that nothing defines, one name with two texts (compared after their marks are taken out), a definition that is not used, an attribute that Cite does not know, a group without a list.

- [ ] **Step 1: Write the failing test:** a case for each message that Cite 1.47 can show with sub-references off. `ParserTests` also reads Cite's files at the pin of `scripts/extension-source.sh`: `citeParserTests` (185 cases), `citeSmokeTests` (8), `responsiveReferencesTests` (8), `urlFragmentModeTests` (6). Left out by name: `subReferencingTests`, `visualEditorHtml2WtTests` (they turn HTML into wikitext), `indicatorTests`, `parserFunctionTests`.
- [ ] **Step 2: Run it.** Expected: fail, the errors missing.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again.** Expected: pass; each case of Cite's that does not pass has its line and reason in the table.
- [ ] **Step 5: Compare the 23,563 real pages with their references put back,** files and styles still cut out. The two sides now get the page and its templates, not the expanded text, because the numbers depend on the order of expansion. MediaWiki took about 13,300 s for that in step 3 with 7 processes, so it runs in the background, once. Expected: each kind of difference is fixed or told in the note.
- [ ] **Step 6: Commit, and open pull request 1.** `Errors of references, and Cite's own tests`

---

## Pull request 2: Pictures

### Task 4: Facts of files and addresses of thumbnails

**Files:** create `M/record/FileFacts.scala`, `M/title/FileRules.scala`, `core`'s `modules/FileRepoInfo.scala`; modify `SiteInfo.scala`, `SiteOps.scala`, `ImageInfo.scala`, `X/PageSource.scala`, `TypedBindings`, `docs/{coverage,compatibility}.md`. Test: `FileRulesSpec`, `FileRepoInfoSpec`, `SiteOpsSpec`, `BindingsOracleSpec`.

**Interfaces — produces**

```scala
final case class FileFacts(name: FileName, repository: String, width: Int, height: Int, kind: FileKind, languages: Set[String])
enum FileKind { case Svg, Png, Jpeg, Gif, WebP, Other }

final case class FileRules(repositories: Map[String, FileRepository], defaultWidth: Int, widths: Vector[Int], largestDrawing: Int, uploadPage: Option[String]):
  def thumbnail(file: FileFacts, asked: AskedSize, language: String): Option[Thumbnail]
final case class FileRepository(url: String, thumbUrl: String)
final case class AskedSize(width: Option[Int], height: Option[Int])
final case class Thumbnail(url: String, width: Int, height: Int, doubled: Option[String])
object FileRules { val WikimediaWidths: Vector[Int]; val WikimediaLargestDrawing = 4096 }

enum FileAnswer { case Found(facts: FileFacts); case Missing }
trait PageSource { def files(names: Vector[FileName]): Map[FileName, FileAnswer] = Map.empty }   // added
```

- `FileFacts.name` is the name under which the file lies: for a file asked by a redirect, the target's.
- `wiki.site.fileRules` reads `meta=filerepoinfo` and the wiki's `thumblimits`; `widths` are Wikimedia's for a wiki whose thumbnails lie on a Wikimedia host, else none. `ImageInfo.factsFields` and `toFacts` give the facts of an answer; `languages` stays empty there, so a drawing with translations gets the address of its English version (a gap, told).
- The rules are `ImageHandler::normaliseParams`, `getSteppedThumbWidth`, `File::scaleHeight` and `MediaHandler::fitBoxWidth`: the height goes by the width; a width between two steps takes the next one; at the original's width or over, a picture that is no drawing has the original's address. SVG adds `.png`.

- [ ] **Step 1: Write the failing test.** These addresses are uk.wikipedia's of 2026-12-28, without `utm_…`:

```scala
thumbnail(flag /* svg 1200×800 */, width = 22) shouldBe
  Thumbnail("…/thumb/4/49/Flag_of_Ukraine.svg/40px-Flag_of_Ukraine.svg.png", 22, 15, Some("…/60px-Flag_of_Ukraine.svg.png"))
thumbnail(example /* jpg 172×178 */, width = 100, height = 50) shouldBe
  Thumbnail("…/thumb/a/a9/Example.jpg/60px-Example.jpg", 48, 50, Some("…/120px-Example.jpg"))
thumbnail(example, width = 250) shouldBe Thumbnail("…/a/a9/Example.jpg", 172, 178, None)
```

  Also: sizes 0, 1 by 30,000 and 99,999,999; names with `"`, `?`, `%`, `'` and Cyrillic letters.
- [ ] **Step 2: Run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again,** with the specs of `core`'s bindings. Expected: pass.
- [ ] **Step 5: Commit.** `Facts of files and addresses of thumbnails`

### Task 5: Pictures in a page

**Files:** create `H/files/{FileOptions,FileHtml}.scala`. Modify `H/{InternalLinks,PageRules,PageRun,Rendered}.scala`; `Truth.php`: files as rows of the table `image`, with thumbnails that are not made (`transformVia404`), from `"files"` of a line. Test: cases `file-…`, `FileOptionsSpec`, the suite's 195 cases that wait for `images`.

**Interfaces — consumes** `FileRules.thumbnail`, `PageSource.files`. **Produces**

- `FileOptions.read(parts: Vector[String]): FileOptions`, the words from the wiki's `magicwords` (`img_width`, `img_thumbnail`, …), which `MarkupWords` gets as `imageWords`: `міні`, `100x50пкс`, `праворуч`.
- `FileHtml.of(facts: Option[FileFacts], options: FileOptions, …): String` (`Linker::makeImageLink` and `makeThumbLink2`), and `[[Media:…]]` as a link to the original.
- `PageRules.files: FileRules` and `Rendered.files: Vector[FileName]`, each file once.

What the implementer cannot guess:

- All files of a page are asked about in one question. The links inside a caption are held as links of the page, so a picture is written after the pass that finds links and before the answer is known: it is a mark of its own, filled with the pages' links (`LinkHolders`).
- The first of `thumb`, `frame` and `frameless` counts, the last caption, the first side. An option that is not valid becomes the caption.
- `alt` and the title are the caption's text without tags, with its marks put back first.
- `link=` takes a page, an address or nothing. An address must have a protocol of the wiki.
- A missing file is a red link with `mw-broken-media` and its width; one that the source does not know about is `NoFile`, as today.

- [ ] **Step 1: Write the failing test:** about 150 cases: each option in Ukrainian and English, two of a kind, captions with links, lists, tables, references and another file in them, `link=` in all forms, missing files, redirects, a file in a heading and in a table's cell; and `HtmlCheck` on captions and `alt` with quotes, `<`, marks and `javascript:`.
- [ ] **Step 2: Save MediaWiki's answers and run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again, and compare 20,000 random pages of pictures.** Expected: pass; `0 differ`, or a ruling for each kind; of the 195 cases only those with sound, video, DjVu or `<gallery>` stay in the table.
- [ ] **Step 5: Commit.** `Pictures of a page`

### Task 6: Galleries

**Files:** create `H/files/Galleries.scala`; modify `H/PageTags.scala`. Test: cases `gallery-…`, the suite's `galleries`.

**Interfaces — consumes** `FileHtml`, `TagPage.expanded`. **Produces** `Galleries.html(tag: Tag, …): String`: the modes `traditional`, `nolines`, `packed`, `packed-hover`, `packed-overlay` and `slideshow`, with `widths`, `heights`, `perrow`, `caption` and `showfilename`; an unknown mode is `traditional`.

- [ ] **Step 1: Write the failing test:** about 50 cases: each mode, lines without a file, names with `%20`, captions with `|`, links and references, `alt=` and `link=` of a line, a missing file, a size in `пкс`.
- [ ] **Step 2: Save MediaWiki's answers and run it.** Expected: fail, the tag shown as written.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again.** Expected: pass.
- [ ] **Step 5: Commit.** `Galleries of a page`

### Task 7: Pictures of real pages

**Files:** `docs/research/2026-12-28-wikitext-html.md`, `wikitext/html/DECISIONS.md`, `CLAUDE.md`'s paragraph on the module.

- [ ] **Step 1: Compare the 23,563 pages with their files and galleries put back.** Both sides get the same made-up size and kind for each name, from the hash of the name, and one name in 50 is missing. Expected: each kind of difference is fixed or told in the note.
- [ ] **Step 2: Compare 100 lists with uk.wikipedia,** one at a time, with the files' facts from its API, as step 4 did. `utm_…` is taken out of the wiki's side. Expected: only differences already told.
- [ ] **Step 3: Measure the longest list.** Expected: 250 ms at most, warm.
- [ ] **Step 4: Commit, and open pull request 2.** `Pictures of real pages`

---

## Pull request 3: Styles

### Task 8: CSS read, and the grammar of its values

**Files:** create `H/styles/{CssTokens,CssTree,ValueGrammar,CssValues}.scala`, `styles/{properties,types}.tsv`; `Truth.php` and the script: `css {in.jsonl} {out.jsonl}`, from `{"id","css"}` to the same with `"filtered"` and `"errors"`, by the wiki's own `TemplateStylesContentHandler`. Test: `T/styles/{CssTokensSpec,ValueGrammarSpec,CssValuesSpec}.scala`, `R/styles/css.jsonl`.

**Interfaces — produces**

```scala
CssTokens.of(css: String): Vector[CssToken]          // CSS Syntax 3; written back by CssTokens.minified
CssTree.sheet(tokens: Vector[CssToken]): Vector[CssRule]
ValueGrammar.parsed(line: String): ValueGrammar      // a b, a | b, a || b, a && b, [ ], ?, *, +, #, {n,m}, <type>, 'property'
CssValues.takes(property: String, value: Vector[CssToken]): Boolean
```

- `properties.tsv` has `{property}`, `{grammar}`; `types.tsv` the shared types (`<color>`, `<image>`, `<bg-position>`, `calc()`, `var()`). A line that does not read, or a type that no line defines, fails a test.
- Brackets nest 100 deep at most, as in MediaWiki (`Parser::CV_DEPTH_LIMIT`). The matcher keeps where it has been, so that `||` with many parts takes no more than parts times tokens.

- [ ] **Step 1: Write the failing test:** the declarations of `StylePropertySanitizerTest::provideDeclarations`, read from css-sanitizer at commit `60973b8355c72a4acdddca3dcaa93bc901e0ccf2` (downloaded, never copied: its licence is Apache 2.0); a value taken and one refused for each of the 381 properties, made from the grammar; and 100 KB of `(`, `[` and `a a a …` against `||`, each within a second.
- [ ] **Step 2: Save MediaWiki's answers and run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again, and compare 100,000 random values** made from the grammar and then broken in one place. Expected: pass; **none that MediaWiki refuses is taken**; those that only we refuse are fixed or listed in `DECISIONS.md`.
- [ ] **Step 5: Commit.** `The grammar of CSS as a table`

### Task 9: Template styles

**Files:** create `H/styles/{Selectors,StyleSheetFilter,TemplateStyles}.scala`; modify `H/{PageTags,PageRun}.scala`, `X/ExpansionSite.scala` (the messages `templatestyles-…`). Test: `StyleSheetFilterSpec`, cases `style-…`, TemplateStyles' own parser test.

**Interfaces — consumes** Task 8, `TagPage.source`. **Produces** `StyleRules`, `StyleSheetFilter(rules).filtered(css: String, wrapper: Option[String]): FilteredStyle` (`css`, `errors: Vector[StyleError]`), `TemplateStyles.html(tag: Tag): String`.

What the implementer cannot guess:

- Every selector gets `.mw-parser-output` before it, and the wrapper after that; a part for `html` or `body` stays in front of both. A selector that does not read drops its whole rule.
- The rules let through are style rules, `@media`, `@supports`, `@page`, `@keyframes`, `@font-face` with a name that begins with `TemplateStyles`, and `@namespace` at the start. No `@import`. Addresses only of Commons, by the patterns of `TemplateStylesAllowedUrls`: `StyleRules.Default` has the extension's, `StyleRules.Wikimedia` those of Wikimedia's settings, which also take `thumb.wikimedia.org` and an address without `https:`.
- A sheet over 102,400 bytes is refused. A result with `<` or `</` before a letter or `!` is thrown away whole; U+007F becomes U+FFFD.
- The errors stand in a comment before the style, with `*`, `-`, `<` and `>` put as other signs, as in MediaWiki.
- The key is `r{revision}`, or the SHA-1 of the text when the source gives no revision, with `/mw-parser-output/{wrapper}` for one with a wrapper. The second `<style>` of a key becomes `<link rel="mw-deduplicated-inline-style" href="mw-data:TemplateStyles:{key}">`, after the repair of tags.
- A page counts as a style when its name ends in `.css`, since a source tells no content model (a gap, told).
- A page's styles are filtered once for each revision and wrapper and kept by the `HtmlRenderer`, 1,000 at most.

- [ ] **Step 1: Write the failing test:** about 120 sheets, among them each data set of `TemplateStylesContentHandlerTest`; and hostile ones:

```scala
"A style" should "never end its element" in {
  for one <- Vector("a{content:'</style><script>'}", "a{content:'\\3c/style>'}", "/*</style>*/a{color:red}", "</style>")
  yield HtmlCheck.of(styled(one)) shouldBe Vector.empty
}
it should "ask no other host for anything" in {
  filtered("a{background:url(//example.org/x.png)}").css should not include "example.org"
}
```

  Also: a source that does not know the page gives a problem, and the page around it stands.
- [ ] **Step 2: Save MediaWiki's answers and run it.** Expected: does not compile.
- [ ] **Step 3: Implement.** `HtmlCheck` learns `<style>` and `<link>` in exactly these two forms.
- [ ] **Step 4: Run it again.** Expected: pass.
- [ ] **Step 5: Commit.** `Template styles of a page`

### Task 10: Real pages whole

**Files:** the research note, both `DECISIONS.md`, the design's status line and table, `docs/compatibility.md`, `CLAUDE.md`, the README's example.

- [ ] **Step 1: Compare the filter on the 67 style pages at hand** and those of the 135 names used that the wiki still has. Expected: the same CSS for every one.
- [ ] **Step 2: Compare the 23,563 pages with nothing of this step cut out.** Expected: each kind of difference is fixed or told.
- [ ] **Step 3: Compare 100 lists with uk.wikipedia,** and draw the longest and the smallest with Chrome beside the wiki's. Expected: no difference that is not told.
- [ ] **Step 4: 20,000 random and hostile pages** with references, pictures and styles together through `HtmlCheck`. Expected: no finding, none over 10 s.
- [ ] **Step 5: Measure:** the three longest lists and 957 articles, as in step 4. Expected: within the constraints.
- [ ] **Step 6: Commit, and open pull request 3.** `References, files and styles of real pages`
