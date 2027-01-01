# One interface for the renderer's extensions: a short design

Approved by the owner on 2026-12-31. Changed on 2026-12-31 after two reviews by another session.

## Why

`wikitext-html` supports the tags of ten extensions of MediaWiki, and each new one changes the same files:

| Pull request | lines added in `PageTags` | in `FirstSteps` | in `PageRun` | in `HtmlRenderer` |
|---|---|---|---|---|
| maps (#204) | 61 | 21 | 34 | 19 |
| image maps and timelines (#222, with page sizes) | 50 | 24 | | 1 |
| poems (#238) | 44 | 8 | | |
| formulas (#246) | 14 | 2 | 19 | 9 |

`PageTags` has 521 lines, the most of the module. One extension stands there in up to six places: its name, its case in `read`, its method, its print, its part of the page's state, and the type `Made`. `FirstSteps` has two more. A place that is forgotten is not always an error of the compiler: a tag whose name is missing among those read (`Always`) is told as not supported (`NoTag`) though its HTML stands in the page. Branches of two extensions meet in the same lines.

The owner asked on 2026-12-31 whether extensions should be modules of their own as their number and the libraries' size grow. This is the first half of the answer; the second is under [Modules](#modules).

## Goals

- In `wikitext-html` a new tag is one class and one line in a list. `PageTags`, `FirstSteps` and `PageRun` do not change. In `wikitext-expand` it still names its messages in two lists (`ExpansionSite.MessageKeys`, `Run.OfTags`), and maybe a new problem or a question to `PageSource`.
- What an extension must decide has no silent default that may be wrong.
- The HTML and the problems stay as they are, byte for byte, and so do the questions to `PageSource` and their order. Only the order of the timelines within their one question may differ: today a footnote of a named group changes it, and the answer is a `Map`.

Not goals: extensions written by the library's users (the interface stays private, and can be opened later without breaking anything); new tags; a change of what `PageRules` or `HtmlRenderer` take; parser functions, which have their own table in `wikitext-expand`; a small `PageTags`: about 100 of its 521 lines move, and most of what stays is footnotes, which could get a class of their own in a step apart.

## Approaches

1. *An object for each page that an extension makes, with both halves of the work* (recommended). It reads the tags while the page is expanded, and what it makes knows how to write itself once the page is read. What both halves need lives in one place, and no value has to be cast back to its type.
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
  /** Reads `tag` at the moment at which MediaWiki runs the extension. */
  def read(tag: Tag, place: TagPlace): ReadTag
  /** Asks at once for what the things that it has made and that are still there need. */
  def ask(): Unit

/** What stands for a tag, and by what it is told apart from another. */
case class ReadTag(parts: Vector[Part], print: Print)

enum Print:
  case Source                              // two that are written the same show the same
  case SourceAnd(more: () => String)       // a map: also the id of its data
  case Shown(html: String, inside: Passage) // a poem: its text depends on the template's arguments
  case Never

/** What an extension has made, beside texts. */
trait OwnMade:
  /** The files it shows, which are asked for with the page's. */
  def files(steps: StepsOfPage): Vector[FileAsked]
  def html(steps: StepsOfPage): MadeHtml   // the HTML and its problems
```

- **No default** stands in the interface: whoever writes an extension has to answer each question, if only with "nothing".
- **State is undone by the page, not by the extension.** `PageOfTags` hands out a cell for what an extension remembers, such as the counters of maps or the timelines to ask for, and sets it back itself when a call is given up. So it cannot be forgotten.
- **Nothing is cast.** An extension keeps what it has made in its own cell, so `ask` finds its own things there, and the print is given where the tag is read.
- **Where things come from.** `Extensions.of(site, rules, source)` makes the list once for a renderer: timelines need `PageSource` and the places of files, maps their rules. `PageOfTags` has what belongs to one page: its title, revision and language, beside what today's methods of `PageTags` share: `TagPage`, the titles, the filter of attributes, a text of the tag expanded (`made`, `inPlace`) and a message read apart from the page.
- **`PageOfTags` expands, asks for messages, tells problems and counts only while the page is expanded.** Afterwards limits and problems would no longer be counted at the right call, so it then refuses with an error of its own. What `ask`, `files` and `html` need of it is read beforehand, as an image map reads its message for a missing picture today. The plain facts (site, rules, source, title, revision, language) stay usable.
- `StepsOfPage` is what `FirstSteps` gives now: the HTML of a text made before, pictures, links and the address of a file.
- **What is known only when the page is whole** is a service of the renderer, not a hook: an extension puts a place into its HTML and says what fills it. Formulas and the ids of maps need it. Whoever fills a place can get the whole HTML of a `Passage` from it (what `PageRun` gives `mapIds` as `finish`), since the id of a map is made of its titles as whole HTML and of the ids of the maps read before it. So this comes with the maps in step 2. The ids go in before the formulas, as today; whether one class can do both is seen in step 3, by the same bytes.
- **The renderer does for every extension** what an author could forget: `orWritten`, by which a tag with too much text stays as it is written, with the print `Source`, and `holders.takeNotListed()`, the problems of special pages behind pictures. For the extensions that do not take these today nothing changes: a text already takes its own after each picture.
- **A tag of an extension never makes its template expanded anew at each call** (the `Boolean` of `TagsOfPage.read`, MediaWiki's `setVolatile`). That is so for all five that move; only `<ref>`, which stays, needs it.
- `Made` becomes `Passage | Gallery | OwnMade`.

Two extensions with one name, or one with the name of a tag that the renderer reads itself (`ref`, `references`, `gallery`, `templatestyles`, `indicator`, `nowiki`, `pre`), are an error when the renderer is made.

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

Splitting later stays possible. With the interface the reading of `<math>` is one class; its messages stay in `wikitext-expand`, which costs little. The only thing in the public API that names `wikitext-math` is `PageRules.formulas`. A type of the renderer's own there would make a split easier, but `wikitext-html` is to be experimental in the first release, so the field may change when there is a reason.

An extension gets a module of its own when it needs a library of somebody else, or adds more than about 1 MB. Colours of code (`<syntaxhighlight>`) would be the first candidate.

## Steps

1. The interface, with poems and timelines on it. A made-up extension in the specs shows that a tag needs no other file, that its state is set back when a call is given up, and that `PageOfTags` refuses once the page is expanded.
2. Image maps and maps, with the service for what is known only when the page is whole.
3. Formulas; then `CLAUDE.md`'s "A new tag" and `DECISIONS.md`.

Each is a pull request that changes no HTML: `PassSpec`, `SavedHtmlSpec`, `ParserTestsSpec` and `HtmlCheck` stay green with no saved answer changed, and the real pages of [the HTML's measurements](../../research/2026-12-28-wikitext-html.md) give the same bytes and problems before and after. The time of a page is measured on the same pages.

It starts when the chemistry of formulas has landed, since that changes the same files.

## Left to the builder

The names and the exact shape of `StepsOfPage`.

## For the owner

- Is approach 1 right?
- Do formulas stay in the renderer for now, as recommended?
