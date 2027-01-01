# Wikitext Parser, Stage 1: Templates and Links — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A published module `mediawiki4s-wikitext` that reads a page's templates, parameters, tags, comments, headings and wiki links exactly as MediaWiki does, and changes template parameters without touching anything else.

**Architecture:** `TreeReader` is MediaWiki's preprocessor over an explicit stack of open brackets and gives nodes that are spans of the source. `LinkReader` then finds links in the text between those nodes. `Document` is the public view: it walks the nodes, finds template calls by the wiki's rule for names, and applies edits.

**Tech Stack:** Scala 3.9.0, `mediawiki4s-model`; in tests scalatest, ujson and commons-compress; by hand Docker with `mediawiki:1.47`.

**Spec:** `docs/superpowers/specs/2026-12-26-wikitext-parser-design.md`; measurements in `docs/research/2026-12-26-wikitext-parsers.md`.

## Global Constraints

- The main code depends on `model` only.
- MediaWiki 1.47 decides every disagreement. `Preprocessor_Hash::buildDomTreeArrayFromText` for the tree, `Parser::handleInternalLinks2` for links; read both before Tasks 3 and 5.
- `Wikitext.parse` never throws, for any `String`.
- No recursion over nesting, neither in reading nor in walking. No work that grows with the square of the text.
- Public methods are overloaded, never given default arguments. CONTRIBUTING.md's code style; warnings are fatal.
- No text of a suite, a wiki page or a monument list in the repository, only names of cases. Fixtures are made up.
- Step 7 of Task 9 reads page text from Wikimedia's "content current" files, which `mediawiki4s-dumps` cannot do yet. That reader (scalawiki's, ported) has a design and a plan of its own, and lands before that step; Tasks 1 to 8 do not wait for it.
- Three pull requests: Task 1; Tasks 2 to 9; Task 10. If #121 (the Sweble module) is merged when Task 2 starts, Task 10 joins the second, since both modules use the folder `wikitext/` and the package `wikitext`. Never merge without the owner's word.

## Review Focus

1. A bracket opened inside `<ref>` and closed after it must not join: the content is read as a text of its own (Task 4).
2. `set` on a value that holds only an editor's note (`| фото = <!-- add a photo -->`) must keep the note (Task 7).
3. A page with emoji or other characters outside the BMP must be edited at the right place (Task 7).
4. A caller asking for `Шаблон:ВЛП-рядок`, `Template:ВЛП-рядок` or `вЛП-рядок` must get the same rows (Task 6).
5. On a computer with a Turkish locale `<REF>` and `<INCLUDEONLY>` must still be known (Task 3).

## File Structure

`W` is `wikitext/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext`, `T` the same under `src/test/scala`, `R` is `wikitext/src/test/resources`.

| file | holds |
| --- | --- |
| `model/…/title/MarkupWords.scala` | what a wiki's site info says of its markup |
| `W/Span.scala`, `W/Node.scala` | the tree's types |
| `W/WikiSyntax.scala` | the wiki's words and titles, as the reader needs them |
| `W/TreeReader.scala`, `W/OpenBracket.scala` | the preprocessor's step and one entry of its stack |
| `W/LinkReader.scala` | wiki links in the text between nodes |
| `W/Document.scala`, `W/Wikitext.scala` | the parsed page and the entry point |
| `W/TemplateCall.scala`, `W/TemplateNames.scala` | a call's values, and names compared as the wiki does |
| `W/Edit.scala`, `W/ArgumentEdit.scala` | edits, and how a parameter is set or added |
| `T/TreeJson.scala`, `T/Generated.scala` | the tree as JSON for comparing; made-up texts |
| `T/suites/` | the two suites: fetched, read, compared |
| `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php` | MediaWiki's answers |

The prototype in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-26-parser-comparison/scala/` (`TreeParser.scala`, `Links.scala`) shows the rules at work. It calls itself for each open bracket, so its reading is written anew, not copied.

---

### Task 1: What a wiki says of its markup

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/title/MarkupWords.scala`
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/SiteInfo.scala`, `core/…/SiteOps.scala`, `docs/compatibility.md`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/title/MarkupWordsSpec.scala`, `SiteOpsSpec`, a line in `BindingsOracleSpec`

**Interfaces:**
- Produces:

```scala
final case class MarkupWords(
    extensionTags: Set[String],            // lower case, without < and >
    functions: Set[MarkupWords.Word],      // without a closing colon
    variables: Set[MarkupWords.Word],
    protocols: Vector[String]
)
object MarkupWords:
  final case class Word(text: String, caseSensitive: Boolean):
    def matches(written: String): Boolean  // Locale.ROOT when the case does not matter
// modules.SiteInfo
def markupWords(): ApiCall[title.MarkupWords]
// SiteOps, fetched once per Wiki as temporaryNames is
def markupWords: F[title.MarkupWords]
```

