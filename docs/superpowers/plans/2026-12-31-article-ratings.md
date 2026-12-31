# Ratings of articles Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** every project's rating of an article, read from a run of the dumps, and three columns with them in the lists of the topics tool.

**Architecture:** `dumpsCategories` gets a second reader, `ArticleRatings`, beside `CategoryGraph`: it takes the categories whose names `RatingNames` can read, their talk pages, and the articles of the graph with the same titles. The topics tool keeps the result in a file beside the graph and alone chooses what two of its columns show.

**Tech Stack:** Scala 3.9.0, the dump tables of `dumpsCore`, `tablesCore` for TSV, scalatest.

**Spec:** [2026-12-31-article-ratings-design.md](../specs/2026-12-31-article-ratings-design.md)

## Global Constraints

- The Ukrainian Wikipedia alone; wikis with PageAssessments are a second part with a plan of its own.
- The reader and the kept file never merge ratings or choose among them.
- "Unknown" (`None` in a `Rating`) is not the same as "not rated" (no `Rating`).
- `CategoryGraph`, its file and its version stay as they are.
- No request to a wiki. What `list` writes without the new columns is the same to the byte.
- The names of a wiki's categories stand in `rules/{wiki}/ratings.tsv`, never in code.

## Review Focus

- **A project whose name holds a word of the scale or the word `проєкту`**, or stands in «»: the project's whole name, once, without the quotation marks. Task 1.
- **An article moved since its talk page was rated, a talk page of a redirect or of nothing**: no rating, and no failure. Task 2.
- **`ratings.tsv` changed after the ratings were kept**: they are made again by `prepare`, and `list` says that they are of other names. Task 4.
- **A graph that was kept before this change, whose run the site no longer has**: `list` works as before with empty columns and says why; `prepare` does not fail. Task 4.
- **A project in a topic's file that rates nothing (a typing error)**: a note that names it, never silently empty columns. Task 4.

---

### Task 1: A rating, and what a category's name tells

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/record/Rating.scala`, its `RatingSpec`; `dumps/categories/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/categories/RatingNames.scala`, its `RatingNamesSpec`

**Interfaces:**
- Produces:
  - `final case class Quality(word: String, rank: Int)`, `final case class Importance(word: String, rank: Int)`; rank 0 is the best, and each has an `Ordering` by it
  - `final case class Rating(project: String, quality: Option[Quality], importance: Option[Importance])`
  - `Rating.bestQuality(ratings: Iterable[Rating]): Option[Quality]`, `Rating.of(ratings: Iterable[Rating], project: String): Option[Rating]`
  - `final case class RatingNames(project: String, kinds: Vector[RatingNames.Kind], levels: Vector[RatingNames.Level], importances: Vector[RatingNames.Weight])` with `Kind(quality: Option[Quality], start: String)`, `Level(quality: Option[Quality], ending: String)` and `Weight(importance: Option[Importance], ending: String)`, `None` for "unknown" or, of a kind, for one whose quality the level tells
  - `RatingNames.read(name: CategoryName): Option[Rating]`, `RatingNames.isAlmost(name: CategoryName): Boolean`

- [ ] **Step 1: write the tests.** `names` is that of `ratings.tsv` in task 3, written out in the spec.

```scala
def read(name: String) = names.read(CategoryName(name)).map(one =>
  (one.project, one.quality.map(_.word), one.importance.map(_.word)))

"A category's name" should "tell its project and what it is rated" in:
  read("Статті проєкту Фізика III рівня") shouldBe Some(("Фізика", Some("III"), None))
  read("Статті проєкту Фізика високої важливості") shouldBe Some(("Фізика", None, Some("висока")))
  read("Статті проєкту Фізика III рівня високої важливості") shouldBe
    Some(("Фізика", Some("III"), Some("висока")))
  read("Добрі статті проєкту Фізика низької важливості") shouldBe
    Some(("Фізика", Some("Добра стаття"), Some("низька")))
  read("Статті проєкту Фізика невідомого рівня") shouldBe Some(("Фізика", None, None))
  read("Статті проєкту Фізика") shouldBe Some(("Фізика", None, None))

it should "keep the whole name of a project" in:
  read("Статті проєкту «Київ» I рівня").map(_(0)) shouldBe Some("Київ")
  read("Статті проєкту Історія проєкту Манхеттен I рівня").map(_(0)) shouldBe
    Some("Історія проєкту Манхеттен")

it should "tell nothing when it has another form" in:
  for other <- Vector("Статті", "Статті проєкту", "Статті проєкту ", "Фізика", "Статті про Київ") do
    read(other) shouldBe None
