# Renderer, Step 2: Expansion — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page's text with its templates, parameters, conditions and page names filled in, the same as MediaWiki 1.47's `expandtemplates`, without a wiki or a network; what cannot be done yet is named with its place.

**Architecture:** A new module, `mediawiki4s-wikitext-expand`, walks the trees that the parser makes, by the rules of `PPFrame_Hash::expand` and `Parser::braceSubstitution`. It gets the pages from a port, `PageSource`, and the wiki's words, names and messages as values. A function that it lacks stops the outermost call that needs it, and that call stays as it was written. MediaWiki itself, in a throw-away container, writes the answers that the tests compare with.

**Tech Stack:** Scala 3.9.0, no new library; scalatest and ujson in tests; by hand Docker with `mediawiki:1.47`, whose image has ParserFunctions.

**Spec:** `docs/superpowers/specs/2026-12-26-wikitext-html-design.md`, step 2 of its table.

## Global Constraints

- MediaWiki 1.47 decides every disagreement. The sources to read are `includes/Parser/{Parser,PPFrame_Hash,PPTemplateFrame_Hash,CoreParserFunctions,CoreMagicVariables}.php` and `extensions/ParserFunctions/includes/{ParserFunctions,ExprParser}.php` of the image.
- Nothing is wrong in silence: a result is MediaWiki's, or the outermost call is left as written and a `Problem` tells why and where.
- `expand` throws for no page and no template, however hostile. Only what the caller's `PageSource` throws passes through. No recursion over the nesting of one text (MediaWiki's own stack is explicit there too); recursion over frames ends at `Limits.expandDepth`.
- The time is a parameter; the module reads no clock, no locale of the computer and no network.
- The module depends on `wikitext` alone (and through it on `model`), never on `core`.
- Lengths are counted as MediaWiki counts them: sizes in UTF-8 bytes, `padleft` in code points.
- Overloads, never default arguments. CONTRIBUTING.md's code style; warnings are fatal.
- No text of a wiki's page in the repository. Decisions and gaps go in `wikitext-expand/DECISIONS.md` and nowhere else.
- Two pull requests: Tasks 1 to 4, then Tasks 5 to 7. Never merge without the owner's word.

## Not in this step

- **Lua** (`#invoke`, step 3) and **Wikidata** (`#property`, `#statements`, step 6).
- **What a language decides:** `formatnum`, `plural`, `grammar`, `gender`, `#time`, `#timel`, `#formatdate` and the names of months and days. They need tables for each language and PHP's reading of dates, and none of the monument lists' own functions is among them. In the Ukrainian Wikipedia's templates they are about 3,600 of 152,000 calls of functions. They get a short plan of their own after this one.
- **What only the wiki's database tells:** `NUMBEROF…`, `PAGESIZE`, `PAGESINCATEGORY`, `REVISION…`, `PROTECTION…`. Named as problems.
- **Kept results after a change of one row.** They belong with Lua, which takes most of the time. This step only records what each page used.
- **Pages of other wikis** (`{{de:…}}`), special pages, language variants: named as problems.

With this step about nine calls of functions in ten are done; most of the others are `#invoke` and `#property`.

## Review Focus

1. A template is a redirect to a redirect, or to itself: MediaWiki follows two and then takes the text it has (Task 3).
2. An unsupported function inside a condition, `{{#if:{{#invoke:a|b}}|A|B}}`: neither A nor B may come, and a reference or sort key made inside that call before it stopped must be gone too (Task 3).
3. `{{#switch:}}` with `#default` in the middle, without `=`, or with a number written in two ways (Task 4).
4. A template calls itself through another, or a thousand calls each double the text: an answer soon, and no full memory (Tasks 3 and 6).
5. A page writes a wiki's own words: `{{ПІДСТ:…}}`, `{{#якщо:…}}`, `#ПЕРЕНАПРАВЛЕННЯ` (Tasks 1 and 3).

