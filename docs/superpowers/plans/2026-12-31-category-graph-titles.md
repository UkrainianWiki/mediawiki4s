# Typed Titles in the Category Graph Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `CategoryGraph` and the topics tool hold categories as `CategoryName` and articles as `PageTitle`.

**Architecture:** the graph keeps texts with spaces and makes the types when it hands them out; its file keeps underscores, changed in the bytes. The tool's rulebook, lists and texts take the types from there, and its output is compared with that of `main`.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the short design](../specs/2026-12-31-category-graph-titles-design.md).

**When:** any time: no other open branch changes these folders. One pull request, on the branch `category-graph-titles`; merged only with the owner's word for it.

## Global Constraints

- The graph's file is the same to the byte, and its `Version` stays 1.
- What `list` and `explain` write is the same to the byte.
- A type is made by its constructor (`CategoryName(…)`, `PageTitle(…)`, `TitleText.inMain`), never by a cast; `.value` only where text is written or stored.
- No generated file is changed.
- Before a folder is changed, its `CLAUDE.md` is read; warnings are fatal; the style is that of `CONTRIBUTING.md`.

`{D}` stands for `dumps/categories/src/{main,test}/scala/ua/org/wikimedia/mediawiki4s/dumps/categories`, `{B}` for `bots/topics/core/src/{main,test}/scala/ua/org/wikimedia/mediawiki4s/bots/topics`.

## Review Focus

- **A graph kept by `main`**: loads, and is saved again as the same bytes. Test in task 1; the real one in task 3.
- **An underscore in a label of a rule**: names no category, though `CategoryName` would read it as a space. Test in task 2.
- **A category given with underscores in the older `cl_to`**: the same category as the page's. The specs of the older runs, task 1.
- **Letters outside the BMP and of three bytes beside an underscore**: the bytes are changed without harm, since no byte of a longer letter is `0x5F` or `0x20`. Test in task 1.
- **A title typed by a person with underscores, runs of blanks, a no-break space or a prefix**: read as before. `WikiFile`'s cases, task 2.

---

### Task 1: The graph and its file

**Files:**
- Modify: `{D}/CategoryGraph.scala`, `CategoryGraphRun.scala`, `CategoryGraphFile.scala`, `CategoryGraphSpec.scala`; `smoke/src/main/scala/smoke/Smoke.scala`

**Interfaces:**
- Produces:
  - `CategoryGraph.category(name: CategoryName): Option[CategoryNode]`
  - `CategoryGraph.name(node: CategoryNode): CategoryName`, in the place of `title`
  - `CategoryGraph.articleTitle(node: ArticleNode): PageTitle`
  - `CategoryGraph.Builder.category(id: PageId, name: CategoryName)`, `article(id: PageId, title: PageTitle)`, `member(page: PageId, category: CategoryName)`

- [x] **Step 1: keep a file of today.** Before any change, let a throwaway test save the graph of the spec's rows, with a category `Example_𝄞_музика_ы` more, and write its bytes in hex into `CategoryGraphSpec` as `KeptByVersion1`.
- [x] **Step 2: write the tests.** The spec's helpers take the types, its expected titles have spaces, and:

```scala
"A kept graph" should "keep the bytes that it had with underscores" in temporary { folder =>
  val file = folder.resolve("graph.bin")
  Files.write(file, KeptByVersion1): Unit
  val graph = CategoryGraph.load(file).get
  graph.category(CategoryName("Example 𝄞 музика ы")).map(graph.name) shouldBe
    Some(CategoryName("Example_𝄞_музика_ы"))
  graph.allCategories.map(graph.name(_).value).exists(_.contains('_')) shouldBe false
  graph.save(file)
  Files.readAllBytes(file) shouldBe KeptByVersion1
}

"The graph's names" should "not compare with a text or with an article's title" in:
  typeCheckErrors("""graph.name(node("Physics")) == "Physics"""") should not be empty
  typeCheckErrors("""graph.name(node("Physics")) == PageTitle("Physics")""") should not be empty
```

- [x] **Step 3: see them fail.** Run: `sbt "dumpsCategories/testOnly *CategoryGraphSpec"`. Expected: the types do not fit.
- [x] **Step 4: write it.** `Pages.titles` stays an `Array[String]`, now with spaces; `byTitle` and `namedCategories` keep `String` keys, asked by `.value`. In `CategoryGraphFile` a private `replaced(bytes, from, to)` changes `_` to a space in the block of titles before the strings are made, and back in each title's bytes when saved. `CategoryGraphRun.stored` goes: `CategoryName(page.title.value)`, `page.title.inMain`, `CategoryName` around `cl_to`.
- [x] **Step 5: see them pass**, with all of `sbt dumpsCategories/test`. Expected: all pass; `botsTopics` does not compile until task 2.
- [x] **Step 6: commit** `feat: the category graph's titles are CategoryName and PageTitle`.