```

  `RatingSpec`: `bestQuality` of an unknown, a `IV` and a `II` is `II`, of unknown ones `None`; `of` gives the rating of that project alone; `Ordering` puts rank 0 first.
- [ ] **Step 2: see them fail.** Run: `sbt "model/testOnly *RatingSpec" "dumpsCategories/testOnly *RatingNamesSpec"`. Expected: `Rating` and `RatingNames` are not found.
- [ ] **Step 3: write both.** A name is `{start} {project word} {project}[ {level}][ {importance}]`: take the start of a kind, then the ending of an importance, then that of a level, the longest that fits each time; what is left is the project, with «» around it taken away. No pattern is made of the file's words. Ranks come with the words. `isAlmost` is true for a name that begins with a kind and the project word and still ends in the last word of a level or an importance (`рівня`, `важливості`) after both were taken.
- [ ] **Step 4: see them pass.** The command of step 2. Expected: all pass.
- [ ] **Step 5: commit** `feat: ratings of articles, and the names of their categories`.

### Task 2: The ratings of a run

**Files:**
- Create: `ArticleRatings.scala`, `ArticleRatingsFile.scala` beside `CategoryGraph.scala`, `ArticleRatingsSpec.scala`
- Modify: `CategoryGraphRun.scala` (the reading of memberships, for both readers), `dumps/categories/README.md` with its snippet in `examples`

**Interfaces:**
- Consumes: `RatingNames.read`, `Rating` (task 1); `CategoryGraph.allArticles`, `articleTitle`, `articleId`
- Produces:
  - `final class ArticleRatings` with `wiki: String`, `date: LocalDate`, `names: RatingNames`, `of(article: PageId): Vector[Rating]` in the order of the projects' names, `rated: Int`, `projects: Set[String]`, `almost: Vector[CategoryName]`
  - `ArticleRatings.read(run: DumpRun, graph: CategoryGraph, names: RatingNames): ArticleRatings`
  - `ArticleRatings.save(ratings: ArticleRatings, file: Path): Unit`, `ArticleRatings.load(file: Path): Option[ArticleRatings]`
  - `private[dumps] CategoryGraphRun.memberships(run: DumpRun)(use: (PageId, CategoryName) => Unit): Unit`, in all three forms of `categorylinks`

- [ ] **Step 1: write the tests**, on small tables as `CategoryGraphSpec` makes them, in today's form and in the older one: an article with one project; with two that disagree, both kept; with its level and its importance in two categories, one `Rating`; with the categories of a level, an importance and both, one `Rating`; a good article; an unknown one, `Rating(project, None, None)`; one that nobody rated, `Vector.empty`; a talk page of a redirect, of no page, and one in another namespace, no rating; `almost` has `Статті проєкту Фізика V рівня` and no other. A project that has given an article two levels keeps the better one. `load(save(x))` has the same answers; `load` of an empty, a cut and another version's file is `None`.
- [ ] **Step 2: see them fail.** Run: `sbt "dumpsCategories/testOnly *ArticleRatingsSpec"`. Expected: `ArticleRatings` is not found.
- [ ] **Step 3: write the reader.** First the memberships in categories that `names` reads, by the talk page's id; then `PageIndex.pages` for the titles of these pages in `Namespace.Talk`; then the graph's articles by title. Two ratings of one project are put together. The file is `GZIP` over TSV: a first line with the version, the wiki, the day and `names`, then `page_id`, `project`, `quality`, `importance`, empty for unknown.
- [ ] **Step 4: see them pass.** Run: `sbt dumpsCategories/test examples/test`. Expected: all pass, `CategoryGraphSpec` unchanged.
- [ ] **Step 5: measure.** With the run of 2026-12-01 of the Ukrainian Wikipedia, in a folder of its own below `~/.cache/mediawiki4s/perf/`. Expected: of the names that begin with `Статті`, 129,380 articles with a known quality and 412,384 with a known importance, less those whose talk page has no article, which are counted; `almost` is looked through, and a form that is missing goes in `ratings.tsv`. Time and memory go in the pull request.
- [ ] **Step 6: commit** `feat: the ratings of a run's articles`.

### Task 3: The rulebook

**Files:**
- Create: `bots/topics/rules/uk.wikipedia/ratings.tsv`, `bots/topics/core/…/book/RatingLines.scala`
- Modify: `BookReader.scala`, `Rulebook.scala`, `TopicFile.scala`, `TopicLines.scala`, `Resolution.scala`; `RulebookSpec.scala`; `rules/uk.wikipedia/topics/kozatstvo.tsv` when the wiki has such a project

**Interfaces:**
- Consumes: `RatingNames` (task 1)
- Produces: `Rulebook.ratings: Option[RatingNames]`; `TopicFile.project: Option[String]`, `ResolvedTopic.project: Option[String]`

- [ ] **Step 1: write the file.**

