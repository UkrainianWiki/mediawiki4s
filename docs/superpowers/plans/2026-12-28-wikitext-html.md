# HTML of a Page Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page's wikitext becomes the HTML that MediaWiki 1.47's classic parser makes of it, without a wiki; files, references and styles are named as missing until step 5.

**Architecture:** A new published module, `mediawiki4s-wikitext-html`. It takes the expanded text with its marks (`Expansion.marked`) through MediaWiki's passes in their order, each a small object from text to text, then builds a tree of the result, repairs the nesting as MediaWiki's Remex does, and writes it. A page's links are looked up together, once.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), its step 4.

## Global Constraints

- MediaWiki 1.47.1 decides every disagreement: `Parser.php`, `BlockLevelPass.php`, `Sanitizer.php`, `LinkHolderArray.php`, `Tidy/` and `remex-html` of the image `mediawiki:1.47`.
- The result is what `ParserOutput::runOutputPipeline` gives without the contents box, the links to edit a section and the outer `<div>`: headings are finished (`<div class="mw-heading mw-heading2"><h2 id="…">`).
- Nothing is wrong in silence. What is not supported is shown as its wikitext in `<span class="mw4s-unsupported">`, escaped, and is a `Problem` with its place.
- `render` throws for no page, but for what the `PageSource` throws. No recursion as deep as the page nests, and no regular expression whose stack or time grows with the page.
- **The HTML goes into a browser.** Only what `Sanitizer` lets through leaves the module, and every case of `sanitizer.txt` in `parserTests` that the classic parser has is required.
- The longest list, warm, takes at most 100 ms from its expanded text to HTML on the computer where the trial took 104 to 108 ms.
- The module depends on `wikitext-expand` alone, not on Lua: a caller gives its `Scripting`. Until pull request 4 all of it is `private[mediawiki4s]`, so `main` never offers a renderer with passes missing.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in `wikitext/html/DECISIONS.md`, with only a pointer elsewhere. No wiki's page in the repository; `parserTests` is downloaded at a pin, checked by SHA-256 and kept in the cache.
- Four pull requests: Tasks 1–2, 3–5, 6–8, 9–10. Never merge without the owner's word.

## Not in this plan

- **Step 5:** `[[File:…]]`, `[[Media:…]]`, `<gallery>`, `<ref>`, `<references>`, `<templatestyles>`. Each is a problem.
- **Keeping what did not change** after an edit of one row, and finding a row in the HTML by its place in the source. They change `Expander` more than this module and get a plan of their own, before the editor moves to it.
- The contents box and the links to edit a section. `Rendered.headings` has what a caller needs to make them.
- Languages with variants (`-{…}-` in Serbian or Chinese): a page of such a wiki is a problem as a whole. Other tags than `<nowiki>` and `<pre>`: a problem, `NoTag`.
- `$wgRawHtml`, images by their bare address, and a wiki's own settings that its API does not tell.

## Two choices to look at

- **The repair of badly nested tags is ours, not jsoup's.** MediaWiki's reader leaves `&nbsp;` and its like unread, and wraps loose text in `<p>` while the tree is still being changed, moving nodes as it goes. A library that gives a finished tree of read text offers neither. Ours needs only the part of the HTML rules that the filter lets through: no scripts, forms, frames or nested documents. That part is about 3,200 lines in PHP. (jsoup was not tried; this is from reading Remex.)
- **The rules of links come from the wiki.** In Ukrainian `«[[Київ]]»` takes both quotation marks into the link. `meta=siteinfo` tells that (`linktrail`, `linkprefixcharset`), and our `SiteInfo` does not read it yet: Task 6 adds it to `model` and `core`.

## Review Focus

1. HTML that gets past the filter: a mark inside an attribute, `style="…"` with codes and comments, `href` in another spelling of `javascript:`, a template that gives half a tag (Tasks 2 and 9).
2. A page of 2 MB made to be slow: 100,000 open `<b>` or `[[`, one line of `'`, lists 10,000 deep, tables in tables (Task 9).
3. A link whose page the source does not know about: a problem, never red (Task 7).
4. A call left as written inside a table or an attribute: the table around it still stands, and the wikitext shown is not read as markup (Task 9).
5. Text that looks like our marks in the page itself, and characters that XML forbids (Task 9).

## File Structure

`H` is `wikitext/html/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/html`, `T` the same under `src/test/scala`, `R` is `wikitext/html/src/test/resources`, `X` the expansion module's package.

