# One Interface for the Renderer's Extensions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** in `wikitext-html` a new tag of an extension is one class and one line in a list, and no page's HTML changes.

**Architecture:** an extension makes one object for each page. It reads its tags while the page is expanded, through `PageOfTags`, which keeps and undoes its state; what it makes (`OwnMade`) writes itself afterwards through `PageWriting`. `PageTags` and `FirstSteps` know only these types. Poems, timelines, image maps, maps and formulas move, in this order.

**Tech Stack:** Scala 3, ScalaTest. No new library, no new artifact.

**Spec:** [the design](../specs/2026-12-31-wikitext-extension-interface-design.md).

**When:** after two branches are on `main`: `wikitext-chemistry`, since it changes `FormulaTags`, and `wikitext-late-footnote-numbers` (task 0). Three pull requests: tasks 1 to 3; tasks 4 and 5; tasks 6 and 7. After the first of them the owner decides whether the others follow (the checkpoint after task 3). Each starts from `main` after the one before is merged, and each merge needs the owner's word.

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
| the end of the expansion | `PageTags.ended()` still reads tags: `listOf()` expands the texts of the footnotes that have no list, and `numbered()` the numbers of footnotes in groups (the message `cite_reference_link`, not their texts). So `PageOfTags` closes at the **end** of `ended()` |
| a fault that is there today (run) | a footnote of a group **in the text of a footnote without a list** gets its number only after `ended()`, in `FirstSteps.askForFiles`: its problem `MessageNotKnown` is lost, and a tag in that message leaves a raw mark in the page. With a closed `PageOfTags` there would be no page, so it is mended first (task 0) |
| how two footnotes of one name are compared | written with `<ref>`, by their wikitext; only `{{#tag:ref|…|name=a}}` is compared by what its tags show, the print (run) |
| where ids of maps go in | in the page **before** `Tidy` (`linked`), in an indicator after `repairedApart`. Formulas come after `TemplateStyles.withoutRepeated` in both |
| the steps that formulas count for a page | the chemistry branch counts them in `FormulaTags`, and a call that is given up does not set them back. They stay so: they go in no cell |
| what `Formulas` holds | the same: a formula of a call that is given up stays in its list, and no place shows it |
| the prints | kept by `ByIdentity`, which `undo` cuts; this stays in `PageTags` |
| `holders.takeNotListed()` | a text takes its own after each picture (`InternalLinks`), so nothing is left over when the next `OwnMade` is written |

## Review Focus

- **A tag in a call that is given up**: its state, its parts and its things to ask for are gone, and the next tag counts on from before. Tasks 2, 3 and 5.
- **An extension's tag in a footnote without `<references/>`**, which is expanded only in `ended()`: it is read, asked for and shown as before. Task 3.
- **An extension's tag inside another's**: a map in the title of a map, an image map in a poem, a formula in the words of a map. Tasks 4 to 6.
- **Two footnotes with one name whose texts differ only in what an extension shows**: a poem with another argument, a map with another number, a formula written twice. Tasks 2, 5 and 6.
- **A tag with too much text**, in a call and outside one: left as it is written, with its problem, for each extension. Tasks 2 to 6.

---

### Task 0: Wait for the numbers that are made too late

Mended in a pull request of its own, from the branch `wikitext-late-footnote-numbers`; nothing of it is built here.

- [ ] **Step 1: once it is on `main`**, see in `PageTags.ended()` that nothing which `FirstSteps` reads is expanded for the first time after it: neither a text nor a number of a footnote. Only then can `PageOfTags` close there.

### Task 1: What the pages give today

Nothing of this task is committed.

**Files:**
- Create: `~/.cache/mediawiki4s/perf/{date}-extension-interface/` with a `README.md`, `keep.sh {name} {checkout}`, `run.sh {name} dump|time`, `cmp.py`, on the pattern of `2026-12-29-slow-pages` there

**Interfaces:**
- Produces: `run.sh {name} dump` writes for each page one line: its id, a SHA-256 of the HTML, of all else that `Rendered` has (links, categories, files, `used`, switches, indicators and the rest), of its problems with their places, what it throws, and each question to `PageSource` in order (a `PageSource` that notes them); `cmp.py {a} {b}` prints the pages that differ and exits 1 when one does

