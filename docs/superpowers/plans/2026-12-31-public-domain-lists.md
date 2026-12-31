# The public domain lists bot: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a read-only bot that prepares, for a year Y, the authors whose works become free in Ukraine on 1 January Y, and writes the ukwiki list table, a review table, a press data sheet, Commons leads and a Wikisource list.

**Architecture:** a typed reader of Wikibase statements in `api/ext-wikibase` (its own pull request), then `bots/public-domain` (`core` and `cli`): `prepare` reads uk.wikipedia, uk.wikisource, Wikidata, Commons and the page views into one kept file; `list` applies the rules of Article 31 and a person's decisions offline and writes the files.

**Tech Stack:** Scala 3.9, sttp4 through `Wiki[Identity]`, upickle, decline, scalatest (FlatSpec), `tables`, `wikitext-core`, `pageviews`, `ext-wikibase`, `botsCommon`.

**Spec:** `docs/superpowers/specs/2026-12-31-public-domain-lists-design.md`

## Global Constraints

- Read the `CLAUDE.md` of every folder you change and of every module you use first: `bots/`, `api/ext-wikibase`, `api/core`, `dumps/pageviews`, `tables`, `wikitext/core`, `model`.
- Direct style on `Wiki[Identity]`, no `F[_]`; bindings only (no `wiki.request`, hand-built `ApiRequest`, `param(…)`); scalafix (`sbt "scalafixAll --check"`), `styleChecks` and `botsChecks` make warnings fatal; no tuple accessors, no nested `flatMap`, no magic numbers (named constants), no fully qualified names; `sbt scalafmtAll scalafmtSbt`.
- Test data: made-up people (`Example Author`, `Приклад Автор`), synthetic ids (`Q101`…), `example.org`. No real account names, no contact in any file, no local paths in the repository.
- The bot writes to no wiki. Its User-Agent is `BotConfig.userAgent("public-domain", env)`, and a run that reaches a wiki is refused unless it `hasContact` (the default does not: the privacy rules do not name this bot).
- The list year Y frees the authors who died, or were rehabilitated after death, in `Y - Term.Offset` where `Term.Offset = 71` (70 years counted from 1 January of the next year).
- Every output text a reader sees comes from `i18n/{en,uk,qqq}.json` through `Messages`.
- Commit after each task with the attribution lines of the session; a hit of the private-strings hook is fixed, never bypassed.

## Review Focus

