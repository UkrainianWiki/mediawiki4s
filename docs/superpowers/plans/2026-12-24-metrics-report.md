# Metrics Bot Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A bot that counts an affiliate's year (people, new editors, pages, files, retention) from a
register of its activities, once per person and page, beside the affiliate's own method and targets.

**Architecture:** Input tables are read into checked values; a port (`Wikis`, `WikiReads`) gives plain facts
from the wikis, kept on disk by `CachedReads`; pure code (`Rules`, `Year`, `Retention`) turns facts into counts; `Report`
renders them through `tables`. `botsMetrics` is the engine, `botsMetricsCli` the command line and jar.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, `core`, `ext-wikimedia`, `tables`, upickle (the
cache), decline 2.6.2 (the options), scalatest FlatSpec, `testkit`.

**Spec:** `docs/superpowers/specs/2026-12-24-metrics-report-design.md`

## Global Constraints

- Direct style on `Wiki[Identity]`; no `F[_]`; bindings only, no raw calls; `FanOut` across wikis, one wiki's
  requests in turn.
- The bot only reads. Nothing about one affiliate is in the code, its resources or its specs' names.
- Made-up accounts, pages and activities in specs and README (`ExampleUser`, `example.org`); no person's name,
  no local path in any file or commit message. Registers and results stay outside the repository.
- Account names appear only under `local/` and in the cache, never in `report.wiki`, `totals.tsv`,
  `activity-figures.tsv`, `retention.tsv`, `notes.txt`, the console or an error message, which quotes no
  cell of an input file.
- Built-in rules: `photo-person=uploader`, `new=wiki:0`, `improved=added:1000`, `small-group=10`.
- Retention windows: 30 days starting 1, 3, 6 and 12 months after the activity's end.
- CONTRIBUTING.md's style: for-comprehensions, no tuple accessors, named constants, no fully qualified names;
  warnings are fatal. Every task ends with `sbt scalafmtAll "scalafixAll --check"` clean before its commit.
- Commits end with `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`. Four pull requests, as marked;
  none is merged without the owner's approval.

## Review Focus

- A source typed without its prefix, or with the wiki's own (`Example`, `Template:Example`, `Шаблон:Example`),
  names the same page. Pinned in Task 5.
- An account written `exampleUser`, `Example_User` or `User:ExampleUser` in a list is the person who edited as
  `ExampleUser`, not a second one. Pinned in Task 2.
- A misspelt category or template, which the wiki answers with nothing, is told by activity and line, never
  just counted as 0. Pinned in Task 6.
- An article reached by two sources of one activity (a category and a template) counts once; when they
  disagree, created wins. Pinned in Task 6.
- An editor whose account lookup finds nothing (renamed since) stays an editor, is not new, and is told as a
  count. Pinned in Task 6.

## Files

Engine, `bots/metrics/core/src/main/scala/ua/org/wikimedia/mediawiki4s/bots/metrics/`:

| file | holds |
|---|---|
| `Metric.scala` | the metrics' ids |
| `Register.scala` | `Activity`, `Source`, `Period`, reading `activities.tsv` |
| `AccountName.scala` | an account's name written one way; IP addresses and temporary accounts |
| `InputFile.scala` | what reading the input files shares, the lists of names among it |
| `Affiliate.scala` | `Programme`, `Direction`, `Target` and their tables |
| `RuleBook.scala` | the settings of `rules.tsv` and their scopes |
| `Decisions.scala` | `Difference`, `Decision`, `differences.tsv` read and written |
| `Reads.scala` | the port and its plain values |
| `LiveReads.scala`, `AuthorField.scala` | the port over the bindings; a file page's author |
| `CachedReads.scala` | the port's answers on disk |
| `Collector.scala` | an activity's facts and notes |
| `Credits.scala`, `Newcomers.scala`, `Rules.scala` | whom works make an editor; who is new; an activity's counts (pure) |
| `Year.scala` | the joins, the three figures, the targets (pure) |
| `Retention.scala`, `WlxCache.scala` | cohorts; contest objects |
| `Report.scala`, `Labels.scala`, `ReportFiles.scala` | the texts; the languages; the folder |
| `Options.scala`, `Engine.scala` | a run's settings; the run |

Labels in `core/src/main/resources/…/bots/metrics/i18n/{en,uk,qqq}.json` (Task 11b). Command line,
`bots/metrics/cli/…/bots/metrics/cli/`: `CommandLine.scala`, `Main.scala`. Specs mirror the names. Test support in
core's tests: `FakeReads.scala`.

---

# Pull request 1: activities counted

### Task 1: The projects and the metrics' ids

**Files:** Modify `build.sbt` (after `botsPopularCli`; the `bots` aggregate). Create `Metric.scala`, `MetricSpec.scala`.

**Interfaces:**
- Produces: projects `botsMetrics` (`bots/metrics/core`, on `botsCommon % "compile->compile;test->test"`,
  `extWikimedia`, `tablesCore`) and `botsMetricsCli` (`bots/metrics/cli`, on
  `botsMetrics % "compile->compile;test->test"`, `cli`, `dumpsCore` for `CacheFolder`; jar `mediawiki4s-metrics.jar`, main class
  `ua.org.wikimedia.mediawiki4s.bots.metrics.cli.Main`), settings as `botsPopular` and `botsPopularCli`. The assembly
  merge strategy moves to a shared `lazy val botJar: Seq[Setting[?]]` used by both jars.
