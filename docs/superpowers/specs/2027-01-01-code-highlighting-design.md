# `<syntaxhighlight>`: design

The tag that shows code. It is on few articles: 0.6% of the English Wikipedia's pages, under 0.1% of the Ukrainian one's. The comparison tells 34% for the Japanese Wiktionary and 85% for the Arabic Wikipedia (`<source>`), but **hardly any page there shows the tag**, as step 1 found:

| Dumps of 2026-12-01, content pages without redirects | Japanese Wiktionary | Arabic Wikipedia |
|---|---|---|
| Pages | 514,585 | 1,341,135 |
| With the tag in their own text | 0 | 482 (0.04%) |
| Random pages whose expanded text has it | 0 of 2,000 (95%: at most 0.2%) | 0 of 200 (95%: at most 1.9%) |
| Of these not expanded at all, or with a call left as written, which may hide one | 0, 3 | 0, 2 |
| In the wiki's own category of pages with `<source>`, of any namespace, on 2027-01-01 | 3 | 126 |

The shares come from two modules: `Module:debug`, which 62 of the first 200 pages of the Japanese Wiktionary take, has a helper that writes the tag, and `Module:Wikidata2`, which 173 of the 200 of the Arabic Wikipedia take, writes it for an option for finding faults. (Expanded by our modules at 72a89d172, with the templates of the dumps and the items of Wikidata of 2027-01-01; of four made-up pages with the tag, two of them by modules, the count finds all.)

## What MediaWiki does

