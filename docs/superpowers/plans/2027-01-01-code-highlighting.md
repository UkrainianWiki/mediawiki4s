# `<syntaxhighlight>` Implementation Plan

> **For agentic workers:** use superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** A page shows its codes as MediaWiki does: plain by itself, and in MediaWiki's colours where the computer has Python.

**Architecture:** `HighlightTags`, one more `TagExtension` of `wikitext-html`, makes the frame and the plain form. For a known language it asks the port `Highlighter` of `PageRules` for the colours. `PygmentsProcess` fills the port by a Python process that stays.

**Tech Stack:** Scala 3, the JDK's `ProcessBuilder`, Python 3 with Pygments (not ours, not shipped).

**Spec:** [the design](../specs/2027-01-01-code-highlighting-design.md); SyntaxHighlight_GeSHi as the judge's image has it (`includes/SyntaxHighlight.php`, MediaWiki 1.47.1, Pygments 2.21.0).

## Global Constraints

- No new library and no new artifact; `wikitext-html` gets no JSON in its main code.
- The code is given to Python as data, on standard input: never in a command, a file's name or a shell.
- What a `Highlighter` gives is not trusted.
- The answers of the cases come from `scripts/wikitext-truth.sh` only, with `"highlight":true` in each case, whose wiki alone has the extension.
- Tracking categories are not told, as elsewhere.

## Review Focus

- `lang` in capitals, with a blank, empty (`lang=""`), missing, and unknown: the class and the plain form differ between the last three.
- A code of 102,401 bytes, counted in bytes and not in characters.
- `highlight="1-1000000"` and `highlight="9-1"`; `start="-1"`, `start="٣"`.
- A code with `</pre>`, `<script>`, `''a''`, `{{a}}`, a mark of ours, and one with only blank lines (nothing is written).
- Two pages rendered at once by two threads with one `PygmentsProcess`, when the first one's code never ends.

## Pull request 1: the frame and the plain form

### Task 1: what it is worth

- [ ] In `~/.cache/mediawiki4s/perf/{date}-highlight-use/`: 200 random pages of each of jawiktionary and arwiki, rendered by us with their templates from the dumps; count those whose expanded text has the tag. The numbers go into the design and, where the share of use in `docs/parser-features.md` is far too high, into that page's note on upper bounds.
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

## Pull request 2: the colours

### Task 4: the port

**Files:** `Highlighter.scala`, `PageRules.scala`, `highlight/SafeHtml.scala`, `HighlightTags.scala`.

**Produces:**

```scala
trait Highlighter:
  /** Pygments' HTML of `code` by its lexer `language`; `None` when it cannot tell. Called from
    * several threads at once. */
  def html(code: String, language: String, options: HighlightOptions): Option[String]

/** The options of Pygments' HTML that a tag may ask for. */
final case class HighlightOptions(
    lineNumbers: Boolean, firstLine: Option[Int], marked: Vector[Int],
    lineLinks: Option[String], inline: Boolean, startsInPhp: Boolean)

// PageRules
highlighter: Option[Highlighter] = None
```

- [ ] 40 cases with languages, answered by the judge; the spec's `Highlighter` gives the judge's own HTML back, without the frame, as it was recorded by `save-highlights` of the truth script.
- [ ] `HighlightOptions.marked` by `parseHighlightLines`: at most 1,000 lines in all; a range backwards, of one line or of more than 1,000 counts for nothing.
- [ ] The line numbers become `<span class="linenos" data-line="1"></span>`, in an `<a href="#…-1">` with `linelinks`.
- [ ] `SafeHtml.checked(html): Option[String]`: `<span>` with `class` or `id`, `<a>` with `href="#…"`, `<pre>`, all closed in order, and the text, without its tags and with its characters decoded, is the code. Failing tests first: `<script>`, `onclick`, an `<a href="javascript:…">`, a `<b>`, a missing `</span>`, a text with a letter changed → `None`, which makes the code plain with the problem.
- [ ] A code that has `x-pygments-tokens` in any case of letters is plain and never given to the highlighter, as in MediaWiki. Commit.

### Task 5: the process

**Files:** `highlight/PygmentsProcess.scala` (public, package `…wikitext.html`), resource `highlight/worker.py`; `PygmentsProcessSpec`, `FakeWorker` of its test.

**Produces:**

```scala
final class PygmentsProcess(python: Path, pygments: Option[Path], timeLimit: FiniteDuration)
    extends Highlighter, AutoCloseable:
  /** The version of Pygments, whose colours these are. */
  def version: String
```

- [ ] Each question and answer is a number of bytes in decimal, a line break and the bytes, in UTF-8. The worker is run as `{python} -I -c {worker} {pygments}` with an empty environment (`SystemRoot` alone on Windows); its standard error is dropped.
- [ ] Failing tests with a fake Python, a script that the test writes, held by gates and not by sleeps: a wrong path and a Python without Pygments are an `IllegalArgumentException` of the constructor; an answer over the time limit gives `None`, the process is gone, and the next code is answered by a new one; the same for a crash and an answer of another form; one longer than 50 times the code plus 100 KB gives `None`; a thread that waited its time limit gets `None` and leaves the other's process alone; after `close` each code gives `None` and no process is left.
- [ ] Failing tests with the real one, skipped (`assume`) without a Python 3 with Pygments: a code of each of the 46 languages of the measurement, made up by us, as the judge has it where the version is 2.21.0. CI's build job installs that version, pinned by its hash.
- [ ] Implement; the class's text says that it is no sandbox and that the caller closes it.
- [ ] The 433 codes of the cache once more through `PygmentsProcess` and the whole renderer against the judge: all the same, or each difference with its reason. 100 random pages of enwiki with the tag, the same.
- [ ] `README.md` of `html` with a compiled example, `DECISIONS.md` (colours with Python, no sandbox, tables of patterns perhaps later), the note in the comparison; all tests as in task 3; commit.

Each pull request is reviewed by a fresh reader.