- [ ] **Step 1: Write the failing tests.** `markupWords()` sends `siprop=extensiontags|functionhooks|variables|protocols|magicwords`. From a made-up answer with `extensiontags: ["<pre>","<Ref>"]`, `functionhooks: ["if","ns","example"]`, `variables: ["pagename"]` and the magic words `if` (`якщо`, `if`; not case-sensitive), `ns` (`ПН:`, `NS:`), `pagename` (`НАЗВА_СТОРІНКИ`, `PAGENAME`; case-sensitive):
  - `extensionTags` is `Set("pre", "ref")`
  - `functions` holds the words `якщо`, `if`, `ПН`, `NS`, and `example`, which has no magic word, as itself and not case-sensitive
  - `variables` holds both words, case-sensitive; `Word("PAGENAME", true).matches("pagename")` is `false`
  - an answer without one of the sections gives an empty set for it
  - two calls of `wiki.site.markupWords` send one request, and a failed one is not kept.
- [ ] **Step 2: Run** `sbt "core/testOnly *MarkupWordsSpec *SiteOpsSpec"`: does not compile.
- [ ] **Step 3: Implement**, following `temporaryNames` in both files.
- [ ] **Step 4: Run** the two specs and `sbt "core/testOnly *BindingsOracleSpec *BindingStyleSpec"`: PASS.
- [ ] **Step 5: Commit** `siteinfo: a wiki's extension tags, functions, variables and protocols`. Open the first pull request.

### Task 2: The module and its types

**Files:**
- Create: `W/Span.scala`, `W/Node.scala`, `W/WikiSyntax.scala`; Modify: `build.sbt`
- Test: `T/WikiSyntaxSpec.scala`

**Interfaces:**
- Consumes: `title.MarkupWords`
- Produces:

```scala
final case class Span(start: Int, end: Int):
  def in(source: String): String

final case class Part(span: Span, nodes: Vector[Node])
final case class Argument(name: Option[Part], value: Part)

enum Node:
  case Text(span: Span)
  case Comment(span: Span)
  case Ignored(span: Span)                 // <noinclude>, </noinclude>, <onlyinclude>…, a whole <includeonly>…</includeonly>
  case Template(span: Span, name: Part, arguments: Vector[Argument])
  case Parameter(span: Span, name: Part, defaults: Vector[Argument])
  case Extension(span: Span, tag: String, content: Option[Span], children: Vector[Node])
  case Heading(span: Span, level: Int, children: Vector[Node])
  case Link(span: Span, target: Part, parts: Vector[Part])
  def span: Span

final class WikiSyntax private (val titles: TitleCodec, val words: MarkupWords)
object WikiSyntax:
  def of(titles: TitleCodec, words: MarkupWords): WikiSyntax
  def wikimedia(titles: TitleCodec): WikiSyntax    // the tags and English words of Wikimedia's wikis, for use offline
  private[wikitext] val WikitextTags: Set[String]  // ref, references, poem, indicator, section
```

- [ ] **Step 1: Build.** Project `wikitext` in `wikitext/`, name `mediawiki4s-wikitext`, on `model`, with `compatSettings` and `styleChecks`; test dependencies scalatest, `ujson` 4.4.1 and `commons-compress`; in the root's aggregate.
- [ ] **Step 2: Write the failing test.** With a codec that knows `Шаблон`, `wikimedia(codec).words.extensionTags` holds `ref`, `nowiki`, `pre`, `gallery`, `math`, `syntaxhighlight`, `templatestyles`, `pages`, `pagelist` and `pagequality`; its `titles` finds `Template` and `Шаблон`; `of(codec, words)` keeps both as given.
- [ ] **Step 3: Implement.** The tags are those of the prototype's `Ours.tags`; the functions and variables are the English words of a live answer of `en.wikipedia.org`, recorded by hand once.
- [ ] **Step 4: Run** `sbt "wikitext/test"`: PASS. **Commit** `wikitext: the module, its tree and a wiki's syntax`.

### Task 3: The preprocessor's step

**Files:**
- Create: `W/TreeReader.scala`, `W/OpenBracket.scala`; Test: `T/TreeJson.scala`, `T/TreeReaderSpec.scala`, `T/HostileInputSpec.scala`

**Interfaces:**
- Consumes: Task 2's types
- Produces:
  - `private[wikitext] object TreeReader`: `def read(source: String, within: Span, syntax: WikiSyntax): Vector[Node]`; nothing outside `within` is looked at. `Extension.children` is empty here, and there is no `Link`.
  - Tests: `TreeJson.of(source: String, nodes: Vector[Node]): ujson.Arr`, neighbouring texts joined and empty ones left out: a text is a string; `["comment",text]`; `["ignore",text]`; `["template",[name…],[[[key…]|null,[value…]],…]]`; `["tplarg",…]` the same; `["ext",tag,whole text,content|null]`; `["h",level,[…]]`.

