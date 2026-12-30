# The Plain Text of an Article Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a rendered page gives the text that a reader reads, with its introduction and sections: as MediaWiki's TextExtracts gives it, or in a form better for reading and analysis.

**Architecture:** the HTML that `Rendered` holds is read into the tree that `tidy.PlainTree` already makes. Rules, which are data, tell which elements are left out and how blocks are written; one walk without recursion writes the text and remembers where the sections begin.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the plain text of an article](../specs/2026-12-30-plain-text-design.md), approved 2026-12-30.

**When:** on `main` once the image maps (`renderer-gaps`, which brings `PlainTree`) and the small gaps are merged. It can be built beside the small functions. One pull request.

## Global Constraints

- TextExtracts at `REL1_47`, commit `9f0c8f762032838b83022d6f604b64ef74dd8d49`, in the image `mediawiki:1.47` decides what `TextRules.Extract` gives. Its cases are saved from the container; made-up texts only.
- `TextRules.Extract` is the default. What we could not expand (`mw4s-unsupported`) is in no text, by any rules; `Rendered.problems` tells of it.
- The text is text: characters of HTML are decoded, and nothing in it is safe to put into a page. The Scaladoc says so.
- No recursion over the tree, no work that grows faster than the page.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in `wikitext/html/DECISIONS.md`; no wiki's page in the repository.

## Facts read in the source

| what | how |
| --- | --- |
| Order | elements are removed, then a mark goes before each `h1`–`h6`, then the text of the whole tree is taken; no blank is put between blocks: line breaks are those of the HTML |
| Always removed | `img`, `audio`, `video`; then `ExtractsRemoveClasses`: `table`, `div`, `figure`, `script`, `input`, `style`, `ul.gallery`, `mw\:editsection`, `editsection`, `meta`, `sup.reference`, `ol.references`, `.error`, `.nomobile`, `.noprint`, `.noexcerpt`, `.sortkey` |
| Wikimedia adds | `.metadata`, `span.coordinates`, `span.geo-multi-punct`, `span.geo-nondefault`, `#coordinates` |
| Blanks | U+00A0 becomes a space, `\r` a line break, three line breaks or more become two; the ends are trimmed as PHP's `trim` does |
| Sections | `wiki`: a line break and `== heading ==`; `plain`: a line break and the heading. The introduction is all before the first mark |
| Its HTML | that of the parser before a skin: no contents box, but the links for editing, which `editsection` removes |

## The public face

```scala
final class Rendered:                                   // beside what it has
  def plainText: ArticleText                            // by TextRules.Extract
  def plainText(rules: TextRules): ArticleText

final class ArticleText:
  def text: String                                      // headings as the rules write them
  def introduction: String
  def sections: Vector[TextSection]
final case class TextSection(level: Int, heading: String, text: String)   // without the sections below it

final class TextRules:
  def without(selectors: String*): TextRules            // "table", ".navbox", "#coordinates", "span.geo"
  def keeping(selectors: String*): TextRules            // takes them from the list
  def withTables: TextRules
  def withCaptions: TextRules
  def headings(form: HeadingForm): TextRules            // Wiki, Plain
object TextRules:
  val Extract: TextRules                                // TextExtracts with Wikimedia's additions
  val Reading: TextRules
```

A selector that is none of the four forms is an `IllegalArgumentException` that names it.

## Review Focus

- A page that is only a table, only a template that failed, empty, a redirect: an empty text and no exception; `sections` still has the headings by `Extract`.
- Text that touches: `<li>a</li><li>b</li>`, `a<br />b`, a cell beside a cell, a word half in bold: words neither run together nor fall apart.
- A `<div>` that holds the whole article (`{{Стовпці}}`, a wrapper of a portal): gone by `Extract` as in MediaWiki, there by `Reading`.
- Headings: with a footnote, with links, one inside a removed `<div>`, `<h2>` written as HTML, two of the same words, levels that jump.
- 100,000 nested `<span>`, a table in a table 1,000 deep, one line of 2 MB.

---

### Task 1: The judge's extracts

**Files:**
- Modify: `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`, `wikitext/CONTRIBUTING.md`
- Create: `wikitext/html/src/test/resources/…/html/extracts.jsonl`

**Interfaces:**
- Produces: `"extract":true` in the first line of a file for `html` loads TextExtracts with Wikimedia's additions; each line gets `"extract"` (`wiki`), `"plain"` and `"intro"`, taken of the page's HTML by `ExtractFormatter` itself

- [ ] 80 made-up pages: each selector, each block, blanks and line breaks at every seam, headings as in the review focus, footnotes, galleries, pictures, maps
- [ ] Ask twice, equal; commit

### Task 2: As TextExtracts gives it

**Files:**
- Create: `html/text/{TextRules,TextSelector,ArticleText,TextWriter}.scala`
- Modify: `Rendered.scala`
- Test: `SavedExtractsSpec`, `TextSelectorSpec`, `ArticleTextSpec` in `ua.org.wikimedia.caller`

**Interfaces:**
- Consumes: `PlainTree.of`, `PlainTree.attribute`; a walk that tells of an element's beginning and end is added to it
- Produces: all of the public face but what `Reading` adds; `private[html] TextWriter.written(root: Element, rules: TextRules): ArticleText`

- [ ] See `SavedExtractsSpec` fail; write; the text is made at the first call and not with the page
- [ ] `sections` joined with the introduction give `text` again, for every saved page
- [ ] The hostile pages of the review focus within a second; commit

### Task 3: For reading

**Files:**
- Modify: the same; Create: `wikitext/html/src/main/resources/…/html/text/not-text.txt` (classes of boxes, a line each, with the wikis that have them)
- Test: `ReadingTextSpec`, `ReadingRulesSpec` (rules over random pages)

**Interfaces:**
- Produces: `TextRules.Reading`, `withTables`, `withCaptions`

- [ ] Cases by hand: items `- a` and `1. a` with their depth as two blanks, `start` and `reversed`; definition lists; quotations; `<br>`; preformatted text as it stands; rows and cells; captions; headings with nothing under them go, those with only sections under them stay
- [ ] Which classes boxes have: counted in the HTML of the nine wikis' saved pages, not guessed; a class goes on the list when what it holds is no part of the article on every wiki that has it
- [ ] Rules over 2,000 random pages and the saved ones: no `<`, `{{`, `[[` that the page does not show; every word of `Extract` outside of the removed is there, in order; no line break or blank at the ends, no three line breaks
- [ ] Commit

### Task 4: Real pages, time, documents

- [ ] The 200 Ukrainian articles and the pages of the nine and the four wikis: `Extract` of MediaWiki's own HTML first, which tests this code alone, then of ours; each difference explained; the shares go into `docs/research/{date}-plain-text.md`
- [ ] Ten articles each in Ukrainian, English and Arabic by `Reading`, read beside the page by the builder; the files with the pairs stay in the cache and are given to the owner to look at
- [ ] Time and memory of `plainText` beside the rendering, at the median and for the longest page
- [ ] README (Scala, with `Reading` in the example), `DECISIONS.md`, a row in the parsers' overview, `docs/compatibility.md` if a word on the rules' content is needed
- [ ] When formulas are merged before this: `$…$` by `Reading`, else a line in `DECISIONS.md` that names what waits
- [ ] All tests under `wikitext/` and `examples`, scalafmt, scalafix, `compatCheck`, `make.py --check`, private strings; independent review; pull request