- Produces:

```scala
enum Metric:
  case Participants, Editors, NewEditors, ReturningEditors, NonEditors, Files, Objects, ObjectsFirst,
    Organisers, Partnerships
  case PagesCreated(project: String)
  case PagesImproved(project: String)
  case Other(name: String)
  def id: String          // participants, new_editors, objects_first, pages_created:wikipedia, …
  def mayBeTyped: Boolean // false for Participants and ReturningEditors
object Metric:
  def of(id: String): Either[String, Metric]
```

- [ ] **Step 1: Write `MetricSpec`**: `Metric.of(m.id) shouldBe Right(m)` for every case (project `wikipedia`);
  `of("course_completed") shouldBe Right(Other("course_completed"))`; `of("pages_created")` is a `Left` saying it needs
  a project; `of("Course completed")` is a `Left` (an id is `[a-z][a-z0-9_]*`).
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *MetricSpec"`: fails to compile.
- [ ] **Step 3: Add the projects and `Metric`.**
- [ ] **Step 4:** the same command passes, and `sbt botsPopularCli/assembly` still builds.
- [ ] **Step 5: Commit** `Metrics bot: the projects and the metrics' ids`.

### Task 2: The register

**Files:** Create `Register.scala`, `RegisterSpec.scala`.

**Interfaces:**
- Consumes: `Metric.of`; `tables.Tsv.records`, `Field`, `ReadError`, `ReadOptions(Some('#'), true)`.
- Produces:

```scala
type Checked[A] = Either[Vector[ReadError], A] // every problem of a file, in line order
enum Listed { case Created, Improved, Auto }
enum Reading:
  case Category(title: String, listed: Listed)
  case Template(title: String, listed: Listed)
  case PeopleCategory(title: String)
  case PeoplePage(title: String)
  case Accounts(file: Path, names: Vector[String])
  case Typed(metric: Metric, value: Long)
  case Wlx(folder: Path, campaign: String)
final case class Source(line: Long, wiki: String, reading: Reading) // wiki "" for typed, accounts, wlx
final case class Activity(id: String, name: String, programme: String, start: LocalDate, end: LocalDate,
    cohort: Boolean, within: Option[String], sources: Vector[Source])
final case class Period(from: Instant, until: Instant): // until is not in it
  def contains(at: Instant): Boolean
object Period:
  def of(activity: Activity, zone: ZoneId): Period
  def daysBefore(activity: Activity, days: Int, zone: ZoneId): Instant
final case class Register(activities: Vector[Activity]) { def of(year: Int): Vector[Activity] }
object Register { def read(file: Path): Checked[Register] }
object AccountName: // AccountName.scala
  def normal(name: String): Option[String] // None for a blank
  def isAddress(name: String): Boolean
  def isUnregistered(name: String): Boolean // an IP address or a temporary account
```

- [ ] **Step 1: Write `RegisterSpec`** on files in a temporary folder:
  - two rows of `marathon` (a category, a typed `organisers` of 12), the second with empty `name`…`within`, give one
    `Activity` with two sources;
  - rows that disagree on `end` give an error naming both lines;
  - one read of a file with a bad date (`25.01.2026`), an unknown `source`, `end` before `start`, a `within` naming no
    activity and a typed `participants` gives five errors, each with its line;
  - `counts` empty on a category or template is `Auto`; `cohort` other than `yes`, `no` or empty is an error;
  - `accounts` reads the file beside the register; a missing one is an error naming the register's line;
  - `normal`: `exampleUser`, `Example_User`, ` User:ExampleUser ` give `ExampleUser`, `Example User`, `ExampleUser`;
  - `wlx` value `data/cache:wlm-XX` splits at the last colon, its folder resolved beside the register;
  - `Period.of` for 1 to 31 October 2025 in `Europe/Kyiv` is `2025-09-30T21:00:00Z` until `2025-10-31T22:00:00Z`;
  - `of(2025)` keeps an activity from 20 December 2025 to 10 January 2026, `of(2026)` does not.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *RegisterSpec"` fails.
- [ ] **Step 3: Implement.** `normal` composes the letters (NFC), drops direction marks, makes one space of each run of
  spaces and `_`, strips `User:` in any case or in a wiki's own language, and gives the first code point its title
  case (not its upper case, which would change a Georgian letter). No message quotes a cell.
- [ ] **Step 4:** passes. **Step 5: Commit** `Metrics bot: the register of activities`.

### Task 3: Rules, scopes and decisions

**Files:** Create `RuleBook.scala`, `Decisions.scala`, their specs.

**Interfaces:**
- Consumes: `Checked`, `Activity`.
- Produces:

```scala
enum PhotoPerson { case Uploader, Author }
enum NewRule { case Wiki(days: Int); case Global(days: Int); case NoEditsBefore(days: Int) }
enum ImprovedRule { case Added(bytes: Long); case Net(bytes: Long); case Edits(n: Int) }
final case class Setting[A](value: A, compare: Vector[A], builtIn: Boolean)
final case class RuleSet(photoPerson: Setting[PhotoPerson], newEditor: Setting[NewRule],
    improved: Setting[ImprovedRule], smallGroup: Int)
object RuleSet { val CalibratedBytes = 1000L; val BuiltIn: RuleSet }
final class RuleBook { def of(activity: Activity): RuleSet; def used: Vector[(String, String, String, Boolean)] }
object RuleBook:
  val BuiltIn: RuleBook
  def read(file: Path, activities: Set[String], programmes: Set[String]): Checked[RuleBook]
enum RuleName(val id: String) { case PhotoPerson, New, Improved, SmallGroup } // "photo-person", "new", …
enum Verdict { case Count, LeaveOut } // "count", "leave-out"
final case class Difference(activity: String, rule: RuleName, account: String, value: String, compare: String,
    byValue: Boolean, byCompare: Boolean, detail: String)
final case class Decision(activity: String, rule: RuleName, account: String, verdict: Option[Verdict],
    reason: String) // a reason alone is a note, kept from run to run
object Decisions:
  def read(file: Path): Checked[Vector[Decision]]
  def table(differences: Vector[Difference], decisions: Vector[Decision]): String // the TSV
```

`used` is scope, rule, value, built in or not, for the report. The programmes a scope may name are those of the
register's column. A value's text form is the file's (`added:100`).

- [ ] **Step 1: Write the specs.** `RuleBookSpec`: with rows for everything, a programme and an activity, the
  narrowest wins, and an unset rule stays built in; `compare` `global:0,no-edits-before:7` reads as two; errors with
  lines for an unknown rule, an unknown scope, `wiki:-1`, a `compare` on `small-group`, one rule set twice for one scope,
  and a scope that is both an activity's and a programme's id. `DecisionsSpec`: an empty `decision` cell gives none;
  `Count` is refused with its line; two verdicts for one account, activity and rule are an error; `table` keeps a
  decision whose difference is gone (its other cells empty) and `read(table(…))` gives the decisions back.
- [ ] **Step 2:** both fail. **Step 3: Implement.** **Step 4:** both pass.
- [ ] **Step 5: Commit** `Metrics bot: configurable rules, differences and decisions`.

### Task 4: The port, its fake and its cache

**Files:** Create `Reads.scala`, `CachedReads.scala`, `CachedReadsSpec.scala`, `FakeReads.scala` (tests).

**Interfaces:**
- Consumes: `Period`.
- Produces (all values derive an upickle `ReadWriter`, ids through `json.IdCodecs`):

```scala
enum Actor { case Account(name: String); case Ip; case Temporary; case Hidden }
final case class PageRef(ns: Namespace, title: String)
final case class CategoryRead(pages: Vector[PageRef], subcategories: Int)
final case class ArticleFacts(id: PageId, title: String, redirect: Boolean, creator: Actor, created: Instant)
final case class ArticlesRead(found: Vector[ArticleFacts], missing: Int)
final case class Edit(actor: Actor, at: Instant, delta: Long, reverted: Boolean, restores: Boolean)
final case class FileFacts(title: String, uploader: Actor, uploaded: Option[Instant], author: Option[String])
final case class AccountFacts(name: String, registered: Option[Instant], bot: Boolean)
trait WikiReads:
  def category(title: String): CategoryRead
  def template(title: String): Vector[PageRef]
  def linkedUsers(page: String): Vector[String]
  def articles(titles: Vector[String], period: Period): ArticlesRead
  def edits(article: String, period: Period): Vector[Edit]
  def files(category: String, withAuthor: Boolean): Vector[FileFacts]
  def accounts(names: Vector[String]): Map[String, AccountFacts] // a name the wiki lacks is absent
  def editedIn(name: String, period: Period): Boolean
trait Wikis:
  def apply(wiki: String): WikiReads
  def registeredGlobally(name: String): Option[Instant]
  def editedAnywhereBefore(name: String, at: Instant): Option[Boolean] // None: no unified account to ask
final class CachedReads(under: Wikis, folder: Path, now: () => Instant, keep: Boolean) extends Wikis:
  def oldestRead: Option[Instant] // the report's "counted on"
```

- [ ] **Step 1: Write `CachedReadsSpec`** over a `FakeReads` that counts its calls: a second equal read asks nothing;
  after 24 hours it asks again, and with `keep = true` it does not; `files(c, false)` and `files(c, true)` are kept
  apart; a file cut short reads as absent and is written anew; an exception of the port is not kept; no file name
  holds a title or an account.
- [ ] **Step 2:** fails. **Step 3: Implement**: one gzip JSON file per read, named by the SHA-256 of wiki, method and
  arguments, holding the instant and the value, written to a `.part` and moved in.
- [ ] **Step 4:** passes. **Step 5: Commit** `Metrics bot: the port to the wikis and its cache`.

### Task 5: The port over the bindings

**Files:** Create `LiveReads.scala`, `AuthorField.scala`, their specs.

**Interfaces:**
- Consumes: `Wikis`, `WikiReads`; `Sites.reader`, `Site.wikimediaWiki`, `BotConfig.forSite`.
- Produces: `final class LiveReads(open: Site => ReadingSite) extends Wikis, AutoCloseable` (each wiki opened once, on
  first use); `object AuthorField { def account(wikitext: String): Option[String] }`.

