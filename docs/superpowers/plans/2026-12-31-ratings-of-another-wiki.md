# The Ratings of Another Wiki beside a Topic Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** the topics tool compares a topic with the project of another wiki, first the English Wikipedia: which articles both have, which lie here outside the list, which are missing here, each with that project's quality and importance.

**Architecture:** a generated set recorded from the English Wikipedia gives the parameters of `list=projectpages`; a binding reads it, and another reads `prop=pageprops`, which has the Wikidata item. `prepare` fetches the projects that the topics' files name through the port `ProjectSource` and keeps each in a file of its own. `list --beside FILE` joins it with the graph by item, without the network. The wiki replicas are a second `ProjectSource`.

**Tech Stack:** Scala 3, ScalaTest, the project's own modules. No new library.

**Spec:** [the design](../specs/2026-12-31-ratings-of-another-wiki-design.md).

**When:** after the pull request "The topics tool finds a topic's project by its name" (`OwnProject`) is on `main`. Three pull requests: task 1; tasks 2 to 5; tasks 6 and 7. Each starts from `main` after the one before is merged, and each merge needs the owner's word.

## Global Constraints

- Only `prepare` uses the network, and nothing writes to a wiki. `prepare` never fails for another wiki's project: it says so and goes on.
- Another wiki's words never get into `quality`, `importance` or `ratings` of a list. What `list` writes without `--beside` is the same to the byte.
- Articles are matched by Wikidata's item alone, never by title.
- One request at a time, with a User-Agent that has a contact, as `prepare` has it.
- Generated code and its set are in a pull request of their own; a snapshot is never edited by hand.
- **No agent and no CI asks Wikimedia's replicas.** No speed of theirs is claimed before a person has measured it.
- Fixtures are made up: `example.org`, synthetic ids. Warnings are fatal. Before a folder is changed its `CLAUDE.md` is read.

`{P}` stands for `src/main/scala/ua/org/wikimedia/mediawiki4s`, `{T}` for `src/test/scala/ua/org/wikimedia/mediawiki4s`.

## Facts found

| What | How it is |
|---|---|
| `list=projectpages` (`wpp`) | `wppprojects` is required; `wppassessments=1` adds `assessment: {class, importance}`; 500 rows a request, 5,000 with `apihighlimits`; ordered by page id |
| its answer | `query.projects` is an object by the project's name, not an array: `{"Chess": [{pageid, ns, title, assessment}]}` |
| as a generator | it takes no assessments (a warning), so ratings and items are two passes, joined by page id |
| a project that is not known, `chess` too | a warning and `"projects": {}`; no error |
| rows | of every namespace: categories, files and templates are rated too |
| `assessment` | missing when the class or the importance is null; either may be `""`; `Unknown` and `NA` are words of the wiki |
| the item | `prop=pageprops&ppprop=wikibase_item`. There is no binding of `pageprops` yet |
| tables | `page_assessments_projects (pap_project_id, pap_project_title, pap_parent_id)`, `page_assessments (pa_page_id, pa_project_id, pa_class, pa_importance, pa_page_revision)`, index `(pa_project_id, pa_page_id)`; both `visibility: public` in `snapshots/replicas/tables-catalog.yaml`. `tables-generated.sql` has core's tables only |
| measured 2026-12-31 | Chess 8,018 articles with an item, Fungi 18,211, Dinosaurs 2,893, Opera 14,151 without any importance |

## Review Focus

- **A project's name that is wrong, or in another case**: `prepare` says that the project has no articles, and `list --beside` says it again. Never an empty comparison without a word. Tasks 3 and 5.
- **An article without an item, there or here**: there it is counted and told, not shown as missing; here it is not matched. Tasks 3 and 4.
- **A project whose name has `/`, a space, `&` or a letter outside ASCII**: one safe file name, two names never in one file, and the name whole in the request. Task 3.
- **An answer that breaks off between its parts or between the two passes**: nothing half is kept; the file of an earlier day stays and is used, with its day told. Task 3.
- **A project that gives no importance, or words that no scale has**: the summary says the first; unknown words are shown as they are and stand last. Task 4.

---

### Task 1: The generated set

