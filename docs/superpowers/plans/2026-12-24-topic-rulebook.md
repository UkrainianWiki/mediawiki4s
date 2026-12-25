# Topic Rulebook Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A tool that decides every link of a wiki's category tree by a written rulebook, lists a topic's
articles with the reason for each, and measures every new rule before it is accepted.

**Architecture:** `dumps/categories`, on `dumps/core`, reads one run into a `CategoryGraph` of plain arrays, whose links are numbered.
`bots/topics/core` joins it with a dated file of Wikidata statements, runs each SPARQL rule to the set of
links it selects, and lets marks, locks and rules decide each link. Lists, metrics and suggestions are walks
over the decided links. Jena parses the rules and is the reference our evaluator is compared with.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, sttp client4, decline, ScalaTest (FlatSpec), the `tables` modules.
New: `org.apache.jena % jena-arq % 6.4.0`, in the unpublished bot only.

**Spec:** `docs/superpowers/specs/2026-12-24-topic-lists-design.md`

**Not in this plan** (a second plan, once this one is in use): categories defined by their members' statements (P971 with P106, P27,
P31 …), curated classifications as facts (Dewey, UDC, MeSH, UNESCO, by Wikidata's ids and by name), `--guess`, models' suggestions, the reader of
Wikidata's truthy dump, the calm-list check over months, anything on the wiki.

## Global Constraints

- Three pull requests, in order: `dumps` (Tasks 1 to 3), the rulebook and lists (Tasks 4 to 11), the metrics
  and the cycle (Tasks 12 to 17). Each passes `sbt test`, `sbt "scalafixAll --check"`, `sbt scalafmtCheckAll
  scalafmtSbtCheck`, and the first also `sbt compatCheck`. None is merged without the owner's approval of it.
- `bots/topics/core` and `bots/topics/cli` are unpublished (`publish / skip := true`, `compatNotPublished`,
  `integrationSettings`, `styleChecks`, `botsChecks`), packages `bots.topics` and `bots.topics.cli` under
  `ua.org.wikimedia.mediawiki4s`. Direct style; printing and exit codes only in the cli.
- No default arguments, tuple accessors, nested `flatMap` or magic numbers. `var` and mutable arrays only
  inside the graph, the evaluator and the walks, with the scalafix comment the project uses.
- No test needs a network, a dump or a model. Test wikis are made up (`xx.wikipedia`, items `Q101` and up).
- At most three connections to dumps.wikimedia.org. User-Agent from `UserAgent.fromEnv`.
- A wiki is named `{language}.{project}` (`uk.wikipedia`), as elsewhere in the project; its rulebook is
  `bots/topics/rules/uk.wikipedia/`.
- Hidden categories are in no graph, neither as members nor as parents. Redirects are no articles.
- Values the spec pins: walk cut 0.1, at most 300 rounds, change under 0.000001; undeclared pairs may share
  1%; stop entry accepted when possible reach loses less than a tenth of what overlap loses; interval 90%;
  dates more than 45 days apart are warned of.

## Review Focus

1. The query service cuts a long answer and still says 200 (seen on 24 December 2026: the old service at 67 s).
   The file must not be kept (Task 5).
2. A category title in a mark is written with spaces, underscores or the canonical prefix `Category:`, or is
   gone from the run: found in the first three cases, a note in the last, never a crash (Task 8).
3. The graph has loops (86 groups in ukwiki). Every walk ends, and `explain` does not list a way twice (Tasks
   10, 12).
4. A rule leaves a variable of no use to the link, joins nothing (`?a wdt:P31 ?b` alone), or has a `REGEX`
   that never ends: refused when read, or stopped by the time limit with the rule's name (Tasks 6, 7).
5. The topic, or the wiki's own count, has no Wikidata item, so `?topic` has no facts: `NOT EXISTS` over it is
   true, and must not match some other category (Task 7).

## File Structure

```
dumps/core/src/main/scala/…/dumps/
  DumpFolder.scala       runs kept in a folder, opened without the site
dumps/categories/src/main/scala/…/dumps/categories/
  ItemId.scala           a Wikidata item's number, opaque
  CategoryGraph.scala    categories, links, articles, items of one run; reading and keeping it
bots/topics/core/src/main/scala/…/bots/topics/
  Statements.scala       property -> item pairs, their date; the file
  StatementSource.scala  fetching them from a query service, with the count check
  Facts.scala            what a rule can ask: graph and statements as numbered terms
  rule/Rule.scala        a rule's direction, reason and pattern (own small syntax tree)
  rule/RuleParser.scala  Jena's parser, the closed part of SPARQL
  rule/RuleEngine.scala  a rule to the set of links it selects
  book/Marks.scala, book/TopicFile.scala, book/Rulebook.scala   the files
  Decisions.scala        followed, stopped, undecided, contested, and by which entry
  TopicList.scala, Explain.scala
  measure/Reach.scala, Overlap.scala, Checks.scala, Vote.scala, Scores.scala, Verdict.scala
  cycle/Leaks.scala, Gaps.scala, Overlaps.scala, VerdictLog.scala
bots/topics/cli/src/main/scala/…/bots/topics/cli/CommandLine.scala, Main.scala
bots/topics/rules/uk.wikipedia/   wiki.tsv, rules/*.rq, marks.tsv, subjects.tsv, foreign.tsv, topics/, log.tsv
bots/topics/README.md
```

---

# Pull request 1: the category graph of a kept run

### Task 1: Runs opened from a folder

**Files:**
- Create: `dumps/core/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/DumpFolder.scala`
- Modify: `DumpRun.scala` (what a table is opened from becomes a private trait with two cases, the site and a
  folder), `DumpStore.scala`, `DatabaseDumps.scala` (`statusOf` hands the bytes to the store)
- Test: `dumps/core/src/test/scala/ua/org/wikimedia/mediawiki4s/dumps/DumpFolderSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  final class DumpFolder(folder: Path):
    def runs(wiki: String): Vector[LocalDate]                 // newest first; from the files' names
    def run(wiki: String, date: LocalDate): DumpRun           // DumpError.NoFile without any table of it
  // on DumpRun:
  def described: Boolean   // false: no status beside the files, so nothing was checked
  // on DumpStore:
  private[dumps] def keepStatus(name: String, bytes: Array[Byte]): Unit
  ```
- A folder holds any number of wikis and runs. A table is `{db}-{date}-{table}.sql.gz` or
  `{db}-{date}-{table}.{sha1}.sql.gz`; a status is `{db}-{date}-dumpstatus.json`.

- [ ] **Step 1: Write the failing tests** (a temporary folder, files made with `DumpSite`'s gzip helper):
  - `"A folder" should "give a run's rows without any request"`: page and category rows read back.
  - `it should "find both ways of naming a table"`; with both present, the one whose name holds the status's
    SHA-1 is read.
  - `it should "refuse a file that is not the one its status describes"`: other size, and same size with other
    bytes, each `DumpError.Mismatch`, before the first row.
  - `it should "read a run without a status and say so"`: `described` is `false`.
  - `it should "list the runs of the wiki asked for only"`: `xxwiki` and `xxwikisource` in one folder.
  - `"A store" should "keep the status, so that the run opens from its folder"`: `DatabaseDumps(http, store).run`,
    one table read, then `DumpFolder(folder).run(…)` reads it with `requests` unchanged.
- [ ] **Step 2: Run** `sbt "dumps/testOnly *DumpFolderSpec"`. Expected: does not compile, `DumpFolder` not found.
- [ ] **Step 3: Implement.** The size is checked at every open, the SHA-1 once per table and `DumpRun`. The
  status is written through a temporary file and an atomic move, and overwritten when the site's has changed.
- [ ] **Step 4: Run** `sbt dumps/test`. Expected: PASS, `DumpRunSpec` and `DumpStoreSpec` unchanged.
- [ ] **Step 5: Commit** `Dumps: a kept run opens from its folder, without the site`

### Task 2: The graph

**Files:**
- Create: `ItemId.scala`, `CategoryGraph.scala` in `dumps/categories`
- Test: `CategoryGraphSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  opaque type ItemId = Long                       // as LinkTargetId: apply, value, unapply, Ordering, CanEqual
  object ItemId: def parse(text: String): Option[ItemId]     // "Q42"; None for "P31", "q42", "Q042", "L1"
  extension (id: ItemId) def text: String                    // "Q42"

  opaque type CategoryNode = Int   // valid for its graph only; CanEqual with itself
  opaque type ArticleNode = Int
  opaque type LinkId = Int         // 0 until links, the links of one parent next to each other

  final class CategoryGraph:
    def wiki: String; def date: LocalDate
    def categories: Int; def articles: Int; def links: Int
    def category(title: String): Option[CategoryNode]          // underscores, no prefix
    def title(node: CategoryNode): String
    def pageId(node: CategoryNode): PageId
    def item(node: CategoryNode): Option[ItemId]
    def articleTitle(node: ArticleNode): String                // these three as extension-free overloads
    def articleId(node: ArticleNode): PageId
    def articleItem(node: ArticleNode): Option[ItemId]
    def parent(link: LinkId): CategoryNode; def child(link: LinkId): CategoryNode
    def linksFrom(parent: CategoryNode): Range                 // of LinkId numbers
    def linksTo(child: CategoryNode): Iterator[LinkId]
    def foreachArticle(node: CategoryNode)(use: ArticleNode => Unit): Unit
    def allCategories: Iterator[CategoryNode]; def allArticles: Iterator[ArticleNode]
  object CategoryGraph:
    final class Builder(wiki: String, date: LocalDate):
      def category(id: PageId, title: String): Unit
      def article(id: PageId, title: String): Unit
      def item(page: PageId, item: ItemId): Unit
      def hidden(category: PageId): Unit
      def member(page: PageId, category: String): Unit         // of a page of either kind
      def result(): CategoryGraph
  ```

- [ ] **Step 1: Write the failing tests** on a made-up wiki of 8 categories and 6 articles:
  - links and articles come back; `linksFrom(p)` holds exactly the links whose `parent` is `p`; `linksTo` agrees.
  - rows in any order give the same graph (`member` before `category`).
  - a hidden category is not in the graph, nor its links, on either side.
  - a membership in a category without a page, and one of a page in another namespace, are dropped.
  - the same membership twice counts once; a category that is its own member keeps that one link.
  - `ItemId.parse` on the values above.
- [ ] **Step 2: Run** `sbt "dumps/testOnly *CategoryGraphSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement** with `Array[Int]` offsets and targets in both directions; item numbers in an
  `Array[Long]`, 0 for none (an item's number is never 0).
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit** `Dumps: CategoryGraph, a wiki's categories with numbered links`

### Task 3: The graph of a run, today's and older ones, kept on disk

**Files:**
- Modify: `CategoryGraph.scala`; `CLAUDE.md` (the `dumps` entry), `CHANGELOG` lines if the project has one by then
- Test: `CategoryGraphSpec.scala`

**Interfaces:**
- Produces, in `object CategoryGraph`:
  ```scala
  def read(run: DumpRun): CategoryGraph        // tables page, categorylinks, page_props, and linktarget when needed
  val Tables: Set[DumpTable]                   // the four of today's runs, for DatabaseDumps.latest
  val OlderTables: Set[DumpTable]              // without linktarget: what a run asked for by its date must have
  def save(graph: CategoryGraph, file: Path): Unit
  def load(file: Path): Option[CategoryGraph]  // None: another format version, or cut short
  ```

- [ ] **Step 1: Write the failing tests** with `DumpSite`:
  - `"The graph of a run" should "read links by their target's id"`.
  - `it should "read an older run, which names the parent by title"`: the same graph from a `CREATE TABLE` with
    `cl_to` and without `cl_target_id`; `linktarget` is not asked for (`requests`).
  - `it should "take the item and the hidden mark from page_props"` (`wikibase_item`, `hiddencat`); an item value that
    does not parse is no item.
  - `it should "say that linktarget is missing"` when a run of today's form lacks it: `DumpError.NoTable`, before any
    link is read; an older run without it is read.
  - `it should "leave out redirects"`.
  - `"A kept graph" should "come back the same"`; a file cut by one byte and one of format version 0 give `None`.
- [ ] **Step 2: Run.** Expected: FAIL, `read` not found.
- [ ] **Step 3: Implement.** The typed read of `categorylinks` fails with `DumpError.NoColumn("categorylinks",
  "cl_target_id")` before its first row; only that failure leads to `raw` with `cl_from`, `cl_to`, `cl_type`. The kept
  file starts with a format version and ends with a mark, and is written through a temporary file.
- [ ] **Step 4: Run** `sbt dumps/test`. Expected: PASS.
- [ ] **Step 5: Measure on a real run** kept in a folder (ukwiki, 1 December 2026): expected 425,493 categories that
  are not hidden, 1,445,165 articles and 1,062,849 links (the spec's 1,060,463 leaves out self-links and redirects), read in under 3 minutes and loaded in under 10 seconds with a
  heap of 4 GB. Put the numbers in the pull request's text. A different count is a bug, here or in the spec:
  find out which.
- [ ] **Step 6: Commit** `Dumps: the category graph of a run, of either schema, kept on disk`, then open the pull request.

---

# Pull request 2: the rulebook and a topic's list

### Task 4: The projects and the statements file

**Files:**
- Modify: `build.sbt` (`botsTopics` in `bots/topics/core` on `botsCommon`, `dumpsCategories`, `tablesCore`, each
  `compile->compile;test->test` where it has tests to share; `botsTopicsCli` in `bots/topics/cli` on it and `cli`, main
  class `ua.org.wikimedia.mediawiki4s.bots.topics.cli.Main`; both in the aggregate `bots`)
- Create: `Statements.scala`; Test: `StatementsSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  opaque type Property = Int                       // "P31"; parse, text, CanEqual with itself
  object Property:
    val Rules: Set[Property]                       // P31 P279 P301 P425 P971 P4224: what a rule may use
  final class Statements:
    def date: LocalDate
    def values(property: Property, item: ItemId): IArray[ItemId]      // empty when none
    def subjects(property: Property, value: ItemId): IArray[ItemId]
    def size(property: Property): Int
  object Statements:
    def builder(date: LocalDate): Builder        // add(property, item, value), result()
    def write(statements: Statements, file: Path): Unit
    def read(file: Path): Either[ReadError, Statements]
  ```
- The file is gzip TSV: line 1 `mediawiki4s-statements	1	{date}`, then `{property}	{item}	{value}`, last line
  `end	{rows}`.

- [ ] **Step 1: Failing tests:** a round trip; both directions agree; a file without its last line, with a wrong
  count, or with a word that is no property is a `ReadError` naming the line.
- [ ] **Step 2: Run** `sbt "botsTopics/testOnly *StatementsSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement**; sorted arrays and binary search, since P279 has 5.3 million rows.
- [ ] **Step 4: Run.** Expected: PASS. **Step 5: Commit** `Topics: the statements file`

### Task 5: Statements from a query service

**Files:** Create `StatementSource.scala`; Test `StatementSourceSpec.scala` (sttp's `BackendStub`)

**Interfaces:**
- Produces:
  ```scala
  enum Scope:
    case Whole                       // every item
    case PagesOf(wiki: String)       // items with a page (an article, a category) on the wiki
    case TopicsOf(wiki: String)      // items that a category of the wiki names by P301, P971 or P4224
  final case class Wanted(property: Property, scope: Scope)
  final case class Progress(wanted: Wanted, attempt: Int, rows: Option[Int])   // rows when the set is whole
  final class StatementSource(http: dumps.Http, endpoint: Uri):   // and one with `pause` for tests
    def fetch(wanted: Vector[Wanted], today: LocalDate): Statements
    def fetch(wanted: Vector[Wanted], today: LocalDate, report: Progress => Unit): Statements
  object StatementSource:
    val Wikidata: Uri = uri"https://query-next.wikidata.org/sparql"     // the service's new engine
    def wikidata: StatementSource                                       // what the CLI uses
    def forRules(wiki: String): Vector[Wanted]
    def forTopics(wiki: String, properties: Set[Property]): Vector[Wanted]   // PagesOf, for `inside` and `outside`
  final case class StatementsError(property: Property, reason: String) extends RuntimeException(…)
  private[topics] final class FreshConnections extends Backend[Identity]   // a connection of its own per request
  ```
- `forRules`: P279 and P425 `Whole`; P301, P971, P4224 and P31 `PagesOf`; P31 also `TopicsOf`.
- For each wanted set two requests, one after another: a count, `SELECT (COUNT(*) AS ?n) WHERE { pattern }`, then
  `SELECT ?i ?v WHERE { pattern }`, as GETs with `Accept: text/tab-separated-values` and gzip, every reserved
  character of the query encoded. Wikidata's service is asked over `FreshConnections`: the answer to a second request
  on a connection was often cut. A set whose answer is not whole is asked again, three times in all. The patterns, run on 24 December 2026 for `uk.wikipedia`:

  | Scope | Pattern | P31 |
  |---|---|---|
  | `Whole` | `?i wdt:P279 ?v` | (P279: 5,277,715 rows, 17 s) |
  | `PagesOf` | `?page schema:about ?i ; schema:isPartOf <https://uk.wikipedia.org/> . ?i wdt:P31 ?v` | 2,056,972 rows, 10 s |
  | `TopicsOf` | `SELECT DISTINCT` over `{ SELECT DISTINCT ?i WHERE { ?page schema:about ?c ; schema:isPartOf <https://uk.wikipedia.org/> . ?c wdt:P301\|wdt:P971\|wdt:P4224 ?i } } ?i wdt:P31 ?v`, the count over the same as a sub-query | 143,774 rows, 3 s |

- [ ] **Step 1: Failing tests:**
  - rows become statements; a subject or value that is no item (`L12-S1`, a blank node) is counted and not stored; the same
    statement from two scopes is stored once.
  - `it should "refuse an answer with fewer rows than counted, though it says 200"`; the same for a last line cut in
    half and for a text such as `java.util.concurrent.TimeoutException` after the rows.
  - more rows than counted, and fewer by at most 0.1%, are taken only when the answer ends whole (the data changes between
    the two requests); further off is refused.
  - 429 and 5xx are tried again as `dumps.Http` does, then `StatementsError`; nothing is returned on any failure.
- [ ] **Step 2: Run.** Expected: FAIL. **Step 3: Implement**, reading the body as a stream.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Live check, once, by hand:** `fetch(forRules("uk.wikipedia"), today)`, written and read back; the counts near
  the table's; time and memory of the fetch, of `Statements.write` and `read`.
- [ ] **Step 6: Commit** `Topics: statements from the query service, checked by their count`

### Task 6: Reading a rule

**Files:** Create `rule/Rule.scala`, `rule/RuleParser.scala`; Test `rule/RuleParserSpec.scala`; `build.sbt` gets jena-arq

**Interfaces:**
- Produces:
  ```scala
  enum Direction: case Follow, Stop
  final case class Rule(name: String, direction: Direction, reason: String, where: Vector[Clause], text: String):
    def usesTopic: Boolean
    def properties: Set[String]                    // "P301", for `avoid`
  enum Term: case Variable(name: String); case Item(id: ItemId); case Text(value: String); case Number(value: Long)
  enum Path: case Step(predicate: Predicate); case Then(a: Path, b: Path); case Or(a: Path, b: Path)
             case Repeat(step: Predicate, least: Int)                   // * is 0, + is 1
  enum Predicate: case InCategory, Label, About, Pages, Subcategories; case Direct(property: Property)
  enum Clause: case Triple(s: Term, path: Path, o: Term); case Filter(test: Test)
  enum Test:   // And, Or, Not, Compare(op, Expr, Expr), Contains, Starts, Ends, Regex(pattern), Exists(Vector[Clause])
  enum Expr:   // Of(Term), Lower, Length, Sub(text, from, length), Replace(text, pattern, by), Before(text, mark), Concat, Plus, Minus
  final case class RuleError(rule: String, line: Option[Int], message: String)
  object RuleParser:
    def parse(name: String, text: String): Either[RuleError, Rule]
  ```
- Prefixes `wd`, `wdt`, `schema`, `mediawiki`, `rdfs` are given; a rule declares none. Lines `# follow` or `# stop` and
  `# reason: …` stand before the pattern. The pattern is wrapped as `SELECT DISTINCT ?parent ?child WHERE { … }` for Jena.

- [ ] **Step 1: Failing tests:**
  - both rules printed in the spec parse to the trees written out in the test.
  - each refused with its line and the word at fault: `OPTIONAL`, `UNION`, `MINUS`, `BIND`, `VALUES`, `SERVICE`, a
    sub-query, `GRAPH`, an aggregate, `*` on a longer path, a property not in `Property.Rules`, a function not listed.
  - refused: no direction, two directions, no reason, no `?child mediawiki:isInCategory ?parent`.
  - refused: a variable that no chain of triples joins to `?child`, `?parent` or `?topic` (`?a wdt:P31 ?b` alone), and a
    filter on a variable no triple binds.
  - refused: a `REGEX` or `REPLACE` pattern that `java.util.regex` does not compile, or that is over 200 characters.
- [ ] **Step 2: Run** `sbt "botsTopics/testOnly *RuleParserSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement** over Jena's `QueryFactory.create` and its syntax tree (`ElementGroup`, `ElementPathBlock`,
  `ElementFilter`); every other `Element` is refused by its class.
- [ ] **Step 4: Run.** Expected: PASS. **Step 5: Commit** `Topics: rules read as a closed part of SPARQL`

### Task 7: Running a rule

**Files:** Create `Facts.scala`, `rule/RuleEngine.scala`; Test `rule/RuleEngineSpec.scala`, `rule/JenaAgreesSpec.scala`

**Interfaces:**
- Consumes: `CategoryGraph`, `Statements`, `Rule`.
- Produces:
  ```scala
  final class Facts(val graph: CategoryGraph, val statements: Statements)
  final class RuleEngine(facts: Facts):
    def run(rule: Rule, topic: Option[CategoryNode]): LinkSet
  final class LinkSet:                    // a bit for each link
    def contains(link: LinkId): Boolean; def size: Int
    def &(o: LinkSet): LinkSet; def |(o: LinkSet): LinkSet; def -(o: LinkSet): LinkSet
    def foreach(use: LinkId => Unit): Unit
  final case class RuleTimeout(rule: String) extends RuntimeException(…)      // 30 s for one rule
  ```
- `rdfs:label` is the title with spaces and without the prefix. `mediawiki:pages` counts all direct articles,
  `mediawiki:subcategories` the visible subcategories.

How it runs, since neither signature nor tests settle it: for each link, `?parent`, `?child` and `?topic` are bound,
and the clauses are searched depth first for one solution. The order is fixed once per rule: at each step a filter
whose variables are all bound, else the triple with the most bound ends (the one needing the fewest lookups on a tie).
`x path* constant` is turned into the set of all `x` once per rule and constant, and asked as a set. A path with both
ends free is not possible after Task 6's checks. **Without a topic, `?topic` is bound to a value that has no facts**, so
`EXISTS` over it is false and `NOT EXISTS` true. Links are cut into as many ranges as there are cores.

- [ ] **Step 1: Failing tests** in `RuleEngineSpec`, on a small graph with items: one for each predicate, each path form
  (a loop among classes under `*` ends), each test and function; `NOT EXISTS` inside `NOT EXISTS` ("all the parent's
  topics are among the child's"); a category without an item; with no topic, the place rule stops a place, and with a
  topic that is a place it does not.
- [ ] **Step 2: Failing test** `JenaAgreesSpec`: 200 graphs made from a fixed seed (30 categories, 60 links, 40 items,
  loops included) as Jena models; every `.rq` of `bots/topics/rules/*/rules/` and of the spec's own list of 25 rules
  gives the same links in Jena and here, with and without a topic. A difference prints the rule and the smallest graph.
- [ ] **Step 3: Run.** Expected: FAIL. **Step 4: Implement.** **Step 5: Run** `sbt botsTopics/test`. Expected: PASS.
- [ ] **Step 6: Measure** the split rule and the place rule on the real graph: 299,650 and 33,542 links in the test of
  the spec; under 3 s each. **Step 7: Commit** `Topics: the rule engine, compared with Jena`

### Task 8: The rulebook's files

**Files:** Create `book/Marks.scala`, `book/TopicFile.scala`, `book/Rulebook.scala`; Test `book/RulebookSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  enum Mark(val reason: String):
    case Lock(category: String, …); case Link(direction: Direction, parent: String, child: String, …)
    case Share(a: String, b: String, ceiling: Percent, …); case Nested(inner: String, outer: String, …)
    case Avoid(property: String, …)
  final case class TopicFile(topic: String, except: Vector[Except], inside: Vector[Statement], outside: Vector[Statement], marks: Vector[Mark])
  final case class WikiFile(wiki: String, prefix: String, root: String, references: Vector[String])
  final case class Rulebook(wiki: WikiFile, rules: Vector[Rule], marks: Vector[Mark], topics: Vector[TopicFile], subjects: Vector[String], foreign: Vector[ForeignPair]):
    def resolve(graph: CategoryGraph): (ResolvedBook, Vector[Note])      // titles to nodes; what is gone is a note
    def version: String                                                  // SHA-256 over the files, 12 hex digits
  object Rulebook:
    def read(folder: Path): Either[NonEmptyList[ReadError], Rulebook]    // all errors at once
  ```
- `wiki.tsv` for ukwiki: `wiki uk.wikipedia`, `prefix Категорія`, `root Категорія:Статті`, `references de.wikipedia
  ru.wikipedia pl.wikipedia fr.wikipedia` (tabs between fields).

- [ ] **Step 1: Failing tests:** each line kind of the spec; `Категорія:Час життя`, `Category:Час_життя` and `Час
  життя` name one category; a missing reason, an unknown word, two `link` lines for one link, a rule whose property is on
  `avoid`, an `except` that names no rule or lock, a ceiling over 100%: each an error with file and line, all given
  together; a category that is gone from the graph: a `Note`, and the rest still holds.
- [ ] **Step 2: Run.** FAIL. **Step 3: Implement.** **Step 4: Run.** PASS. **Step 5: Commit** `Topics: the rulebook's files`

### Task 9: Deciding the links

**Files:** Create `Decisions.scala`; Test `DecisionsSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  enum State: case Followed, Stopped, Undecided
  final case class By(entry: String, contested: Boolean)     // "rule split-follow", "lock Абстрактні поняття", "link"
  final class Decisions:
    def state(link: LinkId): State; def by(link: LinkId): Option[By]
    def followed: LinkSet; def stopped: LinkSet; def contested: LinkSet
  final class Decider(facts: Facts, book: ResolvedBook):     // runs each rule once; topic rules once per topic
    def wiki: Decisions
    def topic(topic: CategoryNode): Decisions
    def withEntry(entry: Entry): Decider; def without(entry: Entry): Decider      // reuse the other rules' sets
  ```

- [ ] **Step 1: Failing tests**, one for each line of the spec's "Who wins": link over lock, lock over rule; the rule with
  all the other's conditions and more; else stop, contested; `except` leaves the next entry to decide or the link undecided;
  a lock on the topic itself does not hold; the links above a locked category still count. The same rulebook with its
  lines shuffled gives the same decisions.
- [ ] **Step 2 to 5:** run (FAIL), implement (one rule has "all the other's conditions" when some renaming of the other's
  variables, `?child`, `?parent` and `?topic` kept, makes its clauses a subset; found by search, so the order of the clauses
  does not matter, which a test shows with two triples swapped), run (PASS), commit `Topics: followed, stopped or undecided`

### Task 10: A topic's list and its reasons

**Files:** Create `TopicList.scala`, `Explain.scala`; Test `TopicListSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  final case class Listed(article: ArticleNode, way: Vector[LinkId], inside: Option[Statement])
  final case class TopicList(certain: Vector[Listed], undecided: Vector[Listed], contradictory: Vector[ArticleNode])
  object TopicList:
    def of(graph: CategoryGraph, statements: Statements, decisions: Decisions, topic: CategoryNode, file: Option[TopicFile]): TopicList
    val columns: Columns[Row]      // page_id, title, item, part, way, entries
  object Explain:
    def ways(graph: CategoryGraph, decisions: Decisions, topic: CategoryNode, article: ArticleNode, most: Int): Vector[Vector[LinkId]]
  ```

- [ ] **Step 1: Failing tests:** certain over followed links only; undecided with one undecided link on every way; stopped
  links in neither; `inside` adds, `outside` takes out, both make it contradictory and it is counted as undecided; the way
  is the shortest, ties by the lower link number; a loop below the topic ends, and `ways` gives no way twice and none
  that visits a category twice.
- [ ] **Step 2 to 5:** run, implement as a breadth-first walk, run, commit `Topics: a topic's certain and undecided articles`

### Task 11: The command line and the first rulebook

**Files:**
- Create: `cli/CommandLine.scala`, `cli/Main.scala`, `Prepared.scala` (core: graph and statements of a run, made once and
  kept under `CacheFolder.of("topics", env)`), `bots/topics/README.md`, `bots/topics/rules/uk.wikipedia/`
- Modify: `bots/README.md`, `CLAUDE.md`
- Test: `CommandLineSpec.scala`, `PreparedSpec.scala`, `MainSpec.scala`

**Interfaces:**
- Commands: `prepare`, `status`, `list --topic T --out F`, `explain --topic T --article A`. Common options: `--wiki`
  (required), `--rules DIR`, `--run YYYYMMDD`, `--folder DIR`, `--statements FILE`.
- With `--folder` no request is made; without a statements file it stops and says how to make one. A run asked for that is
  missing stops with the nearest complete ones before and after. `list` writes `F` and `F` with `.about.txt`: run, rulebook
  version, statements' date, counts of links and articles by state, notes, the 45-day warning.

- [ ] **Step 1: Failing tests:** the options and their refusals; `--folder` with a backend that fails on any request;
  the messages above; exit codes as the popular bot's.
- [ ] **Step 2 to 4:** run, implement, run.
- [ ] **Step 5: Write the first rulebook.** (Each pattern was run on the spec's data on 24 December 2026.) Locks: Абстрактні поняття, Час, Антропогеографія, Класифікація, Процеси.
  Seven stop rules, each the spec's place rule with its class: `person-stop` Q5 and `taxon-stop` Q16521 (`wdt:P31` alone),
  `place-stop` Q27096213, `organisation-stop` Q43229, `event-stop` Q1190554, `work-stop` Q17537576, `time-stop` Q186081.
  Follow rules, all after `?child mediawiki:isInCategory ?parent .`:

  | File | Pattern |
  |---|---|
  | `split-follow` | `?parent rdfs:label ?p . FILTER(CONTAINS(?p, " за "))` |
  | `name-follow` | `?parent rdfs:label ?p . ?child rdfs:label ?c . FILTER(CONTAINS(LCASE(?c), LCASE(?p)))` |
  | `head-follow` | the same labels, `FILTER(STRLEN(REPLACE(?p, H, "")) > 4 && STRENDS(REPLACE(LCASE(?c), H, ""), REPLACE(LCASE(?p), H, "")))`, each `H` being the text `" ((за\|у\|в\|на\|з\|із\|та\|по\|для\|про\|до\|від) \|[(]).*$"` |
  | `inflected-follow` | the same labels, `FILTER(STRLEN(?p) > 4 && !CONTAINS(?p, " ") && CONTAINS(CONCAT(" ", LCASE(?c)), CONCAT(" ", SUBSTR(LCASE(?p), 1, STRLEN(?p) - 2))))` |
  | `contents-follow` | `?parent schema:about/wdt:P4224 ?x . ?child schema:about/wdt:P4224 ?x .` |
  | `topics-follow` | `?parent schema:about ?pi . ?child schema:about ?ci . FILTER EXISTS { ?pi wdt:P971 ?a } FILTER NOT EXISTS { ?pi wdt:P971 ?t . FILTER NOT EXISTS { ?ci wdt:P971 ?t } }` |
  | `main-combined-follow` | `?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P971 ?x .` |
  | `class-follow` | `?parent schema:about/wdt:P301 ?x . ?child schema:about/wdt:P301/wdt:P279 ?x .` |
  | `occupation-follow` | `?parent schema:about/wdt:P301 ?f . ?child schema:about/(wdt:P301\|wdt:P971) ?o . ?o wdt:P425 ?f .` |
  | `year-follow` | the same labels, `FILTER(REGEX(?p, "[0-9]") && REPLACE(?p, "[0-9]+(-ті\|-х)?", "#") = REPLACE(?c, "[0-9]+(-ті\|-х)?", "#"))` |
  | `year-place-follow` | the same labels, `FILTER(REGEX(?p, "^[0-9]+ (в\|у) ") && STRBEFORE(?p, " ") = STRBEFORE(?c, " "))` |

  (`\|` is `|`, escaped for this table.) The spec's nine measured rules become eleven here: "name or head" and "another
  year or place" are two rules each in this language, and the "part of" half of `class-follow` waits for P361. Their numbers
  will differ a little from the spec's; Task 17 measures them again.
- [ ] **Step 6: Compare each rule's count** with the data of the spec: split 299,650, name 98,587, inflected 28,292,
  contents 162,809, topics 63,565, main-combined 53,732, class 10,826, occupation 690, year 13,753, year-place 45,519,
  person-stop 2,005, taxon-stop 3,461, place-stop 33,542, organisation-stop 19,656, event-stop 22,187, work-stop
  11,811, time-stop 8,522, head 215,836. Statements fetched later differ by a few; more than 2% is looked into.
- [ ] **Step 7: Run on the real run:** `status`, then `list` for physics, music and the Cossacks. Expected: 60 to 75% of
  the links settled, and music's certain list above 30,000 articles. Read 30 rows of each and put what looks wrong in the
  pull request's text.
- [ ] **Step 8: Commit** `Topics: the command line and ukwiki's first rulebook`, then open the pull request.

---

# Pull request 3: the metrics and the cycle

### Task 11b: Ready for measuring (added after pull request 2)

**Files:** `rule/RuleEngine.scala`, `rule/Planner.scala`, `rule/Repetitions.scala`, `Decider.scala`, `TopicList.scala`, `Prepared.scala`, `book/MarkLines.scala`, `book/Rulebook.scala`, the cli's `prepare`; `CLAUDE.md`

- [ ] **Topic rules in a moment.** A top-level clause of a rule that is linked to neither `?parent` nor `?child` but only to `?topic`
  (the stop rules' `FILTER NOT EXISTS { ?topic … }`) is judged once for a topic; the rest runs once for all topics. The
  decisions of 24 topics, the first time in a process: under 5 s on an idle machine (22 to 30 s before, under load).
  Tests: the same links as before for every rule and topic, JenaAgreesSpec and RandomRulesSpec included; the rest is run once.
- [ ] **A list without its settling links** when nobody asks for them (`Settling` lazy): 24 lists under 3 s.
- [ ] **A graph alone.** `prepare --graph-only --wiki W` and `Prepared.graph`: a reference wiki needs neither statements nor a rulebook.
- [ ] **One mark from one line**, public: `Mark.read(line, wiki): Either[…, Mark]`, checked as the file's reader does; a rule or
  mark with an avoided property is refused by the same check; `Rulebook.without` knows a rule by its name.
- [ ] The regex flag `x` is refused (a blank before a quantifier hides it from `Repetitions`). CLAUDE.md's `botsPopular` entry says `dumpsCore`.
- [ ] Commit `Topics: rules of a topic judged once, and what measuring needs`

### Task 12: The tree against itself

**Files:** Create `measure/Reach.scala`, `measure/Overlap.scala`, `measure/Checks.scala`; Test one spec each

**Interfaces:**
- Produces:
  ```scala
  final class Walks(graph: CategoryGraph): def articles(from: CategoryNode, over: LinkSet): ArticleSet
  final case class Reach(root: Double, subjects: Double)                     // shares of all articles
  final case class PairOverlap(a: CategoryNode, b: CategoryNode, shared: Int, share: Double, ceiling: Double)
  object Overlap: def of(…): OverlapResult      // shareInTwo, meanPair, pairs above their ceiling
  object Checks:
    def loops(graph: CategoryGraph, over: LinkSet): Vector[Vector[CategoryNode]]          // without recursion
    def subjectInside(…): Vector[(CategoryNode, CategoryNode)]                           // `nested` pairs left out
    def splits(…): Vector[SplitOverlap]
    def steps(…): Steps                                                                   // median, most
  ```

- [ ] **Step 1: Failing tests** on small graphs with the answers worked out by hand, among them: two subjects that share
  one of the smaller one's four articles give 25%; a `nested` pair is not counted; a `share` ceiling is honoured; two loops
  of 2 and 3 categories, a self-link as a loop of one; a chain of 100,000 categories does not overflow the stack.
- [ ] **Step 2 to 5:** run, implement, run, commit `Topics: reach, overlap and the checks without exceptions`

### Task 13: The vote of the reference wikis

**Files:** Create `measure/Vote.scala`; Test `VoteSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  object Climb: def chances(graph: CategoryGraph, topic: CategoryNode): IArray[Double]    // the random climb
  final class Vote:
    def judged(article: ArticleNode): Boolean                 // two or more references have it
    def belongs(topic: Int, article: ArticleNode): Boolean    // more than half of those
  object Vote: def of(main: CategoryGraph, topics: Vector[CategoryNode], references: Iterator[CategoryGraph]): (Vote, Vector[Note])
  ```
- One reference graph is in memory at a time. A reference's topic is the category with the same item. Its run is the main
  one's date when it has it, else its nearest complete run, noted with a warning over 45 days.

- [ ] **Step 1: Failing tests:** the climb on a diamond (0.5) and on a loop (it ends, within 0.000001 of the solved
  value); two of three put it under the topic: belongs; one of two: does not; one reference only: not judged; a topic without
  an item is noted; the references are read one after another (each iterator element is asked for after the last was used).
- [ ] **Step 2 to 5:** run, implement, run, commit `Topics: a vote of other wikis`

### Task 14: Scores and the verdict

**Files:** Create `measure/Scores.scala`, `measure/Verdict.scala`; Test `VerdictSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  final case class Scores(right: Double, found: Double, score: Double, settled: Double, contested: Double, reachCertain: Reach,
    reachPossible: Reach, overlapCertain: OverlapResult, overlapPossible: OverlapResult, leaks: Int, perTopic: Vector[TopicScore])
  final case class Change(mean: Double, low: Double, high: Double)             // 4,000 draws over the topics, a fixed seed
  enum Verdict: case Accept(note: Option[String]); case Refuse(why: String); case Reject(why: String); case LeaveOut
  object Verdict: def of(entry: Entry, before: Scores, after: Scores): Verdict
  ```
- F0.5 is `1.25 * right * found / (0.25 * right + found)`, 0 when both are 0.

- [ ] **Step 1: Failing tests:** one for each row of the spec's verdict table, with made-up scores on both sides of each
  threshold, the last row (anything else: left out, with its numbers) among them; a follow entry that adds a loop is refused and the loop named; an entry that helps only the half of the topics
  it was chosen on is left out; the same input gives the same interval.
- [ ] **Step 2 to 5:** run, implement, run, commit `Topics: scores and the proposed verdict`

### Task 14b: Wikidata as the first judge (added; the owner's decision)

**Files:** Create `measure/Typed.scala`, `measure/Concepts.scala`, `measure/ArticleValues.scala`, `measure/Judges.scala`,
`book/Concept.scala`, `rules/uk.wikipedia/concepts.tsv`; Modify `StatementSource.scala`, `measure/Scores.scala`,
`measure/Verdict.scala`, `measure/Comparison.scala`, the reader of the rulebook; Test `TypedSpec.scala`, `JudgesSpec.scala`

**Interfaces:**
- Produces:
  ```scala
  object StatementSource: def forJudging(wiki: String): Vector[Wanted]
  object Typed: def of(facts: Facts, book: ResolvedBook): (Option[Typed], Vector[Note])
  final class Typed:
    def in(topic: Int): ArticleSet; def out(topic: Int): ArticleSet
    def said(topic: Int, article: ArticleNode): Said       // In(reason), Out(other, reason) or Silent
    def widest(topic: Int, count: Int): Vector[Wide]       // the concepts that bring the most articles
  object Judges: def of(vote: Option[Vote], typed: Option[Typed]): Judges
  final class Judges:
    def of(judge: Judge, topic: Int): Option[Judgement]    // Joined, Wikidata or Wikis
    def contradicted(topic: Int): Int
    def contradiction(topic: Int, article: ArticleNode): Option[Contradiction]   // both reasons
  object Scores: def of(decider: Decider, judges: Judges): Scores                // so also Trial.of
  ```
- `widest` serves a person through the command line later (Task 16): a new wiki's `concepts.tsv` starts from it.

- [x] **Step 1: Failing tests:** each kind of chain with its reason; a lock; silent without a statement; out only by another
  subject; nested and shared subjects not out; a contradiction counted with both reasons; a loop of classes ends.
- [x] **Step 2 to 5:** run, implement, measure (the design's "Wikidata, the first judge"), commit
  `Topics: statements to judge articles by`, `Topics: Wikidata as the first judge, with its reasons`

### Task 15a: What brings clearly wrong articles, and the links behind a change (split off Task 15)

**Files:** Create `cycle/Wrongs.scala`, `cycle/Slide.scala`, `cycle/Alone.scala`, `cycle/Relation.scala`, `cycle/Blame.scala`,
`cycle/Movement.scala`, `cycle/Openings.scala`, `measure/Lined.scala`, `AtOnce.scala`; Modify `measure/Vote.scala`, `measure/VoteFile.scala`,
`measure/Judges.scala`, `measure/Walks.scala`, `measure/Scores.scala`; Tests `WrongsSpec`, `SlideSpec`, `AloneSpec`, `BlameSpec`

**Interfaces:**
- `Wrongs.of(decider, judges, topic, count): Wrongs`, its `findings: Vector[Wrong]` the links by which clearly wrong
  articles come into a topic (the joined judges' word, over its possible links), those first that alone bring the most; each with its way and the three numbers at every step, what
  stopping it loses, three examples with the judge's reason, Wikidata's relation of the two categories with the
  properties that were not fetched (P366 today), and the two lines to choose from; its `unmarked` the wrong places on whose way no link is marked,
  its `silent` (Task 16) the marked links that bring nothing alone; `lower` is what each link below the marked one brings alone.
- The mark (`Slide`): the design's "Where a way leaves its topic". Its two constants were not tuned to any link; one added
  article each way and one standard error take part in the mark beside them.
- `Alone`: what each link alone brings, exact and for all links at once (the dominator tree of the walk).
- `Blame.of(before: Decider, after: Decider): Blame`: two deciders and not two `Decisions`, since a topic's own file gives it
  decisions of its own. For certain and for possible lists what opened and what closed, each a
  `Shift(whole, causes, remainder, leftOut)`, and the net numbers `gained` and `lost`: `whole` is the movement through the links open in both.
- `Vote.having(topic, article)`: which references have an article, for the reason of a finding. The kept vote's format rose from 5 to 6;
  an older file is not read and the vote is made again.

- [x] **Step 1 to 5:** failing tests, implement, measure on ukwiki (one topic under 10 s, a blame under 30 s, 4 GB;
  philosophy, the largest, took 5.9 to 11.0 s without the loading), commit
  `Topics: what brings clearly wrong articles`, `Topics: the links behind a change`

### Task 15b: What to look at next

**Files:** Create `cycle/Leaks.scala`, `cycle/Gaps.scala`, `cycle/Overlaps.scala`, `cycle/Cuts.scala`, and what they share:
`cycle/Beyond.scala` (split off `Openings`), `cycle/Commons.scala`, `cycle/Judged.scala`, `cycle/Lines.scala`,
`measure/SubjectList.scala` (split off `Scores`); Modify `Settling.scala`, `cycle/Alone.scala`, `measure/Overlap.scala`,
`measure/Scores.scala`, `book/Marks.scala`; Tests `LeaksSpec`, `GapsSpec`, `OverlapsSpec`, `CutsSpec`

**Interfaces:** the numbers a person chooses (how many findings, how many links of each) have no defaults, and each result says how
many findings it left out.
- `Leaks.of(decider, count): Leaks`: the categories that the most ways lead through, each a `Leak(category, ways, subjects,
  example, lock)`. The ways are the shortest ones over all but stopped links from each subject to each category declared foreign to
  it, counted for the categories between the two; the example is the longest, and `lock` is the line offered or why there is none (`NoLock`). A way of one link leads through nothing and is told apart (`direct`).
- `Gaps.of(decider, judges, count, links): Gaps`: undecided links in groups, each with the articles that become certain when the
  group's links are all followed, by topic, and what the joined judges say of them. A group is a word that both names of its links
  share or, without one, a statement they share; each link is in one group, that of the word most links share. Words of under three letters
  and those that over 1% of the categories have are left out.
- `Overlaps.of(decider, count, links): Overlaps`: the pairs above their ceiling as `Overlap` measures them, certain and possible
  articles apart, each with the links that bring most of what is shared, the subjects that lose it by each, what the links
  named do not explain (`further`, `together`, `staying`) and the `share` line that would allow it.
- `Cuts.of(decider, judges, count, links): Cuts` (added): **stopped** links that cut the most articles off a topic, that is, articles in
  neither part of its list, grouped by the entry that stops them, those first that the joined judges put under the topic. A wrong stop
  is seen by nobody otherwise: `event-stop` had taken optics out of physics and zoology out of biology. What comes only when several links of the entry are open is a `Joint`, with the
  outer links on the ways to it.
- All counts are exact, loops and all. `Settling` is the one implementation of what an undecided link settles, for a topic's list and for
  the gaps.

- [x] **Step 1: Failing tests:** on a graph where three topics reach a foreign category through one vague category, that one
  comes first with 3; after a lock it is gone; a gap ranks the link under a topic with 40 articles below it above ten links
  with one; an overlap names the one link that brings the shared branch; a cut of 5 belonging articles stands above one of 50 wrong
  ones; gaps, overlaps and cuts are what plain walks tell, on graphs made at random.
- [x] **Step 2 to 5:** run, implement, measure on ukwiki (each under 15 s for all topics, 4 GB), commit
  `Topics: leaks, gaps, overlaps and cuts`

### Task 16: Test, accept, reject, and the log

**Files:** Create `cycle/VerdictLog.scala`, `cycle/Tested.scala`, `book/MarksText.scala`; Modify `cli/CommandLine.scala`, `cli/Main.scala`; Test `VerdictLogSpec.scala`,
`CommandLineSpec.scala`

**Interfaces:**
- Command added: `diff A B [--blame]`: A and B are a rule file, a rulebook's folder, or `now`; the links only in A and only in B
  (for two rules this is `A MINUS { B }`), of two rulebooks also the lists that differ and the lines that only one has, then the links to blame. `test` ends with its blame, and the log keeps an entry's first three.
- Commands added: `leaks`, `gaps`, `overlaps`, `cuts`, `test ENTRY`, `accept ENTRY`, `reject ENTRY --reason TEXT`. `ENTRY` is a
  `.rq` file or a line of `marks.tsv` in quotes.
- `log.tsv`: `date`, `run`, `rulebook`, `verdict`, `entry`, `sha256`, `right`, `found`, `score`, `reach`, `overlap`,
  `settled`, `left_out` (Task 16b), `reason`; written only by `accept` and `reject`, a line added, none changed.

- [x] **Step 1: Failing tests:** `test` writes nothing; `accept` adds the entry to its file and one log line, or neither
  when one of them cannot be written; it refuses an entry the verdict refuses, and one the verdict rejects or leaves out, or that
  replaces another, unless `--reason` is given; `reject` takes the entry out of the rulebook when it is there (a rule's file to `rejected/`), and
  otherwise leaves the rulebook alone; `accept` of an entry that is there already only writes the log line; `test` of an entry whose SHA-256 is in the log as rejected shows the old line
  first; the 20 links shown are the same for the same entry and run.
- [x] **Step 2 to 4:** run, implement, run.
- [x] **Step 5: Measure** `test` of one rule on the real run: under 15 s after `prepare`. Above that, profile before
  changing anything: the other rules' link sets and the walks they do not touch must be reused. (Measured: 11 to 14 s for a link and for 8 of 18 rules, 15 to 23 s
  for the others on a busy computer, 8 of them for loading; with the binary copy of the statements 8 s for a link and 7 to 15 s for
  every rule.)
- [x] **Step 6: Commit** `Topics: test, accept and reject, with a log`

### Task 16b: Links to discuss (added; the owner's decision)

A link whose question is what a topic covers stops until the wiki has decided, and is no verdict.

**Files:** Create `measure/Behind.scala`, `cycle/Discussions.scala`, `cli/DiscussText.scala`; Modify `book/Marks.scala` and its readers,
`Decider.scala`, `Decisions.scala`, `EntryCount.scala`, `measure/SubjectList.scala`, `measure/Scores.scala`, `measure/Verdict.scala`, `cycle/Cuts.scala`,
`cycle/Tested.scala`, the command line; Tests `BehindSpec`, `DiscussionsSpec` and the specs of what is modified

**Interfaces:**
- `link	discuss	A	B	question` in `marks.tsv` and in a topic's file: `Mark.Discuss`, one line for a link whatever its word.
- `Decisions.discussed`, and `Decisions.pastDiscussed`: the same with these links followed.
- `Behind`: the articles that would be certain, or newly undecided, with exactly these links followed; by link and in all.
- `Discussions.of(decider, judges)`: every such link with what is behind it by topic, and the joined judges' numbers.
- Command `discuss [--wikitext]`; `list --past-discussed`; `Verdict.ToDiscuss`, which neither takes an entry nor refuses it.

- [x] **Step 1: Failing tests:** an article behind two such links; one that is certain, or undecided, another way; a topic that starts below the
  link; a topic's own `link follow` over the wiki's `discuss`; the judges silent on both sides; no cut and no gap names such a link; graphs
  made at random against plain walks.
- [x] **Step 2 to 5:** run, implement, measure on ukwiki with six lines as a trial (the first lines come in Task 17), commit
  `Topics: links to discuss stop until they are decided`
- [x] **Step 6: After the review:** `wrongs` and `gaps` do not judge what is behind such a link and undecided another way too; the two splits of
  the numbers told apart; `left_out` in the log; a warning and `--reason` for an entry that moves such articles (`Trial.unjudged`); the
  address in a question a link in the wiki table (`cli/WikiQuestion.scala`)

### Task 16c: Many entries at once (added)

`test A B C` and `test --all`: load once, share what all trials need, and give a table. A speed-up stays only when a run is measurably faster and
every output is what it was, byte for byte.

**Files:** Create `cycle/Trials.scala`, `measure/TreeScores.scala`, `ArticleCategories.scala`, `Bits.scala`, `cli/TrialsText.scala`; Modify `StatementsCopy.scala`,
`measure/SubjectList.scala`, `measure/Walks.scala`, `cycle/Alone.scala`, `cycle/Movement.scala`, `cycle/Blame.scala`, the command line; Tests `TrialsSpec`,
`TrialsTextSpec`, `TestTextSpec` and the specs of what is modified

- [x] **Step 1: Follow-ups:** the copy of the statements has a CRC-32C and the stamp of its own text, whoever replaces that meanwhile.
- [x] **Step 2: Measure** where one `test` and 18 in a row spend their time: loading about 4 s of each, the links behind a change half of the rest.
- [x] **Step 3: Failing tests, then `Trials`:** on wikis made at random, with loops, a topic's own file, locks, excepts, lines and links to discuss,
  a trial that shares gives what two rulebooks that share nothing give; the answers are the same however many are tried at once; a table of three says what three
  single tests say; `test --all` writes nothing to the rulebook.
- [x] **Step 4: What rules select is kept** (`KeptSelections.scala`): equal to a fresh run on wikis made at random; another text, topic, graph or
  statements never finds it; a cut or changed file is made again; `status` tells the size, `prepare` removes those of files that are gone.
- [x] **Step 5: `rules`** (`cycle/RulePairs.scala`, `cli/RulesText.scala`): each two rules' links in common, whether they agree, and the rules
  without which every link is as it is.
- Measured on ukwiki at `-Xmx4g`: `test` of a rule 4.7 to 5.4 s (7.1 to 9.0 before), `test --all` of 24 entries 13 s, where 18 single commands took 178 s.
- Measured and not made: one pass for 64 topics at once (all 48 walks of a rulebook's lists take 0.1 s of a `test` of 5 s), and today's
  dominator trees kept for all trials (0.1 to 0.3 s once, 121 MB; an entry of the rulebook does not start from them).

### Task 17: The first turn on ukwiki, and the documents

**Files:** Modify `bots/topics/rules/uk.wikipedia/` (rules and marks as the verdicts say, `subjects.tsv`: the 12 general
topics of the spec, `foreign.tsv`: its 16 foreign categories (until then `leaks` finds nothing on ukwiki), `share` and `nested` lines, `log.tsv`),
`bots/topics/README.md`, `bots/README.md`, `CLAUDE.md`, the spec (its numbers, where they changed)

- [ ] **Step 0:** `contents-follow` joins any two categories of people (P4224 human), so a science's people take in other people. Measure
  narrower forms before its verdict: without Q5; with Q5 only when the child also combines a topic of the parent (P971); and as it
  is. `work-stop`'s doubtful stops too (Твори для хору, Жінки в музиці, Астрономія в Естонії). The design's stop-rule numbers are
  replaced by the new ones.
- [ ] **Step 0b:** The `share` and `nested` lines come before any verdict: Wikidata takes an article of one subject out of every
  other that is not declared beside it (Task 14b).
- [ ] **Step 1:** Run `test` for each of the 23 entries (eleven follow rules, seven stop rules, five locks) against the
  rulebook of all the others. Put the table of verdicts in the pull request's text.
- [ ] **Step 2: Stop for the owner.** They confirm the verdicts, all at once if they like, or overrule some with a reason.
- [ ] **Step 3:** `accept` and `reject` accordingly, so the log holds 23 lines. No level of the metrics is promised;
  write down what they are.
- [ ] **Step 4:** The README's walk-through: the commands of one turn with their real output, how to write a rule, what
  each metric means, how to make a statements file, what is not covered yet.
- [ ] **Step 5:** Commit `Topics: ukwiki's rulebook after its first turn`, then open the pull request.