- [ ] **Step 1: Write the failing test** `TreeReaderSpec`, one table of wikitext and `TreeJson` (written as JSON), at least:

| wikitext | tree |
| --- | --- |
| `a{{b\|c=d\|e}}` | `["a",["template",["b"],[[["c"],["d"]],[null,["e"]]]]]` |
| `{{{a\|b}}}` | `[["tplarg",["a"],[[null,["b"]]]]]` |
| `{{{{a}}\|b}}` | `[["template",[["template",["a"],[]]],[[null,["b"]]]]]` |
| `{{{{{a}}}}}` | `[["template",[["tplarg",["a"],[]]],[]]]` |
| `{{a\|[[b\|c]]}}` | `[["template",["a"],[[null,["[[b\|c]]"]]]]]` |
| `{{a` | `["{{a"]` |
| `{{a\|b=c=d}}` | `[["template",["a"],[[["b"],["c=d"]]]]]` |
| `== a ==` | `[["h",2,["== a =="]]]` |
| `== a == <!--c-->` | a heading of level 2 |
| `== a == b` | `["== a == b"]` |
| `===` | `[["h",1,["==="]]]` |
| `x\n<!--c-->\ny` | the comment takes its line: `["x\n",["comment","<!--c-->\n"],"y"]` |
| `<!-- a` | `[["comment","<!-- a"]]` |
| `<nowiki>{{a}}</nowiki>` | `[["ext","nowiki","<nowiki>{{a}}</nowiki>","{{a}}"]]` |
| `<ref>a` | `["<ref>a"]` |
| `<REF name=x />` | an `ext` of the tag `ref`, content `null` |
| `<includeonly>{{a}}</includeonly>b` | `[["ignore","<includeonly>{{a}}</includeonly>"],"b"]` |
| `<noinclude>{{a}}</noinclude>` | two `ignore`s around the template |
| `-{a\|b}-` | `["-{a\|b}-"]`, and inside `{{t\|-{a\|b}-}}` one argument |

  Beside the table: over every text of it and over the empty text, the nodes' spans follow one another without a gap from 0 to the end; `read` within a span of a longer text gives the tree of that part read alone, shifted; the table passes with `Locale.setDefault(Locale.forLanguageTag("tr"))`, restored after.