**Files:**
- Create: `snapshots/assessments/` (`set.json` by hand, the rest by the crawl), `api/ext-wikimedia/{P}/wikimedia/assessments/generated/` and its test folder with `AssessmentsGeneratedSpec`, `docs.json` of `apidocs/assessments`, `AssessmentsExamples.scala`
- Modify: `ApiDocs.Sets`, `ExamplesSpec`, `ExplainSpec`; the name files or `NameFilesSpec`'s lists where a parameter asks for it; `codegen/CLAUDE.md` (the sets and their wikis), `api/apidocs/CLAUDE.md`, `api/ext-wikimedia/CLAUDE.md`; `docs/coverage.md` by its script; `docs/superpowers/plans/2026-12-31-title-fields.md`

**Interfaces:**
- Produces, in `ua.org.wikimedia.mediawiki4s.wikimedia.assessments.generated`: `ProjectPagesParams` (`assessments`, `projects`, `limit`, `limitMax`, `continue`), `PageAssessmentsParams`, `ProjectsParams`

- [x] **Step 1: write `set.json`:** `source` `en.wikipedia.org`, `moduleSources` `["PageAssessments"]`, `registry` `AssessmentsRegistry`, `package`, `output`, `testOutput` and `docsOutput` as above, `enumsAsString` `[]`.
- [x] **Step 2: record it, once:** `sbt "snapshotParamInfo assessments https://en.wikipedia.org/w/api.php"`. Expected: three modules, `query+pageassessments`, `query+projectpages`, `query+projects`. Read the manifest and the diff for names, as `codegen/CLAUDE.md` tells.
- [x] **Step 3: generate and register the set** by "A second snapshot set" of `codegen/CONTRIBUTING.md`, then `sbt generateModules coverageReport`. Expected: only new files and the lists that name the sets change. A second run changes nothing.
- [x] **Step 4: the older plan.** Task 2 of `2026-12-31-title-fields.md` says that this task did it, and that the set has three modules, not two.
- [x] **Step 5: check and commit** `feat: the parameters of PageAssessments' modules`: `sbt codegen/test apidocs/test extWikimedia/test`, `sbt scalafmtCheckAll "scalafixAll --check" compatCheck`, `sbt "examples/testOnly *DocumentsSpec"`; the pull request.

### Task 2: The two bindings

**Files:**
- Create: `api/ext-wikimedia/{P}/wikimedia/assessments/ProjectPages.scala`, `api/core/{P}/modules/PageProps.scala`, a spec of each
- Modify: `WikimediaBindingsSpec`, whose style checks and oracle see only the folder `wikimedia/` and the set `wikimedia`: they take the folder `assessments/` and `SetSnapshot("assessments")` too, or the new binding goes unchecked without a word; for core's binding the hand-kept tables of "Adding a New API Action" of `api/core/CLAUDE.md` (`BindingsOracleSpec`, `BindingStyleSpec`, `OracleModules`, `OracleCoverageSpec`, `TypedBindings`, `RawOnly`), then `sbt generateModules` for `CoreTypedExamples.scala`; `api/ext-wikimedia/CLAUDE.md`, `api/core/README.md` if it lists the prop modules; `docs/coverage.md` by its script

**Interfaces:**
- Consumes: `ProjectPagesParams` (task 1), core's `PagePropsParams`
- Produces:
  - `final case class Assessment(quality: String, importance: String)` and `final case class ProjectPage(id: PageId, title: PageTitle, assessment: Option[Assessment])` in `wikimedia.model`; `quality` is the key `class`; words are given as sent, `""` too
  - `ProjectPages(project: String): ListModule[…]` of `ProjectPage`, response tier fixed, with `wppassessments=1` and `wpplimit=max`; as a generator it sends neither the assessments nor their warning
  - `PageProps(names: String*): PropModule["pageprops", Map[String, String], …]`, response tier fixed, `ppprop` from the names; a page without them has an empty map

- [x] **Step 1: write the tests.** `ProjectPagesSpec`, with scripted answers:

```scala
"The pages of a project" should "be read with their ratings, over the parts of an answer" in:
  // two steps, the second asked for with wppcontinue=7|103
  asked.all shouldBe Vector(
    ProjectPage(PageId(101), PageTitle("Atom"), Some(Assessment("B", "Top"))),
    ProjectPage(PageId(102), PageTitle("Lens"), Some(Assessment("Stub", ""))),
    ProjectPage(PageId(103), PageTitle("Category:Optics"), None)
  )
it should "be none for a project that the wiki does not know" in:
  // "projects": {} and a warning
  asked.all shouldBe empty
it should "fail with ModuleUnavailable on a wiki without the extension" in …
it should "send no assessments as a generator" in …  // gwppprojects=Physics, no gwppassessments
```

