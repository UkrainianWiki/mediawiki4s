# One interface for the renderer's extensions: a short design

Waits for the owner's approval.

## Why

`wikitext-html` supports the tags of ten extensions of MediaWiki, and each new one changes the same files:

| Pull request | lines added in `PageTags` | in `FirstSteps` | in `PageRun` | in `HtmlRenderer` |
|---|---|---|---|---|
| maps (#204) | 61 | 21 | 34 | 19 |
| image maps and timelines (#222, with page sizes) | 50 | 24 | | 1 |
| poems (#238) | 44 | 8 | | |
| formulas (#246) | 14 | 2 | 19 | 9 |

`PageTags` has 521 lines, the most of the module. One extension stands there in up to six places: its name, its case in `read`, its method, its print, its part of the page's state, and the type `Made`. `FirstSteps` has two more. A place that is forgotten is not always an error of the compiler: without its name in `BySource` two footnotes that differ may pass as the same. Branches of two extensions meet in the same lines.

The owner asked on 2026-12-31 whether extensions should be modules of their own as their number and the libraries' size grow. This is the first half of the answer; the second is under [Modules](#modules).

## Goals

- A new tag is one class and one line in a list. `PageTags`, `FirstSteps` and `PageRun` do not change.
- What an extension must decide has no silent default that may be wrong.
- The HTML, the problems and the order of the questions to `PageSource` stay as they are, byte for byte.

Not goals: extensions written by the library's users (the interface stays private, and can be opened later without breaking anything); new tags; a change of what `PageRules` or `HtmlRenderer` take; parser functions, which have their own table in `wikitext-expand`.

## Approaches

1. *An object for each page that an extension makes, with both halves of the work* (recommended). It reads the tags while the page is expanded, and what it makes knows how to write itself once the page is read. State that both halves need, such as the ids of maps, lives in one place, and no value has to be cast back to its type.
2. *Two interfaces, a reader and a writer.* Nearer to today's two files, but the writer gets things of any extension and has to find its own among them by a cast or a match.
3. *Only split the files:* a file for each extension, with the matches as they are. Cheap, and the compiler still checks every match, but each new tag changes the shared files as before.

## The interface

The names are proposals; all of it is `private[html]`.

```scala
/** An extension, the same for all pages of a renderer. */
trait TagExtension:
  /** The tags it reads, in lower case. */
  def names: Set[String]
  def onPage(page: PageOfTags): TagsOnPage

/** What it does on one page. */
trait TagsOnPage:
  /** What stands for `tag`, read at the moment at which MediaWiki runs the extension. */
  def read(tag: Tag, place: TagPlace): Vector[Part]
  /** By what two of its tags are told apart. */
  def print(tag: Tag, shown: Vector[Part]): Print
  /** Gives what forgets all that is read after this moment. */
  def undo(): () => Unit = Nothing
  /** Asks at once for what the things that it has made need. */
  def ask(made: Vector[OwnMade]): Unit = ()
  /** What is changed in the HTML when it is whole. */
  def atEnd(finish: String => String): String => String = identity

/** What an extension has made, beside texts. */
trait OwnMade:
  /** The files it shows, which are asked for with the page's. */
  def files(steps: StepsOfPage): Vector[FileAsked]
  def html(steps: StepsOfPage): MadeHtml   // the HTML and its problems
```

- `PageOfTags` is what today's methods of `PageTags` share: `TagPage`, the titles, the filter of attributes, a text of the tag expanded (`made`, `inPlace`), a message read apart from the page, and keeping an `OwnMade`.
- `StepsOfPage` is what `FirstSteps` gives them now: the HTML of a text made before, pictures, links and the address of a file.
- `Print` has three cases: by the source, by what it shows, or never the same. `print` and `files` have no default: whoever writes an extension has to answer.
- `Made` becomes `Passage | Gallery | OwnMade`.
- `orWritten`, by which a tag with too much text stays as it is written, is around every extension, so none can forget it.
- The state of a page is undone as a whole: `PageTags.undo` calls that of each extension.

`Extensions.of(rules)` is the one list. Two extensions with one name are an error when the renderer is made.

## What moves

| Moves | Stays, and why |
|---|---|
| poems, timelines, image maps, maps, formulas | footnotes: their numbers, lists and errors go through the whole page and its end |
| | galleries: a part of pictures, which are the parser's own |
| | styles of templates: they are filtered and written once a page |
| | indicators: MediaWiki's parser has them itself |

That a formula is put into the page only when it is whole stays in the renderer (`Formulas`), as a service of `PageOfTags`: it knows nothing of TeX, and another extension may need it.

## Modules

**Recommended: no new artifact now.** In a recent build, zipped as in a jar:

| | KB |
|---|---|
| `wikitext-math` | 728 |
| maps, inside `wikitext-html` | 160 |
| all that the renderer needs of the wikitext modules: `wikitext`, `-expand`, `-math`, `-html` | 5,571 |

Without formulas a program would be 13% smaller, and no extension brings a library of somebody else, which would be the better reason. The price is an artifact more, and pages whose formulas are missing until somebody finds the dependency.

Splitting later stays possible. With the interface the reading of `<math>` is one class, and the only thing in the public API that names `wikitext-math` is `PageRules.formulas`. `wikitext-html` is to be experimental in the first release, so that field may still change then.

An extension gets a module of its own when it needs a library of somebody else, or adds more than about 1 MB. Colours of code (`<syntaxhighlight>`) would be the first candidate.

## Steps

1. The interface, with poems and timelines on it. A made-up extension in the specs shows that a tag needs no other file.
2. Image maps and maps.
3. Formulas; then `CLAUDE.md`'s "A new tag" and `DECISIONS.md`.

Each is a pull request that changes no HTML: `PassSpec`, `SavedHtmlSpec`, `ParserTestsSpec` and `HtmlCheck` stay green with no saved answer changed, and the real pages of [the HTML's measurements](../../research/2026-12-28-wikitext-html.md) give the same bytes and problems before and after. The time of a page is measured on the same pages.

It starts when the chemistry of formulas has landed, since that changes the same files.

## Left to the builder

The names, the exact shape of `StepsOfPage`, and whether `print`'s case "by what it shows" can take over the poem's own way of comparing.

## For the owner

- Is approach 1 right?
- Do formulas stay in the renderer for now, as recommended?
