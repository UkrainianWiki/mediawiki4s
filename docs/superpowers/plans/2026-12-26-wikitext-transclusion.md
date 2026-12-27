# Renderer, Step 1: Pages as They Are Transcluded — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The parser reads the page of a template as MediaWiki reads it for the pages that call it, and tells `{{#if:x}}`, a function, from `{{if:x}}`, a template.

**Architecture:** `TreeReader` gets a second reading beside that of a viewed page: other tags are left out, and `<onlyinclude>` leaves out all that is outside it. `Wikitext.parseTranscluded` gives a `Document` read so. `SiteInfo.markupWords` writes each function's word as a page has to call it, with the `#` where MediaWiki wants one, by a list of the functions that take none.

**Tech Stack:** Scala 3.9.0; scalatest and ujson in tests; by hand Docker with `mediawiki:1.47`.

**Spec:** `docs/superpowers/specs/2026-12-26-wikitext-html-design.md`, step 1 of its table.

## Global Constraints

- MediaWiki 1.47 decides every disagreement: `Preprocessor_Hash::buildDomTreeArrayFromText` with `DOM_FOR_INCLUSION` for the tree, `Parser::setFunctionHook` and `callParserFunction` for functions.
- `Wikitext.parse` reads every page as before: `SavedTreesSpec` and its file stay as they are.
- Neither reading throws, for any `String`. No recursion over nesting, no work that grows with the square of the text.
- Overloads, never default arguments. CONTRIBUTING.md's code style; warnings are fatal.
- No text of a wiki's page in the repository. Fixtures are made up.
- A decision or a gap goes in `wikitext/DECISIONS.md` and nowhere else.
- One pull request, from this branch, with the design and this plan. Never merge without the owner's word.

## Not in this step

Expansion itself; the wiki's own words for `subst:`, `msg:`, `raw:` and for a redirect (step 2, which needs them first).

## Review Focus

1. A template whose `<noinclude>` with the documentation is never closed: all after it is left out (Task 2).
2. `<onlyinclude>` in several pieces, one of them inside an open `{{`: the pieces are read together (Task 2).
3. A `<ref>` in a template with `<includeonly>` or `<noinclude>` in it: its content is read as transcluded too (Task 2).
4. `<ONLYINCLUDE>`, `<onlyinclude >` or an `<onlyinclude>` without its end changes nothing: MediaWiki looks for the two exact texts (Task 2).
5. A Ukrainian page writes `{{#якщо:a|b}}`, and `{{якщо:a|b}}` calls a template there (Task 1).

## File Structure

`W` is `wikitext/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext`, `T` the same under `src/test/scala`, `R` is `wikitext/src/test/resources`.

| file | what changes |
| --- | --- |
| `core/…/modules/SiteInfo.scala`, `model/…/title/MarkupWords.scala` | functions' words with their `#` |
| `W/WikiSyntax.scala`, `W/TemplateNames.scala` | the same for `WikiSyntax.wikimedia`, and the rule for a call |
| `W/Reading.scala` (new) | the two readings: which tags are dropped, which with their content |
| `W/TreeReader.scala` | reads by a `Reading` |
| `W/Wikitext.scala`, `W/Document.scala`, `W/TemplateCall.scala`, `W/Node.scala` | the new entry point, and no edits there |
| `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh` | MediaWiki's trees of transcluded pages |
| `T/Generated.scala`, `T/WriteGenerated.scala`, `T/MediaWikiTrees.scala`, `T/SavedTreesSpec.scala` | made-up texts full of these tags, compared |
| `R/trees/mediawiki-1.47-transcluded.jsonl` (new) | the saved trees, written by the script only |
| `T/Inclusion.scala` | goes: the parser does this itself now |

---

### Task 1: Functions with and without `#`

The wiki's site info lists a function `if` with the word `if`, though only `{{#if:` calls it. MediaWiki adds the `#` to every function that was not registered without one, and does not tell which those are. So they are listed by hand. The list below is what ten wikis answered on 2026-12-26 when each word was called in both ways (`{cache}/perf/2026-12-26-functions-without-hash/`); all ten agreed. A function that is not in the list gets the `#`, which is MediaWiki's own default.

