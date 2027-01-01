# Bold and italic: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (or superpowers:subagent-driven-development) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Document.emphasis` gives the texts that the marks `''`, `'''` and `'''''` make italic, bold or both, with their places.

**Architecture:** A reading of its own beside the tree, as `tags` and `webLinks` are. `Quotes` keeps the one rule for what the marks of a line mean, and gives it as steps; the renderer writes tags from these, and the new `EmphasisReader` makes places of them. It goes over the rows of `SiblingRows` in the text of `SourceLines`, line by line.

**Tech Stack:** Scala 3.9.0, ScalaTest; Java 21 with JUnit; MediaWiki 1.47 in the test container for the recorded answers.

**Spec:** [the design](../specs/2027-01-01-wikitext-inline-design.md), part 4

## Global constraints

- One pull request, after that of the tags of HTML.
- MediaWiki 1.47's classic parser decides. Its answers are written by `scripts/wikitext-truth.sh` only, never by hand.
- The renderer's HTML stays the same to the letter, and it is not slower.
- Who does not ask for `emphasis` is not slower; the time grows with the text, and no depth takes stack of the thread.
- Texts of real pages stay outside the repository, in `~/.cache/mediawiki4s/perf/2027-01-01-emphasis/`.

## Decided here, by MediaWiki's answers to 50 texts

`final class Emphasis(val span: Span, val content: Span, val isBold: Boolean, val isItalic: Boolean)`: `span` has the marks, `content` what stands between them.

| Text | Gives |
| --- | --- |
| `''a''`, `'''b'''` | one italic, one bold |
| `'''''c'''''` | one that is both |
| `'''a ''b'' c'''` | the bold one, and in it the italic one, which is not `isBold` itself |
| `'''''a'' b'''` | the bold one from the first mark to the last, and the italic one in it: the marks of the two share the `'''''` |
| `'''a ''b''' c''` | both as they are written, and they cross, as tags do; MediaWiki begins the italic again behind the bold |
| `''a` | one that goes to the end of its line; `content` ends there, and so does `span` |
| `''''a''''` | the `'` in front is text, and the one before the last mark too |
| `l'''a''` | with an uneven number of both, one `'''` is a `'` and a `''`, chosen as MediaWiki does |
| `''a⏎b''` | two, one in each line; the second has an empty `content` |
| `''a [[b\|c'' d]] e` | the label of a link is read by itself: one from `''a` to the end of the line, one from `'' d` to the end of the label |
| a cell, an item, a heading, a footnote, a value of a call | each is read by itself |
| `; ''a : b''` | one italic; the `:` in it makes no second text |
| `''` in `<nowiki>`, `<pre>`, in a tag of HTML or in the target of a link | none |
| `<b>`, `<i>` | none: `tags` has them |

Empty ones (`''`, `'''` at the end of a line) are given, with an empty `content`: they are mostly a mistake that a caller looks for, and easy to leave out.

**The gap of `webLinks` closes with it:** `'''` right behind an address ends it also where the first `'` is text. `WebLinkReader` takes the marks that count from `Quotes`, line by line, instead of each run by its length.

## Review focus

1. **A mark with a comment in it, `'<!--a-->''b'''`:** it is one `'''` for MediaWiki; `span` begins at the first `'`.
2. **Lines that end in a node:** a `''` before a call, a footnote or a table that has ends of lines in it does not end at these.
3. **`'''''` that closes at two places, or never:** which of the two is the outer one is known only later; the places are right in each case.
4. **The words of cells, items and labels** take their quotes away with the same rule or stay as they were; no figure of the metrics bot changes without a cause told.
5. **A `''` in an address, `https://example.org/a''b''`:** ends the address and begins the italic.

---

### Task 1: One rule for the marks

**Files:** modify `wikitext/core/…/Quotes.scala`; test `QuotesSpec.scala`

**Interfaces:** `Quotes.marksOf(line: String): Vector[Mark]`, `Mark(start: Int, end: Int, isBold: Boolean, isItalic: Boolean)`: the apostrophes that count, in order, the uneven one already changed. `Quotes.html` writes its tags from these.

- [ ] `QuotesSpec`: the marks of each line of the table. FAIL, then write it. The tests of `expand` and `html` pass unchanged.

### Task 2: `Document.emphasis`

**Files:** create `Emphasis.scala`, `EmphasisReader.scala`; modify `Document.scala`; test `EmphasisReaderSpec.scala`, `caller/ReadEmphasisSpec.scala`, `HostileInputSpec.scala`

- [ ] `EmphasisReaderSpec`: every row of the table and every line of "Review focus", with `page.text(it.span)` and `page.text(it.content)`. FAIL, then write it.
- [ ] `HostileInputSpec`: 100,000 `''` in one line and in one line each, `'''''` that never close, a million `'`, links in a row with an open mark in each label. Commit.

### Task 3: Addresses

- [ ] `WebLinkReaderSpec`: `l'''https://example.org/a''' b''` and the cases of the known gap. FAIL, then use `Quotes.marksOf`. The random texts of `WebLinksAsMediaWikiSpec` take lines with uneven marks again. Commit.

### Task 4: Against MediaWiki

**Files:** create `wikitext/html/src/test/resources/html/emphasis.jsonl`, `EmphasisAsMediaWikiSpec.scala`; modify `RandomMarkup.scala`, the suites' comparison and tables

- [ ] The recorded texts, each character compared: is it bold, is it italic. In both directions, so that one that we miss is seen too.
- [ ] 3,000 random texts against `Quotes.html` by the renderer. One mutant tried.
- [ ] The suites: the 57 lines "bold or italic text" go, or get their reason. Commit.

### Task 5: Java

- [ ] `Page.emphasis()`, `Emphasis extends Piece` with `content()`, `isBold()`, `isItalic()`; `Faces`, `FacesSpec`, `EmphasisTest` in JUnit, Javadoc. Commit.

### Task 6: Real pages, time, documents, pull request

- [ ] The 225 articles: the bold and italic words of ours and of MediaWiki's HTML. Each that differs is corrected, or listed with its reason.
- [ ] Time of `emphasis` beside `nodes`, and of `webLinks` and a whole rendering before and after. All numbers in `docs/research/`.
- [ ] READMEs with a compiled example (the bold name in the first sentence of an article), `CLAUDE.md`, `DECISIONS.md`, `answers parser-features` and its page.
- [ ] All checks, one fresh reviewer over the branch with "Review focus", fixes each with a test that failed first, the pull request, the merge queue.
