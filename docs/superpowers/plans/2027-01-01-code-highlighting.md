# `<syntaxhighlight>` Implementation Plan

> **For agentic workers:** use superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** A page shows its codes as MediaWiki does: in its frame and plain; the colours come later.

**Architecture:** `HighlightTags`, one more `TagExtension` of `wikitext-html`, makes the frame and the plain form. A known language is told as a problem, since its colours are missing.

**Tech Stack:** Scala 3; nothing new.

**Spec:** [the design](../specs/2027-01-01-code-highlighting-design.md); SyntaxHighlight_GeSHi as the judge's image has it (`includes/SyntaxHighlight.php`, MediaWiki 1.47.1, Pygments 2.21.0).

## Global Constraints

- No new library and no new artifact; `wikitext-html` gets no JSON in its main code.
- The answers of the cases come from `scripts/wikitext-truth.sh` only, with `"highlight":true` in each case, whose wiki alone has the extension.
- Tracking categories are not told, as elsewhere.

## Review Focus

- `lang` in capitals, with a blank, empty (`lang=""`), missing, and unknown: the class and the plain form differ between the last three.
- A code of 102,401 bytes, counted in bytes and not in characters.
- `highlight="1-1000000"` and `highlight="9-1"`; `start="-1"`, `start="٣"`.
- A code with `</pre>`, `<script>`, `''a''`, `{{a}}`, a mark of ours, and one with only blank lines (nothing is written).

## Pull request 1: the frame and the plain form

### Task 1: what it is worth

- [x] In `~/.cache/mediawiki4s/perf/{date}-highlight-use/`: 200 random pages of each of jawiktionary and arwiki, rendered by us with their templates from the dumps; count those whose expanded text has the tag. The numbers go into the design and, where the share of use in `docs/parser-features.md` is far too high, into that page's note on upper bounds.
- [ ] **If under 1 page in 100 shows it on both,** tell the owner before task 2.

### Task 2: the languages

**Files:** `scripts/highlight-languages.sh`, resource `highlight/languages.tsv`, `Languages.scala` in `…/wikitext/html/highlight/`.

**Produces:** `private[html] object Languages { def lexer(name: String): Option[String] }`: in small letters, then by GeSHi's old names.

- [ ] Failing test: `C++` → `c++`, `dcpu16` → `asm`, `nosuch` → `None`, and 927 names in all.
- [ ] The script writes the table from `SyntaxHighlight.lexers.php` and `SyntaxHighlightGeSHiCompat.php` of the image; commit.

### Task 3: the tag

**Files:** `tags/HighlightTags.scala`, a line in `tags/Extensions.scala`, `highlight/CodeFrame.scala`, `expand/…/Problem.scala`; `"highlight"` in `scripts/wikitext-truth.sh` and `docker/wikitext/`; cases `html/highlight.jsonl`; spec `highlight/HighlightSpec.scala`.

**Produces:**

```scala
// Problem.Kind
/** A code stands there without its colours, which nothing here could tell for the language `name`. */
case NoHighlighting(name: String)
```

- [ ] About 60 cases, answered by the judge, without a language or with an unknown one: each attribute (`lang line start highlight inline class style id dir linelinks copy enclose`) right and wrong, `<source>`, `{{#tag:syntaxhighlight|…}}` with and without `<nowiki>`, in a list, a table, a template and a footnote, the lines of Review Focus.
- [ ] See them fail with `NoTag`.
- [ ] Implement: the text without line breaks at both ends and blanks at its end; nothing for an empty one; `<div class="{class} mw-highlight mw-highlight-lang-{lexer} mw-content-{dir} mw-highlight-lines mw-highlight-copy" dir="{dir}">` around `<div class="mw-highlight"><pre>…</pre></div>`, and `<code>` with `inline`; `class`, `style` and `id` by `AttributeFilter`. The lexer's class is there for a code that is too long too. The modules `ext.pygments` and `ext.pygments.view` as the API tells them.
- [ ] A known language: the plain form with `NoHighlighting`. Past the limit `expensive` MediaWiki is plain too: then without a problem. So `TagPage` and `PageOfTags` get `mayAsk(): Boolean`, which counts as `Run.mayAsk` does.
- [ ] The extension's own parser tests in the html suite (`suites/parser-tests.tsv`): each passes or is an exception with its reason.
- [ ] `DECISIONS.md` of `html`, `expand` and `core` where they name the tag, `README.md`, the page of the comparison made again with "highlighted code" as it is without colours; all tests of `wikitextHtml`, `wikitextExpand`, `wikitextApi`, `wikitextTools`; scalafmt, scalafix; commit.

## The colours

Not in this plan any more: they come after Wikisource by Chroma's tables ([the design](../specs/2027-01-01-code-highlighting-design.md), "Colours by Chroma's tables") and get a plan of their own. Until then a code in a known language is plain, with the problem `NoHighlighting`.

The pull request is reviewed by a fresh reader.