**Files:**
- Modify: `core/src/main/scala/ua/org/wikimedia/mediawiki4s/modules/SiteInfo.scala` (`readMarkupWords`), the scaladoc of `MarkupWords.functions`, `W/WikiSyntax.scala`, `W/TemplateNames.scala` (`isFunction`), the scaladoc of `TemplateCall.isFunction`, `wikitext/DECISIONS.md`
- Test: `MarkupWordsSpec`, `T/WikiSyntaxSpec.scala`, `T/TemplateCallSpec.scala`; create `core/src/test/scala/ua/org/wikimedia/mediawiki4s/title/MarkupWordsIntegrationSpec.scala`

**Interfaces:**
- Produces: `MarkupWords.functions: Set[Word]`, each `text` exactly what stands before the `:` in a call (`#if`, `lc`, `#bcp47`). No signature changes.

- [ ] **Step 1: Write the failing tests**

`MarkupWordsSpec`, for `functionhooks` `["if","ns","example","bcp47","lc"]` with the magic words `if` (`якщо`, `if`), `ns` (`ПН:`, `NS:`), `bcp47` (`#bcp47`, case-sensitive) and `lc` (`LC：`, with the wide colon):

```scala
words.functions shouldBe Set(
  Word("#якщо", false), Word("#if", false), Word("ПН", false), Word("NS", false),
  Word("#example", false), Word("#bcp47", true), Word("LC", false)
)
```

`WikiSyntaxSpec`: `functions` contains `Word("#if", false)`, `Word("LC", false)`, `Word("DEFAULTSORT", true)`, `Word("#FORMAL", true)`, `Word("#timef", true)`, `Word("#special", false)`, and none of `if`, `timef`, `special`.

`TemplateCallSpec`, with `WikiSyntax.wikimedia` and the spec's codec:

| call | `isFunction` | `title` |
| --- | --- | --- |
| `{{#if:x}}`, `{{lc:A}}`, `{{LC：A}}`, `{{#special:A}}` | true | none |
| `{{if:x}}` | false | `Template:If:x` |
| `{{Special:A}}` | false | `Special:A` |
| `{{#nosuch:x}}` | true | none |

and with `WikiSyntax.of` whose functions are `Set(Word("#якщо", false))`: `{{#якщо:a|b}}` and `{{#ЯКЩО:a|b}}` are functions, `{{якщо:a|b}}` calls a template.

- [ ] **Step 2: Run them, see them fail**

Run: `sbt "core/testOnly *MarkupWordsSpec" "wikitext/testOnly *WikiSyntaxSpec *TemplateCallSpec"`

- [ ] **Step 3: Implement**

In `SiteInfo`, `private val FunctionsWithoutHash: Set[String]`, by the function's name in `functionhooks`:

```
anchorencode basepagename basepagenamee bidi canonicalurl canonicalurle cascadingsources categorysort defaultsort
displaytitle filepath formatnum fullpagename fullpagenamee fullurl fullurle gender grammar int lc lcfirst localurl
localurle namespace namespacee namespacenumber noexternallanglinks ns nse numberingroup numberofactiveusers
numberofadmins numberofarticles numberofedits numberoffiles numberofpages numberofusers padleft padright pageid
pagename pagenamee pagesincategory pagesize pendingchangelevel plural protectionexpiry protectionlevel revisionday
revisionday2 revisionid revisionmonth revisionmonth1 revisiontimestamp revisionuser revisionyear rootpagename
rootpagenamee shortdesc subjectpagename subjectpagenamee subjectspace subjectspacee subpagename subpagenamee
talkpagename talkpagenamee talkspace talkspacee uc ucfirst urlencode
```

A word gets a `#` unless its function is listed or the word begins with one. A closing `:` or `：` is dropped. In `WikiSyntax` the words of the lists `CaseSensitiveFunctions` and `AnyCaseFunctions` get theirs by the same rule: of those without one now, `timef`, `timefl`, `assessment`, `babel`, `categorytree`, `chart`, `commaseparatedlist`, `coordinates`, `dateformat`, `expr`, `formatdate`, `if`, `ifeq`, `iferror`, `ifexist`, `ifexpr`, `invoke`, `lst`, `lsth`, `lstx`, `mentor`, `property`, `rel2abs`, `related`, `section`, `section-h`, `section-x`, `special`, `speciale`, `statements`, `switch`, `tag`, `target`, `time`, `timel`, `titleparts`, `uic`, `userinfocard`.

In `TemplateNames.isFunction` a word before the colon is looked up as it is, and the exception for namespaces goes: MediaWiki looks for a function first. A name with `#` first stays a function whatever its word: no page can have it, and `WikiSyntax.wikimedia` does not know a wiki's own words.