- [ ] **Step 1: the pages.** Up to 60 expanded articles with each of the tags and 60 without; 3,000 random pages with a fixed seed of each kind that `RandomPages` makes; and pages that mix the kinds, the tags within each other and in footnotes of one name, by `#tag` too; and **aimed pages**: each tag in a call that is given up, twice under one name with the same and with another text, by `<ref>` and by `#tag`, in a footnote without a list, in a group, in a poem, a gallery, a heading and an indicator, and too long (random pages hardly ever have these). The settings go in turn over the pages: with maps and without, groups of maps, each mode of formulas, files in `local` and only elsewhere, little room by `unstripBytes` and by `includeBytes`, a wiki that tells its special pages, a source that knows nothing.
- [ ] **Step 2: the kinds that are missing.** `RandomPages` makes neither timelines nor formulas: add `timelines(seed, count)` and `formulas(seed, count)` as `poems` is made, each with its tag in a template, in `#tag`, in a footnote and in the other extensions' tags, and use them in `HostileHtmlSpec` as the others are. This one change goes into the first pull request, and the baseline is made with it. A `run.sh dump` takes about a minute: split the kinds over processes, no more at once than half of the processor's threads.
- [ ] **Step 3: the baseline**, after task 0 is on `main`. `keep.sh before {checkout of main}`, `run.sh before dump` three times: `cmp.py` finds no difference, so sets and maps are written sorted and nothing is told by its address. Then `mutants.sh`, which plants one mistake at a time: the counters of maps not set back, the print of a map without its ids, that of a poem by its source, a poem that holds its length twice, the special page behind an image map not told, a timeline without `orWritten`. Each must be found; tried on 2026-12-31, each was. Then `run.sh before time`, three rounds.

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
  def apart(tag: Tag, text: String): Passage                     // the same, isOfPage = false
  def inPlace(tag: Tag, place: TagPlace, text: String): Passage  // holds the length of what it made
  def keep(expanded: TagPage.Expanded): Passage                  // for a poem, which holds its length itself
  def keep(made: OwnMade): Part
  // and TagPage's message(key, values*), ofSite, tell, holdBeside, item, aside, unmarked, source(tag)

final class PageWriting(…):
  def html(parts: Vector[Part]): String        // of what was made before

object Extensions:
  def of(site: ExpansionSite, rules: PageRules, source: PageSource): Vector[TagExtension]
  def checked(all: Vector[TagExtension]): Vector[TagExtension]   // IllegalArgumentException for a name twice