The extension SyntaxHighlight_GeSHi gives the code to [Pygments](https://pygments.org/), a Python program of whose languages it knows some 900 names, and puts its HTML into a `<div class="mw-highlight mw-highlight-lang-… mw-content-ltr" dir="ltr">`. **Without a language, with an unknown one, or with more than 100 KB, it writes plain `<pre>`**, and a category for the error, but no message.

In a sample of the English Wikipedia (2,217 tags with a language, parts 1 and 10 of its dump) the languages spread widely: C 10%, C++ 8%, Java 6%, assembler, wikitext and Prolog under 5% each, and no other more.

## Approaches

1. **The frame exactly, the colours by a port that the caller may fill** (recommended).
   - The renderer does all that is MediaWiki's own: the attributes (`lang`, `line`, `start`, `highlight`, `inline`, `class`, `style`, `copy`), the frame and the plain form (its tracking categories are not told, as no others are).
   - `PageRules` gets `highlighter: Option[Highlighter]`, which gives Pygments' HTML for a code, a language and the options. Without one a code with a known language is shown plain, with a problem that says so. All the text is there; only colours are missing.
   - **`PygmentsProcess` fills it with the real Pygments**, in a Python that the computer has. It is off until the caller makes one. All languages, exactly MediaWiki's colours, and no library.
2. *Pygments' tables exported, and run by a small engine in Scala.* Of its 602 languages 413 are only tables of patterns, and 40 more are tables with a small filter in Python. They had 58% and 26% of the 433 codes below, which is the most that this can reach: Python's patterns and Java's differ in places, and nothing is tried yet. About 1–2 MB. **Perhaps later,** if somebody needs colours without Python; it would fill the same port.
3. *Another library for the JVM.* Its classes of words would be others than Pygments', so MediaWiki's styles would not fit.

### Ways to the real Pygments, measured

433 codes in 46 languages from the English Wikipedia (2027-01-01, OpenJDK 21), against Pygments 2.21.0 on CPython 3.12, the version in MediaWiki 1.47.1:

| | The same bytes | The first code | All 433, at first and later | Adds |
|---|---|---|---|---|
| **A Python process that stays** | **433** | 1.3 s | 8.2 s, 1.5–1.9 s | nothing; 28 MB of memory |
| Pygments 2.21.0 on [GraalPy](https://www.graalvm.org/python/) 25.6.5.1 | 433 | 6.4 s | 6.5 s, 1.6 s | 168 MB of jars, up to 0.9 GB of memory |
| Pygments 2.5.2 on Jython 2.7.5 | 80 | 2.4 s | 3.5 s, 0.7 s | 53 MB of jars |
| Python alone | the judge | 0.1 s | 0.8 s | – |

(The process was measured while another build ran, so its times are rather too high.)

- **GraalPy** is a whole Python, far too much for this.
- **Jython** is Python 2, for which Pygments 2.5.2 is the last version, so most codes differ. It is the way of [Pygments' own page on Java](https://pygments.org/docs/java/) and of [pepmint](https://github.com/sangupta/pepmint).
- **[ScalaPy](https://github.com/scalapy/scalapy) and [Jep](https://github.com/ninia/jep)** need an installed Python too, and run it in our own process: what crashes there ends the whole program, and a code that takes too long is hard to stop. They are good for many small calls, and this is one call with a text in and a text out. ScalaPy's last numbered release is of November 2022. Neither was tried.

### The process

```scala
/** Pygments in a Python of this computer; `pygments` is its folder or file, or else the installed one. */
final class PygmentsProcess(python: Path, pygments: Option[Path], timeLimit: FiniteDuration)
    extends Highlighter, AutoCloseable
```

- It stands in `wikitext-html`, as it needs only the JDK. We ship no Pygments: the caller has one installed or names the file that MediaWiki ships. Its version decides the colours, so the class tells it (`version`).
- It starts at the first code, without a shell and with an empty environment, by `python -I` and a script of ours of some 20 lines. Code and options go in with their lengths before them, and so does the HTML come back: the module has no library for JSON.
- One code at a time; other threads wait, and their waiting counts into their time limit.
- **A code over the time limit** ends the process, is shown plain with a problem, and the next code starts a new one. So do a crash and an answer of another form or too long.
- A Python that is missing, or has no Pygments, is told once by the constructor and not at each code.
- It is no sandbox: Pygments runs with the rights of the program. It gets the code as data and never runs it.

```scala
trait Highlighter:
  /** Pygments' HTML for `code`, `None` when it cannot tell. */
  def html(code: String, language: String, options: HighlightOptions): Option[String]
```

- **Which languages there are** is a table made by a script from the extension's own list (`SyntaxHighlight.lexers.php`) and its old names (`SyntaxHighlightGeSHiCompat`).
- **What a highlighter gives is not trusted:** only `<span>`, `<a>` and `<pre>` with the attributes that Pygments writes; anything else makes the code plain.
- `{{#tag:syntaxhighlight|<nowiki>…</nowiki>}}` keeps the text in the `<nowiki>`, which is a known gap today.
- The styles are the module `ext.pygments`, which the API names in `modulestyles`; we ship none.

## How it is checked

- The image has the extension with Pygments and Python, so the judge gives the coloured HTML too: cases for each attribute, plain and coloured. The specs' highlighter plays the judge's own answers back.
- Every attribute with a wrong value; a code that holds `</pre>` or a mark of ours; a highlighter that gives a `<script>`, nothing or an error; a code that takes too long.
- 100 pages of the English Wikipedia with the tag, drawn at random.

## Steps, each a pull request

1. How much the tag is really shown, on 200 pages of each of the two wikis with the high shares; then the frame, the plain form and the table of languages.
2. ~~The port and `PygmentsProcess`~~ The port and the engine for Chroma's tables, see below.

In the comparison `highlighted code` counts as what the library does by itself, plain, and its note tells that colours are missing.

## Colours by Chroma's tables (added 2027-01-01)

[Chroma](https://github.com/alecthomas/chroma) is a highlighter in Go whose tables were made from those of Pygments and have its names of classes, so MediaWiki's own style sheet fits. It and [Rouge](https://github.com/rouge-ruby/rouge) (Ruby) were given the 433 codes above, and each character that is no blank was compared with Pygments 2.21.0:

| | Chroma 3.1.1 | Rouge 5.1.0 |
|---|---|---|
| Codes in a language that it lacks | 58 (35 Eiffel, 10 COBOL) | 77 |
| Characters of the others with the same class | 95.4% | 80.7% |
| with the same look by MediaWiki's styles | 97.1% | 92.6% |
| Codes that look the same throughout | 298 | 183 |

Chroma's tables are 320 XML files (436 KB packed, MIT licence), which a small engine in Scala can run: no Python, no second process, nothing to install. **The engine is not tried yet:** Chroma's patterns are for another library than Java's, and a few languages have parts in Go. Its step begins with a trial on these codes and ends there if it falls well below Chroma itself.

This takes the place of `PygmentsProcess` in step 2. The port `Highlighter` stays, so a caller can still fill it with the real Pygments for the exact colours.

## Decided by the owner (2027-01-01)

- Although hardly a page of the two wikis shows the tag, the plain form is built now.
- The colours come after the work on Wikisource, by Chroma's tables and not by a Python process. They get a plan of their own. No GraalPy.
- Whether Chroma's licence file, which names its author, may come into the repository is asked with that plan.
