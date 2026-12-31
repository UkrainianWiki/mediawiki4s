# One Interface for the Renderer's Extensions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** in `wikitext-html` a new tag of an extension is one class and one line in a list, and no page's HTML changes.

**Architecture:** an extension makes one object for each page. It reads its tags while the page is expanded, through `PageOfTags`, which keeps and undoes its state; what it makes (`OwnMade`) writes itself afterwards through `PageWriting`. `PageTags` and `FirstSteps` know only these types. Poems, timelines, image maps, maps and formulas move, in this order.

**Tech Stack:** Scala 3, ScalaTest. No new library, no new artifact.

**Spec:** [the design](../specs/2026-12-31-wikitext-extension-interface-design.md).

**When:** after the branch `wikitext-chemistry` is on `main`, since it changes `FormulaTags`. Three pull requests: tasks 1 to 3; tasks 4 and 5; tasks 6 and 7. Each starts from `main` after the one before is merged, and each merge needs the owner's word.

## Global Constraints

- The HTML and the problems of every page stay the same, byte for byte, and so do the questions to `PageSource` and their order. Only the order of the timelines within their one question may differ. **No saved answer of a test is changed.**
- Everything new is `private[html]`. `PageRules`, `HtmlRenderer` and `Rendered` keep their public signatures: `sbt compatCheck` lists no change.
- No member of `TagExtension`, `TagsOnPage` or `OwnMade` has a default.
- `<ref>`, `<references>`, `<gallery>`, `<templatestyles>` and `<indicator>` stay in `PageTags`.
- Texts of real pages stay in `~/.cache/mediawiki4s/perf/`, never in the repository. Fixtures are made up.
- Warnings are fatal; `wikitext/CLAUDE.md` and `wikitext/html/CLAUDE.md` are read first.

`{H}` stands for `wikitext/html/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/html`, `{S}` for the same folder of `src/test`.

## Facts found

| What | How it is |
|---|---|
| the name `StepsOfPage` | the chemistry branch has a class of this name in `wikitext-math`, so the design's `StepsOfPage` is called `PageWriting` here |
| the end of the expansion | `PageTags.ended()` still reads tags: `numbered()` expands the footnotes of named groups that waited. So `PageOfTags` closes at the **end** of `ended()` |
| the steps that formulas count for a page | the chemistry branch counts them in `FormulaTags`, and a call that is given up does not set them back. They stay so: they go in no cell |
| what `Formulas` holds | the same: a formula of a call that is given up stays in its list, and no place shows it |
| the prints | kept by `ByIdentity`, which `undo` cuts; this stays in `PageTags` |
| `holders.takeNotListed()` | a text takes its own after each picture (`InternalLinks`), so nothing is left over when the next `OwnMade` is written |
| ids of maps | `PageRun` puts them in after `repairedApart` and before `TemplateStyles.withoutRepeated` and the formulas |

## Review Focus

- **A tag in a call that is given up**: its state, its parts and its things to ask for are gone, and the next tag counts on from before. Tasks 2, 3 and 5.
- **An extension's tag inside a footnote of a named group**, which is expanded only in `ended()`: it is read, asked for and shown as before. Task 3.
- **An extension's tag inside another's**: a map in the title of a map, an image map in a poem, a formula in the words of a map. Tasks 4 to 6.
- **Two footnotes with one name whose texts differ only in what an extension shows**: a poem with another argument, a map with another number, a formula written twice. Tasks 2, 5 and 6.
- **A tag with too much text**, in a call and outside one: left as it is written, with its problem, for each extension. Tasks 2 to 6.

---

### Task 1: What the pages give today

Nothing of this task is committed.

**Files:**
- Create: `~/.cache/mediawiki4s/perf/{date}-extension-interface/` with a `README.md`, `keep.sh {name} {checkout}`, `run.sh {name} dump|time`, `cmp.py`, on the pattern of `2026-12-29-slow-pages` there

**Interfaces:**
- Produces: `run.sh {name} dump` writes for each page one line: its id, a SHA-256 of the HTML, of the indicators and of the sections, its problems, and each question to `PageSource` in order (a `PageSource` that notes them); `cmp.py {a} {b}` prints the pages that differ and exits 1 when one does