### Task 2: The topics tool

**Files:**
- Modify in `{B}`: `Facts`, `TopicList`, `EntryCount`, `ArticleStatements` and whatever else of the package names a title; `book/{Rulebook,Marks,MarkLines,TopicFile,TopicLines,BookReader,Line,Resolution}`; `bots/topics/cli/…/{Commands,Texts}.scala`; the specs of both, `SmallWiki`, `rule/ComparedWithJena`
- Delete: `{B}/Titles.scala`

**Interfaces:**
- Consumes: the graph of task 1
- Produces:
  - `WikiFile.category(text: String): Option[CategoryName]`, `article(text: String): Option[PageTitle]`, `root: CategoryName`
  - `Mark.Lock(category: CategoryName, …)`, `Link(direction, parent: CategoryName, child: CategoryName, …)`, `Share(a: CategoryName, b: CategoryName, …)`, `Nested(inner: CategoryName, outer: CategoryName, …)`; `Excepted.OfLock(category: CategoryName)`; `ForeignPair`, `TopicFile.topic`, `Rulebook.subjects` and `local`, and the cases of `Entered` that name a category, likewise
  - `TopicList.Row.title: PageTitle`; `way` and `entries` stay text
  - `Words.name(name: CategoryName): String`, `Words.title(title: PageTitle): String` in the command line

- [x] **Step 1: keep what `main` writes.** In `~/.cache/mediawiki4s/perf/{date}-graph-titles/`, with a README and a script: build the jar of `origin/main`, then on the kept graph of the Ukrainian Wikipedia `list` for Музика, Шахи and Птахи and `explain` for five articles, with a space or an underscore in some titles (the review compared Фізика too); also the errors for an unknown category and an unknown article. At most three programs at a time.
- [x] **Step 2: write the tests.** The specs' expected values take the types, and in the spec of the rules' names:

```scala
it should "find no category by a label with an underscore" in:
  facts.labelled("Science by field") shouldBe Some(node("Science by field"))
  facts.labelled("Science_by_field") shouldBe None
```

  For `WikiFile` the texts that it reads today stay as cases, with the results in the types: `Категорія : __фізика`, `category:Фізика`, `Фізика\u00a0тіла`, `Інше: фізика`, one of a Wiktionary, an empty one.
- [x] **Step 3: see them fail.** Run: `sbt "botsTopics/Test/compile"`. Expected: the types do not fit.
- [x] **Step 4: write it.** `WikiFile.joined` joins by a space, and the prefix is cut accordingly. Where a mark's parts are a key of texts (`Rulebook.subject`, `Same`), `.value`. Every `Titles.spaced(x)` becomes `x.value`.
- [x] **Step 5: see them pass:** `sbt botsTopics/test botsTopicsCli/test`. Expected: all pass, `JenaAgreesSpec` and `RandomRulesSpec` among them.
- [x] **Step 6: commit** `refactor: the topics tool holds categories and articles by their types`.

### Task 3: The same output, the documents

**Files:**
- Modify: `dumps/categories/{CLAUDE,DECISIONS}.md`, `bots/topics/{CLAUDE,DECISIONS}.md`, `model/CLAUDE.md`, `docs/superpowers/specs/2026-12-24-titles-design.md` (one line that the follow-up is done)

- [x] **Step 1: compare.** The script of task 2, step 1, with the jar of this branch, and `cmp` for each file. Expected: no difference, and `status` finds the kept graph without making it again.
- [x] **Step 2: time.** Loading the kept graph (147 MB), five times each by turns with both jars. Expected: no slower than by the spread of the runs; a slower one is looked into before going on. The figures go in the pull request.
- [x] **Step 3: documents.** The gap of the graph's titles and that of the tool go; the gap of `cl_to` stays. "Titles are `String`s as the graph keeps them" in the tool's guide becomes one line on `CategoryName` and `PageTitle`; `model/CLAUDE.md` names only the ports of the two bots as not typed.
- [x] **Step 4: check and commit.** `sbt scalafmtCheckAll scalafmtSbtCheck`, `sbt "scalafixAll --check"`, `sbt compatCheck`, `sbt dumpsCategories/test botsTopics/test botsTopicsCli/test examples/test`, and `smoke` as the root's guide tells. Expected: all pass. Then the review of the whole branch and the pull request "Typed titles in the category graph".