| file | what it holds |
| --- | --- |
| `H/HtmlRenderer.scala`, `H/Rendered.scala` | the entry point; the result |
| `H/PageRun.scala` | one page: the order of the passes, the texts set aside |
| `H/tidy/{HtmlTokens,TreeBuilder,OpenElements,FormattingElements,Tables,Paragraphs,HtmlWriter}.scala` | tags to a tree by the rules of HTML 5; loose text in `<p>`; the tree as text |
| `H/{TagFilter,AttributeFilter,StyleFilter,Attributes}.scala` | `Sanitizer`: tags, attributes, CSS in `style`; attributes read and written |
| `H/{TableMarkup,Rules,Switches,Headings,Blocks,FrenchSpaces}.scala` | the passes without links |
| `H/{LinkText,InternalLinks,ExternalLinks,FreeLinks,LinkHtml,LinkFacts}.scala` | the passes of links; what a link looks like; what is known of the pages |
| `H/CoreTags.scala` | `<nowiki>` and `<pre>` |
| `model`'s `title/LinkRules.scala`, `core`'s `SiteInfo` and `SiteOps` | the wiki's rules of links |
| `X/{PageSource,Expansion,Problem}.scala` | what the renderer asks for and is told |
| `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh` | the modes `html`, `tidy` and `save-html` |
| `R/html/{cases,uk,en}.jsonl`, `R/suites/parser-tests.tsv` | MediaWiki's saved answers; the suite's cases that do not pass, each with its reason |

---

## Pull request 1: The filter and the repair

### Task 1: A tree out of badly nested tags

**Files:** create the project `wikitextHtml` in `build.sbt` (published; in the aggregate `wikitext`, `compatCheck` and the smoke test) and `H/tidy/*`. Modify `Truth.php`, `wikitext-truth.sh`: `tidy {in.jsonl} {out.jsonl}`, from `{"id","html"}` to the same with `"tidied"`, by the wiki's own `Tidy` service. Test: `T/tidy/{TidySpec,RandomTags}.scala`, `R/html/tidy.jsonl`.

**Interfaces — produces** `Tidy.tidied(html: String): String`, and `Tidy.tree(html: String): Element` for the headings.

- The tokens keep codes of characters as they are written (`ignoreCharRefs`).
- The tree is built by the modes `InBody`, `InTable`, `InTableText`, `InCaption`, `InColumnGroup`, `InTableBody`, `InRow`, `InCell`, with the list of formatting elements (three equal ones at most), the adoption agency (8 rounds outside, 3 inside) and foster parenting. `RemexCompatBuilder`'s exception for `<figure typeof="mw:File">` is in, since step 5 needs it. Elements that only extensions write (`svg`, `math`, `style`, `link`, `meta`) pass as they are.
- `Paragraphs` is `RemexCompatMunger`, called at each insertion and move, not after the tree is done.
- `HtmlWriter` is `RemexCompatFormatter`: `mw-empty-elt` on empty `li`, `p` and `tr`, a paragraph without text left out, U+00A0 as `&#160;`, codes in one form. It walks the tree without recursion.