- [ ] **Step 4: Run the tests of Step 2, then `sbt "wikitext/test" "botsMetrics/test"`.** Expected: PASS. A test that took `{{if:x}}` for a function is changed to the wiki's answer, not removed.

- [ ] **Step 5: Write `MarkupWordsIntegrationSpec`** (tagged `Integration`), which finds a function missing in the list: for `uk.wikipedia.org` and `commons.wikimedia.org` it takes `wiki.site.markupWords` and expands, through `ExpandTemplates` in one text a wiki, the other form of each word with `:zz`. For a word without `#`, `{{#word:zz}}` comes back as it is. For one whose `#` was added, `{{word:zz}}` gives a text that begins with `[[:`. Words whose own text begins with `#` in `magicwords` give `{{##word:zz}}` back.

Run: `MEDIAWIKI4S_INTEGRATION=1 sbt "core/testOnly *MarkupWordsIntegrationSpec"`. Expected: PASS.

- [ ] **Step 6: `wikitext/DECISIONS.md`:** the entries "Functions without `#`", "A function's word" and "Namespaces first" become one: the list, its default and what goes wrong (an extension outside Wikimedia's wikis that registers a function without `#` is read as a template), and `{{#nosuch:x}}`, which the wiki shows as text. Commit.

---

### Task 2: The reader reads a transcluded page

**Files:**
- Create: `W/Reading.scala`, `R/trees/mediawiki-1.47-transcluded.jsonl` (by the script)
- Modify: `W/TreeReader.scala`, `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh`, `T/Generated.scala`, `T/WriteGenerated.scala`, `T/MediaWikiTrees.scala`, `T/SavedTreesSpec.scala`, `CONTRIBUTING.md` ("The wikitext parser")
- Test: `T/TreeReaderSpec.scala`, `T/HostileInputSpec.scala`, `T/SavedTreesSpec.scala`

**Interfaces:**
- Produces:

```scala
private[wikitext] enum Reading(val leftOut: String, val marks: Set[String]):
  case Viewed      extends Reading("includeonly", Set("noinclude", "/noinclude", "onlyinclude", "/onlyinclude"))
  case Transcluded extends Reading("noinclude", Set("includeonly", "/includeonly"))
// TreeReader: `reading` comes after `syntax` in both forms of `read`; `isTag(name, syntax)` stays, for a viewed page
def read(source: String, within: Span, syntax: WikiSyntax, reading: Reading): Vector[Node]
```

`marks` are dropped as tags, each an `Ignored`; an element `leftOut` is dropped with its content, to the end of the text when it does not close and its name is in lower case.

- [ ] **Step 1: Write the failing table in `TreeReaderSpec`**, in the form of `TreeJson` (`i(…)` is `["ignore", …]`), read as `Transcluded`:

| text | nodes |
| --- | --- |
| `a<noinclude>b</noinclude>c` | `"a"`, `i(<noinclude>b</noinclude>)`, `"c"` |
| `<includeonly>{{a}}</includeonly>` | `i(<includeonly>)`, template `a`, `i(</includeonly>)` |
| `a<noinclude>{{b}}` | `"a"`, `i(<noinclude>{{b}})` |
| `<NOINCLUDE>b` | `"<NOINCLUDE>b"` |
| `<noinclude/>b` | `i(<noinclude/>)`, `"b"` |
| `a<onlyinclude>b</onlyinclude>c<onlyinclude>d</onlyinclude>e` | `i(a<onlyinclude>)`, `"b"`, `i(</onlyinclude>c<onlyinclude>)`, `"d"`, `i(</onlyinclude>e)` |
| `<onlyinclude>{{a\|</onlyinclude>x<onlyinclude>b}}</onlyinclude>` | `i(<onlyinclude>)`, template `a` with the value `i(</onlyinclude>x<onlyinclude>)`, `"b"`; then `i(</onlyinclude>)` |
| `x<onlyinclude>== a ==\n</onlyinclude>` | `i(x<onlyinclude>)`, heading 2, `"\n"`, `i(</onlyinclude>)` |
| `<onlyinclude>== a </onlyinclude>b==` | `i(<onlyinclude>)`, `"== a "`, `i(</onlyinclude>b==)`: no heading |
| `<onlyinclude>a\n</onlyinclude>x<onlyinclude>== b ==\nc</onlyinclude>` | `i(<onlyinclude>)`, `"a\n"`, `i(</onlyinclude>x<onlyinclude>)`, `"== b ==\nc"`, `i(</onlyinclude>)`: no line begins after a later piece |
| `a<onlyinclude>b<onlyinclude>c</onlyinclude>d` | `i(a<onlyinclude>)`, `"b<onlyinclude>c"`, `i(</onlyinclude>d)` |
| `a<onlyinclude>b`, `a<onlyinclude >b</onlyinclude>`, `a<ONLYINCLUDE>b</ONLYINCLUDE>` | one text |

MediaWiki 1.47 gave these trees on 2026-12-26 (asked in a throw-away wiki, `{cache}/perf/2026-12-26-transcluded-table/`).

A second test reads `<ref>a<includeonly>b</includeonly><noinclude>c</noinclude></ref>` and looks at the tag's `children`: `"a"`, `i(<includeonly>)`, `"b"`, `i(</includeonly>)`, `i(<noinclude>c</noinclude>)`.

- [ ] **Step 2: Run it, see it fail to compile.** Run: `sbt "wikitext/testOnly *TreeReaderSpec"`

- [ ] **Step 3: Implement.** The part of the text that is read decides about `<onlyinclude>`: only when it holds both `<onlyinclude>` and `</onlyinclude>`, exactly so, the reading begins by leaving out all up to and with the first `<onlyinclude>`. After that the text's first line begins, so a heading may stand there; after a later one no line begins. At each exact `</onlyinclude>` that the reader comes to, also in an open bracket, it leaves out all from there up to and with the next `<onlyinclude>`. When none follows, the rest is left out and the reading ends at once: an open heading is not made. A further `<onlyinclude>` inside a piece is text. `childrenOf` hands `reading` on.

- [ ] **Step 4: Run `sbt "wikitext/testOnly *TreeReaderSpec *SavedTreesSpec"`.** Expected: PASS; the viewed trees have not moved.

- [ ] **Step 5: Ask MediaWiki.** `Truth.php` gets the mode `transcluded`: as `trees`, with `Preprocessor::DOM_FOR_INCLUSION` for the flag 0, and `"transcluded":true` in each line. `MediaWikiTrees.Case` reads by that field, so `CompareTrees` needs no change. The script gets

```
transcluded {in.jsonl} {out.jsonl}
save-transcluded {seed} {out.jsonl} [{more.jsonl}]    1,000 texts, as many as fit in 1 MB
```

`Generated.marked(seed: Long, count: Int): Vector[String]` takes a page of `Maker` and puts one to four marks at random places, each one of `<noinclude>`, `</noinclude>`, `<includeonly>`, `</includeonly>`, `<onlyinclude>`, `</onlyinclude>` (these two twice as often), `<noinclude/>`, `<NoInclude>`, `<onlyinclude >`, `</onlyinclude >`. `Generated.texts` gives for a seed what it gave before. `WriteGenerated` takes the word `marked` as a fourth argument.

Run, with a new seed:

```bash
M=ua.org.wikimedia.mediawiki4s.wikitext
sbt "wikitext/Test/runMain $M.WriteGenerated {seed} 30000 $PWD/target/marked.jsonl marked"
scripts/wikitext-truth.sh transcluded target/marked.jsonl target/marked-trees.jsonl
sbt "wikitext/Test/runMain $M.CompareTrees $PWD/target/marked-trees.jsonl"
```

Expected: `30000 texts, 0 differ`. A difference goes into the table of Step 1 with MediaWiki's tree, then the reader is mended.

- [ ] **Step 6: Save the trees** with `save-transcluded` and check them in `SavedTreesSpec` as the others are: the header, at least 900 trees, at most 1,000,000 bytes, none differs, and at least 300 hold an `ignore`.

- [ ] **Step 7: Hostile texts.** `HostileInputSpec` reads these as `Transcluded` within its limit: 100,000 times `<onlyinclude>` and one `</onlyinclude>` at the end; 100,000 times `<onlyinclude></onlyinclude>`; 100,000 times `<noinclude>` and `<NOINCLUDE>`, never closed; 100,000 times `</onlyinclude>` after one `<onlyinclude>`.

- [ ] **Step 8:** CONTRIBUTING.md names the two new commands beside the old ones, and the second file. Run `sbt "wikitext/test"`; commit.

---

### Task 3: `Wikitext.parseTranscluded`

**Files:**
- Modify: `W/Wikitext.scala`, `W/Document.scala`, `W/TemplateCall.scala`, `W/Node.scala` (scaladoc of `Ignored`), `T/EditPropertySpec.scala`, `CLAUDE.md` (the module's paragraph), `wikitext/DECISIONS.md`
- Delete: `T/Inclusion.scala`
- Test: create `T/TranscludedSpec.scala`

**Interfaces:**
- Consumes: `Reading` and `TreeReader.read` of Task 2.
- Produces: `Wikitext.parseTranscluded(source: String, syntax: WikiSyntax): Document`, and `private[wikitext] val reading: Reading` of `Document`.

- [ ] **Step 1: Write the failing `TranscludedSpec`**

```scala
private val source =
  "<noinclude>{{Doc}}[[Category:Rows]]</noinclude><includeonly>{{Box|a=<noinclude>x</noinclude>1}}[[b]]</includeonly>"

it should "have the calls, links and categories that the calling page gets" in {
  val page = Wikitext.parseTranscluded(source, syntax)
  page.templates.map(_.name) shouldBe Vector("Box")
  page.templates.head.value("a") shouldBe Some("1")
  page.links.map(link => page.text(link.target.span)) shouldBe Vector("b")
  page.categories shouldBe empty
  Wikitext.parse(source, syntax).templates.map(_.name) shouldBe Vector("Doc")
}

it should "refuse changes, which are made on the page as it is viewed" in {
  val call = Wikitext.parseTranscluded("{{a|b=1}}", syntax).templates.head
  an[IllegalArgumentException] should be thrownBy call.set("b", "2")
  an[IllegalArgumentException] should be thrownBy call.remove("b")
}
```

Also: `[[a<noinclude>x</noinclude>b]]` is a link whose target reads `ab`, and a page all in `<noinclude>` has no calls and one `Ignored` node.

- [ ] **Step 2: Run it, see it fail to compile.** Run: `sbt "wikitext/testOnly *TranscludedSpec"`

- [ ] **Step 3: Implement.** Every overload of `set` and `remove` refuses, with a message that says to use `Wikitext.parse`. The scaladoc of `parseTranscluded` says what it is for: the page of a template, as the pages that call it get it, before its parameters are filled in.

- [ ] **Step 4: Put the parser in the place of the tests' own reading.** `EditPropertySpec.included` reads with `parseTranscluded`: the spans are then those of the source, so `place` and the marks in the text go, and what is left out are its `Ignored` nodes. Delete `Inclusion.scala`. Run `sbt "wikitext/test"`. Expected: PASS. When the property now fails for a text, look at MediaWiki's tree of it first: the old reading or `Surroundings` may be what is wrong.

- [ ] **Step 5:** `DECISIONS.md`: transcluded pages are not edited; the exact texts of `<onlyinclude>`. CLAUDE.md: one sentence that names `parseTranscluded` and the exact words of functions. Commit.

---

### Task 4: Every template of the Ukrainian wikis

**Files:**
- Create: `{cache}/perf/{date}-transcluded-templates/` with a README and `run.sh` (never in the repository)
- Modify: `docs/research/2026-12-26-wikitext-parsers.md` (a short section after 9)

- [ ] **Step 1: Take the template pages** (namespace 10, wikitext) of the seven small wikis and of the Ukrainian Wikipedia from the content files that are kept already (`{cache}/perf/2026-12-26-whole-wikis/README.md` says where), as lines `{"id","text"}` with the page id. Read them with `mediawiki4s-dumps-pages` (`PageFile(path).pages(head => …)`). When a file is gone, tell the owner its size before downloading it again.

- [ ] **Step 2: Compare** with `scripts/wikitext-truth.sh transcluded` and `CompareTrees`, in batches of at most 20,000 pages so that no step runs long, at `nice -n 19`. Expected: `0 differ`, whole trees. A difference is mended in the reader, with a made-up text of the same form in `TreeReaderSpec`.

- [ ] **Step 3: Compare the names of functions** on the same pages: collect each distinct word before a `:` in calls that `isFunction` says are functions, or that are written with `#`, using the words of `uk.wikipedia.org` (`wiki.site.markupWords`). Read the list by eye for a word that is a template there, or a function that was missed.

- [ ] **Step 4: Time** `Wikitext.parse(…).nodes` before and after this branch on one batch, five runs each in turn. Expected: no slower than the runs differ among themselves.

- [ ] **Step 5: Write the section**: how many pages and trees, how many differed and why, the times, the versions and the date; counts only, no titles. Then the whole check:

```bash
sbt compile test
sbt "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck
```

Commit, push, open the pull request, and report when its checks are green.