```
project	проєкту
kind	Вибрана стаття	Вибрані статті
kind	Вибраний список	Вибрані списки
kind	Добра стаття	Добрі статті
kind	-	Статті
level	I	I рівня
level	II	II рівня
level	III	III рівня
level	IV	IV рівня
level	-	невідомого рівня
importance	найвища	найвищої важливості
importance	висока	високої важливості
importance	середня	середньої важливості
importance	низька	низької важливості
importance	-	невідомої важливості
kind	Список	Списки
```

  The order of the lines is that of quality, so `Список` stands after the levels: a rank is the place of the line among those of `kind` and `level` with a word, or among those of `importance`.
- [ ] **Step 2: write the tests** in `RulebookSpec`: the file above reads to the `RatingNames` of `RatingNamesSpec`; a rulebook without the file has `None`; an unknown word, a second `project` line, a missing one, an empty ending and two equal endings are errors with their lines; `project	Фізика` in a topic's file gives `Some("Фізика")`; a second one is an error, `a second project line`; none gives `None`.
- [ ] **Step 3: see them fail, write it, see them pass.** Run: `sbt "botsTopics/testOnly *RulebookSpec"`.
- [ ] **Step 4: commit** `feat: a rulebook names a wiki's ratings and a topic's project`.

### Task 4: The commands

**Files:**
- Modify: `Kept.scala`, `Prepared.scala`, `Preparation` in it, `TopicList.scala`; in `cli` `Commands.scala`, `Texts.scala`; `PreparedSpec`, `TopicListSpec`, `MainSpec`

**Interfaces:**
- Consumes: `ArticleRatings` (task 2), `Rulebook.ratings`, `ResolvedTopic.project` (task 3)
- Produces:
  - `Kept.ratingsFile(wiki: String, run: LocalDate): Path`, `ratings-{wiki}-{yyyyMMdd}.tsv.gz`
  - `Preparation.ratings(wiki: String, run: LocalDate, runs: Runs, names: RatingNames): Unit`; `Preparing.RatingsMade(file, articles, almost)`, `RatingsKept(file)`, `RatingsNotMade(run)`
  - `Prepared.ratings: Either[NoRatings, ArticleRatings]`, `enum NoRatings { NotKept, OtherNames, NotForWiki }`
  - `TopicList.of(…, ratings: Option[ArticleRatings])`; `Row` gets `quality: Option[String]`, `importance: Option[String]`, `ratings: String`, the last three of `columns`

- [ ] **Step 1: write the tests.**
  - `TopicListSpec`: quality is the topic's project's, else the best known one; importance is the topic's project's alone, empty without a `project` line; `ratings` is `Київ: II, низька | Фізика: III, висока`, with `?` for an unknown one, all projects in the order of their names; an article that nobody rated has three empty cells; the columns before them are as they were.
  - `PreparedSpec`: ratings are made once, made again for other `names`, and made for a graph that was kept without them; a run that is gone gives `RatingsNotMade` and no failure; a rulebook without `ratings.tsv` makes none.
  - `MainSpec`: `list` tells `NotKept` and `OtherNames` each in one line that names `prepare`, and a project that no article has; `status` tells how many articles are rated and by how many projects; `prepare` tells the names of `almost`, ten at most and how many more.
- [ ] **Step 2: see them fail.** Run: `sbt "botsTopics/testOnly *TopicListSpec *PreparedSpec" botsTopicsCli/test`. Expected: the new members are not found.
- [ ] **Step 3: write it.** `explain`, which shows no ratings, does not load them.
- [ ] **Step 4: see them pass.** Run: `sbt botsTopics/test botsTopicsCli/test`. Expected: all pass.
- [ ] **Step 5: commit** `feat: quality, importance and all ratings in a topic's list`.

### Task 5: Real lists, documents, the pull request

- [ ] **Step 1: compare.** `compare.sh` of `~/.cache/mediawiki4s/perf/2026-12-31-graph-titles/` with the jar of `origin/main` and that of this branch, for Музика, Шахи and Птахи. Expected: the same to the byte but for the three columns. Twenty articles of each list are looked up on their talk pages: the ratings are those of the run or were changed since.
- [ ] **Step 2: documents.** `bots/topics/README.md` (the columns, `ratings.tsv`, the `project` line, what an empty cell means), `CLAUDE.md` and `DECISIONS.md` of `bots/topics` and `dumps/categories`, `model/CLAUDE.md`.
- [ ] **Step 3: check.** `sbt scalafmtCheckAll scalafmtSbtCheck`, `sbt "scalafixAll --check"`, `sbt compatCheck`, `sbt model/test dumpsCategories/test botsTopics/test botsTopicsCli/test examples/test`. Expected: all pass.
- [ ] **Step 4: review** of the whole branch by a fresh reviewer, its serious findings mended with a failing test first.
- [ ] **Step 5: the pull request** "Ratings of articles in the topic lists". Its merge needs an approval of its own.