- [ ] **Step 1: the pages.** The 60 pages of `2026-12-29-slow-pages/in`; 3,000 random pages with a fixed seed of each kind that `RandomPages` makes (`pages`, `footnotes`, `pictures`, `galleries`, `styles`, `maps`, `indicators`, `imageMaps`, `poems`); and saved pages with each of the five tags, at least 20 of each (count them first; where fewer are kept, say so in the README and rely on the specs' own cases).
- [ ] **Step 2: the kinds that are missing.** `RandomPages` makes neither timelines nor formulas: add `timelines(seed, count)` and `formulas(seed, count)` as `poems` is made, each with its tag in a template, in `#tag`, in a footnote and in the other extensions' tags, and use them in `HostileHtmlSpec` as the others are. This one change goes into the first pull request, and the baseline is made with it. A `run.sh dump` takes about a minute: split the kinds over processes, no more at once than half of the processor's threads.
- [ ] **Step 3: the baseline.** `keep.sh before {checkout of main}`, `run.sh before dump` twice: `cmp.py` finds no difference. Then `run.sh before time`, three rounds.

### Task 2: The interface, with poems

**Files:**
- Create: `{H}/tags/TagExtension.scala`, `{H}/tags/PageOfTags.scala`, `{H}/tags/PageWriting.scala`, `{H}/tags/Extensions.scala`, `{H}/tags/Poems.scala`
- Modify: `{H}/PageTags.scala`, `{H}/FirstSteps.scala`, `{H}/HtmlRenderer.scala`, `{H}/Poem.scala`
- Test: `{S}/tags/ExtensionsSpec.scala`

**Interfaces:**
- Produces, all `private[html]` in `wikitext.html.tags`:

```scala
trait TagExtension:
  def names: Set[String]                       // in lower case
  def onPage(page: PageOfTags): TagsOnPage

trait TagsOnPage:
  def read(tag: Tag, place: TagPlace): ReadTag
  def ask(): Unit

final case class ReadTag(parts: Vector[Part], print: Print)

enum Print:
  case Source
  case SourceAnd(more: () => String)
  case Shown(html: String, inside: Passage)
  case Never

trait OwnMade:
  def files(writing: PageWriting): Vector[FileName]
  def html(writing: PageWriting): MadeHtml

final case class MadeHtml(html: String, problems: Vector[Problem.Kind])

final case class PageFacts(title: PageTitle, revision: Option[RevisionId], language: String)

final class PageOfTags(…):
  val facts: PageFacts
  def cell[A](first: A): Cell[A]               // Cell has `value` and `set(value: A): Unit`
  def text(tag: Tag, text: String): Passage                      // today's made(TagText.of(tag, text))
  def message(tag: Tag, text: String): Passage                   // the same, isOfPage = false
  def inPlace(tag: Tag, place: TagPlace, text: String): Passage
  def keep(made: OwnMade): Part
  // and TagPage's message(key, values*), ofSite, tell, holdBeside, item, aside, unmarked, source(tag)

final class PageWriting(…):
  def html(of: Passage): String                // of one that was made before

object Extensions:
  def of(site: ExpansionSite, rules: PageRules, source: PageSource): Vector[TagExtension]
  def checked(all: Vector[TagExtension]): Vector[TagExtension]   // IllegalArgumentException for a name twice
```

- `Made` is `Passage | Gallery | ImageMap | Timeline | PageMap | OwnMade` after this task; each later task takes one away.
- After `PageTags.ended()` every method of `PageOfTags` that reaches `TagPage` throws `IllegalStateException("the page is expanded already")`; `facts` and the values of cells stay readable.

- [ ] **Step 1: write `ExtensionsSpec`**, over a renderer with a made-up extension (`HtmlRenderer`'s list is given by a constructor or method that is `private[html]`). Its tag `<counted>` shows how many were read so far and a text of its own:
  - `it should "be read, written and counted"`: two tags give `1` and `2`, and no other class than the made-up one knows the tag;
  - `"What it remembers" should "be set back when a call is given up"`: `{{G}}` with `<counted/>{{NUMBEROFARTICLES}}`, as `MapsSpec` has it, then `<counted/>` gives `1`;
  - `"A tag with too much text" should "stay as it is written"`, with its problem, outside a call;
  - `"Two footnotes of one name" should "be told apart by the print"`: one case for each `Print` but `Never` with the same text (no `cite-error`) and with another (`cite-error`); `Never` gives `cite-error` always;
  - `"The page's tools" should "refuse once the page is expanded"`: an `OwnMade` whose `html` calls `text` throws `IllegalStateException`;
  - `"A name" should "belong to one extension"`: two extensions with `counted`, and one with each of `ref`, `references`, `gallery`, `templatestyles`, `indicator`, `nowiki`, `pre`, are an `IllegalArgumentException`;
  - `"A special page behind a picture" should "be told of the tag that shows it"`, though the extension does nothing for it.
- [ ] **Step 2: see it fail:** `sbt "wikitextHtml/testOnly *ExtensionsSpec"`. Expected: the types are not found.
- [ ] **Step 3: write the interface.** `PageTags.read` asks the list after its own cases, puts `orWritten` around it (with `Print.Source` for what is left as it is written) and returns `false`; `undo` sets the cells back; `printOf` goes by the kept `Print`; `isRead` is its own names and those of the list. `FirstSteps.askForFiles` adds `files(writing)` and calls `ask()` of each; `passages` puts `html(writing)` in, with `holders.takeNotListed()` after its problems.
- [ ] **Step 4: move poems** to `Poems`, with `Print.Shown(poem.html(""), poem.inside)`. The case, the method and `printOfPoem` go from `PageTags`, the two cases from `FirstSteps`.
- [ ] **Step 5: see all pass:** `sbt wikitextHtml/test`, with no file of `src/test/resources` changed (`git status`).
- [ ] **Step 6: commit** `refactor: one interface for the renderer's extensions, with poems`.

### Task 3: Timelines

**Files:**
- Modify: `{H}/Timelines.scala` (its extension beside it, or `{H}/tags/`), `{H}/PageTags.scala`, `{H}/FirstSteps.scala`, `{H}/tags/Extensions.scala`
- Test: `{S}/TimelinesSpec.scala`

**Interfaces:**
- Consumes: task 2
- Produces: nothing for later tasks. The timelines still to ask for are in a cell; `ask()` asks for them in one question.

- [ ] **Step 1: write the tests**, which hold today too, and see them pass before the move: with a `PageSource` that notes its questions, a page with three timelines, one of them in a footnote of a named group and one in a call that is given up, asks **once**, for the two that are shown; both are shown.
- [ ] **Step 2: move them.** `FirstSteps` loses `timelines` and its `ask`. `Print.Source`.
- [ ] **Step 3: check:** `sbt wikitextHtml/test wikitextApi/test wikitextServer/test`; `keep.sh one`, `run.sh one dump`, `cmp.py before one`: no difference but the order of timelines within a question, which `cmp.py` sorts and counts; `run.sh one time` against `before`, versions in turn.
- [ ] **Step 4: commit** `refactor: timelines by the interface of extensions`; `sbt "scalafixAll --check" scalafmtCheckAll compatCheck`; one review of the branch; the pull request, with the comparison and the times in it.

### Task 4: Image maps

**Files:**
- Modify: `{H}/files/{ImageMap,ImageMapHtml}.scala`, `{H}/PageTags.scala`, `{H}/FirstSteps.scala`, `{H}/tags/{PageWriting,Extensions}.scala`
- Test: `{S}/files/ImageMapsSpec.scala`

**Interfaces:**
- Consumes: task 2
- Produces: `PageWriting` has what `ImageMapHtml` takes today: `pictures`, `titles`, `links`, `holders`, `web`, `unmarked`. Its members are what an extension may use of the steps, so no more goes in than this.

- [ ] **Step 1: write the tests** and see them pass before the move: an image map in a `<poem>`; one whose file is unknown and whose picture leads to a special page that the wiki does not have, which gives both problems in today's order (`NoFile` first).
- [ ] **Step 2: move them.** The message for a missing picture is read in `read`, as now. `files` is `ImageMapHtml.filesOf`, `Print.Source`.
- [ ] **Step 3:** `sbt wikitextHtml/test`; **commit** `refactor: image maps by the interface of extensions`.

### Task 5: Maps, and what is known only when the page is whole

**Files:**
- Create: `{H}/tags/WhenWhole.scala`
- Modify: `{H}/maps/{MapTags,MapIds,MapHtml}.scala`, `{H}/PageTags.scala`, `{H}/FirstSteps.scala`, `{H}/PageRun.scala`, `{H}/tags/{PageWriting,Extensions}.scala`
- Test: `{S}/maps/MapsSpec.scala`, `{S}/tags/WhenWholeSpec.scala`

**Interfaces:**
- Consumes: tasks 2 and 4
- Produces:

```scala
/** Places in the HTML of one page that are filled when it is whole. */
final class WhenWhole:
  /** What stands there until then, `length` characters. `fill` gives what comes there; it can ask for
    * the whole HTML of a text, in which the places made before this one are filled. */
  def place(length: Int, fill: (Passage => String) => String): String
  /** `html` with its places filled. */
  def filled(finish: String => String): String => String
```

  `PageWriting.whenWhole: WhenWhole`; `PageRun` calls `filled` where it calls `steps.mapIds` today, with the same `finish`.

- [ ] **Step 1: write `WhenWholeSpec`:** a place is as long as was asked for; one whose text has another place gets it filled; a text of a page that looks like a place stays; places are filled in the order in which they were made. **And in `MapsSpec`**, seen to pass before the move: two maps with one map in the title of the other; a map with a formula in its title; two footnotes of one name with `marker("-number")` (`cite-error`) and with the same plain marker (none).
- [ ] **Step 2: see `WhenWholeSpec` fail, write it, see it pass.** `MapIds` keeps what is a map's own (`Beginning`, `isPlace`, the id from `withTitles`), the marks go to `WhenWhole`.
- [ ] **Step 3: move maps.** The counters are in a cell. Without `MapRules` the extension is not in the list, so its tags are not supported, as now. `Print.SourceAnd(() => the ids of its data)`; for a map with errors nothing is added. Title, revision and language come from `PageFacts`. `PageTags.State` loses `counters`, `PageTags` its parameters `mapRules` and `language`.
- [ ] **Step 4: check** as in task 3, step 3 (`cmp.py before two`); **commit** `refactor: maps by the interface of extensions`; review; the pull request.

### Task 6: Formulas

**Files:**
- Modify: `{H}/math/{FormulaTags,Formulas}.scala`, `{H}/PageTags.scala`, `{H}/PageRun.scala`, `{H}/FirstSteps.scala`, `{H}/tags/{PageOfTags,Extensions}.scala`
- Test: `{S}/math/FormulasInPagesSpec.scala`

**Interfaces:**
- Consumes: tasks 2 and 5
- Produces: `PageOfTags.formulas: Formulas`, the service that holds a formula's HTML until the page is whole. `{H}/math/FormulaTags.scala` and `PageRules.scala` are the only files of the module that import `wikitext.math`.

- [ ] **Step 1: write the tests** and see them pass before the move: a formula in the words of a map and in a poem; two footnotes of one name with the same formula (no `cite-error`) and with two (`cite-error`); a formula in a call that is given up and then the same one in the page.
- [ ] **Step 2: move them.** `Print.Source` for all of `FormulaTags.Names`.
- [ ] **Step 3: can `WhenWhole` hold formulas too?** Try it only if `Formulas` gets shorter by it. A formula goes by where its place stands (text, words, nowhere) and has a limit of its own, which places of maps have not. If not, both stay, and `DECISIONS.md` says why in one line.
- [ ] **Step 4:** `sbt wikitextHtml/test`; **commit** `refactor: formulas by the interface of extensions`.

### Task 7: Documents and the last check

**Files:**
- Modify: `wikitext/html/{CLAUDE,DECISIONS}.md`

- [ ] **Step 1: `CLAUDE.md`.** "A new tag" becomes: a class of `TagExtension`, its line in `Extensions.of`, its messages in `ExpansionSite.MessageKeys` and `Run.OfTags`, then the list of supported tags there and in the README, `DECISIONS.md`, a file of cases. And: `PageOfTags` works only while the page is expanded; what `html` needs is read before. The steps 1 and 2 name the new types. The sizes that `DocumentsSpec` sets hold.
- [ ] **Step 2: `DECISIONS.md`:** the interface is private; when an extension gets a module of its own (a library of somebody else, or more than about 1 MB); which tags stay in `PageTags` and why.
- [ ] **Step 3: the last check:** `sbt wikitextHtml/test wikitextApi/test wikitextServer/test examples/test compatCheck "scalafixAll --check" scalafmtCheckAll`; `cmp.py before three`; the times of `three` against `before`. No case for one of the five extensions is left in `PageTags` or `FirstSteps`: `grep -nE "Poem|Timeline|ImageMap|MapTags|PageMap|FormulaTags" {H}/PageTags.scala {H}/FirstSteps.scala` finds nothing.
- [ ] **Step 4: commit** `docs: how a tag of an extension is added`; review; the pull request.