`PagePropsSpec`: `Map("wikibase_item" -> "Q101")` for a page, an empty map for one without the key, the request has `ppprop=wikibase_item`, and no `ppprop` for `PageProps()`.

- [x] **Step 2: see them fail, write both, see them pass:** `sbt "extWikimedia/testOnly *ProjectPagesSpec" "core/testOnly *PagePropsSpec"`.
- [x] **Step 3: the live wiki.** A spec tagged `Integration`: the first pages of the project `Chess` of the English Wikipedia have a rating, and through the generator with `PageProps("wikibase_item")` an item. Run it once: `MEDIAWIKI4S_INTEGRATION=1 sbt "extWikimedia/testOnly *ProjectPagesIntegrationSpec"`.
- [x] **Step 4: commit** `feat: bindings of list=projectpages and prop=pageprops`, with `sbt coverageReport apidocs/test core/test extWikimedia/test`.

### Task 3: A topic names a project of another wiki, and `prepare` keeps it

**Files:**
- Create: `bots/topics/core/{P}/bots/topics/{ProjectSource,TheirProject,TheirProjectFile}.scala`, their specs; `bots/topics/rules/uk.wikipedia/topics/shakhy.tsv`
- Modify: `build.sbt` (`botsTopics` on `extWikimedia`), `book/{TopicFile,TopicLines,Rulebook,Resolution}.scala`, `Kept.scala`, `Prepared.scala`, `cli/{Main,Commands,Texts}.scala`, their specs

**Interfaces:**
- Consumes: `ProjectPages`, `PageProps` (task 2), `ItemId`
- Produces:
  - `final case class ProjectName(wiki: String, project: String)`; the line `project	en.wikipedia	Chess` of a topic's file; `TopicFile.beside`, `ResolvedTopic.beside: Option[ProjectName]`. It stands beside `project	{name}` or `project	-`
  - `final case class TheirArticle(title: PageTitle, item: Option[ItemId], quality: Option[String], importance: Option[String])`: articles alone; `None` for `""` and for no assessment
  - `final case class TheirProject(name: ProjectName, day: LocalDate, source: String, articles: Vector[TheirArticle])`; `TheirProject.save(project, file)`, `TheirProject.load(file): Option[TheirProject]`
  - `trait ProjectSource { def line: String; def articles(name: ProjectName): Vector[TheirArticle] }`, `ProjectSource.api(http, userAgent)`, whose `line` is `the wiki's API`
  - `Kept.projectFile(name: ProjectName, day: LocalDate): Path`, `Kept.projects(name): Vector[LocalDate]`: `project-{wiki}-{the name, percent-encoded}-{yyyyMMdd}.tsv.gz`
  - `Preparation.projects(names: Vector[ProjectName], source: => ProjectSource, today: LocalDate)`; `Preparing.{ProjectKept,ProjectMade,ProjectNotMade}`; `Network.projects: ProjectSource`

- [x] **Step 1: the tests of the line.** `RulebookSpec`: the line is read beside the topic's own; a second one of another wiki is `a second project of another wiki`; the tool's own wiki in it is an error that says to leave the wiki out; `project	english	Chess` is an error of the wiki's form (`StatementSource.isWiki`).
- [x] **Step 2: the tests of the source,** with a scripted wiki: the two passes are joined by page id; other namespaces are left out; a page in one pass alone has what that pass says; a project that is not known gives no articles; an error in the second pass throws and gives nothing.
- [x] **Step 3: the tests of what is kept.** A file read back is the same; one cut short is `None`; `A/B`, `A B`, `A&B`, `Фізика` and a name of 200 letters have files of their own (a name over 150 bytes when encoded is cut and gets its SHA-1). `PreparedSpec`: a project of today is not fetched again; one named by two topics is fetched once; when the source fails, or gives no articles, that is told, nothing is written and the older file stays.
- [x] **Step 4: see them fail, write it, see them pass:** `sbt botsTopics/test`. (Built the other way round: these specs were written after the code and were not seen failing first.)
- [x] **Step 5: the command.** `MainSpec`: `prepare` tells `project Chess of en.wikipedia, read from the wiki's API: 3 articles, 1 of them without an item, kept in {file}`; a project that cannot be reached ends with `ExitStatus.Ok` and a line with the reason; `--folder` asks for none.
- [x] **Step 6: commit** `feat: prepare keeps the projects of other wikis that topics name`.