| method | reads |
|---|---|
| `category` | `CategoryMembers(title)`; members in `Namespace.Category` are counted, not listed |
| `template` | `EmbeddedIn`, namespaces main and talk |
| `linkedUsers` | `Links` with namespaces user and user talk; the name up to a `/` |
| `articles` | `Info()` by titles for id and redirect. Creation: for a period of at most 31 days `LogEvents` (`type` `create`, main namespace, the period's bounds), joined by `logpage`; for the rest `Revisions.historyById` oldest first with limit 1, `take(1)` |
| `edits` | `Revisions.history` in the period, oldest first, with `ids`, `timestamp`, `user`, `anon`, `temp`, `size`, `tags`; the first edit's parent size by `revIds`; `reverted` is the tag `mw-reverted`, `restores` one of `mw-undo`, `mw-rollback` and `mw-manual-revert` |
| `files` | `wiki.query.generator(CategoryMembers(…type file…)).prop(ImageInfo(timestamp ++ user ++ userhidden ++ anon ++ temp, iilimit 2))`; two versions: the last row of `ImageInfo.history`. With authors, also `Revisions(content)` |
| `accounts` | `Users.byNames`, `Users.MaxNames` at a time, `identity ++ registration ++ groups`; bot is the group `bot` |
| `editedIn` | `UserContribs` with the period's bounds, limit 1, `take(1)` |
| `registeredGlobally` | `GlobalUserInfo.byName` on `commons.wikimedia`; a date later than the read's start is CentralAuth's stand-in and gives `None` |
| `editedAnywhereBefore` | `GlobalUserInfo.merged`; for each account with edits, attached wiki by `url`, one `UserContribs` older than the instant; stops at the first; `None` when there is no unified account or it is hidden |

The API's bounds are inclusive, so a period's end is sent as `until` less one second.

- [ ] **Step 1: Write `LiveReadsSpec`** with `ScriptedBackend` as `WikiPageDirectorySpec` does, one case per row
  above with exact parameters, and: a source `Example`, `Template:Example` and `Шаблон:Example` (the wiki's own prefix,
  from `wiki.site.titleCodec`) each send `eititle=Template:Example`; a talk page's `PageRef` keeps its namespace;
  an article missing on the wiki adds to `missing`; an article in the creation log under another title is joined by
  id; a period of 32 days sends no `logevents`; a second version of a file gives the first version's uploader.
- [ ] **Step 2: Write `AuthorFieldSpec`**: `|author=[[User:ExampleUser|Example]]`, `|Author = {{U|ExampleUser}}`,
  `[[:uk:Користувач:ExampleUser/Photos]]` and `{{user at project|ExampleUser|wikipedia|uk}}` give `ExampleUser`; plain text,
  `{{Unknown|author}}`, no `Information` template and a user link outside the author parameter give `None`.
- [ ] **Step 3:** both fail. **Step 4: Implement.** `AuthorField` takes the parameter's text up to the next pipe of the
  template itself or its closing `}}`, then the first user link or user template in it.
- [ ] **Step 5:** both pass. **Step 6: Commit** `Metrics bot: reading the wikis through the bindings`.

### Task 6: An activity's facts and counts

**Files:** Create `Collector.scala`, `Rules.scala`, their specs.

**Interfaces:**
- Consumes: everything above.
- Produces:

```scala
final case class PageKey(wiki: String, id: PageId) { def project: String } // "wikipedia"; "commons" for Commons
final case class Article(wiki: String, facts: ArticleFacts, created: Boolean, edits: Vector[Edit])
final case class Photo(wiki: String, facts: FileFacts)
final case class FileKey(wiki: String, title: String) // one title on two wikis is two files
final case class Evidence(accounts: Map[(String, String), AccountFacts], // by wiki and name
    global: Map[String, Option[Instant]], editedBefore: Map[(String, Int), Option[Boolean]], // by name and days
    notPeople: Set[String])
enum Note:
  case NothingFound(line: Long); case Subcategories(line: Long, n: Int)
  case Bots(n: Int); case Unregistered(n: Int); case Hidden(n: Int) // by the chosen values only
  case Redirects(n: Int); case Missing(n: Int); case OtherPages(n: Int); case NoFile(n: Int)
  case CreatedAfter(n: Int); case CreatedOutsidePeriod(n: Int); case ImprovedUnedited(n: Int)
  case UndatedFiles(n: Int); case FilesOutsidePeriod(n: Int)
  case NewnessUnknown(n: Int); case UnknownAccounts(n: Int); case SignedUpOnly(n: Int)
final case class Collected(activity: Activity, zone: ZoneId, articles: Vector[Article], photos: Vector[Photo],
    signedUp: Set[String], evidence: Evidence, notes: Vector[Note]):
  val period: Period
final class Collector(wikis: Wikis, rules: RuleBook, decisions: Vector[Decision], notPeople: Set[String],
    zone: ZoneId):
  def collect(activity: Activity): Collected
final case class Comparison(rule: RuleName, value: String, compare: String, byValue: Int, byCompare: Int)
final case class ActivityCount(activity: Activity, editors: Set[String], newEditors: Set[String],
    signedUp: Set[String], created: Set[PageKey], improved: Set[PageKey], files: Set[FileKey],
    typed: Map[Metric, Long], comparisons: Vector[Comparison], differences: Vector[Difference],
    decisionsApplied: Int, decisionsIdle: Int, notes: Vector[Note]):
  def value(metric: Metric): Long // counted and typed together
object Rules { def count(collected: Collected, rules: RuleSet, decisions: Vector[Decision]): ActivityCount }
```

`Collector` first finds every candidate under the chosen and compared values, then asks `accounts` for them, and
`registeredGlobally` or `editedAnywhereBefore` only when a value of the activity's rules needs it.

- [ ] **Step 1: Write `RulesSpec`** on made-up `Collected` values:
  - an uploader inside the period is an editor, one a second after its end is not, though the file still counts;
  - the creator of a created article is an editor; another person adding 5,000 bytes to it is not;
  - on one improved article, edits of +60 and +50 pass `added:100`, +60 on each of two articles do not; +300 and −250
    pass `added:100` and fail `net:100`; a reverted +500 counts for nothing under any of the three values;
  - `wiki:0` with registration at the period's first instant is new, a second before is not, and is with `wiki:1`;
    with editors on two of the activity's wikis the earliest registration decides;
  - `photo-person` `author` credits the author, and the uploader where there is none; with `compare` it gives
    `Comparison(_, "uploader", "author", 2, 1)` and one `Difference` per account that differs, its detail the files, ten
    at most and `and 3 more`;
  - `leave-out` removes an editor from `editors` and `newEditors`; `count` on `new` for someone who is no editor adds
    nothing; `decisionsApplied` counts those that changed a set;
  - `signedUp` holds everyone who signed up; `value(NonEditors)` is those who did not edit, plus the typed;
  - `value(ReturningEditors)` is `editors` less new, `value(Participants)` editors and non-editors.
- [ ] **Step 2: Write `CollectorSpec`** on `FakeReads`: a talk page stands for its article; `Auto` gives created inside
  the period, improved before it, and `CreatedAfter` after it; articles listed as created but begun outside the
  period, and improved ones without an edit in it, count and are told; who was left out is told by the chosen values,
  whatever is compared; an article from a category and a template is one, created
  when either says so; redirects are left out and told; an empty category gives `NothingFound` with its line; bots
  by group and by `notPeople`, IP addresses and temporary accounts are left out and told; an unknown account stays an
  editor, not new, and is told, and so does one whose earlier edits cannot be known; with built-in rules the fake's global methods are never called.
- [ ] **Step 3:** both fail. **Step 4: Implement.** **Step 5:** both pass.
- [ ] **Step 6: Commit** `Metrics bot: an activity's facts and its counts`.

### Task 7: A run from the command line

**Files:** Create `Options.scala`, `Engine.scala`, `Report.scala`, `ReportFiles.scala`, `CommandLine.scala`, `Main.scala`,
their specs, `bots/metrics/README.md`. Modify `.github/workflows/build.yml` (the step `Bot jar` also builds this jar and
runs `--help`), `bots/README.md`, `CLAUDE.md` (the module, the known gaps).

**Interfaces:**
- Consumes: Tasks 2 to 6.
- Produces:

```scala
final case class Options(year: Int, register: Path, rules: Option[Path], decisions: Option[Path],
    notPeople: Option[Path], zone: Option[ZoneId], out: Path, cache: Path, keep: Boolean):
  def days: ZoneId // the zone given, else UTC
final case class Counted(year: Int, zone: Option[ZoneId], counts: Vector[ActivityCount],
    failed: Vector[(Activity, String)], notBegun: Vector[Activity], notFinal: Map[String, Option[Instant]],
    unknownDecisions: Int, rules: Vector[(String, String, String, Boolean)], countedOn: Instant,
    oldestAnswer: Option[Instant])
enum Outcome { case Done; case Incomplete; case Refused(errors: Vector[ReadError]) }
final class Engine(wikis: Wikis, tell: String => Unit, now: () => Instant) { def run(options: Options): Outcome }
object Report: // texts by file name
  def activities(counted: Counted): String
  def notes(counted: Counted, keptEarlier: Option[String]): String
  def people(counted: Counted): String
object ReportFiles { def write(folder: Path, files: Map[String, String]): Unit }
```

Options `--year --register --rules --decisions --not-people --zone --out --cache --keep`; the cache's default is
`CacheFolder.of("metrics", env)`. Exit status: 0 done, `ExitStatus.Failed` incomplete, `ExitStatus.Usage` refused.

- [ ] **Step 1: Write the specs.** `EngineSpec` on `FakeReads`: every error of every input file is told and no wiki is
  asked; an activity whose read throws is named with `SafeError`, the others are counted, the outcome is `Incomplete`
  and each file says `incomplete`; a run writes `activity-figures.tsv`, `notes.txt`, `local/people.tsv`, `local/differences.tsv`;
  given its own `differences.tsv` as `--decisions` it keeps the reasons; a register `activities.tsv` in the report's
  folder is left as it is, and a run that would write over an input file, by a link too, is refused; no account of the fake is in a file outside
  `local/` nor in a told line. `ReportFilesSpec`: a failed write leaves an earlier folder's files as they were.
  `CommandLineSpec`: the defaults, `--zone Nowhere` refused, `--help`.
- [ ] **Step 2:** they fail. **Step 3: Implement**; activities run wiki by wiki through `FanOut.each`, those that share
  a wiki in turn. **Step 4:** they pass, and `sbt test` passes whole.
- [ ] **Step 5: Write the README**: the input files with a made-up year, the rules, what stays local, running it.
- [ ] **Step 6: Commit** `Metrics bot: counting a year's activities from the command line`.

### Task 8: 2025 checked, and the threshold

**Files:** Modify `RuleBook.scala` (`CalibratedBytes`), `bots/metrics/README.md` ("Checked against 2025"). The register is
written outside the repository.

- [ ] **Step 1: Write the 2025 register** for Wikimarathon (25 January to 2 February), Wiki Loves Earth Ukraine (July,
  `within` the international one), Wiki Loves Earth International (from 1 May), Wiki Loves Monuments Ukraine (October),
  CEE Spring and Asian Month, from the wikis' public pages.
- [ ] **Step 2: Run it** with `compare` `author` for the two national photo contests. Expected, within 1% or explained:
  Wikimarathon 896 articles, 308 creators, 50 new; Monuments 271 uploaders, 264 authors, 109 new; Earth Ukraine 127 and
  51; Earth International 5,272 and 4,003.
- [ ] **Step 3: Calibrate** with `compare` `added:1,added:50,added:100,added:200,added:500,added:1000` on the two article
  campaigns; `CalibratedBytes` becomes the value with the least total distance from 63 and 38 people (the smaller of
  two equal ones).
- [ ] **Step 4: Write the figures**, without names, and each unexplained difference in the README; `sbt botsMetrics/test`.
- [ ] **Step 5: Commit** `Metrics bot: checked against 2025, the improved threshold set`; open pull request 1.

---

# Pull request 2: the year

### Task 9: Programmes, directions, targets

**Files:** Create `Affiliate.scala`, `AffiliateSpec.scala`.

**Interfaces:**
- Produces:

```scala
final case class Programme(id: String, name: String, direction: String, overlap: BigDecimal)
final case class Direction(id: String, name: String, people: BigDecimal, organisers: BigDecimal,
    partnerships: BigDecimal, partnershipsTo: Int)
enum Basis { case Method, Exact }
final case class Target(metric: Metric, programme: Option[String], target: Long, basis: Basis)
final case class Affiliate(programmes: Vector[Programme], directions: Vector[Direction], targets: Vector[Target])
object Affiliate { def read(programmes: Path, directions: Path, targets: Option[Path]): Checked[Affiliate] }
```

- [ ] **Step 1: Write `AffiliateSpec`**: the defaults (`overlap` 1, coefficients 1, `partnerships_to` 10, `basis` method);
  errors with lines for an unknown direction, an unknown programme of a target, a coefficient outside 0 to 1, an id
  given twice, one target given twice.
- [ ] **Step 2:** fails. **Step 3: Implement.** **Step 4:** passes. **Step 5: Commit** `Metrics bot: programmes,
  directions and targets`.

### Task 10: The year and its three figures

**Files:** Create `Year.scala`, `YearSpec.scala`.

**Interfaces:**
- Consumes: `ActivityCount`, `Affiliate`.
- Produces:

```scala
final case class People(returning: Long, newEditors: Long, nonEditors: Long):
  def editors: Long; def participants: Long
final case class Figures(people: People, organisers: Long, partnerships: Long)
final case class Exact(editors: Int, newEditors: Int, nonEditors: Int, typed: People)
final case class ProgrammeRow(programme: Programme, figures: Figures, content: Map[Metric, Long])
final case class TargetRow(target: Target, reached: Long, exact: Option[Long])
final case class YearCount(programmes: Vector[ProgrammeRow], sum: Figures, method: Figures, exact: Exact,
    content: Map[Metric, Long], targets: Vector[TargetRow], incomplete: Vector[String])
object Year:
  def method(subtotals: Vector[(Direction, Figures)]): Figures
  def count(counts: Vector[ActivityCount], affiliate: Affiliate, failed: Vector[Activity]): YearCount
```

Rounding is half up. A programme's editors are the sum × `overlap` to a whole number, its returning that less its
new; a direction's returning, new and non-editors are each × `people` to ten, organisers × `organisers` to ten,
partnerships × `partnerships` to `partnershipsTo`. An activity `within` another is left out of these sums and its typed
numbers too; its accounts and pages are in the exact figures and the content, but for the metrics that the other
types, whose number has them already.

- [ ] **Step 1: Write `YearSpec`.** Made-up subtotals, their totals worked out by hand:

```scala
"the affiliate's method" should "multiply each direction, round it and add the directions" in {
  val subtotals = Vector(
    direction(people = 0.9, organisers = 0.5, partnerships = 0.9, to = 10) ->
      Figures(People(1004, 306, 52), 33, 48),
    direction(0.8, 0.5, 0.8, 1) -> Figures(People(110, 0, 404), 30, 4)
  )
  val method = Year.method(subtotals)
  method shouldBe Figures(People(990, 280, 370), 40, 43)
  method.people.participants shouldBe 1640
}
```

  And on made-up activities: 200 editors of whom 10 new at `overlap` 0.5 give 90 returning; a person in two activities is
  1 in `exact` and 2 in `sum`; new in one of two is new; signed up in one and an editor in another is no non-editor;
  a page created in one campaign and improved in another is created only; a nested activity adds nothing to `sum` or
  `method` and its pages are in `content`; typed editors are in `sum` and in `exact.typed`, not in `exact.editors`; a
  programme's target is compared before the direction's coefficients; a failed activity is in `incomplete`.
- [ ] **Step 2:** fails. **Step 3: Implement.** **Step 4:** passes. **Step 5: Commit** `Metrics bot: the year in three
  figures, against its targets`.

### Task 11: The report

**Files:** Create `Labels.scala`, `labels/en.tsv`, `labels/uk.tsv`, `LabelsSpec.scala`. Modify `Report.scala`, `Options.scala`
(`programmes: Path`, `directions: Path`, `targets: Option[Path]`, `language: String`, option `--language`, default `en`),
`Engine.scala`, `CommandLine.scala`, their specs, the README.

**Interfaces:**
- Produces: `Report.wiki(year: YearCount, counted: Counted, rules: RuleBook, labels: Labels, today: LocalDate): String`,
  `Report.totals(year: YearCount): String`; `Labels.of(language: String): Either[String, Labels]`.

`report.wiki` holds, in order: totals against targets, the three figures for people, programmes, activities, the
compared rules, the rules and settings (those not built in marked), the number of decisions, the date counted. Tables
through `WikiTable`.

- [ ] **Step 1: Write the specs**: a golden `report.wiki` of the made-up year in English; every key of `en.tsv` is in
  `uk.tsv`; `--language xx` without a file is refused, naming those there are; a run before the year's end shows the day
  of the year and each target's share, one after it does not; `incomplete` stands beside every total that lacks an
  activity; no account of the fake is in the text.
- [ ] **Step 2:** fails. **Step 3: Implement.** **Step 4:** `sbt test` passes.
- [ ] **Step 5: Commit** `Metrics bot: the year's report as wikitext and data`.

### Task 11a: Hashtags

**Files:** Create `HashtagTool.scala`, `HashtagToolSpec.scala`. Modify `Register.scala`, `Metric.scala`, `Reads.scala`,
`CachedReads.scala` (its format goes up by one), `LiveReads.scala`, `Collector.scala`, `Rules.scala`, `Report.scala`, their
specs, `FakeReads`, `build.sbt` (`botsMetrics` on `dumpsCore` for `Http` and on `tablesCsv`), the README, `CLAUDE.md`.

**Interfaces:**
- Produces:

```scala
final case class TaggedEdit(page: PageRef, at: Instant, reverted: Boolean, restores: Boolean)
// WikiReads: the account's edits in the period whose summary has the tag, by its own contributions
def tagged(account: String, tag: Hashtag, period: Period): Vector[TaggedEdit]
// Wikis: what the hashtag tool has for the tag on that wiki in the period
def hashtagTool(wiki: String, tag: Hashtag, period: Period): ToolRead
final case class ToolRead(accounts: Vector[String], edits: Int)
```

`Hashtag` is an opaque type or a small class that checks the value (`#`, then letters, digits or `_`, not digits alone)
and matches a summary: the whole tag, any case, so `#ExampleWeek` is not found in `#ExampleWeek2026`. The tool's address is
`https://hashtags.wmcloud.org/csv/?query={tag without #}&project={host}&startdate={day}&enddate={day}`; its columns are
`Domain,Timestamp,Username,Page_title,Edit_summary,Revision_id`. It counts days in UTC: ask from the day before to the day
after, and keep the rows inside the period.

- [ ] **Step 1: Write the specs**: the tag's check and match; the CSV read by header, with a byte order mark, quoted
  summaries and no rows; an answer that is not that CSV fails the activity; the request holds nothing but the tag, the wiki
  and the days. On made-up activities: an account that signed up and whose edits the tool lacks is an editor, and the
  notes tell the lacking edits; one that only the tool names is read from the wiki; a reverted tagged edit makes nobody an
  editor; a small tagged edit does, whatever `improved` says; an article begun inside the days by a tagged account is
  created, an older one improved; a page of another namespace is an edit and no article; a hidden summary is no match.
- [ ] **Step 2:** fails. **Step 3: Implement.** **Step 4:** passes.
- [ ] **Step 5: Check by hand** on one campaign of 2026 with a hashtag whose organisers published its edits, people and
  pages; each difference explained. No name in the repository.
- [ ] **Step 6: Commit** `Metrics bot: campaigns followed by a hashtag`.

### Task 11b: The bots' texts in MediaWiki's i18n format

**Files:** Create in `bots/common` `Messages.scala`, `MessageText.scala`, `PluralForms.scala`, `MessagesSpec.scala`,
`MessagesBehaviours.scala`; in both bots `i18n/{en,uk,qqq}.json`, and the popular bot's `TextsSpec.scala`. Modify both
`Labels.scala`, their users and specs, `build.sbt` (`botsCommon` on `net.xyzsd.plurals:cldr-plural-rules`), both READMEs,
the design, `CLAUDE.md`. Delete `labels/*.tsv`.

**Interfaces:**
- Produces:

```scala
enum MessageValue { case Text, Number } // a plural goes by a Number only
trait MessageKey { def key: String; def values: Seq[MessageValue] }
type Value = String | Int | Long // of Messages
def load(anchor: Class[?], language: String): Messages
def apply(key: MessageKey, values: Messages.Value*): String // of a Messages
```

- [ ] **Step 1: Write the specs**: first the popular bot's whole output for three wikis, which passes on the old code;
  then the plural of 1, 2, 5, 11, 21, 22, 25 and 111 in Ukrainian and of 1 and 2 in English, a single number's own form,
  a value with markup, the fallback, texts that cannot be read; and what holds of every bot's files.
- [ ] **Step 2:** fails. **Step 3: Implement**; texts that wrote around a number get its plural. **Step 4:** passes.
- [ ] **Step 5: Commit** `Bots: texts in MediaWiki's i18n format, with plurals`.

### Task 12: A whole reported year, then the next

**Files:** Modify `bots/metrics/README.md`. The registers stay outside the repository.

- [ ] **Step 1: Complete the register of the reported year** with every programme: public sources where they exist, else
  the numbers its report typed.
- [ ] **Step 2: Run and explain** each figure that differs from the published total. The README says what the check
  showed about the bot, without names and without a figure that no public contest page gives.
- [ ] **Step 3: Write the next year's register** the same way, typed cells that only staff know left out and listed in a
  note to the owner, with that year's targets; run it.
- [ ] **Step 4: Commit** `Metrics bot: a whole year checked`; open pull request 2. Give the owner the new report, the
  differences and the list of missing numbers.

---

# Pull request 3: retention

### Task 13: Cohorts

**Files:** Create `Retention.scala`, `RetentionSpec.scala`. Modify `Engine.scala`, `Report.scala`, their specs, the README.

**Interfaces:**
- Consumes: `WikiReads.editedIn`, `ActivityCount`, `RuleSet.smallGroup`.
- Produces:

```scala
enum Kept { case NotYet; case Of(n: Int) }
final case class Group(people: Int, windows: Vector[(Int, Kept)]) // months and who edited
final case class Cohort(activity: Activity, newEditors: Group, returning: Group, smallGroup: Int)
object Retention:
  val Months: Vector[Int] = Vector(1, 3, 6, 12)
  def window(end: LocalDate, months: Int, zone: ZoneId): Period
  def follow(count: ActivityCount, wikis: Vector[String], reads: Wikis, zone: ZoneId, now: Instant): Cohort
```

`Report.retention(cohorts)` gives `retention.tsv`. Cohorts are the year's and the year before's activities with `cohort`
`yes`; the wikis are all those the register names.

- [ ] **Step 1: Write the specs**: `window` for an end of 30 November 2025 at 3 months starts on 28 February 2026 and
  lasts 30 days; a window that ends after `now` is `NotYet` and asks nothing; the wikis are asked in turn until one has
  an edit; one who only signed up is in no group; a group of 9 with `small-group` 10 is written `fewer than 10` without
  windows in `report.wiki` and `retention.tsv`, and one of 10 is shown; last year's cohort is in this year's report.
- [ ] **Step 2:** fails. **Step 3: Implement.** **Step 4:** `sbt test` passes.
- [ ] **Step 5: Check** Wikimarathon 2025 with `new` `wiki:2` and a register naming Ukrainian Wikipedia alone: of about 45
  new editors 3, 2 and 2 at 3, 6 and 12 months.
- [ ] **Step 6: Commit** `Metrics bot: retention of named cohorts`; open pull request 3.

---

# Pull request 4: contest objects

### Task 14: wlx's cache

**Files:** Create `WlxCache.scala`, `WlxCacheSpec.scala`. Modify `Collector.scala`, `Rules.scala` (`objects: Set[String]`,
`objectsFirst: Set[String]` in `Collected` and `ActivityCount`), their specs, the README.

**Interfaces:**
- Produces: `object WlxCache { def objects(folder: Path, campaign: String, year: Int): Either[ReadError, Objects] }`,
  `final case class Objects(pictured: Set[String], first: Set[String])`.

Files are `{campaign}-{year}-images.csv`, read with `Csv.records` by the column `monument_id`, whose ids are separated by
`;`. `first` is the ids in no earlier year's file of the folder.

- [ ] **Step 1: Write `WlxCacheSpec`** on made-up files: two ids in a cell are two objects, an empty cell none; an id
  of 2024 is pictured but not first in 2025; without the year's file the error names it; without any earlier file `first`
  cannot be told, which is an error, not "all of them".
- [ ] **Step 2:** fails. **Step 3: Implement.** **Step 4:** `sbt test` passes.
- [ ] **Step 5: Check** Wiki Loves Monuments Ukraine 2025: 7,230 objects.
- [ ] **Step 6: Commit** `Metrics bot: contest objects from wlx's cache`; open pull request 4.