## File Structure

`W` is `wikitext/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext`, `X` is `wikitext-expand/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/expand`, `T` is the same under `src/test/scala`, `R` is `wikitext-expand/src/test/resources`.

| file | what it holds |
| --- | --- |
| `model/…/title/MarkupWords.scala`, `core/…/modules/SiteInfo.scala`, `W/WikiSyntax.scala` | the words by MediaWiki's ids |
| `W/TemplateNames.scala`, `W/Redirects.scala` (new) | the wiki's own `subst:`, `msg:`, `raw:`; a page's redirect |
| `X/Expander.scala`, `X/Expansion.scala` | the entry point; the result: text, tags, problems, what was used |
| `X/ExpansionSite.scala`, `X/PageSource.scala`, `X/Limits.scala` | what the caller gives |
| `X/Run.scala`, `X/Frame.scala`, `X/Marks.scala`, `X/Templates.scala` | one expansion: the walk, the arguments of a call, the tags set aside, the pages |
| `X/Functions.scala` | which function has which id; a function is `(FunctionCall) => Result` |
| `X/Conditions.scala`, `X/Expression.scala`, `X/PhpNumber.scala`, `X/Paths.scala`, `X/TagFunction.scala` | ParserFunctions and `#tag` |
| `X/PageNames.scala`, `X/Texts.scala`, `X/Urls.scala`, `X/Clock.scala`, `X/PageFacts.scala` | MediaWiki's own functions and variables |
| `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh` | the mode `expand` |
| `R/expansions/cases.jsonl` | the cases chosen by hand, made up |
| `R/expansions/mediawiki-1.47.jsonl` | those and random ones with MediaWiki's answers; only the script writes it |

---

### Task 1: The words by their ids

The parser needs to know only that `якщо` is a function. Expansion has to know that it is `if`.

**Files:** modify `MarkupWords.scala`, `SiteInfo.scala` (`readMarkupWords`), `WikiSyntax.scala`, `TemplateNames.scala`, `wikitext/DECISIONS.md`; create `W/Redirects.scala`. Test: `MarkupWordsSpec`, `WikiSyntaxSpec`, `TemplateCallSpec`, new `RedirectsSpec`, `MarkupWordsIntegrationSpec`.

**Interfaces — produces:**

```scala
final case class MarkupWords(
    extensionTags: Set[String],
    functions: Map[String, Set[MarkupWords.Word]], // by MediaWiki's id, as "if", "pagename"
    variables: Map[String, Set[MarkupWords.Word]],
    others: Map[String, Set[MarkupWords.Word]],    // every other magic word: "subst", "redirect", "default", "url_path"…
    protocols: Vector[String]
)
// WikiSyntax
def functionId(written: String): Option[String] // of the text before the colon, "#" included
def variableId(written: String): Option[String]
def isWord(id: String, written: String): Boolean // one of `others`
// Wikitext
def redirect(source: String, syntax: WikiSyntax): Option[PageTitle]
```

A word keeps the form that a page writes, `#` included and the last `:` left out, as now. `functionId` looks for an exact word first and then in lower case, as `callParserFunction` does. `redirect` follows `WikitextContentHandler::extractRedirectTargetAndText`.

- [ ] **Step 1: Write the failing tests.** `MarkupWordsSpec`: the answer it has already gives `functions("if") shouldBe Set(Word("#якщо", false), Word("#if", false))` and `others("subst") shouldBe Set(Word("ПІДСТ", false), Word("SUBST", false))` (add that magic word to the answer). `WikiSyntaxSpec`, for `WikiSyntax.wikimedia`: `functionId("#IF")` is `Some("if")`, `functionId("if")` `None`, `functionId("#lst")` and `functionId("#section")` both `Some("lst")`, `variableId("ARTICLEPAGENAME")` `Some("subjectpagename")`, `variableId("pagename")` `None`. `TemplateCallSpec`: with `subst` → `ПІДСТ`, the call `{{ПІДСТ:А}}` has the title of `А`'s template. `RedirectsSpec`, with `redirect` → `#REDIRECT`, `#ПЕРЕНАПРАВЛЕННЯ`:

| text | target |
| --- | --- |
| `#REDIRECT [[a]]` | `A` |
| `\n #перенаправлення: [[:Template:B\|x]] text` | the title of `Template:B` |
| `#REDIRECT [[A%20b]]` | `A b` |
| `#REDIRECT x [[a]]`, `x #REDIRECT [[a]]`, `#REDIRECT [[<]]` | `None` |

- [ ] **Step 2: Run them.** `sbt "core/testOnly *MarkupWordsSpec" "wikitext/testOnly *WikiSyntaxSpec *TemplateCallSpec *RedirectsSpec"`. Expected: compile errors for the new members.
- [ ] **Step 3: Implement.** The lists of `WikiSyntax.wikimedia` are grouped by id; the ids are those that the site info of `en.wikipedia.org` gives. `WikiSyntaxSpec` checks that the words of all groups are the words of before.
- [ ] **Step 4: Run them, then** `sbt "wikitext/test"` (the 4,900 saved trees and the edits' property test read as before) and `MEDIAWIKI4S_INTEGRATION=1 sbt "core/testOnly *MarkupWordsIntegrationSpec"`. Expected: PASS. Take the item on `subst:` out of `DECISIONS.md`.
- [ ] **Step 5: Commit.** `Magic words by their ids, and the wiki's own subst: and redirect`

---

### Task 2: MediaWiki's answers

**Files:** modify `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh`, `build.sbt`; create `R/expansions/cases.jsonl`, `T/Pages.scala` (random pages), `T/WritePages.scala`, `T/Answers.scala` (reads the file), `R/expansions/mediawiki-1.47.jsonl`.

**Interfaces — produces:** `scripts/wikitext-truth.sh expand {in} {out}` and `save-expansions {seed} {out}`. A line in is `{"id", "title", "text", "pages": {"{full title}": "{text}"}}`. A line out has besides `"expanded"`, `"defaultSort"` (or `null`), `"displayTitle"` (or `null`). The first line of the saved file is the wiki: `general` (site name, server, paths, language), namespaces, aliases, interwiki prefixes, words by id, protocols, tags, and the messages that the functions below use.

- [ ] **Step 1: The mode `expand`.** The wiki is installed in Ukrainian with ParserFunctions, subpages in every namespace and `$wgServer = 'https://wiki.example.org'`. Each case is `Parser::preprocess` with comments removed, the time `20260102030405`, and `ParserOptions::setCurrentRevisionRecordCallback` giving the pages of the line; `LinkCache` is cleared and filled from them for each line, so that `#ifexist` sees the same pages.
- [ ] **Step 2: The project.** `wikitextExpand` in `wikitext-expand/`, named `mediawiki4s-wikitext-expand`, with the settings of `wikitext` but for commons-compress; add it to the root's aggregate, to the list of published artifacts of `compatCheck` and to `smoke/build.sbt`.
- [ ] **Step 3: The cases by hand,** about 250, in groups by a prefix of their id: `templates-`, `parameters-`, `redirects-`, `loops-`, `lines-`, `tags-`, `if-`, `ifeq-`, `switch-`, `expr-`, `ifexpr-`, `iferror-`, `ifexist-`, `paths-`, `case-`, `pad-`, `ns-`, `names-`, `urls-`, `clock-`, `facts-`, `words-` (Ukrainian ones). Begin with the 147 of `{cache}/perf/2026-12-27-expansion-plan/cases.json`, which MediaWiki has answered already.
- [ ] **Step 4: Random pages.** `Pages(random)` gives a page and 1 to 5 templates that call one another and themselves, built from calls, parameters with and without defaults, the functions of this plan, `<noinclude>`, `<onlyinclude>`, `<ref>`, `<nowiki>`, comments, redirects, new lines and list marks. `WritePages {seed} {count} {out}` writes them.
- [ ] **Step 5: Save.** `scripts/wikitext-truth.sh save-expansions 20261227 {R}/expansions/mediawiki-1.47.jsonl`: all cases by hand and as many random ones as fit in 1 MB, at most 1,000. Check by eye that the file has these answers (from the same MediaWiki on 2026-12-27, in English there):

| text (`A` is `[{{{1}}}\|{{{x\|d}}}]`) | expanded |
| --- | --- |
| `{{A\|1=p\|q}}`, `{{A\|q\|1=p}}` | `[q\|d]`, `[p\|d]` |
| `{{A\| x = 1 }}` | `[{{{1}}}\|1]` |
| `{{List}}` at the very start of a page, `List` being `* i` | `\n* i` |
| `{{RR}}`, a redirect to a redirect to `A` | `[{{{1}}}\|d]` |
| `{{#switch:z\|#default\|a=1\|b=2}}` | `1` |
| `{{#ifeq:1e3\|1000\|y\|n}}`, `{{#ifeq: \|0\|y\|n}}` | `y`, `n` |
| `{{#expr:1/3}}`, `{{#expr:1e15}}`, `{{#expr:-0}}`, `{{#expr:1.2.3}}` | `0.33333333333333`, `1.0E+15`, `-0`, `1.2` |
| `{{#expr:1.005 round 2}}`, `{{#expr:-7 mod 3}}` | `1.01`, `-1` |
| `{{lc:<nowiki>AB</nowiki>CD}}` | `<nowiki>AB</nowiki>cd` |
| `{{padleft:1\|999}}` | 500 characters |
| `{{subst:A\|1}}`, `{{if:x\|y}}` | `{{subst:A\|1}}`, a link to the missing template `If:x` |

- [ ] **Step 6: Commit.** `MediaWiki's own expansions, for a module that makes them`

---

### Task 3: Templates, parameters and tags

**Files:** create `X/Expander.scala`, `Expansion.scala`, `ExpansionSite.scala`, `PageSource.scala`, `Limits.scala`, `Run.scala`, `Frame.scala`, `Marks.scala`, `Templates.scala`, `Functions.scala` (empty table), `wikitext-expand/DECISIONS.md`. Test: `T/SavedExpansionsSpec.scala`, `T/ExpanderSpec.scala`, `T/ProblemsSpec.scala`.

**Interfaces — produces:**

```scala
/** The site's facts, its syntax, its messages by key (`$1` unfilled) and its time zone. */
final case class ExpansionSite(
    general: SiteInfo.General, syntax: WikiSyntax, messages: Map[String, String], zone: ZoneId)

trait PageSource:
  /** A page left out of the answer is one that the source does not know about. */
  def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer]
  def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean]
object PageSource:
  def of(pages: Map[PageTitle, String]): PageSource // all the pages that there are

enum PageAnswer:
  case Found(text: String, revision: Option[RevisionId]) // the text that a transclusion gets
  case Missing

final case class Limits(templateDepth: Int, expandDepth: Int, nodes: Int, includeBytes: Long, expensive: Int)
object Limits:
  val Default: Limits // 100, 100, 1_000_000, 2_097_152, 100: MediaWiki's own

final class Expander(site: ExpansionSite, source: PageSource, limits: Limits):
  def this(site: ExpansionSite, source: PageSource)
  def expand(title: PageTitle, text: String, at: Instant): Expansion

final class Expansion:
  def text: String                  // as `expandtemplates` gives it: tags written back
  def marked: String                // each tag as a mark, for the steps that make HTML
  def tags: Vector[Tag]             // in the order in which they were run; a mark has its index
  def problems: Vector[Problem]
  def used: Used                    // pages with their revisions, missing ones, pages asked for by #ifexist, whether the time was read
  def defaultSort: Option[String]
  def displayTitle: Option[String]
  def pieces: Vector[Piece]         // each outermost call: its Span in the source, its range in `marked`
  def categories: Vector[CategoryLink] // of `text`, those that templates add among them

final case class Tag(name: String, attributeText: String, attributes: Vector[(String, String)], content: Option[String], close: String)

final case class Problem(kind: Problem.Kind, call: Span) // the outermost call
enum Kind:
  case NoFunction(id: String); case NoVariable(id: String); case PageNotKnown(title: PageTitle)
  case OtherWiki(name: String); case SpecialPage(name: String); case MessageNotKnown(key: String); case OverLimit(limit: String)

// for Tasks 4 and 5
private[expand] final class FunctionCall(val first: String, arguments: Vector[Argument], frame: Frame, val run: Run):
  def size: Int                     // `first` counted
  def apply(n: Int): String         // argument n (from 0) expanded whole and trimmed; "" when there is none
  def has(n: Int): Boolean
  def named(n: Int): NamedValue     // a name, or None, and a value that is expanded when it is asked for
private[expand] enum Result:
  case Text(text: String)           // put in as it is
  case Wikitext(text: String)       // read and expanded in a frame of its own (`noparse` false)
  case NotFound                     // as if there were no such function
```

**Rules that the signatures do not tell:**

- One call of `Frame.expand` stands for one of MediaWiki's, at the same places, so that nodes and depth are counted alike. Within one call the nodes are walked with an explicit stack. A string is not counted.
- The trees are `nodesWithoutLinks`: a link is text here. A template's page is read with `Wikitext.parseTranscluded`, and its `Document` is kept by the `Expander` while the text stays the same. One `Expander` may serve several threads.
- The order in a call is that of `braceSubstitution`: `subst:` (the call stays, its parts expanded), `safesubst:` dropped, a variable when there are no arguments, `msgnw:`, `msg:`, `raw:`, a function at the first `:` or `：`, then a page.
- Arguments are expanded in the caller's frame, once, when first read. A named value is trimmed, one without a name is not. The last of a name counts.
- The new line before `{|`, `:`, `;`, `#`, `*` comes unless the `{{` follows a new line in its own text; at the start of a text it comes.
- Two redirects are followed. The loop check looks at the page reached, the message names the page called.
- An unsupported call throws a control value without a stack trace. It is caught at the outermost call, which goes out as its source. The tags, the sort key and the title to show that were made since the call began are taken back; the counters are not.
- A mark is `\u007f'"`UNIQ-…-QINU`"'\u007f` as in MediaWiki. A `\u007f` in a page's text becomes `?` first, as in `Parser::parse`, so no page can write a mark.
- A message that `messages` lacks is written in MediaWiki's English, with a `MessageNotKnown`.

- [ ] **Step 1: Write the failing tests.** `SavedExpansionsSpec` runs the groups `templates-`, `parameters-`, `redirects-`, `loops-`, `lines-`, `tags-`, `words-` and compares `text`. It also takes the random lines: a line with problems must have only `NoFunction` or `NoVariable`, every other must be equal; it prints how many were compared. `ProblemsSpec`:

```scala
it should "leave the outermost call as written, and take back what it had made" in {
  val page = "a {{#if:<ref>x</ref>{{#invoke:m|f}}|A|B}} <ref>y</ref>"
  val expansion = expand(page)
  expansion.text shouldBe page
  expansion.problems shouldBe Vector(Problem(Kind.NoFunction("invoke"), Span(2, 41)))
  expansion.tags.map(_.content) shouldBe Vector(Some("y"))
}

it should "tell a page that the source does not know from a missing one" in {
  expandWith(PageSource.of(Map.empty))("{{A}}").text shouldBe "[[:Шаблон:A]]"
  expandWith(knowsNothing)("{{A}}").problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(PageTitle("Шаблон:A")))
}
```

  `ExpanderSpec`: `categories` of a page whose template adds `[[Category:X]]`; `used` with a redirect's both pages and a missing one; `pieces` of `a{{A}}b{{A}}`; the same `Expander` from 8 threads gives equal results; a `PageSource` that throws has its exception passed on.
- [ ] **Step 2: Run them.** `sbt "wikitextExpand/test"`. Expected: compile errors, then failures in every group.
- [ ] **Step 3: Implement** until they pass.
- [ ] **Step 4: Compare 30,000 random pages** of a new seed with MediaWiki (`WritePages`, `expand`, a main `CompareExpansions` in `T`). Expected: `0 differ`.
- [ ] **Step 5: Commit.** `Templates, parameters and tags expanded without a wiki`

---

### Task 4: Conditions, `#expr`, `#tag`

**Files:** create `X/Conditions.scala`, `Expression.scala`, `PhpNumber.scala`, `Paths.scala`, `TagFunction.scala`. Test: the groups `if-` to `paths-` and `tags-` of `SavedExpansionsSpec`; `T/ExpressionSpec.scala`, `T/PhpNumberSpec.scala`.

**Interfaces — produces:** the ids `if`, `ifeq`, `switch`, `iferror`, `ifexpr`, `expr`, `ifexist`, `titleparts`, `rel2abs`, `tag` in `Functions`; `Expression.value(text): Either[ExpressionError, String]`; `PhpNumber.text(value: Double): String`, `PhpNumber.looselyEqual(a: String, b: String): Boolean`, `PhpNumber.rounded(value: Double, digits: Int): Double`.

- `looselyEqual` is PHP 8's `==` of two strings: as numbers when both are numeric, blanks around allowed, no hexadecimal; else as text. Two numbers that both overflow are compared as text.
- `text` is PHP's with a precision of 14: `1.0E+15`, `0.3`, `-0`. `rounded` is PHP 8.3's `round`, which rounds half away from zero after a first rounding.
- `#ifeq` and `#switch` read character references (`&#97;`) before they compare, and give the value unread. `#ifexist` counts as expensive; over the limit it is `false`, as in MediaWiki.
- `#tag` of a tag that the wiki lacks writes it as text.

- [ ] **Step 1: Write the failing tests:** the groups above, and in `ExpressionSpec` the errors by their message keys (`pfunc_expr_division_by_zero`, `…_missing_operand`, `…_unrecognised_word`, `…_unexpected_number`, `…_unclosed_bracket`, `…_stack_exhausted` for 101 brackets).
- [ ] **Step 2: Run them.** Expected: the groups fail with `NoFunction`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Compare** 30,000 random pages, and 30,000 random expressions of numbers and operators, with MediaWiki. Expected: `0 differ`. The last digit of `sin`, `exp` and their like may differ between Java and C: such a case goes in `DECISIONS.md`, not into a tolerance.
- [ ] **Step 5: Review and the first pull request.** `sbt compile test`, `sbt "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck compatCheck`, a fresh reviewer, then the pull request of Tasks 1 to 4 with this plan.

---

### Task 5: Names, texts, addresses, the time

**Files:** create `X/PageNames.scala`, `Texts.scala`, `Urls.scala`, `Clock.scala`, `PageFacts.scala`. Test: the groups `case-` to `facts-`.

**Interfaces — produces,** in `Functions`, as functions and, where MediaWiki has them, as variables:

| file | ids |
| --- | --- |
| `PageNames` | `namespace`, `talkspace`, `subjectspace`, `pagename`, `fullpagename`, `subpagename`, `basepagename`, `rootpagename`, `talkpagename`, `subjectpagename`, each with its form in `e`; `namespacenumber`; `ns`, `nse` |
| `Texts` | `lc`, `uc`, `lcfirst`, `ucfirst`, `padleft`, `padright`, `!`, `=`, `int` |
| `Urls` | `urlencode`, `anchorencode`, `localurl`, `fullurl`, `canonicalurl`, each of the three with its form in `e`; `server`, `servername`, `scriptpath`, `articlepath` |
| `Clock` | `currentyear`, `currentmonth`, `currentmonth1`, `currentday`, `currentday2`, `currentdow`, `currentweek`, `currenthour`, `currenttime`, `currenttimestamp`, and the same with `local` in the site's zone |
| `PageFacts` | `defaultsort`, `displaytitle`, `sitename`, `contentlanguage` |

- Case is changed by the rules of the wiki's language (`Locale.forLanguageTag(general.lang)`), marks are left alone. `urlencode` drops the marks.
- Page names are escaped as `wfEscapeWikiText` does. That one also serves `msgnw:`.
- `displaytitle` gives a title only when it is the page's own name but for its form; markup in it is a problem (`NoFunction("displaytitle")`), since reading it is step 4's.
- `int` is the message's wikitext, expanded in a frame of its own.

- [ ] **Step 1: Run the groups.** Expected: they fail with `NoFunction` or `NoVariable`.
- [ ] **Step 2: Implement.**
- [ ] **Step 3: Tighten `SavedExpansionsSpec`:** no line by hand and no random line may have a problem now, but for the cases of the group `not-yet-`, which name what "Not in this step" lists.
- [ ] **Step 4: Compare 30,000 random pages** with MediaWiki. Expected: `0 differ`.
- [ ] **Step 5: Commit.** `Page names, addresses and the time`

---

### Task 6: Hostile pages

**Files:** test `T/HostileExpansionSpec.scala`.

- [ ] **Step 1: Write the tests.** Each ends within 5 s with 256 MB more than before at most, and gives what MediaWiki gives or an `OverLimit`: 40 templates, each calling the next twice; one that repeats its parameter 1,000 times, three deep; 100,000 nested `{{{1|`; 100,000 nested `{{#if:`; 10,000 calls of one template; a `#switch` with 100,000 cases; a loop of 50 templates; a page full of `\u007f` and pieces of marks; `{{padleft:|500|…}}` inside itself.
- [ ] **Step 2: Run them, and mend what fails.** The answers at each limit are added to the group `limits-` with MediaWiki's texts.
- [ ] **Step 3: Commit.** `Hostile pages end soon`

---

### Task 7: Real pages, documents, the second pull request

- [ ] **Step 1: MediaWiki's own test pages.** Every text of the image's `tests/parser/*.txt` and ParserFunctions' tests, with the articles of its file as the pages: expanded by both and compared. (Their HTML waits for step 4.) Expected: every difference explained.
- [ ] **Step 2: Real pages.** In `{cache}/perf/{date}-expansion/`, with a README and one script: the 186,617 templates of the Ukrainian Wikipedia as the pages, 20,000 of its articles at random from the kept dumps and the 1,669 pages with monument rows, expanded by the container and by us, in parts that run side by side with `nice`. Without a download; if one is needed, ask the owner first and tell the size. Report: how many are whole and the same, how many the same but for calls with a problem, the problems by kind, and each difference with its cause. Expected: no difference without a cause that is noted.
- [ ] **Step 3: Time** for the longest list with its Lua calls left out, five runs, warm; nothing to beat, it is the number that step 3 starts from.
- [ ] **Step 4: Documents.** Counts only, no titles, in a new note `docs/research/{date}-wikitext-expansion.md`; `wikitext-expand/DECISIONS.md`; a README section with a compiled example in `examples` that gives the categories that templates add, its `PageSource` over `wiki.pages.texts`; the module in the README's table, in `docs/compatibility.md`, CONTRIBUTING.md ("The wikitext parser": the two new commands), one entry in CLAUDE.md, and in `smoke/`.
- [ ] **Step 5: The whole check, review and the second pull request,** as in Task 4.