### Task 4: The comparison

**Files:**
- Create: `bots/topics/core/{P}/bots/topics/Comparison.scala`, `ComparisonSpec.scala`

**Interfaces:**
- Consumes: `TheirProject` (task 3), `CategoryGraph.articleItem`, `TopicList.placed`, `TopicList.project`, `ArticleRatings`
- Produces:
  - `enum Beside(val word: String)`: `Certain`, `Undecided`, `Contradictory` (the words of `Part`), `Elsewhere` (the article is here, and the topic does not bring it or leaves it out), `Missing`
  - `Comparison.of(graph, list: TopicList, ratings: Option[ArticleRatings], theirs: TheirProject): Comparison` with `rows: Vector[Comparison.Row]`, `counts: Map[Beside, Int]`, `withoutItem: Int`, `hasImportance: Boolean`
  - `Comparison.columns: Columns[Row]`: `part`, `page_id`, `title`, `item`, `their_title`, `their_quality`, `their_importance`, `quality`, `importance`; ours are those of a row of the list, `quality` and `importance` by `TopicList.project`
  - `TheirWords`: the order of the English Wikipedia's words, `FA FL A GA B C Start Stub List` and `Top High Mid Low Bottom`; another word stands after them, none last

- [x] **Step 1: write the tests** on a small graph:

```scala
"A comparison" should "tell where each of their articles stands here" in:
  // the topic has Atom (Q1) for certain and Lens (Q2) by an undecided link; Rook (Q3) is elsewhere
  parts(their("Atom" -> 1, "Lens" -> 2, "Rook" -> 3, "Zwischenzug" -> 4)) shouldBe
    Vector("Atom" -> "certain", "Lens" -> "undecided", "Rook" -> "elsewhere", "Zwischenzug" -> "missing")
it should "count an article without an item and show it nowhere" in …
it should "be ordered by their importance, then their quality, then the title" in …
  // Top/Stub, High/FA, High/B, Mid/FA, an importance "Curious", none
it should "keep their words apart from ours" in …
  // an article without a rating here: their_importance is Top, importance is empty
it should "say that a project gives no importance" in …  // only "" → hasImportance is false; Unknown and NA too
```

- [x] **Step 2: see them fail, write it, see them pass:** `sbt "botsTopics/testOnly *ComparisonSpec"`. The graph's articles are gone through once, for a map from item to article.
- [x] **Step 3: commit** `feat: a topic compared with a project of another wiki`.

### Task 5: `list --beside FILE`

**Files:**
- Modify: `cli/{CommandLine,Commands,Texts}.scala`, `MainSpec`, `CommandLineSpec`; `bots/topics/{README,CLAUDE,DECISIONS}.md`

**Interfaces:**
- Consumes: `Comparison` (task 4), the newest file of `Kept.projects` (task 3), `Outputs`

- [x] **Step 1: write the tests.** `--beside` is a file of its own, as `--undecided`; it is written with the list, whole or not at all; its rows are those of `Comparison.columns`. Without the option no file is written and the list is the same to the byte. The summary has, after its other lines:

```text
beside      Chess of en.wikipedia, 20261231: 8,030 articles, 12 of them without an item
  1,798 certain, 60 undecided, 0 contradictory, 700 elsewhere, 5,460 missing
```

(made-up counts), and `their project gives no importance` when it is so. What stops it is a `UsageError` before any file is written: the topic's file names no project of another wiki (with the line to add), or none is kept (with the `prepare` command). A project over 45 days from the run is warned of, as the statements are.
- [x] **Step 2: see them fail, write it, see them pass:** `sbt botsTopics/test botsTopicsCli/test`.
- [x] **Step 3: try it on real data** in a folder of the perf cache: `prepare` with `shakhy.tsv`, then `list --topic Шахи --beside chess.tsv`. Expected, but for what changed since 2026-12-31: about 8,018 articles with an item, 1,798 certain, 112 of top or high importance that are not certain, 29 of these missing. Record how many of the 83 others are undecided and how many elsewhere: the design leaves that open.
- [x] **Step 4: documents.** README: the line of a topic's file, the option, the columns, "what to know when reading it" of the design, one more kept file. CLAUDE.md: the port, and that their words never mix with ours. DECISIONS.md: matched by item, a file of its own, the project is named by hand; the gap that `missing` rests on the items. `sbt "examples/testOnly *DocumentsSpec"`.
- [x] **Step 5: check, commit** `feat: list --beside, a topic beside another wiki's project`: scalafmt, scalafix, `compatCheck`, `coverageReport` without a difference; the review of the branch; the pull request.