```

- `Made` is `Passage | Gallery | ImageMap | Timeline | PageMap | OwnMade` after this task; each later task takes one away.
- Cells are made in `onPage` only: one made later would have no value to go back to.
- The filter of attributes is not in the interface: an extension makes `TagFilter(site.syntax.words.protocols).attributes` from the `site` that `Extensions.of` gives it.
- A tag of an extension without a kept `ReadTag` has the print of its source.
- After `PageTags.ended()` every method of `PageOfTags` that reaches `TagPage` throws `IllegalStateException("the page is expanded already")`; `facts` and the values of cells stay readable.

- [ ] **Step 1: write `ExtensionsSpec`**, over a renderer with a made-up extension (`HtmlRenderer`'s list is given by a constructor or method that is `private[html]`). Its tag `<counted>` shows how many were read so far and a text of its own:
  - `it should "be read, written and counted"`: two tags give `1` and `2`, and no other class than the made-up one knows the tag;
  - `"What it remembers" should "be set back when a call is given up"`: `{{G}}` with `<counted/>{{NUMBEROFARTICLES}}`, as `MapsSpec` has it, then `<counted/>` gives `1`;
  - `"A tag with too much text" should "stay as it is written"`, with its problem, outside a call;
  - `"Two footnotes of one name" should "be told apart by the print"`, both written `{{#tag:ref|<counted/>|name=a}}` (with `<ref>` their wikitext is compared and no print is asked): one case for each `Print` but `Never` with the same print (no `cite-error`) and with another (`cite-error`); `Never` gives `cite-error`;
  - `"The page's tools" should "refuse once the page is expanded"`: an `OwnMade` whose `html` calls `text` throws `IllegalStateException`;
  - `"A name" should "belong to one extension"`: two extensions with `counted`, and one with each of `ref`, `references`, `gallery`, `templatestyles`, `indicator`, `nowiki`, `pre`, are an `IllegalArgumentException`.
- [ ] **Step 2: see it fail:** `sbt "wikitextHtml/testOnly *ExtensionsSpec"`. Expected: the types are not found.
- [ ] **Step 3: write the interface.** `PageTags.read` asks the list after its own cases, puts `orWritten` around it (with `Print.Source` for what is left as it is written) and returns `false`; `undo` sets the cells back; `printOf` goes by the kept `Print`; `isRead` is its own names and those of the list. `FirstSteps.askForFiles` adds `files(writing)` and calls `ask()` of each; `passages` puts `html(writing)` in, with `holders.takeNotListed()` after its problems.
- [ ] **Step 4: move poems** to `Poems`, with `Print.Shown(poem.html(""), poem.inside)`, by `holdBeside`, `place.expanded` and `keep`, so that no more is held than today. A test beside `PoemSpec`'s, seen to pass before the move: a poem that just fits the room of the page (`Limits.mostText`, by a small `includeBytes`) is shown, one a line longer is left as it is written. The case, the method and `printOfPoem` go from `PageTags`, the two cases from `FirstSteps`.
- [ ] **Step 5: see all pass:** `sbt wikitextHtml/test`, with no file of `src/test/resources` changed (`git status`).
- [ ] **Step 6: commit** `refactor: one interface for the renderer's extensions, with poems`.

### Task 3: Timelines

**Files:**
- Modify: `{H}/Timelines.scala` (its extension beside it, or `{H}/tags/`), `{H}/PageTags.scala`, `{H}/FirstSteps.scala`, `{H}/tags/Extensions.scala`
- Test: `{S}/TimelinesSpec.scala`

**Interfaces:**
- Consumes: task 2
- Produces: nothing for later tasks. `onPage` makes the `Timelines`, whose answers belong to one page. The timelines still to ask for are in a cell; `ask()` asks for them in one question.

- [ ] **Step 1: write the tests**, which hold today too, and see them pass before the move: with a `PageSource` that notes its questions, a page with four timelines, one of them in a footnote without `<references/>`, one in a group's footnote with its list and one in a call that is given up, asks **once**, for the three that are shown; all three are shown.
- [ ] **Step 2: move them.** `FirstSteps` loses `timelines` and its `ask`. `Print.Source`.
- [ ] **Step 3: check:** `sbt wikitextHtml/test wikitextApi/test wikitextServer/test`; `keep.sh one`, `run.sh one dump`, `cmp.py before one`: no difference but the order of timelines within a question, which `cmp.py` sorts and counts; `run.sh one time` against `before`, versions in turn.
- [ ] **Step 4: commit** `refactor: timelines by the interface of extensions`; `sbt "scalafixAll --check" scalafmtCheckAll compatCheck`; one review of the branch; the pull request, with the comparison and the times in it.

### Checkpoint: does the rest go ahead?

After the first pull request the owner decides whether tasks 4 to 7 are built. Nothing of them is begun before that.

- [ ] **Step 1: tell the owner**, with numbers:
  - which members the interface needed beyond those of task 2 for poems and timelines (expected: none);
  - the lines of `PageTags` and `FirstSteps` before and after, those of the new files, and the places that a new tag has to change, before and after;
  - `cmp.py before one` (expected: 0 pages differ) and the times of `one` against `before`.
- [ ] **Step 2: recommend** to go on only when the interface needed nothing more, the two shared classes are simpler and pages are the same and no slower.
- [ ] **Step 3: if it stops here,** poems and timelines stay behind the interface, and image maps, maps and formulas stay in `PageTags`. Of task 7 only the documents are done, for what was built, with the reason in `DECISIONS.md`.

### Task 4: Image maps

**Files:**
- Modify: `{H}/files/{ImageMap,ImageMapHtml}.scala`, `{H}/PageTags.scala`, `{H}/FirstSteps.scala`, `{H}/tags/{PageWriting,Extensions}.scala`
- Test: `{S}/files/ImageMapsSpec.scala`

**Interfaces:**
- Consumes: task 2
- Produces: `PageWriting` has what `ImageMapHtml` takes today: `pictures`, `titles`, `links`, `holders`, `web`, `unmarked`. Its members are what an extension may use of the steps, so no more goes in than this.

- [ ] **Step 1: write the tests** and see them pass before the move: an image map in a `<poem>`; one whose file is unknown and whose picture leads to a special page that the wiki does not have, which gives both problems in today's order (`NoFile` first). And in `ExtensionsSpec`: the made-up extension shows a picture that leads to a special page, and its tag is told of it.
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
  /** What stands there until then, `length` characters (`WhenWhole.Shortest` at least). `fill` gives
    * what comes there, of the same length or not; it can ask for the whole HTML of a text, in which
    * the places made before this one are filled. */
  def place(length: Int, fill: (Passage => String) => String): String
  /** Fills each place once, now, in the order in which they were made, also one that nothing shows;
    * gives what puts them into a text. `whole` gives the whole HTML of a text. */
  def filled(whole: Passage => String): String => String

object WhenWhole:
  def isPlace(text: String): Boolean           // by its last character, as MapIds.isPlace today
```

  `PageWriting.whenWhole: WhenWhole`; `PageRun` calls `filled` once where it calls `steps.mapIds` today, with `text => finish(htmlOf(text))`, and uses it at the same two places: for an indicator after `repairedApart`, for the page before `Tidy`. Filling lazily would change the order of the questions about links. An id is `_`, which stays outside since an attribute may have a code for it, and a place of 40 characters.

- [ ] **Step 1: write `WhenWholeSpec`:** a place is as long as was asked for; one whose text has another place gets it filled; a text of a page that looks like a place stays; places are filled in the order in which they were made, each once, also one that no text has; a place shorter than `Shortest` is an `IllegalArgumentException`. **And in `MapsSpec`**, seen to pass before the move: two maps with one map in the title of the other; a map with a formula in its title; two footnotes of one name, written by `#tag`, with `marker("-number")` (`cite-error`), with the same plain marker (none) and with the same map that has an error (none).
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

- [ ] **Step 1: write the tests** and see them pass before the move: a formula in the words of a map and in a poem; two footnotes of one name, written by `#tag`, with the same formula (no `cite-error`) and with two (`cite-error`); a formula in a call that is given up and then the same one in the page.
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