- [ ] **Step 1: Write the failing test:** about 150 cases by hand, 1,000 of `RandomTags(seed)` (tags of the filter's list in random order, half of them closed wrongly), and:

```scala
"Tidy" should "repair what crosses" in {
  tidied("<b>a<i>b</b>c</i>") shouldBe "<p><b>a<i>b</i></b><i>c</i></p>"
  tidied("<table>a<tr><td>b") shouldBe "a<table><tbody><tr><td>b</td></tr></tbody></table>"
}

it should "take 200,000 open tags" in { tidied("<div>" * 200_000) should endWith("</div>") }
```

- [ ] **Step 2: Save MediaWiki's answers and run it.** `scripts/wikitext-truth.sh tidy …`, then `sbt "wikitextHtml/testOnly *TidySpec"`. Expected: does not compile. The two answers written above are MediaWiki's, asked on 2026-12-28.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again, and compare 100,000 fresh random texts.** Expected: pass; `0 differ`.
- [ ] **Step 5: Commit.** `Badly nested tags repaired as MediaWiki does`

### Task 2: The filter of tags and attributes

**Files:** create `H/{TagFilter,AttributeFilter,StyleFilter,Attributes}.scala`. Modify the script: `html {in.jsonl} {out.jsonl} [en]`, lines as for `expand`, to the same with `"html"`, the form of the constraints. Test: `T/{FilterSpec,suites/ParserTests,suites/ParserTestsSpec}.scala`, cases `filter-…`.

**Interfaces — produces**

- `TagFilter.filtered(text: String, unmarked: String => String): String` (`internalRemoveHtmlTags`).
- `Attributes.read(text): VectorMap[String, String]` (`decodeTagAttributes`), `AttributeFilter.written(text, element): String` (`fixTagAttributes`), `StyleFilter.checked(css): String` (`normalizeCss` and `checkCss`).
- `ParserTests.cases: Vector[ParserTestCase]` (file, name, wikitext, options, configuration, the classic HTML), read from the 28 files with cases.

`unmarked` gives the text behind a mark: a mark in an attribute is written out before the value is checked, never after.

- [ ] **Step 1: Write the failing test:** about 120 cases with attributes of each allowed element, URLs in `cite` and `itemid`, `style` with `expression(`, `url(`, `\65`, comments left open and full-width letters; `data-mw-…`, `aria-…`, `id` with blanks; and the suite, with every case that does not pass in `parser-tests.tsv`, whose reasons are `files`, `variants`, `tags`, `configuration`, `language`, `contents`, `edit links`, `entry point` or `task {n}`. A line no longer needed fails.
- [ ] **Step 2: Run it.** Expected: does not compile.
- [ ] **Step 3: Implement.** The lists of elements and attributes are copied from `setupAttributesAllowedInternal` and `getRecognizedTagData`.
- [ ] **Step 4: Run it again.** Expected: pass; the suite's 42 cases of `sanitizer.txt` wait only where they need a later task.
- [ ] **Step 5: Commit, and open pull request 1.** `Only MediaWiki's tags and attributes`

---

## Pull request 2: Everything but links

### Task 3: Tables, rules and switches

**Files:** create `H/{PageRun,TableMarkup,Rules,Switches,CoreTags}.scala`. Test: `T/SavedHtmlSpec.scala`, cases `table-…`, `rule-…`, `switch-…`, `nowiki-…`, `pre-…`.

**Interfaces — consumes** Tasks 1 and 2, `Expander`, `Expansion`. **Produces**

- `PageRun(site, expansion, facts).html: String`, which each later task adds its pass to, in the order of `internalParse` and `internalParseHalfParsed`: filter, tables, rules, switches, headings, links, quotes, links to the web, free links, the marks set aside, lists and paragraphs, the pages of links, `<nowiki>`, repair.
- `TableMarkup.read(text): String` (`handleTables`), `Rules.read`, `Switches.read(text): (String, Set[String])`: the switches by MediaWiki's ids, and `__TOC__` as its `<meta>`.

- [ ] **Step 1: Write the failing test:** about 100 cases: cells with attributes, `||` and `!!`, a caption, tables in tables, one that is never closed or has no row, `{|` after `:::`, a cell with `[[a|b]]` before its `|`, rows that a template gives; `<pre>` with a first line break and with codes.
- [ ] **Step 2: Run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Save MediaWiki's answers and run again.** Expected: pass; the lines `task 3` leave the suite's table.
- [ ] **Step 5: Commit.** `Tables, rules and switches of a page`

### Task 4: Bold, italic, lists and paragraphs

**Files:** create `H/{Blocks,FrenchSpaces}.scala`; `X/Quotes.scala` opened to `private[wikitext]`. Cases `quote-…`, `list-…`, `paragraph-…`, `indent-…`.

**Interfaces — consumes** `Quotes.asTags(text): String`. **Produces** `Blocks.read(text: String, lineStart: Boolean): String` (`BlockLevelPass`, with its search for the `:` of `;a:b` by states), `FrenchSpaces.armoured(text): String`.

- [ ] **Step 1: Write the failing test:** about 120 cases, and 1,000 of `RandomLines(seed)` (lines that begin with a mix of `*#:;`, blanks, block tags and nothing).

```scala
"A colon in a tag or a link" should "not end a term" in {
  html(";<span title=\"a:b\">c</span>:d") should include("<dd>d</dd>")
}
```

- [ ] **Step 2: Run it.** Expected: fail, with the lists as plain text.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Save MediaWiki's answers, run again, and compare 100,000 fresh random texts.** Expected: pass; `0 differ`; the lines `task 4` leave the table.
- [ ] **Step 5: Commit.** `Lists and paragraphs of a page`

### Task 5: Headings

**Files:** create `H/Headings.scala`; `X/Anchors.scala` opened. Cases `heading-…`.

**Interfaces — consumes** `Tidy.tree`, `Anchors.id`. **Produces** `Headings.marked(text)` (`handleHeadings`), `Headings.finished(text): (String, Vector[Heading])`, and the public `final case class Heading(level: Int, text: String, anchor: String)`, whose `text` is HTML with only the tags of a contents line.

Two headings alike get `_2`, compared without regard to capitals. One written as `<h2>` with attributes has the class `mw-html-heading` and no `<div>`. The place of the contents box (`<meta property="mw:PageProp/toc" />`) stands before the first heading from four headings on, as in MediaWiki, and is left out of the result.

- [ ] **Step 1: Write the failing test:** about 60 cases, with links, tags, codes and templates in headings, `=` in odd numbers, a comment after the last `=`.
- [ ] **Step 2: Run it.** Expected: fail.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Save MediaWiki's answers and run again.** Expected: pass; the lines `task 5` leave the table.
- [ ] **Step 5: Commit, and open pull request 2.** `Headings of a page`

---

## Pull request 3: Links

### Task 6: The wiki's rules of links

**Files:** create `title/LinkRules.scala` in `model`; modify `core`'s `modules/SiteInfo.scala`, `SiteOps.scala`, `docs/compatibility.md`. Test: `LinkRulesSpec`, `SiteInfoSpec`, `SiteOpsSpec`.

**Interfaces — produces**

- `final case class LinkRules(trail: String, prefixCharset: String, localPrefixes: Set[String], magicLinks: Set[String], noFollow: Boolean, noFollowExceptions: Vector[String])`, with `trailOf(text): Int`, how many characters after a link belong to it, and `prefixOf(text): Int`, how many before it. `LinkRules.English` for tests and a wiki without its rules.
- `SiteInfo.linkRules(): ApiCall[LinkRules]` and `wiki.site.linkRules: F[LinkRules]`, sent once and only when asked, as `markupWords` is.

`linktrail` is a pattern of PHP. Its one form in MediaWiki's languages, a set of characters and words repeated from the start, is read into a pattern of Java without its flags; any other fails the call with a `DecodeError`, never with a wrong trail.

- [ ] **Step 1: Write the failing test,** with the trails of all languages of MediaWiki 1.47, written by the script to a file of the test resources:

```scala
"Ukrainian rules" should "take the quotation marks beside a link" in {
  uk.trailOf("ом» і далі") shouldBe 3
  uk.prefixOf("місто «") shouldBe 1
}
```

- [ ] **Step 2: Run it.** `sbt "model/testOnly *LinkRulesSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement, run again, and check the binding with the oracle.** Expected: pass.
- [ ] **Step 4: Commit.** `The wiki's rules of links`

### Task 7: Links to pages

**Files:** create `H/{LinkText,InternalLinks,LinkHtml,LinkFacts}.scala`; modify `X/PageSource.scala`, `X/Titles.scala`. Cases `link-…`, half of them Ukrainian.

**Interfaces — consumes** `LinkRules`, `Titles`, `Urls`. **Produces**

- `PageSource.linked(titles: Vector[PageTitle]): Map[PageTitle, LinkedPage]`, `enum LinkedPage { Missing, Page, Redirect }`; empty unless a source says otherwise, and `PageSource.of` knows it from its texts.
- `InternalLinks.read(text): String`, with a place holder for each link, and `LinkHtml.filled(text): String`, after one question for all of them.
- the page's categories with their sort keys, links and links to other languages, for `Rendered`.

A page that the source does not know is shown as a plain link and is `PageNotKnown`. So is a special page, as `SpecialPage`. A file's page (`[[:File:…]]`) is asked for by `filesExist` too, since a shared file has none on the wiki. `[[File:…]]` and `[[Media:…]]` are the new `Problem.Kind.NoFile(name)`. The class `mw-disambig` comes from an extension and is a gap in `DECISIONS.md`.

- [ ] **Step 1: Write the failing test:** about 150 cases: trails and prefixes, `[[a|]]`, subpages, the page itself, sections, `%` codes, other wikis and local prefixes, languages, categories with the line break before them, links in links, a link over two lines; and:

```scala
"A page that the source does not know" should "be no red link" in {
  val page = rendered("[[Example page]]", knowing = Map.empty)
  page.html should not include "redlink"
  page.problems.map(_.kind) shouldBe Vector(PageNotKnown(PageTitle("Example page")))
}
```

- [ ] **Step 2: Run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Save MediaWiki's answers and run again.** Expected: pass; the lines `task 7` leave the table.
- [ ] **Step 5: Commit.** `Links to pages, categories and other wikis`

### Task 8: Links to the web

**Files:** create `H/{ExternalLinks,FreeLinks}.scala`. Cases `web-…`.

**Interfaces — consumes** `LinkRules`, the wiki's protocols. **Produces** `ExternalLinks.read(text): String` (numbered ones too), `FreeLinks.read(text): String` with `RFC`, `PMID` and `ISBN` where the wiki has them, and the addresses for `Rendered`.

- [ ] **Step 1: Write the failing test:** about 100 cases: brackets in an address, a full stop after it, codes, Cyrillic, `//example.org`, `mailto:`, an IPv6 host, a link to the web inside one to a page, `rel` by the exceptions.
- [ ] **Step 2: Run it.** Expected: fail.
- [ ] **Step 3: Implement.** Addresses are normalised as `normalizeLinkUrl` does.
- [ ] **Step 4: Save MediaWiki's answers and run again.** Expected: pass; the lines `task 8` leave the table.
- [ ] **Step 5: Commit, and open pull request 3.** `Links to the web`

---

## Pull request 4: The renderer

### Task 9: The entry point, what is not supported, and hostile pages

**Files:** create `H/{HtmlRenderer,Rendered}.scala`; modify `X/{Expansion,Run,Problem}.scala`, `docs/compatibility.md`. Test: `T/{HtmlRendererSpec,HostileHtmlSpec}.scala`, `ua.org.wikimedia.caller.RenderSpec`.

**Interfaces — produces**, all public:

- `HtmlRenderer(site: ExpansionSite, links: LinkRules, source: PageSource, limits: Limits, scripting: Scripting)`, with the shorter forms of `Expander`, and `render(title: PageTitle, text: String, at: Instant): Rendered`.
- `Rendered`: `html`, `problems: Vector[Problem]`, `used: Used`, `headings: Vector[Heading]`, `categories: Vector[CategoryLink]`, `links: Vector[PageTitle]`, `languageLinks`, `webLinks: Vector[String]`, `switches: Set[String]`, `displayTitle`, `defaultSort`.
- `Piece.isExpanded: Boolean`, `false` for a call left as written; `Problem.Kind.NoTag(name: String)`.

A call left as written is set aside like a `<nowiki>` before the first pass, so nothing in it is read. The place of a problem met in a later pass is the outermost call whose result holds that link or tag, found by its order in the marked text; where that is not certain it is the whole page.

- [ ] **Step 1: Write the failing test:** each kind of problem with its place, and what the review looks for:

```scala
"A call that is not supported" should "be shown and not read" in {
  val page = render("{|\n| {{#property:P1|[[a]]<b>}} || c\n|}")
  page.html should include("{{#property:P1|[[a]]&lt;b&gt;}}</span>")
  page.html should include("c</td>")
}

"Hostile pages" should "end within a minute, whatever they hold" in {
  Vector("<b>", "[[", "'", "*", "{|\n|", "[http://", "<div style=\"", "__", ";a:", "&").foreach: part =>
    render(part * (2_000_000 / part.length)).html
}
```

  and 10,000 random pages of `Pages(seed)` with tags, marks and forbidden characters in them: no element, attribute or address in any result that the filter does not allow, looked for by a check of its own in the tree.
- [ ] **Step 2: Run it.** Expected: does not compile.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run it again, and compare 20,000 random pages with MediaWiki, half of them in the English wiki.** Expected: pass; `0 differ`, or a reason in `DECISIONS.md`. The suite's table holds no line `task {n}` any more. By a rough count of the files 1,265 of the 2,010 cases with classic HTML need only this step; the note says how many pass.
- [ ] **Step 5: Commit.** `The HTML of a page`

### Task 10: Real pages, speed and the documents

**Files:** create `docs/research/2026-12-28-wikitext-html.md`; modify `CLAUDE.md`, `README.md`, `CONTRIBUTING.md`, `examples`, `smoke/`, the design's status. The experiment stays in the cache.

- [ ] **Step 1: Compare the 23,563 pages of step 3** with MediaWiki 1.47 in the container, as trees, without the order of attributes. What step 5 brings (pictures, references, styles) is a hole on both sides. Expected: 0 differ, but for reasons that are named.
- [ ] **Step 2: Compare 100 lists, chosen by a seed, with the real wiki's `action=parse`,** asked one at a time. All 1,650 would cost the wiki hours of work and show little more than step 1. Expected: only the known reasons of the design's trial.
- [ ] **Step 3: Time** the longest list, first and warm, and 1,000 articles, on one thread. Expected: at most 100 ms warm from the expanded text; else find out why before going on.
- [ ] **Step 4: Look at one list** in Chrome with the wiki's styles beside the wiki's own page.
- [ ] **Step 5: Write the note, the README's example and the entries of the documents.** The whole build's tests, scalafix, scalafmt, `compatCheck` and the smoke test pass.
- [ ] **Step 6: Commit, and open pull request 4.** `The HTML of real pages`