### Task 6: The lookup in the replicas

**Files:**
- Create: `database/replicas/{P}/replicas/{AssessedPage,AssessmentLookups}.scala`, its spec; `snapshots/replicas/pageassessments-tables.sql`, copied unchanged with its line in `sources.tsv`
- Modify: `WikiReplica.scala`, `scripts/replica-views.py` (`WANTED`: `page_assessments`, `page_assessments_projects`, `page_props`), `docker/replicas/{setup.sh,rows.sql}` and `views.sql` by its script, `LookupsContainerSpec`, `WikiAnswers`, `ComparedFields`, `LiveQuestions`, `ReplicaLiveSpec`, `build.sbt` if the comparison needs `extWikimedia` in the tests, `database/README.md`

**Interfaces:**
- Produces: `final case class AssessedPage(page: Page, quality: Option[String], importance: Option[String], item: Option[String])`; `WikiReplica.pagesOfProject(project: String): Rows[AssessedPage]`, pages of every namespace; a wiki without the tables is a `ReplicaError` that names the table

- [ ] **Step 1: the query's test** (`AssessmentLookupsSpec`): the project's name is only ever bound; begins at `page_assessments_projects`, then `page_assessments`, `page`, and `page_props` by a left join on `pp_page` and `pp_propname = 'wikibase_item'`.
- [ ] **Step 2: the container.** Rows: two projects; a page in both; one without an item; an empty importance; a null class; a page of another namespace. `LookupsContainerSpec` reads them; `EXPLAIN` shows the index `pa_project` and no full scan. Run: `scripts/replica-container.sh up`, `MEDIAWIKI4S_CONTAINER=1` with its `env`, `sbt "replicas/testOnly *LookupsContainerSpec"`, `down`. The `env` output is never printed or saved.
- [ ] **Step 3: the comparison with the API,** written and tested offline (`DifferencesSpec`, `WikiAnswersIntegrationSpec`): the project `Chess` of `enwiki`, through both sources. **A person runs it** (`ReplicaLiveSpec`); the pull request says whether that has been done.
- [ ] **Step 4: see them fail, write it, see them pass; documents; commit** `feat: a project's assessed pages from the replicas`.

### Task 7: `prepare` reads the replicas when it can

**Files:**
- Create: `ReplicaProjects` in `bots/topics/core/{P}/bots/topics/`, its spec
- Modify: `Access.scala` of `replicas` with the choice that `ReplicaChoice` of the metrics bot makes today, `ReplicaChoice` to use it, `build.sbt` (`botsTopics` on `replicas`, `slf4j-nop` in the tool as the metrics bot has it), `cli/{CommandLine,Commands,Main}.scala`, `bots/topics/{README,CLAUDE,DECISIONS}.md`, `database/README.md`

**Interfaces:**
- Consumes: `WikiReplica.pagesOfProject` (task 6), `ProjectSource` (task 3)
- Produces: `Access.found(env: Map[String, String], home: Path): Either[String, Option[Access]]`, moved with its tests: a tunnel that is described, else Toolforge with an account, else `None`; `prepare --no-replicas`

- [ ] **Step 1: write the tests.** The specs of `ReplicaChoice` stay green unchanged. `ReplicaProjects` gives the same `TheirArticle`s as the API's source for the same made-up project. `MainSpec`: with a tunnel in the environment the line says `read from the replicas`; without one, or with `--no-replicas`, `the wiki's API`; a wiki whose port the tunnel does not have, or a replica that fails, is told and the API is asked; a tunnel that does not read is a `UsageError`. No line has an account or a password.
- [ ] **Step 2: see them fail, write it, see them pass:** `sbt replicas/test botsTopics/test botsTopicsCli/test botsMetrics/test botsMetricsCli/test`.
- [ ] **Step 3: documents, check, commit** `feat: prepare reads other wikis' projects from the replicas when it can`: `sbt botsTopicsCli/assembly` builds and the jar starts; the checks of task 5; the review of the branch; the pull request. A run on Toolforge, with its time beside the API's, is the owner's.