1. **An author who died in Y−71 and was rehabilitated after death later** must not be listed for Y: Task 2's `Term` test `"leave out an author rehabilitated after death in a later year"`.
2. **A Wikisource search hit whose field is not the year** (the year in the page's text, not in `реабілітація=`): Task 4's test `"take only the template's field"`.
3. **Wikidata dates with only a decade or century, or several years:** Task 2's tests `"call a decade too vague"` and `"report disagreeing death years"`.
4. **A decisions file with a bad line** is reported with its line number and nothing is written: Task 3's `"report every bad line"` and Task 9's `"write nothing when the decisions do not read"`.
5. **A name matched inside a longer word** on a Commons deletion request (`Ivanenko` in `Ivanenkova`): Task 6's `"match whole words only"`.

---

## Pull request 1 (branch `wikibase-statements`, from `main`)

### Task 1: Typed statements of an entity

**Files:**
- Create: `api/ext-wikibase/src/main/scala/ua/org/wikimedia/mediawiki4s/wikibase/model/Statements.scala`
- Create: `api/ext-wikibase/src/test/scala/ua/org/wikimedia/mediawiki4s/wikibase/model/StatementsSpec.scala`
- Modify: `api/ext-wikibase/CLAUDE.md` (one line: statements are read by `Statements.read`), `api/ext-wikibase/README.md` (a short example)

**Interfaces:**
- Consumes: `WbGetEntities.claims` gives `Option[ujson.Value]` (the `claims` object, formatversion 2); `item.EntityId` with `EntityId.parse(text): Option[EntityId]`.
- Produces:

```scala
package ua.org.wikimedia.mediawiki4s.wikibase.model

enum Rank { case Preferred, Normal, Deprecated }

enum StatementValue:
  case Item(id: EntityId)
  case Time(time: String, precision: Int, calendar: String) // time as "+1956-11-25T00:00:00Z"
  case Text(value: String)          // string, external-id, url, commonsMedia
  case Other(datatype: String)      // any other datavalue type
  case NoValue
  case SomeValue

final case class Statement(
    property: EntityId,
    value: StatementValue,
    rank: Rank,
    qualifiers: Map[EntityId, Vector[StatementValue]]
)

object TimePrecision:
  val Century = 7; val Decade = 8; val Year = 9; val Month = 10; val Day = 11

object Statements:
  def read(claims: ujson.Value): Either[StatementsError, Map[EntityId, Vector[Statement]]]
  def best(all: Vector[Statement]): Vector[Statement] // preferred if any, else normal; never deprecated
  extension (time: StatementValue.Time) def year: Option[Int] // None when precision < Year

final case class StatementsError(property: String, reason: String)
```

- [ ] **Step 1: Write the failing tests** in `StatementsSpec`: `"read an item value"` (`{"P106":[{"mainsnak":{"snaktype":"value","property":"P106","datavalue":{"type":"wikibase-entityid","value":{"id":"Q101"}}},"rank":"normal"}]}` gives `Item(Q101)`, `Rank.Normal`); `"read a time with its precision"` (`"+1956-11-25T00:00:00Z"`, precision 11, calendar `http://www.wikidata.org/entity/Q1985727`, `year == Some(1956)`); `"give no year for a decade"` (precision 8 gives `None`); `"read a BCE year"` (`"-0044-03-15T00:00:00Z"` gives `Some(-44)`); `"read novalue and somevalue"`; `"read qualifiers"` (a `P793` statement with a `P585` time qualifier); `"keep the preferred statements"` (`best` of a preferred and a normal gives the preferred; of a normal and a deprecated gives the normal); `"refuse a statement without a mainsnak"` (`Left(StatementsError("P570", …))`).
- [ ] **Step 2:** `sbt "extWikibase/testOnly *StatementsSpec"` fails (not defined).
- [ ] **Step 3: Implement** with ujson only (no upickle readers needed); an unknown `datavalue.type` is `Other(type)`.
- [ ] **Step 4:** the spec passes; `sbt extWikibase/test "extWikibase/scalafix --check" scalafmtCheckAll` pass.
- [ ] **Step 5: Commit** `feat: typed statements of a Wikibase entity`. Push the branch and open pull request 1 (title `feat: typed statements of a Wikibase entity`), body naming the design; do not merge.

---

## Pull request 2 (branch `public-domain-bot`, from `wikibase-statements`)

`git merge wikibase-statements` into `public-domain-bot` first (it holds only the design and this plan).

### Task 2: The project, its people and the rules

**Files:**
- Modify: `build.sbt` (projects `botsPublicDomain` and `botsPublicDomainCli` as `botsTopics`/`botsTopicsCli`, added to the aggregate `bots`; core depends on `botsCommon % "compile->compile;test->test"`, `extWikibase`, `pageviews`, `tablesCore`, `wikitextCore`, `testkit % Test`; cli on core `"compile->compile;runtime->runtime;test->test"` and `cli`; `assemblyJarName := "mediawiki4s-public-domain.jar"`, `mainClass` `…bots.publicdomain.cli.Main`)
- Modify: `.github/workflows/build.yml` (step "Bot jar": add `botsPublicDomainCli/assembly` and `java -jar bots/public-domain/cli/target/mediawiki4s-public-domain.jar --help > /dev/null`)
- Create: `bots/public-domain/CLAUDE.md`, `bots/public-domain/README.md`, `bots/public-domain/DECISIONS.md` (the open legal question of Article 31(6) on terms already ended; the known gap of the Wikidata candidates; the contact)
- Modify: root `CLAUDE.md`: one row only, exactly ``| `bots/public-domain` | the public domain lists bot | [CLAUDE.md](bots/public-domain/CLAUDE.md) |`` (the file has about 147 bytes left under `DocumentsSpec`'s limit; never raise it); `bots/CLAUDE.md` and `bots/README.md` name the bot in one line each.
- Create: `bots/public-domain/core/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/publicdomain/Person.scala`, `Term.scala`
- Test: `bots/public-domain/core/src/test/scala/ua/org/wikimedia/mediawiki4s/bots/publicdomain/TermSpec.scala`

**Interfaces:**
- Consumes: Task 1's `Statements`, `TimePrecision`.
- Produces:

```scala
package ua.org.wikimedia.mediawiki4s.bots.publicdomain

final case class Named(item: EntityId, label: Option[String], article: Option[PageTitle])
final case class DeathDate(year: Int, precision: Int)

final case class Person(
    item: EntityId,
    labels: Map[String, String],        // "uk", "en", "ru"
    description: Option[String],        // uk
    names: Vector[String],              // labels and en aliases, for matching text
    article: Option[PageTitle],         // uk.wikipedia
    wikisource: Option[PageTitle],      // uk.wikisource author page
    born: Option[Int],
    died: Vector[DeathDate],            // best P570 statements
    occupations: Vector[Named],
    works: Vector[Named],               // P800 only
    commonsCategory: Option[String],    // P373
    commonsCreator: Option[String],     // P1472
    esu: Option[String],
    vue: Option[String],
    sitelinks: Int,
    views: Long,                        // uk.wikipedia, year Y-1, Agent.User
    sources: Vector[Source]
)

enum Source:
  case DiedCategory(year: Int)                          // ukwiki Категорія:Померли {year}
  case PosthumouslyRehabilitated                        // ukwiki Категорія:Посмертно реабілітовані
  case WikisourceAuthor(page: PageTitle, rehabilitated: Int)
  case WikipediaHint(article: PageTitle, year: Int)     // a pattern over the article; never a source of the year
  case Decided                                          // added by the decisions file
  case WikidataDeath(year: Int, ties: Vector[Tie])      // the dump: P570 in year, with its ties to Ukraine

enum Tie { case Article, Citizenship, Birthplace, Deathplace, Language }

enum Basis { case Death(year: Int); case Rehabilitation(year: Int) } // Article 31(2), 31(6)

enum Reason:
  case NoDeathDate
  case VagueDeathDate
  case DeathDatesDisagree(years: Vector[Int])
  case RehabilitationUnsourced(year: Int)
  case RehabilitationsDisagree(years: Vector[Int])
  case RehabilitatedAfterDeathUnknown

enum Note { case Films, Translations, Performer, RehabilitatedInLife(year: Int) }

enum Status:
  case Listed
  case Review(reasons: Vector[Reason])
  case OtherYear(year: Int)
  case Excluded(why: String)

final case class Verdict(free: Option[Int], basis: Option[Basis], status: Status, notes: Vector[Note])

object Term:
  val Offset = 71
  def verdict(person: Person, decisions: Vector[Decision], year: Int): Verdict
```

`Decision` is Task 3's; write Task 2 against its type, defined in Task 3's file first as `enum Decision { case Rehabilitated(item: EntityId, year: Int, source: String); case Died(item: EntityId, year: Int, source: String); case Include(item: EntityId, source: String); case Exclude(item: EntityId, why: String); case Remark(item: EntityId, text: String) }` (create `Decisions.scala` with only the enum in this task).

Rules of `verdict`, in order:
1. An `Exclude` of the item gives `Excluded(why)`.
2. Death year: a `Died` decision, else the years of `died` whose precision is at least `TimePrecision.Year`; with a `DiedCategory(c)` source, `c` joins the years. None and no `died` gives `NoDeathDate`; only coarser dates give `VagueDeathDate`; several distinct years give `DeathDatesDisagree` (sorted).
3. Rehabilitation: `Rehabilitated` decisions win; else the `WikisourceAuthor` years; several distinct give `RehabilitationsDisagree`. With none sourced, a `WikipediaHint` year gives `RehabilitationUnsourced(year)`. With none at all, `PosthumouslyRehabilitated` and a death in `year - Offset` gives `RehabilitatedAfterDeathUnknown`.
4. A sourced rehabilitation year `r` after the death year gives `free = r + Offset`, `Basis.Rehabilitation(r)`; `r` not after it gives the death rule and `Note.RehabilitatedInLife(r)`.
5. Else `free = death + Offset`, `Basis.Death(death)`.
6. An `Include` decision clears the reasons of steps 2–3 (a person decided it with a source).
7. Status: reasons first (`Review`), then `free != year` gives `OtherYear(free)`, else `Listed`.
8. Notes by occupation, never blocking: `Films` for film director Q2526255, screenwriter Q28389, director of photography Q222344, production designer Q2962070; `Translations` for translator Q333634; `Performer` when every occupation is a performer one (singer Q177220, actor Q33999, dancer Q5716684). Keep these ids as named constants in `Occupations.scala`; before using them, check each id's English label with one `wbgetentities` call and fix any that is wrong.

- [ ] **Step 1: Write the failing tests** in `TermSpec` (made-up people, `year = 2027`): `"list an author who died in 1956"` (`Listed`, `Basis.Death(1956)`, free 2027); `"list an author who died in 1937 and was rehabilitated in 1956"` (Wikisource source; `Basis.Rehabilitation(1956)`); `"leave out an author rehabilitated after death in a later year"` (died 1956, decision `Rehabilitated(…, 1960, …)`: `OtherYear(2031)`); `"apply the death rule to one rehabilitated in life"` (died 1956, Wikisource 1955: `Listed`, note `RehabilitatedInLife(1955)`); `"call a decade too vague"`; `"report disagreeing death years"` (P570 1955 and category 1956: `Review(Vector(DeathDatesDisagree(Vector(1955, 1956))))`); `"hold an unsourced rehabilitation for review"`; `"hold a posthumously rehabilitated author with no year"`; `"let a decision settle a death year"`; `"exclude by decision"`; `"note films without leaving the row out"`.
- [ ] **Step 2:** `sbt "botsPublicDomain/testOnly *TermSpec"` fails.
- [ ] **Step 3: Implement** `Person.scala`, `Term.scala`, `Occupations.scala` and the build entries; write the three folder documents (the CLAUDE.md says what the code does not: the rule order above, that the list is never capped, that the bot writes to no wiki).
- [ ] **Step 4:** the spec passes; `sbt botsPublicDomain/test "botsPublicDomain/scalafix --check" "examples/testOnly *DocumentsSpec" scalafmtCheckAll scalafmtSbtCheck` pass.
- [ ] **Step 5: Commit** `feat: the public domain lists bot: its people and the rules of Article 31`.

### Task 3: The decisions file

**Files:**
- Modify: `bots/public-domain/core/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/publicdomain/Decisions.scala`
- Test: `.../publicdomain/DecisionsSpec.scala`

**Interfaces:**
- Produces: `object Decisions { def read(text: String): Either[Vector[DecisionError], Vector[Decision]] }`, `final case class DecisionError(line: Int, message: String)`.

Format: UTF-8 TSV, header `item	kind	value	source`, kinds `rehabilitated` (value a year), `died` (a year), `include`, `exclude` (value the reason), `note` (value the text). `rehabilitated`, `died` and `include` need a `source` that starts with `http://` or `https://`. Empty lines and lines starting with `#` are skipped. Line numbers count from 1 with the header.

- [ ] **Step 1: Tests:** `"read each kind"`; `"report every bad line"` (a bad item id, an unknown kind, a year that is not a number, a missing source: four `DecisionError`s with lines 2–5, all at once); `"refuse a file without the header"`; `"skip comments and empty lines"`.
- [ ] **Step 2:** fails. **Step 3:** implement. **Step 4:** passes, with scalafix.
- [ ] **Step 5: Commit** `feat: a person's decisions for the public domain lists`.

### Task 4: Who uk.wikipedia and uk.wikisource name

**Files:**
- Create: `.../publicdomain/WikiCandidates.scala`, `.../publicdomain/RehabilitationHint.scala`
- Test: `WikiCandidatesSpec.scala` (ScriptedBackend), `RehabilitationHintSpec.scala`

**Interfaces:**
- Consumes: `wiki.pager(CategoryMembers(Category(name))).all` (rows `CategoryMember(pageid, ns, title)`); `wiki.query.titles(titles).prop(PageProps(PagePropsParams().prop("wikibase_item"))).pages.all` (batch by `wiki.multiValueLimit`); `Search.answers(Search.page, SearchParams(query).namespace(Namespace(102)).info(SearchParams.Info.Totalhits)).posted` through `wiki.pager(…).all`, with the oversight bot's completeness check (`bots/oversight/.../WikiSiteReader.scala:259-269`): a truncated answer or `totalHits > rows` throws; `wiki.pages.texts(titles)` (50 a request); `Wikitext.parse(text, WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords))`, `document.templates("автор")`, `call.value("реабілітація")`.
- Produces:

```scala
final case class Found(item: EntityId, sources: Vector[Source], article: Option[PageTitle], wikisource: Option[PageTitle])
final case class Candidates(found: Vector[Found], withoutItem: Vector[PageTitle])
object WikiCandidates:
  val AuthorNamespace = Namespace(102)
  def died(wikipedia: Wiki[Identity], year: Int): Candidates           // Категорія:Померли {year}, main namespace only
  def rehabilitated(wikisource: Wiki[Identity], year: Int): Candidates // field реабілітація == year
  def hinted(wikipedia: Wiki[Identity], year: Int): Candidates         // Посмертно реабілітовані: PosthumouslyRehabilitated for every member; WikipediaHint(article, year) where the text says so
object RehabilitationHint:
  def years(text: String): Vector[Int] // years in a sentence that has a word starting with "реабілітов"
```

A page without `wikibase_item` goes to `withoutItem`, so the review table can name it.

- [ ] **Step 1: Tests:** `"read the died category with items"`; `"take only the template's field"` (a search hit whose `автор` has `реабілітація=1958` and the text mentions 1956: not taken); `"refuse a cut search answer"`; `"mark every member as posthumously rehabilitated and hint the year"`; `RehabilitationHintSpec`: `"find the year in the sentence"` (`"Посмертно реабілітований 1956 року."` gives 1956), `"ignore a year in another sentence"`, `"read 'реабілітовано у 1958'"`.
- [ ] **Step 2–4:** fail, implement, pass (scalafix).
- [ ] **Step 5: Commit** `feat: the authors uk.wikipedia and uk.wikisource name for a year`.

### Task 4b: Who the Wikidata dump names

**Files:**
- Modify: `build.sbt` (core also depends on `dumpsWikidata % "compile->compile;test->test"`)
- Create: `.../publicdomain/DumpCandidates.scala`
- Test: `DumpCandidatesSpec.scala` (a small made-up dump file written by the spec, as `dumps/wikidata`'s own specs write theirs; read their helpers first)

**Interfaces:**
- Consumes: `ItemDump(file).fold(threads)(zero)(add, join): DumpRead[A]` over `ItemLine` (its `id` and its text; read `ItemLine.scala` for how to get the JSON); `IndexedDump.open(file).of("ukwiki").entities(ids): Map[EntityId, EntityAnswer]` for the places' countries; Task 1's `Statements`; Task 4's `Found`, `Candidates`.
- Produces:

```scala
object DumpCandidates:
  val Ukraine = "Q212"; val UkrainianSsr = "Q133356"; val Ukrainian = "Q8798"; val CrimeanTatar = "Q33357"; val Human = "Q5"
  def died(dump: Path, year: Int, threads: Int, tell: String => Unit): Candidates
```

One pass. A line is parsed only when its raw text has both `"P570"` and the year written as Wikibase writes it (`"+1956-`): an exact pre-filter, since every such statement holds both strings. Kept: humans (P31 Q5) with a best P570 of year precision or finer in `year`, and a tie: a uk.wikipedia sitelink (`Tie.Article`, which also sets `Found.article`), P27 Ukraine or the Ukrainian SSR, P1412 Ukrainian or Crimean Tatar, or P19/P20 a place whose P17 (any statement, not only the best: places changed countries) is Ukraine, read from the indexed dump after the pass. Each gives `Source.WikidataDeath(year, ties)`. `tell` gets a line every 10 million entities and the totals. `Candidates.withoutItem` is empty here.

- [ ] **Step 1: Tests:** `"keep a human who died in the year with a ukwiki article"`; `"keep one without an article whose birthplace is in Ukraine"` (the place's P17 is Ukraine only in a non-best statement); `"pass over a death in another year and a non-human"`; `"pass over a year-only match in another property"` (`"+1956-"` in P569 only: not kept); `"give no candidate for a decade"`.
- [ ] **Step 2–4.** **Step 5: Commit** `feat: the public domain candidates of the Wikidata dump`.

### Task 5: Facts from Wikidata and the views

**Files:**
- Create: `.../publicdomain/Facts.scala`
- Test: `FactsSpec.scala` (ScriptedBackend for Wikidata; sttp `BackendStub` for the views, as `StatementSourceSpec`)

**Interfaces:**
- Consumes: `WbGetEntities.byIds(ids, WbGetEntities.identity ++ WbGetEntities.labels ++ WbGetEntities.descriptions ++ WbGetEntities.aliases ++ WbGetEntities.claims ++ WbGetEntities.sitelinks)` with languages `uk`, `en`, `ru`, split by `wikidata.multiValueLimit`; a second call for the labels (uk, en) and ukwiki sitelinks of the occupations and works; Task 1's `Statements`; `PageviewsApi.article("uk.wikipedia", title, Agent.User, from, to): Long`.
- Produces: `object Facts { def people(wikidata: Wiki[Identity], views: PageviewsApi, found: Vector[Found], year: Int): Vector[Person] }` — one `Person` per distinct item, the `sources` of all its `Found`s joined; views over 1 January to 31 December of `year - 1`; `MissingId` items are left out and named in the result (`final case class People(people: Vector[Person], missing: Vector[EntityId])`).
- Properties as named constants in `Facts`: P569, P570, P106, P800, P373, P1472, and the ids of the Encyclopedia of Modern Ukraine and of the Great Ukrainian Encyclopedia: find them with `wbsearchentities` (type property) before writing them, and write each with its English label in a comment.

- [ ] **Step 1: Tests:** `"make a person of an item"` (labels, best P570 with precision, occupations with uk labels, P800 works with ukwiki titles, sitelink count, ESU id); `"join the sources of one item"`; `"name a missing item"`; `"sum the views of the year before"` (the stub checks the address has `20260101` and `20261231` for year 2027).
- [ ] **Step 2–4.** **Step 5: Commit** `feat: the facts of the public domain candidates`.

### Task 6: Leads on Commons

**Files:**
- Create: `.../publicdomain/CommonsLeads.scala`, `.../publicdomain/NameMatch.scala`
- Test: `CommonsLeadsSpec.scala`, `NameMatchSpec.scala`

**Interfaces:**
- Consumes: category members (namespace 4, Commons, and one level of subcategories) of `Category:Undelete in {year}` and `Category:Ukrainian FOP cases/deleted`; `wiki.pages.texts`.
- Produces:

```scala
enum LeadKind { case Undelete, FreedomOfPanorama }
final case class Lead(request: PageTitle, kind: LeadKind, people: Vector[EntityId])
object CommonsLeads:
  def leads(commons: Wiki[Identity], year: Int, people: Vector[Person]): Vector[Lead]
object NameMatch:
  def matches(text: String, names: Vector[String]): Boolean // whole words, case-insensitive, names of two words or more
```

Every request of `Undelete in {year}` is a lead, with the people its text names (maybe none). A request of the FOP category is a lead only when its text names a person whose occupations include sculptor Q1281618 or architect Q42973 (constants in `Occupations`).

- [ ] **Step 1: Tests:** `NameMatchSpec`: `"match a whole name"`, `"match whole words only"` (`"Example Ivanenko"` not in `"Example Ivanenkova"`), `"ignore a one-word name"`; `CommonsLeadsSpec`: `"list every undelete request"`, `"keep an FOP request only for a sculptor or architect"`.
- [ ] **Step 2–4.** **Step 5: Commit** `feat: Commons leads for the public domain lists`.

### Task 7: The kept run and `prepare`

**Files:**
- Create: `.../publicdomain/Prepared.scala`, `.../publicdomain/Prepare.scala`
- Test: `PreparedSpec.scala`, `PrepareSpec.scala`

**Interfaces:**
- Produces:

```scala
final case class Prepared(year: Int, made: Instant, dump: Option[LocalDate], people: Vector[Person], withoutItem: Vector[PageTitle], missing: Vector[EntityId], leads: Vector[Lead])
object Prepared:
  def file(cache: Path, year: Int): Path               // {cache}/mediawiki4s/public-domain/{year}/prepared.json
  def save(prepared: Prepared, file: Path): Unit       // written to a temporary file, then moved
  def load(file: Path): Either[String, Prepared]
trait Wikis:   // what prepare reads; the cli gives the live one, specs a scripted one
  def wikipedia: Wiki[Identity]; def wikisource: Wiki[Identity]; def wikidata: Wiki[Identity]; def commons: Wiki[Identity]; def views: PageviewsApi
object Prepare:
  def run(wikis: Wikis, dump: Option[Path], year: Int, decisions: Vector[Decision], clock: () => Instant, tell: String => Unit): Prepared
```

Without `dump`, `run` tells that the Wikidata candidates are left out (the review table says so too, through `Prepared.dump: Option[LocalDate]`, the dump's date, added to `Prepared`). `run` takes the items of `Include` decisions as `Found(item, Vector(Source.Decided), None, None)`, and tells one line a step with its count. Upickle `ReadWriter`s for `EntityId`, `PageTitle` and the enums live in `Prepared.scala`.

- [ ] **Step 1: Tests:** `"save and load a run"` (round trip equal); `"refuse a file of another year"`; `PrepareSpec` `"join the four sources"` (a fake `Wikis` over ScriptedBackends: one died, one rehabilitated, one hinted, one decided, giving four people, with `dump = None`).
- [ ] **Step 2–4.** **Step 5: Commit** `feat: prepare a year's public domain run`.

### Task 8: The outputs

**Files:**
- Create: `.../publicdomain/Label.scala`, `.../publicdomain/Outputs.scala`, `core/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/publicdomain/i18n/{en,uk,qqq}.json`
- Test: `LabelsSpec.scala` (`filesOfTexts(classOf[Label], Vector(Messages.English, "uk"), Label.values.toVector)`), `OutputsSpec.scala`

**Interfaces:**
- Consumes: `Columns`, `Column.text`, `Column.markup`, `Column.long`, `Column.int`, `WikiTable(WikiTable.Options("wikitable sortable", None, Set(...))).text`, `Tsv.text`; `Term.verdict`.
- Produces:

```scala
final case class Row(person: Person, verdict: Verdict)
object Outputs:
  val Start = "<!-- public-domain-bot:start -->"; val End = "<!-- public-domain-bot:end -->"
  def rows(prepared: Prepared, decisions: Vector[Decision]): Vector[Row] // ordered: views desc, sitelinks desc, uk label
  def listPage(rows: Vector[Row], year: Int, messages: Messages): String  // Listed rows only, between Start and End
  def reviewTsv(rows: Vector[Row], prepared: Prepared): String           // every row, also Excluded and OtherYear, plus withoutItem and missing
  def reviewWiki(rows: Vector[Row], year: Int, messages: Messages): String
  def press(rows: Vector[Row], year: Int, top: Int, messages: Messages): String // markdown, uk
  def commonsTsv(prepared: Prepared, rows: Vector[Row]): String
  def wikisourceTsv(rows: Vector[Row]): String                            // listed writers, poets, translators (Q36180, Q49757, Q333634, and others named in Occupations), page or red link
```

The list's columns are the design's (№, author, years, occupations up to three, basis with the note citing Article 31 part 2 or 6, notable works from P800, uk.wikisource, Commons, sitelinks, views, notes). Review links: the item, the article, ЕСУ and ВУЕ when their ids are there, and for a rehabilitated candidate Open List's search `https://ru.openlist.wiki/index.php?search={uk label, URL-encoded}`. The press sheet: a heading with the year; the rule paragraph quoting Article 31 parts 2 and 6 (fixed text in `uk.json`); the first `top` listed rows, each a short paragraph of facts; then "To check before writing": the review rows with a person's article, at most the same number, by the same order. The sheet never names a work that is not in `works`.

- [ ] **Step 1: Tests:** `LabelsSpec`; `OutputsSpec`: `"keep only listed rows in the list"`, `"order by views, then sitelinks"`, `"name no work outside P800"`, `"give a red link to an author without an article"`, `"cite part 6 for a rehabilitated author"`, `"put every candidate in the review table"`, `"link Open List for the rehabilitated only"`.
- [ ] **Step 2–4.** **Step 5: Commit** `feat: the public domain lists' outputs`.

### Task 9: The command line

**Files:**
- Create: `bots/public-domain/cli/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/publicdomain/cli/{CommandLine.scala,Main.scala}`
- Test: `.../cli/CommandLineSpec.scala`, `.../cli/MainSpec.scala`

**Interfaces:**
- Consumes: decline as the topics cli (`bots/topics/cli/.../CommandLine.scala`); `Main.Wiring` shape of the topics cli (`env`, `program`, `today`, `network: UserAgent => Wikis`, `stdout`, `tell`); `Sites.anonymous(BotConfig.forSite(Site.wikimediaWiki(name), userAgent, tell), backend)` for `uk.wikipedia`, `uk.wikisource`, `www.wikidata`, `commons.wikimedia`; `PageviewsApi(Http(backend, userAgent, wait => Thread.sleep(wait.toMillis)))`.
- Produces: `public-domain prepare --year Y [--decisions FILE] [--wikidata-dump FILE] [--threads N]` (the indexed `.blocks.json.zst` with its index beside; `--threads` default the processors less one, at least 1) and `public-domain list --year Y [--decisions FILE] [--top N] [--out DIR]` (`--top` default 40, at least 1; `--out` default `public-domain-{Y}` in the current folder; files `list.wiki`, `review.tsv`, `review.wiki`, `press.md`, `commons.tsv`, `wikisource.tsv`). `prepare` refuses a User-Agent without a contact with `UsageError("set MEDIAWIKI4S_USER_AGENT with an operator contact")`; `list` uses no network. Exit codes through `ExitStatus` as the topics cli.

- [ ] **Step 1: Tests:** `CommandLineSpec`: `"read prepare"`, `"refuse a year before 1900"`, `"default top to 40"`; `MainSpec`: `"refuse prepare without a contact"`, `"write the six files from a kept run"` (a saved `Prepared` in a temporary cache, `noNetwork`), `"write nothing when the decisions do not read"` (every error printed with its line, exit `Usage`, no out folder).
- [ ] **Step 2–4.** Also `sbt botsPublicDomainCli/assembly` and `java -jar bots/public-domain/cli/target/mediawiki4s-public-domain.jar --help` work.
- [ ] **Step 5: Commit** `feat: the public domain lists bot's command line`.

### Task 10: The 2027 run, the note, the pull request

- [ ] **Step 1:** In `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-31-public-domain-lists/run-2027/` write `run.sh` (assembly, then `prepare --year 2027 --wikidata-dump {the dump of 2026-12-21}` and `list --year 2027 --out .`, with `MEDIAWIKI4S_USER_AGENT` taken from the environment, never written) and a README; the operator sets the contact and runs it.
- [ ] **Step 2:** Check the acceptance of the design: every one of the 29 uk.wikisource authors with `реабілітація=1956` is in `review.tsv` as listed or with a reason; no listed row lacks a basis; `press.md` names only P800 works. Record the counts (candidates, listed, review, leads) with the dump and run dates in `docs/research/2027-01-01-public-domain-2027-run.md` (no personal data; people are named only as the list names them).
- [ ] **Step 3:** Full checks: `sbt botsPublicDomain/test botsPublicDomainCli/test "scalafixAll --check" scalafmtCheckAll scalafmtSbtCheck "examples/testOnly *DocumentsSpec"`.
- [ ] **Step 4: Commit**, push, open pull request 2 (base `wikibase-statements` until pull request 1 lands, then `main`), body naming the design, this plan and the open questions of the design. Do not merge.