- [ ] **Step 2: Write the failing test** `HostileInputSpec`: for each of `{{`, `{{a|`, `{{{`, `[[`, `[[a|`, `-{`, `<ref>`, `<ref `, `<!--`, `\n==`, `{{a}}` and `{{a|` with as many `}}` after them, 100,000 times: read on a thread with a stack of 256 KB in under 1 s of that thread's CPU time (`ThreadMXBean`), after one warm-up; the spans are whole.
- [ ] **Step 3: Run** `sbt "wikitext/testOnly *TreeReaderSpec *HostileInputSpec"`: FAIL.
- [ ] **Step 4: Implement** as `Preprocessor_Hash` does. One loop and a stack of `OpenBracket` (kind `{`, `[`, `-{` or a line's `=`; count; where it began; its parts, each with the place of its `=`). At a closing run of `n`: the longest meaning of `min(n, count)` closes (3 or 2 braces, 2 square brackets); what is left of the count stays open with the new node as its first content. At a line's end or the text's end a line entry becomes a heading or text. What never closes becomes text: at the end walk the stack **from the outermost entry to the innermost, appending**, since giving children upwards one by one copies them each time. Remember per tag that no closing tag follows, and that no `>` follows.
- [ ] **Step 5: Run again:** PASS. **Commit** `wikitext: templates, tags, comments and headings as the preprocessor reads them`.

### Task 4: The document

**Files:**
- Create: `W/Document.scala`, `W/Wikitext.scala`; Test: `T/DocumentSpec.scala`

**Interfaces:**
- Consumes: `TreeReader.read`
- Produces:

```scala
object Wikitext:
  def parse(source: String, syntax: WikiSyntax): Document   // no form without a syntax: links and calls need the wiki's own names
final class Document private[wikitext] (val source: String, val nodes: Vector[Node], val syntax: WikiSyntax):
  def all: Iterator[Node]                  // every node at any depth, in the order of the text, a parent before its children
  def text(span: Span): String
```

- [ ] **Step 1: Write the failing tests.** `<ref>`'s content is read with spans in the page: the template in `a<ref>{{b}}</ref>` has the span `6–11`; `{{a|<ref>{{b</ref>}}` is one template `a` and no other; `<nowiki>` and `<gallery>` have no children; `== a ==` at the start of a `<ref>` is a heading; `all` over `{{a|{{b}}|c={{{d|{{e}}}}}}}<ref>{{f}}</ref>` gives templates a, b, e, f in that order; `all` over 100,000 nested `{{a|…}}` runs on a stack of 256 KB.
- [ ] **Step 2: Run** `sbt "wikitext/testOnly *DocumentSpec"`: FAIL.
- [ ] **Step 3: Implement.** The content of `WikitextTags` is read with `TreeReader.read(source, content, syntax)`. That may call itself: a tag cannot hold itself, so it is at most five deep. `all` keeps its own stack.
- [ ] **Step 4: Run again:** PASS. **Commit** `wikitext: a page as a document`.

### Task 5: Links

**Files:**
- Create: `W/LinkReader.scala`; Modify: `W/Document.scala`; Test: `T/LinkReaderSpec.scala`, link rows in `HostileInputSpec`

**Interfaces:**
- Produces: `private[wikitext] object LinkReader`: `def read(source: String, nodes: Vector[Node], syntax: WikiSyntax): Vector[Node]`, the same nodes with links found in each list of siblings (a page, a part, a heading, a tag's content); `Document.links: Vector[Node.Link]`.

- [ ] **Step 1: Write the failing test**, a table of wikitext and the links' targets and parts: `[[a]]`; `[[a|b]]`; `[[a|b|c]]`, one part `b|c`; `[[File:a.jpg|thumb|b [[c]] d]]`, a link of two parts and in the second the link `c`; `[[Файл:a.jpg|[[c]]]]` with a codec that knows `Файл`; `[[a|b [[c]] d]]`, only `c`; `[[a|{{b}}]]`, the template in the part; `[[{{a}}|b]]`, a target with a template; `[[a<!--x-->b]]`, a link whose target's nodes hold the comment; `[[a\nb]]`, none; `[[a|b\nc]]`, one; `[[]]`, `[[|]]`, `[[https://example.org]]`, `[[a{b]]`, none; `<nowiki>[[a]]</nowiki>` and `<!--[[a]]-->`, none; `<ref>[[a]]</ref>`, one; `{{a|[[b}}]]`, none; `[[:Category:A]]` and `[[Category:A]]`, both.
- [ ] **Step 2: Run** `sbt "wikitext/testOnly *LinkReaderSpec"`: FAIL.
- [ ] **Step 3: Implement** by the rules of `Parser::handleInternalLinks2`: a target has no `[ ] { } < > |` or line break outside other nodes and no protocol at its start; the innermost link wins except in a file's caption, where links nest. A stack again, no recursion.
- [ ] **Step 4: Run** `sbt "wikitext/test"`: PASS; add `[[a|` and `[[File:a|` 100,000 times to `HostileInputSpec` through `Wikitext.parse`. **Commit** `wikitext: links`.

### Task 6: Calls and their values

**Files:**
- Create: `W/TemplateCall.scala`, `W/TemplateNames.scala`; Modify: `W/Document.scala`; Test: `T/TemplateCallSpec.scala`

**Interfaces:**
- Produces:

```scala
// Document
def templates: Vector[TemplateCall]              // every call at any depth, functions and names no page can have included
def templates(name: String): Vector[TemplateCall]  // calls of that template only
final class TemplateCall private[wikitext] (document: Document, val node: Node.Template):
  def name: String                               // without comments and blanks around
  def title: Option[PageTitle]                   // the page it calls; None for a function, a name with a template in it or one no page can have
  def isFunction: Boolean
  def isCallable: Boolean                        // false only for a plain name that no page can have
  def value(name: String): Option[String]
  def values: SeqMap[String, String]             // in the order of the text; of a name given twice the last value
```

- [ ] **Step 1: Write the failing tests.** With a codec whose template namespace is `Шаблон`:
  - `templates("ВЛП-рядок")`, `("Шаблон:ВЛП-рядок")`, `("Template:ВЛП-рядок")` and `("вЛП-рядок")` each find `{{ВЛП-рядок}}`, `{{ вЛП-рядок\n}}`, `{{Шаблон:ВЛП-рядок}}` and `{{subst:ВЛП-рядок}}`; `templates("Example_row")` finds `{{example row}}`; only the first letter's case is free, so `{{влп-рядок}}` is another template
  - not `{{:ВЛП-рядок}}`, `{{Користувач:ВЛП-рядок}}`, or one in a comment or `<nowiki>`; one in `<ref>` is found
  - `{{foo[bar}}`, `{{}}` and `{{a\nb}}`: `isCallable` `false`; `{{a{{b}}}}`: `true`, `title` `None`
  - `{{#if:a|b}}`, `{{#anything:a}}`, `{{lc:A}}`, `{{PAGENAME}}`, `{{!}}`: `isFunction`; `{{pagename}}` is not
  - `{{t|a|x=1|b}}`: values `1` → `a`, `x` → `1`, `2` → `b`; `{{t|x=1|x=2}}`: `Some("2")`; `{{t|x=}}`: `Some("")`; no `x`: `None`; `{{t|a|1=b}}`: `Some("b")`
  - `{{t| a |x= b }}`: `Some(" a ")` and `Some("b")`; a no-break space stays part of a name and of a value; `{{t|x=a<!--c-->b}}`: `Some("ab")`
- [ ] **Step 2: Run** `sbt "wikitext/testOnly *TemplateCallSpec"`: FAIL.
- [ ] **Step 3: Implement.** `TemplateNames.title(name, syntax): Option[PageTitle]` parses with `TitleCodec` and puts a name without a prefix and without a leading `:` in `Namespace.Template` with that namespace's case rule; `subst:` and `safesubst:` are dropped first. The API does not tell which functions need `#`, so any name with `#` first is a function, and any of `words.functions` before a colon; the scaladoc says that `{{if:x}}` is read so too.
- [ ] **Step 4: Run again:** PASS. **Commit** `wikitext: template calls and their values`.

### Task 7: Changing a page

**Files:**
- Create: `W/Edit.scala`, `W/ArgumentEdit.scala`; Modify: `W/TemplateCall.scala`, `W/Document.scala`; Test: `T/EditSpec.scala`

**Interfaces:**
- Produces: `final case class Edit(changes: Vector[Edit.Change])` with `Change(span: Span, text: String)`; `TemplateCall.set(name: String, value: String): Edit`; `Document.edited(edits: Iterable[Edit]): String`.

- [ ] **Step 1: Write the failing test**, a table of page, `set`, page after:

| page | set | after |
| --- | --- | --- |
| `{{t\n\| a = 1\n\| b = 2\n}}` | `a`, `9` | `{{t\n\| a = 9\n\| b = 2\n}}` |
| `{{t\n\| a = \n}}` | `a`, `9` | `{{t\n\| a = 9\n}}` |
| `{{t\n\| a =\n}}` | `a`, `9` | `{{t\n\| a =9\n}}` |
| `{{t\|a=1\|a=2}}` | `a`, `9` | `{{t\|a=1\|a=9}}` |
| `{{t\n\| a = <!-- note -->\n}}` | `a`, `9` | `{{t\n\| a = 9<!-- note -->\n}}` |
| `{{t\n\| a    = 1\n\| bb   = 2\n}}` | `ccc`, `3` | `{{t\n\| a    = 1\n\| bb   = 2\n\| ccc  = 3\n}}` |
| `{{t\n\| a = 1}}` | `b`, `2` | `{{t\n\| a = 1\n\| b = 2}}` |
| `{{t\|a=1}}` | `b`, `2` | `{{t\|a=1\|b=2}}` |
| `{{t}}` | `b`, `2` | `{{t\|b=2}}` |
| `{{t\|x\|y}}` | `1`, `z` | `{{t\|z\|y}}` |
| `{{t\|x\|y}}` | `1`, `a=b` | `{{t\|1=a=b\|2=y}}` |
| `😀{{t\|a=1}}😀` | `a`, `😀` | `😀{{t\|a=😀}}😀` |

  And: `edited(Nil)` is the source; edits of several calls in any order; `[[b|c]]` and `{{b|c}}` are taken as values; `a|b`, `a}}`, `{{a`, `[[a`, `<!--` and `<nowiki>` are refused by `set` with an `IllegalArgumentException` that names the parameter and not the value; two edits that overlap are refused by `edited`; the second `value` after parsing the result again is the one set.
- [ ] **Step 2: Run** `sbt "wikitext/testOnly *EditSpec"`: FAIL.
- [ ] **Step 3: Implement.** A value is allowed when `{{t|x=` + value + `}}` parses to one template of one argument whose value is that text. Comments at the ends of a value stay, those inside go with it. An added parameter takes from the last named one the blanks before the name, the column of `=`, the blanks after `=` and those at the end; when that one stands on a line of its own without a line's end, the new one begins with it.
- [ ] **Step 4: Run again:** PASS. **Commit** `wikitext: parameters set and added, nothing else touched`.

### Task 8: MediaWiki as the judge

**Files:**
- Create: `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`, `T/Generated.scala`, `T/WriteGenerated.scala`, `T/SavedTreesSpec.scala`, `R/trees/mediawiki-1.47.jsonl`; Modify: `CONTRIBUTING.md`

**Interfaces:**
- Consumes: `TreeJson`
- Produces:
  - `scripts/wikitext-truth.sh trees {in.jsonl} {out.jsonl}`: from lines `{"id","text"}` to lines `{"id","text","tree"}` in `TreeJson`'s form. `… links {in} {out}`: MediaWiki's recorded links, files and categories of each text, its templates replaced by `x`. A container of its own (`mediawiki4s-wikitext-truth`, `--network none`, removed at the end), a password made at the start and never printed.
  - `Generated.texts(seed: Long, count: Int): Vector[String]`
  - the main `WriteGenerated {seed} {count} {file}`, and `CompareTrees {truth.jsonl}`, which prints how many differ and the first ten, and exits 1 when any does.

- [ ] **Step 1: Write the script and the PHP.** `Truth.php` calls `buildDomTreeArrayFromText` as the experiment's `kit/gt.php` does, registers the tags of `WikiSyntax.wikimedia`, and writes the whole tree, not only the templates.
- [ ] **Step 2: Write `Generated`.** Valid nested markup from made-up words (`alpha`, `Файл`, `😀`) over all kinds of Task 3, up to six deep; then in two of three texts one or two breaks: a bracket dropped or doubled, a comment or a line's end put in, two neighbours swapped. The same seed gives the same texts. A test: of 3,000 texts at least 2,000 hold a whole template and every pair of kinds occurs with one inside the other where MediaWiki allows it.
- [ ] **Step 3: Compare.** 30,000 texts of a new seed, the 2,698 inputs of `parserTests`, the experiment's 30,000 random texts and its 10,000 pages (whole wikis follow in Task 9), in four parts at once. Expected: `0 differ`. For each that differs: the smallest text that shows it goes into `TreeReaderSpec`'s table, then the fix.
- [ ] **Step 4: Save the trees.** 3,000 texts of `Generated`, and from the random texts those on which a parser of the note differed from MediaWiki, cut to at most 2 MB. The first line holds the MediaWiki version and the seed.
- [ ] **Step 5: `SavedTreesSpec`** reads the file and compares each tree; a failure shows the text, MediaWiki's tree and ours. Run: PASS.
- [ ] **Step 6: Links.** `links` over the 10,000 pages without their templates; every page that differs is listed in the research note by kind of reason, none unexplained.
- [ ] **Step 7:** A section "The wikitext parser" in `CONTRIBUTING.md`: how to run both, and that the saved file is written only by the script. **Commit** `wikitext: compared with MediaWiki's preprocessor`.

### Task 8b: Values without needless work, a parameter removed, a page's categories

Added on 2026-12-26 at the owner's word, after the timing of `values-without-tree` (the figures below).

**Files:**
- Modify: `W/Document.scala`, `W/Wikitext.scala`, `W/TemplateCall.scala`, `W/TemplateNames.scala`, `W/ArgumentEdit.scala`, `W/Edit.scala`; Create: `W/CategoryLink.scala`
- Test: `T/DocumentSpec.scala`, `T/TemplateCallSpec.scala`, `T/EditSpec.scala`, `T/EditPropertySpec.scala`, `T/HostileInputSpec.scala`

**Interfaces:**
- Produces: `TemplateCall.remove(name: String): Edit`; `Document.categories: Vector[CategoryLink]`; `final case class CategoryLink(name: CategoryName, sortKey: Option[String], node: Node.Link)`. Nothing else public changes, neither signatures nor results.

**Part 1, no needless work.** Measured per step, CPU time and allocation, on 1,650 monument lists (66.9 M characters) and 45,679 file pages of Commons (28.1 M): one value of each call took 9.5 s and 19.4 GB, and 3.8 s and 7.8 GB. A trial that did the three things below took 1.3 s and 2.5 GB, and 0.6 s and 1.0 GB, with the same values on every page.

- [ ] **Step 1: Links are read when asked for.** `templates`, `templates(name)`, `value`, `values` read no links. `nodes`, `all`, `links`, `categories` and `TemplateCall.node` give what they give today, links included. Test: a call whose name holds a link with a template in it (`{{a[[{{b}}]]}}`) is as before, and `TemplateCall.node` equals the node in `Document.all`.
- [ ] **Step 2: A name is resolved once** for each way it is written, in one document. The memory goes with the document and is safe for several threads that read one document.
- [ ] **Step 3: `value(name)` makes only that value;** `values` is as today. Asking for each of n parameters in turn costs no n² of anything but short comparisons of names: a call with 20,000 parameters, each asked once, is a row of `HostileInputSpec`.
- [ ] **Step 4: Setting.** Measure `set` and `edited` in the same way (one call of each page; every call), find what takes the time, and take away what is repeated without need. `Surroundings.isCut`, whose cost grows with depth times length on pages with marks (43 s at 4,000 nested calls), is part of this, with a row in `HostileInputSpec`. No refusal may be lost or added.
- [ ] **Step 5: Prove that nothing changed.** Before you begin, keep the compiled classes of the base commit. A program in the experiment's folder runs old and new side by side over the monument lists, the Commons pages, the experiment's 10,000 pages, the suites' inputs and 300,000 texts of `Generated`: names, titles, `isFunction`, `isCallable`, all values, `node`, `links`, and for a `set` in each call the text or the refusal's message. Expected: 0 differ, with the numbers compared.

**Part 2, `remove`.** The call has the parameter no longer: every argument of that name goes, each from its `|` to the next `|` or the `}}`, with its blanks and the comments in it. After reading again `value(name)` is `None`, and every other parameter and call is as before, also where another page transcludes it; where that cannot be promised it is refused with an `IllegalArgumentException` that names the parameter and no value, by the same rules as `set`. A call that lacks the parameter gives an edit that changes nothing.

- [ ] **Step 6: Tests first:**

| page | remove | after |
| --- | --- | --- |
| `{{t\n\| a = 1\n\| b = 2\n}}` | `a` | `{{t\n\| b = 2\n}}` |
| `{{t\n\| a = 1\n\| b = 2\n}}` | `b` | `{{t\n\| a = 1\n}}` |
| `{{t\n\| a = 1\n\| b = 2}}` | `b` | `{{t\n\| a = 1\n}}` |
| `{{t\|a=1}}` | `a` | `{{t}}` |
| `{{t\|a=1\|b=2\|a=3}}` | `a` | `{{t\|b=2}}` |
| `{{t\|x\|y\|z}}` | `1` | `{{t\|2=y\|3=z}}` |
| `{{t\|x\|y\|z}}` | `3` | `{{t\|x\|y}}` |
| `{{t\|a=1}}` | `b` | `{{t\|a=1}}` |

  And: `{{t|x| y }}` without `1` is refused (`y` would lose its blanks with a name); a call of a function, one that no page can have, and an argument with a `<noinclude>` in it are refused; `set` of another parameter, adding one and `remove` of a neighbour go together in one `edited`; `set` and `remove` of one parameter are refused; `EditPropertySpec` makes removals too, alone and beside other edits. The scaladoc says that all arguments of the name go, since an earlier one would count again.

**Part 3, `categories`.** The links that put the page in a category, in the order of the text, at any depth: `[[Category:A]]`, with the wiki's own word too, its sort key the text after the first `|`, `None` without one. `[[Category:A|]]` is no link for MediaWiki, so no category. Not `[[:Category:A]]`, nor one of another wiki, nor one that a template would add (say so in the scaladoc). A category named twice is given twice.

- [ ] **Step 7: Tests first,** those cases, one in a template's value and one in a `<ref>`, `_` and a small first letter in the name, a comment in the sort key, and `[[Category:A{{b}}]]`, which has no name that can be told and is left out. MediaWiki's own answer (`scripts/wikitext-truth.sh links`) decides each.
- [ ] **Step 8:** The figures before and after go into the research note, "Speed", with the conditions. Run `sbt scalafmtAll "wikitext/scalafixAll --check" wikitext/test`: PASS. **Commit** each part on its own: `wikitext: …`.

### Task 9: The two suites and the monument lists

**Files:**
- Create in `T/suites/`: `SuiteFiles.scala`, `PythonTokens.scala`, `TokenSuite.scala`, `SwebleTree.scala`, `SwebleSuite.scala`, `Verdicts.scala`, and their specs; `R/suites/mwparserfromhell.tsv`, `R/suites/sweble.tsv`; `T/MonumentListSpec.scala`

**Interfaces:**
- Produces:
  - `SuiteFiles.load(suite): Map[String, Array[Byte]]`: the test files of mwparserfromhell at commit `83758238bd392847816d269652e60eddc1561949` (`tests/tokenizer/`) and of `rzo1/sweble-wikitext` at `8d0bb4aac52ce2a79687231b3a3c7052712aad3c` (`swc-parser-lazy/src/test/resources/`), from GitHub's archive of the commit, kept in `$XDG_CACHE_HOME/mediawiki4s/suites/` (else `~/.cache/…`). The pinned SHA-256 is over the sorted paths and hashes of the **extracted** files, since GitHub may pack an archive anew.
  - `Verdicts.check(table: Vector[Verdict], failed: Set[String]): Vector[String]`, the problems; `Verdict(name, kind: Exception | Stage(2|3), reason, mediaWiki: String)`.

- [ ] **Step 1: `Verdicts`, test first.** A failed case without a line, an exception for a case that passes, a line for a case the suite lacks, an exception without MediaWiki's answer, and a name twice are each a problem that names the case.
- [ ] **Step 2: mwparserfromhell.** `PythonTokens` reads the token lists (`Name(key="text", flag=True)`, with Python's escapes), also the one case whose input has no quotes. All 580 cases are read. From the tokens: templates (name, each parameter's name or none, value), parameters, comments, headings (level, text) and links (target, text), each as wikitext, exactly, blanks included; calls that are not `isCallable` are left out of ours. In every case these are compared, also where other tokens stand beside them. A case with other tokens has a `Stage` line.
- [ ] **Step 3: Sweble.** `SwebleTree` reads the printed trees (without the `entityMap`). Compared in each file under `after-postprocessing.ast`: templates (name, names of parameters, values that are plain text), parameters' names, headings' levels, links' targets, tags' names. A case is named by its path. Every input of the suite gives its source back whole.
- [ ] **Step 4: Fill the tables.** Every failure is looked at. Ours is wrong: a test in the owning spec, then the fix. The suite differs from MediaWiki: an exception with what `wikitext-truth.sh` gives. Expected: about 20 exceptions of mwparserfromhell. More than 30 in one suite: stop and show the owner.
- [ ] **Step 5: `MonumentListSpec`.** A made-up page of `ВЛП-рядок` rows: a usual one, one commented out, `фото` twice, a stray `|text` after named parameters, a no-break space after a parameter's name, a template and a `<ref>` in a value, no `фото`. Its rows and values; the page after `фото` is set where it is empty and after a new parameter is added to each row, written out whole; the row in the comment unchanged in both.
- [ ] **Step 6: The real lists**, by hand, in `$XDG_CACHE_HOME/mediawiki4s/perf/{date}-monument-lists-stage-1/`: fetch all pages that call `ВЛП-рядок` or `ВЛЗ-рядок` again, compare with MediaWiki and with scalawiki's classes as the experiment of 2026-12-26 did. Expected: 0 rows differ from MediaWiki; each difference from scalawiki is one of the three known kinds.
- [ ] **Step 7: Whole wikis**, by hand, in `$XDG_CACHE_HOME/mediawiki4s/perf/{date}-whole-wikis/`, with the scripts of `2026-12-26-whole-wikis/` as the pattern: **every** page of the Ukrainian Wikipedia, every page of the other wikis that the metrics registers name (the Ukrainian Wikisource, Wikiquote, Wikivoyage, Wiktionary, Wikinews, Wikibooks, the Crimean Tatar Wikipedia, Wikimedia Ukraine's wiki), and all file pages of Commons that the metrics bot has read (45,679). MediaWiki reads every page; nothing is sampled and no other parser chooses pages. The pages are read with the `dumps` module's reader of page content (see Global Constraints), and each page's tree goes out as one line of `TreeJson`. For wikis of other scripts and habits: 1,000 random pages each of the English, German, French, Polish, Russian, Chinese and Arabic Wikipedias and a Wiktionary, and 200 hard ones of each kind that the design names, one request at a time to a wiki. Expected: 0 differ. The speed of the design's section on speed. Results into the research note, with the dumps' dates.
- [ ] **Step 8: Documents.** README's list of artifacts and a section with compiled example code (`examples/…/Wikitext.scala`), `docs/compatibility.md` (`Node` may grow: a `match` needs a last `case _`), `docs/releasing.md`, `smoke/`, CLAUDE.md (the module, its known gaps, the downloads of `sbt test`), the count of artifacts wherever it stands.
- [ ] **Step 9: Run** `sbt test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`: PASS. **Commit**, open the second pull request.

### Task 10: The metrics bot's author

**Files:**
- Modify: `bots/metrics/core/…/AuthorField.scala`, `CachedReads.scala` (`Format`), `build.sbt`, `bots/metrics/README.md`; Test: `AuthorFieldSpec`
- Delete, if #121 is merged: the module `mediawiki4s-wikitext-sweble`, its documents' mentions and its dependency

**Interfaces:**
- Consumes: `Wikitext.parse`, `Document.templates(name)`, `TemplateCall.value`, `Document.all`
- Produces: `AuthorField.account(wikitext: String)(userOf: String => Option[String]): Option[String]`, unchanged

- [ ] **Step 1: Change the spec.** The case of an `{{information|author=[[User:ExampleUser` that never closes now gives `None`, since the wiki shows text. New: one `]]` too many in the description does not lose the author; an author inside `<nowiki>` is none. All other cases stay as they are.
- [ ] **Step 2: Run** `sbt "botsMetrics/testOnly *AuthorFieldSpec"`: the new cases fail.
- [ ] **Step 3: Implement**: the first call of `Information`, its last parameter `author` in any case, that value parsed as a text of its own, and in `all` the first link or call that names an account. No regular expression for markup is left. `Format` gets the next number.
- [ ] **Step 4: Run** `sbt botsMetrics/test`: PASS.
- [ ] **Step 5: By hand**, the 41,857 file pages that the Sweble module was checked on: the same authors as with Sweble (41,574), or each difference explained in the pull request, without names.
- [ ] **Step 6: Commit** `metrics: a file's author read with the wikitext parser`; open the third pull request, or push to the second.
