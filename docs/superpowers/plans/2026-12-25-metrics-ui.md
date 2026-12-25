# Metrics Page Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `metrics ui` opens a local page that takes an affiliate's year from its files to a finished report:
check, count, results, decisions and, last, the register's editing.

**Architecture:** The engine tells typed events and writes `report.json`; `botsMetricsUi` serves a JSON API over
one project's folder and one run at a time; a Vue page built by Vite shows it and computes nothing itself. The
local server is shared with the popular bot in `botsUi`.

**Tech Stack:** Scala 3.9.0, sbt 1.13.1, upickle 4.4.1, the JDK's HTTP server, sbt-assembly 2.5.0; Vue 3.5.48,
`@wikimedia/codex` and `codex-icons` 2.9.0, banana-i18n 2.4.1, Vite 8.4.6, Vitest 5.1.2, vue-tsc 3.4.4.

**Spec:** `docs/superpowers/specs/2026-12-25-metrics-ui-design.md`

## Global Constraints

- Seven pull requests, as marked. None is merged without the owner's approval of that one. Pull request 1 may start
  at once; pull request 2 starts from `main` once the third pull request of
  `2026-12-24-edit-history-files.md` is merged, and its tasks are checked against the code as it then is.
- Direct style, no `F[_]`; CONTRIBUTING.md's style; warnings are fatal. Every Scala task ends with
  `sbt scalafmtAll scalafmtSbt "scalafixAll --check"` clean before its commit.
- Every figure, sum, mark and check is computed in Scala. TypeScript formats and lays out only.
- Account names appear only in the answers of `api/names/…`, `api/reports/{year}/people/…` and
  `api/reports/{year}/decisions`; never in `report.json`, an event, an error or the console.
- Made-up data only (`ExampleUser`, `example.org`); no person's name and no local path in any file or commit.
- The server: `127.0.0.1`, a random token in every address, the `Host` check, bodies of at most 1 MB. A changing
  request needs `Content-Type: application/json` (else 415). No answer or request holds a path.
- The page: no request to another host, no inline script, `Content-Security-Policy: default-src 'self'; img-src
  'self' data:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'` (Codex's stylesheet has `data:` images).
- npm: exact versions, `package-lock.json` committed, `npm ci --ignore-scripts`; Node 26 in `.node-version`.
- `sbt test` needs no Node. The built page is never committed.
- Commits end with `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`.

## Review Focus

- A register saved by a spreadsheet with a BOM and CRLF line ends: the lines shown are the file's own, and an edit
  keeps both. Pinned in Tasks 6 and 15.
- An accounts file or activity id with a space or in Cyrillic, which the address carries percent-encoded, is
  found. Pinned in Task 7.
- The bot is stopped or started again while the page is open: the page says that the bot is not running and
  polls no further, rather than showing a count that never ends. Pinned in Task 9.
- `Stop` during a long download of a history file: the last report is untouched, and the next count starts and
  downloads again. Pinned in Task 6.
- A reason with a tab, a line break or a quote is saved and read back without breaking the table. Pinned in Task 13.

## Files

Packages are below `ua.org.wikimedia.mediawiki4s`; `src/main/scala` and `src/test/scala` hold the usual folders.

| folder | file | holds |
|---|---|---|
| `bots/ui` (`bots.ui`) | `Http.scala`, `Server.scala`, `PercentText.scala`, `Browser.scala` | the shared local server |
| `bots/metrics/core` (`bots.metrics`) | `RunEvent.scala` | what a run tells |
| | `Marks.scala`, `YearNotes.scala` | taken out of `WikiReport`, for both reports |
| | `ReportData.scala`, `Fingerprint.scala` | `report.json`; what was counted from |
| `bots/metrics/ui` (`bots.metrics.ui`) | `ProjectFolder.scala`, `TableFile.scala` | the files by role; a TSV kept line by line |
| | `Workspace.scala` | the run in progress |
| | `Api.scala`, `Handlers.scala`, `Assets.scala`, `Ui.scala` | the answers' types, the routes, the built page, the start |
| `bots/metrics/web` | `src/api/`, `src/screens/`, `src/parts/`, `src/i18n/` | client and types; one component a screen; shared components; texts |

---

## Pull request 1: the shared server

### Task 1: `botsUi`

**Files:**
- Create: `bots/ui/src/main/scala/…/bots/ui/{Http,Server,PercentText,Browser}.scala`; `GuardSpec`, `ServerSpec`,
  `PercentTextSpec`, `BrowserSpec` in its tests, moved from `bots/popular/ui`
- Modify: `build.sbt` (project `botsUi` in `bots/ui`, settings as `botsPopularUi`, in the aggregate `bots`;
  `botsPopularUi` depends on it `compile->compile;test->test`), `bots/popular/ui` (`Http.scala` and `Server.scala`
  gone; `Form`, `Handlers`, `Ui`, `Pages` and their specs), `CLAUDE.md` (the modules' list)

**Interfaces:**
- Produces, in `bots.ui`:
  - `enum Method(val wire: String)`: `Get`, `Post`, `Put`
  - `final case class Request(method: Method, path: Vector[String], host: Option[String], contentType: Option[String], body: Vector[Byte])`
  - `Response(status, contentType, body: Array[Byte], headers)` as now, with `Response.html(status: Int, text: String)`
    in place of `page(status, Html)`, and a new `Response.json(status: Int, text: String)`
    (`application/json; charset=utf-8`); `asset`, `redirect`, `refused`, `notAllowed` as now
  - `trait Routes`, `Guard`, `Server.start(routes: Int => Routes, failed: Throwable => Unit): Server` as now
  - `PercentText.decoded(text: String): Either[String, String]` (from `Form`)
  - `Browser.desktop(tell: String => Unit): URI => Unit` (from `Ui.desktopBrowse`)
- `bots.popular.ui` keeps `Html`; `Form.fields(request: Request): Either[Response, Vector[(String, String)]]` is what
  `Handlers` calls first for a POST: 400 with today's text for a malformed form.

- [ ] **Step 1: Move the files and the specs with `git mv`, change the specs first.** In `GuardSpec`, `PUT` leaves
  the methods that are refused, `Allow` for a path that takes all is `GET, POST, PUT`, and:

```scala
it should "give the routes the body's bytes and its content type as they came" in {
  val body = "{\"reason\":\"причина\"}".getBytes(UTF_8).toVector
  sent("PUT", s"/$token/api/x", Some("application/json"), body)
  reached shouldBe Some(Request(Method.Put, Vector("api", "x"), own, Some("application/json"), body))
}
it should "not read the body of a request without the token or with another Host" // body is a by-name that fails
```

  In `ServerSpec`: a PUT with a Cyrillic JSON body arrives byte for byte; a body of `MaxBody + 1` bytes is 413 for
  POST and PUT. In the popular bot's `CountPagesSpec`: `PUT count` is 405 with `Allow: POST`; a form with raw UTF-8
  bytes and one percent-encoded give the same field; a malformed escape is 400.
- [ ] **Step 2:** `sbt "botsUi/test" "botsPopularUi/test"`. Expected: does not compile (`contentType`, `Put`).
- [ ] **Step 3: Implement.** `Server` passes the bytes on; its `ascii` moves into `Form.fields`. The guard's order
  of checks does not change.
- [ ] **Step 4:** `sbt "botsUi/test" "botsPopularUi/test" "botsPopularCli/test"`. Expected: all pass, no spec of the
  popular bot changed but for the new request type and the cases above.
- [ ] **Step 5:** Run `popular ui` once, open the page, start a count and stop the program: the page looks and acts as
  before. Commit: `Bots: the local server in a project of its own`. Open pull request 1.

---

## Pull request 2: the engine's data

### Task 2: Events instead of lines

**Files:** Create `RunEvent.scala`, `RunEventSpec.scala`. Modify `Engine.scala`, `HistorySource.scala`,
`bots/metrics/cli/…/Main.scala`, and the specs that build an `Engine` (`EngineSpec`, `EngineHistorySpec`,
`AcrossYearsSpec`, `HistorySourceSpec`, `ReadmeSpec`).

**Interfaces:**
- Produces: `enum RunEvent { def line: Option[String] }` with
  `Problem(error: ReadError)`, `Begun(activities: Vector[(String, String)])` (id and name of those to be counted;
  `line` is `None`), `HistoryUsed(version: String)`, `HistoryNotCovering(version: String, instead: String)`,
  `HistoryByMonth(wiki: String, instead: String)` (`instead` is the end of today's line, what the run goes without),
  `PickedUsed(wiki: String)`, `PickedOfChangedFile(wiki: String)`, `PickedOfMissingFile(wiki: String)`,
  `PickedNotKept(wiki: String, why: String)` (the four lines on the edits that an earlier run picked),
  `Downloading(file: String, size: Option[Long])`, `Reading(file: String)`, `NoHistory(why: String)`,
  `ListsRead(activity: String)`, `Counted(activity: String)`, `NotCounted(activity: String, why: String)`,
  `Writing`, `DifferencesChanged(newName: String)`, `SavedMeanwhile(aside: String)`, `DecisionsKept(aside: String)`,
  `OfEarlierRun(files: Vector[String])`, `Written`, `NotWritten(why: String)`, `NotPutBack(aside: String)`.
- `Engine(wikis, history, tell: RunEvent => Unit, now)` and `HistorySource(files, store, tell: RunEvent => Unit)`.
  `Main` prints `event.line`.

- [ ] **Step 1: Write `RunEventSpec`:** one assertion a case, the line copied from today's code, such as
  `Downloading("2026-11.xxwiki.2025.tsv.bz2", Some(240_000_000L)).line shouldBe Some("downloading 2026-11.xxwiki.2025.tsv.bz2, 240 MB")`
  and `Begun(Vector("a" -> "A")).line shouldBe None`. In `EngineSpec`, the fixture maps events to lines, so its
  expected lines stay untouched; add: `Begun` comes once, before any `Counted`, and lacks an activity that has not begun.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *RunEventSpec *EngineSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement.** No string is built in `Engine` or `HistorySource` for telling any more.
- [ ] **Step 4:** `sbt botsMetrics/test botsMetricsCli/test`. Expected: pass, with no expected line changed.
- [ ] **Step 5:** Commit: `Metrics bot: a run tells events`.

### Task 3: A check without a count

**Files:** Modify `Engine.scala`, `Register.scala`; test in `EngineSpec`, `RegisterSpec`.

**Interfaces:**
- Produces: `Engine.check(options: Options): Vector[ReadError]` in the companion, each `file` the whole path;
  `Register.years(rules: RuleBook): Vector[Int]`, every year in which `Register.of` counts an activity, ascending: one
  across the new year is in the years that the rule `year` gives it;
  `Engine.lastDifferences(out: Path): Option[Path]` becomes `private[metrics]`.

- [ ] **Step 1: Write the tests:**

```scala
"A check" should "give the problems a run refuses with, by whole path, and write nothing" in {
  val fixture = Fixture(Vector(row("photos", Commons, "categry", "Example photos")))
  val found = Engine.check(fixture.options)
  found.map(_.file).distinct shouldBe Vector(fixture.options.register.toString)
  found.map(_.line) shouldBe Vector(Some(2L))
  Files.exists(fixture.out) shouldBe false
  fixture.run() shouldBe Outcome.Refused(found.map(_.copy(file = "activities.tsv")))
}
it should "give none for files that a run takes" // empty, also with the affiliate's files
```

  `RegisterSpec`: activities of 2024-12-20 to 2025-01-10 and of 2026 give `Vector(2025, 2026)` by the built-in rules,
  `Vector(2024, 2026)` by `year = start` and `Vector(2024, 2025, 2026)` by `year = days`; a part goes with its whole.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *EngineSpec *RegisterSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement** over the private `inputs`. **Step 4:** the same command passes.
- [ ] **Step 5:** Commit: `Metrics bot: the input files checked without a count`.

### Task 4: The whole of differences.tsv

**Files:** Modify `Decisions.scala`; test in `DecisionsSpec`.

**Interfaces:**
- Produces:
  - `final case class DifferencesFile(mark: String, differences: Vector[Difference], decisions: Vector[Decision], hasMore: Boolean)`;
    `mark` is the leading `# incomplete…` line with its end, or `""`; `hasMore` when the file has other comments or
    columns of a person's own
  - its `text: String` and `decided(decision: Decision): DifferencesFile`, which replaces the decision of the same
    activity, rule and account, and removes it when verdict and reason are both empty
  - `Decisions.contents(file: Path): Checked[DifferencesFile]`; `Decisions.read` stays and shares its code

- [ ] **Step 1: Write the tests:** a table that the bot wrote, with its mark, two compared values for one account and a
  decision without a difference, gives the same bytes by `contents(file).map(_.text)`; `decided` puts the verdict on
  both rows of that account; clearing the decision without a difference drops its row; a comment and a column `mine`
  set `hasMore`; a verdict on a `named` row is refused as `read` refuses it, and a reason alone is kept; every problem
  `read` gives, `contents` gives.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *DecisionsSpec"` fails to compile. **Step 3: Implement.** **Step 4:** passes.
- [ ] **Step 5:** Commit: `Metrics bot: the differences read whole`.

### Task 5: `report.json`

**Files:** Create `Marks.scala`, `YearNotes.scala`, `ReportData.scala`, `Fingerprint.scala`, `ReportDataSpec.scala`,
`FingerprintSpec.scala`. Modify `WikiReport.scala`, `Report.scala`, `Engine.scala`, `bots/metrics/README.md` (the table
of files), the example files of `ReadmeSpec` if it lists them.

**Interfaces:**
- Produces:

```scala
enum Mark(val id: String):
  case Incomplete extends Mark("incomplete")
  case SoFar extends Mark("so-far")
  case AtLeast extends Mark("at-least")
  case AtMost extends Mark("at-most")
  case SeeNotes extends Mark("see-notes")

final case class FigureData(metric: String, value: Option[Long], marks: Vector[Mark])
final case class ActivityData(id: String, name: String, programme: String, start: LocalDate, end: LocalDate,
    within: Option[String], wikis: Vector[String], figures: Vector[FigureData], typed: Map[String, Long],
    marks: Vector[Mark], notes: Vector[String])
final case class NotCountedData(id: String, name: String, why: Option[String]) // None: not begun
final case class ElsewhereData(id: String, name: String, year: Int) // Counted.leftOut: whole in another year
final case class TargetData(metric: String, programme: Option[String], target: Long, basis: String,
    reached: FigureData, exact: Option[FigureData], percent: Option[Long])
final case class PeopleData(metric: String, sum: FigureData, method: FigureData, exact: FigureData)
final case class ProgrammeData(id: String, name: String, overlap: String, figures: Vector[FigureData])
final case class DirectionData(id: String, name: String, people: String, organisers: String,
    partnerships: String, partnershipsTo: String, figures: Vector[FigureData])
final case class ComparisonData(activity: String, rule: String, value: String, compare: String, byValue: Int, byCompare: Int)
final case class RuleData(scope: String, rule: String, value: String, builtIn: Boolean)
final case class YearData(day: Option[Int], days: Int, targets: Vector[TargetData], people: Vector[PeopleData],
    programmes: Vector[ProgrammeData], directions: Vector[DirectionData], content: Vector[FigureData],
    marks: Vector[Mark], notes: Vector[String])
final case class ReportData(format: Int, year: Int, countedOn: Instant, oldestAnswer: Option[Instant],
    keptAnswers: Boolean, historyVersion: Option[String], from: Map[String, String],
    activities: Vector[ActivityData], notCounted: Vector[NotCountedData],
    elsewhere: Vector[ElsewhereData], comparisons: Vector[ComparisonData],
    rules: Vector[RuleData], whole: Option[YearData])

object ReportData:
  val Format = 1
  val FileName = "report.json"
  def read(text: String): Option[ReportData] // None for another format or text that is no report
object Fingerprint:
  def of(options: Options): Map[String, String]
  def changed(now: Map[String, String], counted: Map[String, String]): Vector[String] // the keys, sorted
```

  An activity's `start` and `end` are the days counted (`firstCounted`, `lastCounted`). Its `marks` are those that the
  table of activities in `report.wiki` gives it: `Incomplete` also when its pages proofread were not counted, `SoFar`
  when it is not final. `rules` leaves out the rule `year` where `notes.txt` does (`Counted.isAcrossYears`).
  Each derives a `ReadWriter`; an `Option` is `null` when empty, an enum its `id`, a date ISO text.
- `Marks.of(year: YearCount, programmes: Option[Set[String]], metrics: Set[Metric], bound: Option[Bound]): Vector[Mark]`
  replaces the rules inside `WikiReport.remarks` and `bounded`. `YearNotes.of(year, counted, labels, name: String => String)`
  is what `WikiReport` tells of parts, typed numbers and coefficients (`heldNotes` and the notes of `programmes`), the
  wiki report passing `WikiTable.plain`, `report.json` the identity. `Report.notesOf(counted, count): Vector[String]`
  are an activity's lines of `notes.txt` without the leading `- `.
- Keys of `Fingerprint`: `register`, `accounts` (all accounts files, by their names in the register), `rules`,
  `not-people`, `programmes`, `directions`, `targets`, `decisions`, `zone`, `language`; a file not given has no key. A
  value is a SHA-256 in hex, but `zone` and `language` are the text. `decisions` hashes the sorted decisions that have
  a verdict; without any the key is missing, so no file and a file without decisions are the same.

- [ ] **Step 1: Write the tests.** `ReportDataSpec`, over the made-up year of `ReportSpec`:

```scala
"report.json" should "have the figures of totals.tsv, each with its marks" in {
  // For each row of Totals.of(year) with figure sum, method, exact or count: the same value, and Incomplete,
  // SoFar, SeeNotes, AtLeast and AtMost where the row's columns incomplete, final, see_notes and bound say so.
}
it should "write a figure that is not known as null, and a 0 as 0" in {
  json("activities")(0)("figures").arr.find(_("metric").str == "files").get("value") shouldBe ujson.Null
}
it should "name no account" in { for name <- accounts do text should not include name }
it should "be read back as it was written, and not when its format is another"
it should "have no year without the affiliate's files" // whole is null
```

  Over a year with an activity across the new year: by `days` its `start` and `end` are the days counted, and by `end`
  the earlier year has it in `elsewhere` with its year. One whose pages proofread were not counted is `Incomplete`.
  `EngineSpec`: the file is written beside the others, and is one of the names that an input file may not have
  (`overwritten`); a failed activity is in `notCounted` with its code, one that has not begun without.
  `FingerprintSpec`: nothing changed gives `Vector.empty`, also after a run that made `differences.tsv` and is given
  it; a changed accounts file gives `accounts`; a verdict gives `decisions`, a reason alone nothing; another zone
  gives `zone`; a removed `targets.tsv` gives `targets`.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *ReportDataSpec *FingerprintSpec *EngineSpec"` fails to compile.
- [ ] **Step 3: Move `Marks` and `YearNotes` out of `WikiReport`.** `sbt "botsMetrics/testOnly *ReportSpec *LabelsSpec"`
  passes with `report.wiki` and `totals.tsv` of the test resources unchanged.
- [ ] **Step 4: Implement the rest.** The fingerprint is taken before the inputs are read, where `earlier` is.
- [ ] **Step 5:** `sbt botsMetrics/test botsMetricsCli/test` passes. Commit: `Metrics bot: report.json, the report as
  data`. Open pull request 2.

---

## Pull request 3: check and count

### Task 5b: The engine after retention

The bot counts retention since its pull request #102: five new events, the file `retention.tsv`, and a run that is
incomplete when the editors of an activity cannot be followed, which `report.json` does not say yet.

**Files:** Modify `ReportData.scala`, `Engine.scala`, their specs `ReportDataSpec` and `EngineSpec`, and
`bots/metrics/README.md` where it lists what `report.json` holds.

**Interfaces:**
- Produces: `ReportData.notFollowed: Vector[NotCountedData]`, after `elsewhere`: the activities of `Cohorts.failed`, `why`
  always given. `Format` stays 1, since no released reader exists. The cohorts' figures are not in `report.json`: the page
  offers `retention.tsv`.

- [ ] **Step 1: Write the tests.** `ReportDataSpec`: a report with a failed cohort has its id, name and reason in
  `notFollowed`, and reads back the same; one without has an empty list. `EngineSpec`: a run whose cohort cannot be
  followed ends `Incomplete` and its `report.json` says why; a run whose last move, that of `report.json`, fails after
  decisions were kept aside tells `DecisionsKept` with the copy's name, once, and still ends `Incomplete`.
- [ ] **Step 2:** `sbt "botsMetrics/testOnly *ReportDataSpec *EngineSpec"` fails. **Step 3: Implement.** The copy is told
  whenever the differences' table was replaced (`LastNotMoved`), and not when nothing was.
- [ ] **Step 4:** `sbt botsMetrics/test botsMetricsCli/test` passes; the golden `report.wiki` and `totals.tsv` are unchanged.
- [ ] **Step 5:** Commit: `Metrics bot: report.json tells the editors not followed`.

### Task 6: The project's folder and the run

**Files:** Create project `botsMetricsUi` in `build.sbt` (on `botsMetrics` and `botsUi`, both
`compile->compile;test->test`; settings as `botsPopularUi`), `ProjectFolder.scala`, `TableFile.scala`,
`Workspace.scala` and a spec for each.

**Interfaces:**
- Consumes: `Engine.check`, `RunEvent`, `Register.years`, `Engine.lastDifferences`, `Fingerprint`.
- Produces:

```scala
enum Role(val id: String, val file: String):
  case Register extends Role("register", "activities.tsv")
  case Programmes extends Role("programmes", "programmes.tsv") // and Directions, Targets and Rules alike
  case NotPeople extends Role("not-people", "not-people.txt")
final case class Settings(zone: String, language: String) // "UTC", "en" when project.json is missing
final class ProjectFolder(folder: Path, cache: Path):
  def name: String
  def settings: Settings
  def save(settings: Settings): Either[String, Unit] // refuses an unknown zone or a language not in Labels.Languages
  def has(role: Role): Boolean
  def table(role: Role): Option[TableFile]
  def names(file: String): NamesFile // enum NamesFile: Found(text: String), Elsewhere, Missing
  def years: Vector[Int]
  def reports: Vector[Int]
  def report(year: Int, file: String): Option[Vector[Byte]] // only the report's own file names
  def options(year: Int, keep: Boolean, history: Boolean): Either[String, Options]
  def roleOf(file: Path): Option[Role]
final class TableFile: // Task 15 adds its text and its edits
  def columns: Vector[String]
  def rows: Vector[TableRow]
object TableFile:
  def read(text: String): TableFile
final case class TableRow(line: Long, cells: Vector[String]) // as many as the columns
final class Workspace(run: (Options, RunEvent => Unit) => Outcome, now: () => Instant):
  def start(options: Options): Boolean // false while one runs or something is being saved
  def stop(): Boolean                  // false when none runs or its report is being written
  def view: RunView
  def saving[A](act: => A): Option[A]  // None while a count runs
```

  `RunView(state, year, startedAt, step: Option[StepView(kind, file, size)], activities: Vector[RunActivity(id, name, state, why)], ended: Option[String], written: Boolean, messages: Vector[String])`;
  `state` is `idle`, `counting`, `stopping`, `writing` or `ended`; an activity's is `waiting`, `listed`, `counted` or
  `failed`; `ended` is `done`, `incomplete`, `refused`, `no-history`, `stopped` or `failed` (a throwable, told as
  `SafeError.describe` in `messages`).
- `StepView.kind` is `lists`, `download`, `read`, `count` or `later-edits`; `file` and `size` are there for a download, and
  `file` for a read. The events of an activity counted only for its retention (`CohortListsRead`, `CohortCounted`) change
  no activity's state, since `Begun` does not name it. `messages` has the `line` of every event that tells of something
  gone otherwise than asked (`HistoryNotCovering`, `HistoryByMonth`, `HistoryLacksWindows`, `PickedOfChangedFile`,
  `PickedOfMissingFile`, `PickedNotKept`, `CohortNotCounted`, `DifferencesChanged`, `SavedMeanwhile`, `DecisionsKept`,
  `OfEarlierRun`, `NotWritten`, `NotPutBack`, `NoHistory`). The match on `RunEvent` has no wildcard case.
- The report's own file names are `report.json`, `report.wiki`, `totals.tsv`, `activity-figures.tsv`, `retention.tsv` and
  `notes.txt`.
- `options` gives the affiliate's files when `programmes.tsv` and `directions.tsv` are both there, `out` as
  `report-{year}`, and `decisions` as that folder's `local/differences.tsv` when it exists.

- [ ] **Step 1: Write the specs.** `ProjectFolderSpec`: an empty folder has UTC and English and makes no file; the
  files are found by role; `names("signed-up.txt")` is `Found` when the register names it, `Missing` when it does not;
  `../x.txt`, an absolute path and a link that leads out of the folder are `Elsewhere` when the register names them;
  `report(2025, "local/people.tsv")` and `report(2025, "../activities.tsv")` are `None`; a bad zone in `project.json`
  is a `Left` of `options`. `TableFileSpec`: with a BOM, CRLF, a comment and a blank line before it, the first row has
  the line number that `Register.read` gives for a mistake there; a short row is filled with `""`; a table of a broken
  register still opens. `WorkspaceSpec`, with a run held by a latch:

```scala
it should "stop a count that waits in a download, and count again after" in {
  workspace.start(options) shouldBe true
  held.await() // the run told Downloading and blocks as sttp does
  workspace.stop() shouldBe true
  eventually(workspace.view.ended shouldBe Some("stopped"))
  workspace.start(options) shouldBe true
}
it should "not stop a count that writes its report"      // stop() is false after Writing, and the run ends done
it should "end a count that was asked to stop as it came to write, before it writes" // Writing's teller throws
it should "tell that an activity's editors were not followed, and leave its state counted"
it should "refuse a second count and a save while one runs"
it should "end as failed, with the class only, when the run throws"
```

- [ ] **Step 2:** `sbt botsMetricsUi/test` fails to compile.
- [ ] **Step 3: Implement.** A run is a virtual thread named `metrics-count`. `stop` sets `stopping` and interrupts under
  the lock that the `Writing` event takes; that event throws an `InterruptedException` when `stopping` is set.
- [ ] **Step 4:** the command passes. **Step 5:** Commit: `Metrics page: the project's folder and the run`.

### Task 7: The API

**Files:** Create `Api.scala`, `Handlers.scala`, `HandlersSpec.scala`, `ApiSamplesSpec.scala`,
`bots/metrics/web/src/api/samples/*.json`.

**Interfaces:**
- Consumes: Task 6; `bots.ui.{Request, Response, Routes}`.
- Produces: `final class Handlers(project: ProjectFolder, workspace: Workspace, cannotCount: Option[String], assets: Assets) extends Routes`
  (`Assets` as in Task 8: `trait Assets { def file(path: Vector[String]): Option[Response] }`), and:

| route | answer |
|---|---|
| `GET api/project` | `ProjectView(name, settings, languages, files: Vector[FileView(role, file, there)], years, reports, cannotCount)` |
| `PUT api/project/settings` | `Settings` in, `ProjectView` out; 422 with `Refusal(why)` |
| `GET api/documents/{role}` | `DocumentView(role, file, columns, rows)`; 404 for an unknown role, a missing file and `not-people`, which is a list of names |
| `GET api/names/{file}` | `NamesView(file, text)`, for an accounts file of the register and for `not-people.txt`; 404; 403 with `Refusal` when it lies elsewhere |
| `POST api/check` | `{year}` in, `CheckView(problems: Vector[ProblemView(role, file, folder, line, column, message)], keptAside: Boolean, notUsed: Option[NotUsedView(files, missing)])` |
| `POST api/runs` | `{year, keep, history}` in, 202 with `RunView`; 409 while one runs; 422 when it cannot start |
| `GET api/runs/current` | `RunView` |
| `POST api/runs/current/stop` | `RunView`; 409 when it cannot be stopped |

  A problem of the report's folder has the role `report`; its `file` is always a bare name. `keptAside` is true when
  the decisions are only in a `differences-before-…` file. Every refusal is JSON, `Refusal(why)`.

- [ ] **Step 1: Write the specs.** `HandlersSpec`: each row of the table; a changing request with
  `text/plain` is 415 and one whose body is no such JSON 400; `GET api/runs` is 405; `api/names/Учасники%20марафону.txt`
  finds that file (through `Guard`); no answer but `api/names` holds an account of the made-up project; no answer
  holds the folder's path. `ApiSamplesSpec` renders each view from made-up values, two-space JSON with a final
  newline, and compares it with `samples/{name}.json`; with `METRICS_SAMPLES_WRITE=1` in the environment it writes
  them instead. Samples: `project`, `project-empty`, `document-register`, `names`, `check-problems`, `check-none`,
  `run-idle`, `run-counting`, `run-ended-incomplete`, `refusal`.
- [ ] **Step 2:** `sbt botsMetricsUi/test` fails to compile. **Step 3: Implement** and write the samples.
- [ ] **Step 4:** the command passes without the variable. **Step 5:** Commit: `Metrics page: the API of check and count`.

### Task 8: The web project and the built page

**Files:** Create in `bots/metrics/web`: `package.json` (`private`, scripts `dev`, `build`, `check` = `vue-tsc --noEmit`,
`test` = `vitest run`), `package-lock.json`, `.node-version` (`26`), `tsconfig.json` (`strict`), `vite.config.ts`,
`index.html`, `src/main.ts`, `src/App.vue`, `src/api/{types,client}.ts`, `src/i18n/{en,uk,qqq}.json`,
`src/i18n/messages.ts`, their tests, `README.md` (developing, updating a package). Create `Assets.scala`,
`AssetsSpec.scala`. Modify `.gitignore` (`node_modules/`, `bots/metrics/web/dist/`).

**Interfaces:**
- Produces:
  - `Assets.resources: Assets`, over the resources `web/index.html` and `web/assets/{file}` of `bots.metrics.ui`; a
    segment that is not `[A-Za-z0-9._-]+` or is `..` gives `None`; `index.html` carries the policy of the Global
    Constraints; without a built page `GET` of the page is 503, `the page was not built: npm run build in bots/metrics/web`
  - `client.ts`: `class ApiFailure extends Error { kind: 'refused' | 'gone'; status?: number; why?: string }`
    (`gone`: no answer at all, or 404 or 421 without JSON, as after a restart), and `getProject()`, `putSettings(s)`,
    `getDocument(role)`, `getNames(file)`, `check(year)`, `startRun(year, keep, history)`, `getRun()`, `stopRun()`, all on
    relative addresses, each path segment through `encodeURIComponent`
  - `types.ts`: an interface for each view of `Api.scala`, field for field, the states as string unions
  - `messages.ts`: `msg(key: MessageKey, ...values: (string | number)[]): string`, `setLanguage(code)`, `language`; the first
    language is the browser's when it is `uk`, else `en`, and the choice is kept in the
    cookie `metrics-language`, since `localStorage` is kept for each port and the bot takes a new one at each start
  - `App.vue`: the project's name, the language's `CdxSelect`, `CdxTabs` with the tab in the address's hash

- [ ] **Step 1: Write the tests.** `samples.test.ts` assigns each sample, imported as JSON, to its type and checks the
  discriminating fields at run time (`satisfies`, so `npm run check` fails on a difference). `messages.test.ts`: the three
  files have the same keys; `uk` has three plural forms wherever `en` has a `PLURAL`; `msg` fills `$1` and shows markup in
  a value as text. `client.test.ts`: a rejected `fetch` and a 404 of plain text are `gone`; a 409 with JSON is
  `refused` with its `why`. `AssetsSpec`: the rules above.
- [ ] **Step 2:** `npm install` with the exact versions of the Tech Stack, `typescript`, `@vitejs/plugin-vue` 6.1.2,
  `@vue/test-utils` 2.6.0 and `jsdom`; TypeScript is the newest that `vue-tsc` 3.4.4 runs with (7.1.2 is current; take the
  newest 6 or 5 if it fails). `npm test` fails.
- [ ] **Step 3: Implement.** Vite: `base: './'`, output below
  `dist/ua/org/wikimedia/mediawiki4s/bots/metrics/ui/web`, no source maps; in development `/api` goes to the address
  in `METRICS_UI` with its token and with `changeOrigin`.
- [ ] **Step 4:** `npm run check && npm test && npm run build` and `sbt "botsMetricsUi/testOnly *AssetsSpec"` pass;
  `grep -rE "https?://" dist --include=*.html` finds nothing.
- [ ] **Step 5:** Commit: `Metrics page: the web project`.

### Task 9: The screen "Check and count"

**Files:** Create `src/screens/CheckScreen.vue`, `src/parts/{ProblemTable,RunProgress,SettingsDialog,NamesDialog}.vue`,
`src/state/{useProject,useCheck,useRun}.ts` and their tests; texts in the three language files.

**Interfaces:**
- Consumes: Task 8's client.
- Produces: `useRun(): { run, start(year, keep, history), stop(), gone }`, polling `getRun()` every second only while the
  state is `counting`, `stopping` or `writing`; `useProject(): { project, year, reload() }`, shared by all screens.

- [ ] **Step 1: Write the tests,** by role and label (`getByRole`-like queries through `@vue/test-utils`' DOM):
  - no register: says which file to make and that the columns are in the README
  - `check-problems`: one table a file, only the rows at fault, each message below its cell and tied to it by
    `aria-describedby`; "Show the whole table" shows every row; a problem without a line above the table; `Count` disabled with its reason in the text
  - "Check again", another year and `visibilitychange` to visible each check again; a check that ends after a newer one is dropped
  - `cannotCount`: the text of how to set `MEDIAWIKI4S_USER_AGENT` in place of the button
  - counting: a `CdxProgressBar` with a name, each activity's state as a word, the download with its size; `Stop`
    disabled once `writing`
  - ended as `incomplete`, `stopped`, `no-history`, `failed`: each has its message, and the first a link to the results
  - `gone` while counting: polling ends, and the page says that the bot is not running and to start it again
- [ ] **Step 2:** `npm test` fails. **Step 3: Implement.** "Use kept answers" is off here, and its help says that answers of
  up to a day are used without it; "Use the edit history files" is on. When `keptAside` is true the page says to rename
  the file to `differences.tsv`; Task 14 puts a button there.
- [ ] **Step 4:** `npm run check && npm test` pass. **Step 5:** Commit: `Metrics page: check and count`.

### Task 10: `metrics ui`, the jar and CI

**Files:** Create `Ui.scala`, `UiSpec.scala` in `botsMetricsUi`, `Counting.scala` in `botsMetricsCli`. Modify the command
line's `CommandLine.scala`, `Main.scala` and their specs, `build.sbt`, `.github/workflows/build.yml`,
`bots/metrics/README.md`, `CLAUDE.md`, the metrics design's non-goal "a web page".

**Interfaces:**
- Produces: `enum Invocation { case Count(options: Options); case Ui(folder: Path, browser: Boolean) }`, `CommandLine.parse(…): Either[Stop, Invocation]`
  (`ui` as the first word, then at most one folder, `.` without it, and the option `--no-browser`, which makes `browser`
  false; every other line is a count's as before);
  `Counting.run(options, env, backend, tell: RunEvent => Unit, warn: String => Unit): Outcome`, the wiring now in
  `Main.run`, used by both; `Ui.start(project, run, cannotCount, tell, browse): Server`.
- `metrics ui --no-browser` is for a program that shows the page itself, as the popular bot's desktop design has it: it opens
  no browser, prints the address, with its token, alone on a line of the standard output, and stops with status 0 when
  its standard input closes, whether or not a count runs. Every other line goes to the standard error. Without the
  option a closed standard input ends nothing, so that `nohup` or a service keeps serving.
- If the popular bot's own `--no-browser` (the branch `popular-native`) is on `main` by then, what the two bots share of it,
  the wait for the end of the input and the shutdown hook, moves to `botsUi` and both use it; else it is written there.
- The jar holds the built page and `web/licences.txt`; `botsMetricsCli/run` serves it too.

- [ ] **Step 1: Write the tests:** `ui` and `ui report-files` parse; `ui --no-browser` and `ui report-files --no-browser` give `browser = false`; `ui a b` and `ui --year 2025` are refused; the count's
  help and errors are unchanged but for naming `ui`. `UiSpec`: over loopback the page is served, a check and a count
  run through with `FakeReads` and leave a `report.json`, and a missing folder is a usage error. `MainSpec`: without a
  contact `ui` starts and `cannotCount` is set; with one it is not. With `--no-browser` nothing is opened, the standard
  output holds the address and its line end and nothing more, and the server stops when the input ends, also while a
  count runs; without the option an input already at its end stops nothing.
- [ ] **Step 2:** `sbt botsMetricsUi/test botsMetricsCli/test` fails to compile. **Step 3: Implement.** In `build.sbt` a task
  `metricsPage: File` runs `npm ci --ignore-scripts` and `npm run build` in `bots/metrics/web` when a file there, other than
  `node_modules` and `dist`, is newer than the last build, and fails with `the metrics page needs Node 26 and npm` when
  `npm` is missing. Its `dist` joins `assembly / fullClasspath` and the classpath of `run`, never `Compile / resources`.
  `licences.txt` is written by the build from the `package.json` and licence file of each package in the bundle.
- [ ] **Step 4:** `sbt test` passes with no `npm` on the `PATH`. `sbt botsMetricsCli/assembly`, then
  `jar tf bots/metrics/cli/target/mediawiki4s-metrics.jar | grep ui/web/` lists `index.html`, a script, a stylesheet and
  `licences.txt`.
- [ ] **Step 5: CI.** The job `build` gets `actions/setup-node`, pinned by commit as its neighbours, with
  `node-version-file: bots/metrics/web/.node-version` and npm's cache; a step runs `npm ci --ignore-scripts`,
  `npm run check` and `npm test`; the step "Bot jar" starts `ui --no-browser` on an empty folder with its input held
  open, reads the address from its standard output, gets the page and the script it names with 200, then closes the input
  and checks that it ends with status 0.
- [ ] **Step 6: By hand,** on a made-up project: a mistake corrected in an editor while the page is open, a count, a stop
  in a download, the keyboard alone, both languages, a window 400 px wide. The README has a section "The page" at its
  start, for a reader who knows no command line but that one.
- [ ] **Step 7:** Commit: `Metrics bot: metrics ui`. Open pull request 3.

---

## Pull request 4: results

### Task 11: The API of a report

**Files:** Modify `Api.scala`, `Handlers.scala`, `ProjectFolder.scala`, their specs, `types.ts`, `client.ts`; new samples.

**Interfaces:**
- Consumes: `ReportData`, `Fingerprint.changed`.
- Produces:

| route | answer |
|---|---|
| `GET api/reports/{year}` | `ReportView(state: "ready" \| "old", report: Option[ReportData], changed: Vector[String], files: Vector[String], newer: Vector[String])`: `files` the names that can be fetched now, `newer` the report's files changed after `report.json`, `people.tsv` among them; `old` for a folder without a `report.json` that can be read; 404 without a folder |
| `GET api/reports/{year}/files/{name}` | the file as `text/plain; charset=utf-8`; only `report.wiki`, `totals.tsv`, `activity-figures.tsv`, `retention.tsv`, `notes.txt`, and of these only what `files` has |
| `GET api/reports/{year}/people/{activity}` | `PeopleView(activity, people: Vector[PersonView(account, countsAs)])` from `local/people.tsv` |

  `client.ts` gets `getReport(year)`, `getReportFile(year, name)`
  and `getPeople(year, activity)`.

- [ ] **Step 1: Write the tests:** a counted project gives `ready` and no change; editing the register gives
  `Vector("register")`; a report from before `report.json` gives `old`; `files/people.tsv` and `files/local%2Fpeople.tsv`
  are 404; the people of one activity only, found by an id in Cyrillic. Samples `report-ready` (every mark, a figure that
  is not known, an activity that failed), `report-activities-only`, `report-old`, `people`.
- [ ] **Step 2:** `sbt botsMetricsUi/test` fails. **Step 3: Implement.** **Step 4:** it passes, and so does `npm run check`.
- [ ] **Step 5:** Commit: `Metrics page: the API of a report`.

### Task 12: The screen "Results"

**Files:** Create `src/screens/ResultsScreen.vue`, `src/parts/{Figure,TargetCards,PeopleTable,ProgrammeTable,DirectionTable,ActivityTable,ComparisonTable,CopyReport}.vue`
and tests; texts.

**Interfaces:**
- Consumes: Task 11; `useRun`, `useProject`.
- Produces: `Figure.vue` with the prop `figure: FigureData`: the number by `Intl.NumberFormat` of the page's language,
  "not known" for `null`, each mark as a word with its meaning in a `CdxPopover`.

- [ ] **Step 1: Write the tests:**
  - `Figure`: `null` reads "not known", 0 reads "0", `at-least` stands before the number, `incomplete` and `so-far`
    after it; each mark opens its meaning by keyboard
  - the order: targets, people, programmes, directions, activities, comparison; a target with its share and, for the
    year going on, the day of the year; a share is the API's `percent`, never computed
  - `changed`: one message that names the files, decisions or settings, with `Recount` (`keep` false)
  - an incomplete report: a warning at the top and beside the copy button
  - `keptAnswers` with an oldest answer over a day before `countedOn`: the advice to count once more without them
  - an activity opens to its notes and typed numbers; `getPeople` is asked only on "Show the people"
  - `report-activities-only`: names the files that are missing for a year; `report-old`: offers a count
  - copying: the wikitext reaches `navigator.clipboard`; when that fails, a text field with the text selected
- [ ] **Step 2:** `npm test` fails. **Step 3: Implement.** The files are links with `download`.
- [ ] **Step 4:** `npm run check && npm test` pass. By hand as in Task 10, and the page's figures of a made-up year read
  against its `report.wiki`, each one.
- [ ] **Step 5:** README and `CLAUDE.md`; commit: `Metrics page: results`. Open pull request 4.

---

## Pull request 5: decisions

### Task 13: The API of the decisions

**Files:** Modify `ProjectFolder.scala`, `Api.scala`, `Handlers.scala`, their specs, `types.ts`, `client.ts`; new samples.

**Interfaces:**
- Consumes: `Decisions.contents`, `DifferencesFile`, `Workspace.saving`, `Engine.lastDifferences`.
- Produces:

| route | answer |
|---|---|
| `GET api/reports/{year}/decisions` | `DecisionsView(version, cards: Vector[CardView], undecided: Int, notInFigures: Boolean, hasMore: Boolean, compares: Boolean, keptAside: Boolean)` |
| `PUT api/reports/{year}/decisions` | `{version, activity, rule, account, verdict: "count" \| "leave-out" \| null, reason}` in, `DecisionsView` out; 412 when `version` is not the file's; 409 while a count runs; 404 for no such card; 422 for a verdict on a `named` card |
| `POST api/reports/{year}/decisions/restore` | the last `differences-before-…` copied to `differences.tsv` when there is none; `DecisionsView`; 409 when there is one |

  `CardView(activity, activityName, wikis, rule, account, compared: Vector[ComparedView(value, compare, byValue, byCompare, detail)], verdict, reason, canDecide: Boolean)`:
  one for each activity, rule and account, `compared` empty for a decision without a difference, `canDecide` false for the
  rule `named`. `version` is the SHA-256 of the file's bytes. `undecided` counts the cards with a difference, `canDecide`
  and no verdict. `notInFigures` is `Fingerprint.changed` having `decisions`; `compares` whether `rules.tsv` has a compared
  value.
- `ProjectFolder.replace(file: Path, text: String): Unit`: a part file beside it, then an atomic move.

- [ ] **Step 1: Write the tests:** two compared values of one account are one card and one verdict writes both rows; a
  second save with the first `version` is 412 and changes no byte; a save keeps the `# incomplete` line; a reason
  `"a\tb\n\"c\""` comes back as `a b "c"`, and the file has as many lines as before; a cleared decision; `named` 422, with
  a reason alone 200; a restore, then none left to restore; the engine's next run takes the saved verdict and
  `notInFigures` is false after it. Samples `decisions`, `decisions-none`.
- [ ] **Step 2:** `sbt botsMetricsUi/test` fails. **Step 3: Implement.** The version is compared and the file replaced inside
  one `saving`. **Step 4:** it passes, and so does `npm run check`.
- [ ] **Step 5:** Commit: `Metrics page: the API of the decisions`.

### Task 13b: activities under the sections of the affiliate's report

Asked for by the owner on 2026-12-25: activities grouped one or two levels deep by the sections of their grants and reports.

**Rule.** The first level is the direction. The second is the programme's `section`, a new optional column of `programmes.tsv` (a text; the order of its first
rows is the order shown). In a direction where no programme has a section the second level is the programme; a programme without one beside others with one stands under its own
name after them. A report without programmes and directions, or one whose `report.json` is older, is shown flat as today.
Sections group what is shown and change no figure: no sums at a section (people overlap; only a direction has figures, by its coefficients), but the number of its
activities.

- Engine: `Programme.section: Option[String]`, read by `Affiliate`; `ProgrammeData.section: String | null` in `report.json` (absent read as none); the fingerprint
  must tell a changed section as it tells the other cells of the programmes. `report.wiki`: the table of activities gets heading rows (`! colspan`) for the two levels.
- Page: the table of activities on Results, one row group (`tbody`) per second level with a heading row `scope="rowgroup"`, each level opened and closed, all open at first; the
  list of activities while a count runs, grouped the same, with how many are done; one shared function `groupsOf`, which Task 14 uses for the filter by activity.
- A part (`within`) stays under its own programme. An activity whose programme is not in the table goes last, under a text that says so.
- README (the column, with an example), `types.ts`, samples, texts `en`, `uk`, `qqq`, `CLAUDE.md`. Made-up names only.

#### Second part: a counted activity shows its figures at once

Asked for by the owner on 2026-12-25. A commit of its own.

- Engine: `RunEvent.Counted` carries what the page needs of the `ActivityCount` (its shown figures; its `line` stays the same text, so the command line and logs do not change). The
  figures are made by the same code as `ActivityData.figures` in `ReportData`, never a second time. No account name in the event.
- `RunActivity.figures: FigureData[] | null`: there when `state` is `counted`. Marks that only the whole run can decide are not shown before the report is;
  "not final yet" is, when the count tells it.
- Page, while counting: under the groups each counted activity shows its main figures in one line (editors, new editors, pages created and improved, files; only those it has), all
  of them when opened. Those still waiting show their state as today. The row's height must not jump under the pointer, and a screen reader is not told each one: only
  the number done is announced, as now.
- The figures stay after the count ends without a report (stopped, failed), with a text that they are not saved. When the report is written, Results has them.
- A spec: the figures told at `Counted` are the ones of `report.json` of the same run.

#### Third part: what the lists gave

Asked for by the owner on 2026-12-25. With the second part's commit or its own.

- Engine: `RunEvent.ListsRead` carries what `Gathered` knows without another question to a wiki: how many articles are listed, files, people signed up, named editors, objects of a contest's
  page; and which hashtags or pages of a Wikisource are still to be looked for. Its `line` stays the same text. Numbers only: no account name in the event.
- These are sizes of lists, not results: an article listed may be left out later (not in the days, a redirect, missing), so the names must not be those of the report's metrics. "Listed:", never
  "created" or "editors". Check in `Gathered` which are distinct already; one that is not known then is not told.
- `RunActivity.listed`, `null` until told, of one shape whatever the source; an activity read without a plan has no `ListsRead` and goes from waiting to counted.
- Page: the line "Listed: 1,240 articles, 35 people signed up" in the place where the figures come, so that they replace it in the same row; an activity whose rows were all read and gave
  nothing says "Nothing listed", so that a wrong category or template is noticed early. Typed rows are no lists and are not told as nothing.

### Task 13c: how far a count has got

Asked for by the owner on 2026-12-25: a percentage, elapsed and estimated time instead of the spinner alone, and progress of single activities. After Task 13b.

**Rule.** Show what is measured as measured, and an estimate as an estimate. The bar never goes back and never says 100 % before the report is written; the time left is left out while
nothing supports it.

- Stages, in the order a run has them: lists, downloads, history files, activities, later edits, writing. A run leaves out those it does not have (no history, nothing to download, no cohort),
  which it knows at the latest when the plan is made. Each has a measured part done:
  - lists and activities: how many of how many;
  - downloads: bytes of all bytes of the files to fetch, told at most once a second;
  - history files: packed bytes read of each file's size (`HistoryPart`), over all files of the run. A read may stop early, at the end of the days: the file is then done;
  - later edits: windows of windows, as `LaterEdits` tells.
- Engine: the measures as `RunEvent`s that print no line (the command line's text stays as it is) or a port beside `tell`; a hook in `dumps/history` stays small and is never called for each row.
  Counting must not become slower: measure one read of a large kept file before and after, and give both in the report.
- The time: `RunTimes`, a small file in the cache folder with how long each stage and each activity took in the last whole count of that project and year (ids and seconds, no names; one that cannot be read is
  ignored; never an input of the report). With it, the weights of the stages and the time left are from the last count, corrected by this run's pace. Without it,
  the weights are fixed ones, the page shows the stage's own part, and the time left appears once a tenth of the activities (at least three) are counted, from their pace. Answers kept from
  before make a run much faster than the last one: the pace of this run wins as soon as there is one.
- `RunView.progress: { stage, done, of, unit, percent, secondsLeft: number | null, stages }`; `elapsed` from `startedAt` as today. The server computes it, not the page.
- Page: "Step 4 of 5: counting the activities, 23 of 87", a determinate `CdxProgressBar` (Codex 2.9.0: check that it has one; else an accessible `progress` element styled with its tokens), "about 45 %",
  "12 minutes so far, about 15 left"; the time left in rounded steps (under a minute, minutes, then five minutes), so that it does not flicker. The title of the browser's tab has the percentage. A
  screen reader is told a change of stage, not each percent.
- Single activities: while one is counted, its row says what is being read and how far, "reading articles, 400 of 1,240", from what the lists gave; where no total is known, the
  step alone, with no bar. Activities that wait for another on the same wiki are "waiting", not "counting": a state `counting` is new.
- Specs: over a scripted run the percent never falls and is below 100 until `Written`; a run without history, with nothing to download, with a failed activity and a stopped one; no time left without
  support; a broken `RunTimes` changes nothing.

#### Subtasks of a big activity

Asked for by the owner on 2026-12-25, for photo contests such as an international one of over 80,000 files.

- An activity's steps are told as a list, each `{ step, done, of | null, state }`, only those that its sources need: listing the category (`Wikis.category`), its files with their
  authors (`files`), the accounts (registration, bots), the edits of articles. They come from what `Collector` and `LiveReads` do, named once in the engine. The row on the page opens to them; for an
  activity being counted that has more than 5,000 pages it is open by itself, unless a person closed it.
- The bot reads a category flat: subcategories are only told in the notes, so there is nothing by country to show. The number of files is known beforehand from the
  binding `CategoryInfo`, one request; it is the total for listing and for the files ("about", since a redirect is left out later).
- A waiting activity says what it waits for when that is known: "waiting for Wiki Loves Earth 2025 (the same wiki)", since activities that share a wiki are read in turn.
- Tell steps at most once a second for each activity, from the collector through the port that the first part makes; an answer kept from before counts as done at once.

#### Plain words (the owner, 2026-12-25: "megabytes downloaded - it's technical"). Wins over the above

- No bytes, file names, versions or words of the engine in the progress ("lists", "history files", "windows", "cache", "plan"). Bytes are used only to compute the part done.
- The steps as a person sees them: "Finding the articles, photos and people", "Getting the wikis' edit history" (downloads and reading together: one step with a percentage), "Counting each activity",
  "Checking who kept editing", "Writing the report". An activity: "waiting", "found: 1,240 articles, 35 people signed up", "counting: photos, 31,500 of about 82,000", "checking the participants".
- What the technical texts told stays in the command line's output and, on the page, behind "Details", closed at first.
- Rewrite the existing texts of the step (`runTexts.ts`, `en`, `uk`, `qqq`) by the same rule.

### Task 14: The screen "Decisions"

**Files:** Create `src/screens/DecisionsScreen.vue`, `src/parts/{DecisionCard,DecisionFilters}.vue`, `src/state/useDecisions.ts`
and tests; modify `App.vue` (the tab with the number of undecided); texts.

**Interfaces:**
- Consumes: Task 13; `useRun().start(year, keep, history)`.
- Produces: `useDecisions(year)` with `cards`, `decide(card, verdict, reason)`, `restore()`, and `unsaved`, a map from a card
  to what was typed and refused with 412.

- [ ] **Step 1: Write the tests:**
  - a choice is sent at once, a reason when its field is left and only if it changed; saves go one after another, each
    with the version of the last answer
  - 412: the message says that the file was changed elsewhere, the cards are loaded anew, and the typed verdict and
    reason stand in the card with "Save again"
  - `named`: no buttons, the text to take the name off the list, a reason; not among the undecided
  - decisions without a difference are a list of their own
  - the filters by activity, rule and undecided; a card just decided stays in "undecided" until the filter is changed, so
    that nothing moves under the pointer
  - the link to the contributions is `https://{wiki}.org/wiki/Special:Contributions/{account}`, encoded, for each of the
    activity's wikis, `rel="noreferrer noopener"`, in a new tab
  - `Recount` starts with `keep` true and is disabled while a save is under way; during a count nothing can be edited
  - `compares` false: what a compared value is, with a row for `rules.tsv` to copy; `hasMore`: that a save drops
    comments and extra columns; `keptAside`: the offer to take the decisions back
- [ ] **Step 2:** `npm test` fails. **Step 3: Implement.** The check screen offers the same restore when its answer has
  `keptAside`. **Step 4:** `npm run check && npm test` pass; by hand as in Task 10, and with `differences.tsv` saved from a
  spreadsheet while a card is being edited.
- [ ] **Step 5:** README and `CLAUDE.md`; commit: `Metrics page: decisions`. Open pull request 5.

---

## Pull request 6: the register's editing

### Task 15: A table changed in place

**Files:** Modify `TableFile.scala`, `ProjectFolder.scala`, `Api.scala`, `Handlers.scala`, their specs, `Register.scala`
(`private[metrics] val Columns: Vector[String]`, the header in the README's order), `types.ts`, `client.ts`.

**Interfaces:**
- Produces:

```scala
enum TableEdit:
  case Change(line: Long, cells: Map[String, String])
  case Add(after: Option[Long], cells: Map[String, String]) // None: at the end
  case Remove(line: Long)
// Of a TableFile, whose read now keeps the BOM, the line end and every line as it is:
def text: String
def edited(edits: Vector[TableEdit]): Either[String, TableFile] // the lines are those before any edit
```

| route | answer |
|---|---|
| `PUT api/documents/register` | `{version, edits}` in, `DocumentView` with its new `version` out; 412, 409, 422 as the decisions; a missing file with `version` `null` is made with `Register.Columns` |
| `PUT api/names/{file}` | `{version, text}` in, `NamesView` out; a new file needs a name `[\p{L}\p{N}][\p{L}\p{N} ._-]*\.txt`; 403 outside the folder, for a role's file and for a file that is not `.txt` |

  `DocumentView` and `NamesView` get `version`.

- [ ] **Step 1: Write the tests:** `read(text).text == text` for a BOM, CRLF, LF, a last line with and without its end,
  comments, blank lines, short rows, trailing tabs and columns of a person's own; a changed cell changes its line
  alone, and a short row is filled only as far as that cell; an added row has the file's line end; edits of lines 5
  and 9 with line 7 removed land where they were meant; a cell with a tab or a line break, an unknown column and a
  line that is a comment are refused; the register made anew is read by `Register.read`.
  `HandlersSpec`: the routes above.
- [ ] **Step 2:** `sbt "botsMetricsUi/testOnly *TableFileSpec *HandlersSpec"` fails. **Step 3: Implement.**
- [ ] **Step 4:** `sbt botsMetricsUi/test` passes. **Step 5:** Commit: `Metrics page: the register saved in place`.

### Task 16: The screen "Register"

**Files:** Create `src/screens/RegisterScreen.vue`, `src/parts/{ActivityForm,SourceForm,NamesForm}.vue`,
`src/state/{useRegister.ts,sources.ts}` and tests; modify `App.vue`; texts.

**Interfaces:**
- Consumes: Task 15; `check(year)`.
- Produces: `sources.ts`: `cellsOf(source: string): { wiki: boolean; value: 'title' | 'hashtag' | 'file' | 'number' | 'text'; counts: string[] | 'metric' | null }`,
  the README's two tables of sources as data (with those that the third history pull request adds), an unknown source
  giving every cell as text; `useRegister()` with `activities` (rows grouped by `activity`), `save(activity)`, `remove(activity)`.

- [ ] **Step 1: Write the tests:**
  - only the changed cells of the changed rows are sent; `name`, `programme`, `start`, `end`, `cohort` and `within` go to the
    activity's first row, and stay as they are in its later ones
  - removing the first of several sources moves those six cells to the next row
  - another kind of source empties the cells it does not use, after asking when one held something
  - the id is made from the name in Latin letters, can be changed, and one already used is told before saving
  - after a save the check runs, and each problem stands at its field; a draft with problems stays saved
  - 412: as for the decisions, with what was typed kept
  - an accounts file is opened, made and saved from the source's form; one elsewhere is named and not opened
  - closing the tab with unsaved changes asks first
  - during a count the screen is for reading only
- [ ] **Step 2:** `npm test` fails. **Step 3: Implement.** The tab stands first when the project has no register.
- [ ] **Step 4:** `npm run check && npm test` pass; by hand as in Task 10, and a year's register made from nothing, counted,
  then opened in a spreadsheet, saved there and edited on the page again.
- [ ] **Step 5:** README, `CLAUDE.md`, and the design's known limits as built. Commit: `Metrics page: the register's
  editing`. Open pull request 6.

## Pull request 7: rules, programmes, directions and targets

Added by the owner on 2026-12-25. It uses what pull request 6 built; the design's section "5. Rules, programmes, directions and
targets" says what a person sees.

### Task 17: The other tables saved in place

**Files:** Modify `ProjectFolder.scala`, `Api.scala`, `Handlers.scala`, their specs, `RuleBook.scala` and `Affiliate.scala`
(each file's `Columns`, the header in the README's order, as `Register.Columns`), `types.ts`, `client.ts`.

**Interfaces:**
- Consumes: Task 15's `TableEdit`, `TableFile.edited`, the version and its status codes.
- Produces: `PUT api/documents/{role}` for `rules`, `programmes`, `directions` and `targets` too; `not-people` stays with `api/names`.
  `GET api/project` gives `rules: Vector[RuleForm]`, each `RuleForm(id, builtIn, values: Vector[ValueForm(word, takes: "days" | "bytes" | "edits" | "people" |
  null)], comparable: Boolean)`, written from `RuleName` and `RuleBook`, so that the page knows no rule by itself, and
  `acrossNewYear: Vector[String]`, the ids of the register's activities with days in two years.

- [ ] **Step 1: Write the tests:** every rule of `RuleName` that a rules file takes is a `RuleForm`, and every value a form can
  make is read by `RuleBook.read`; a changed cell changes its line alone in each of the four files; each file made anew
  is read by the engine; 412, 409 and 422 as for the register; `not-people` is 404 there; `acrossNewYear` has a part by its
  outermost whole. New samples.
- [ ] **Step 2:** `sbt botsMetricsUi/test` fails. **Step 3: Implement.** **Step 4:** it passes, and so does `npm run check`.
- [ ] **Step 5:** Commit: `Metrics page: rules, programmes, directions and targets saved in place`.

### Task 18: The screen "Rules and programmes"

**Files:** Create `src/screens/SetupScreen.vue`, `src/parts/{RuleCard,RuleValue,SmallTable}.vue`, `src/state/useTable.ts` and tests;
modify `App.vue`, `CheckScreen.vue` (each file of the list leads to where it is edited); texts.

**Interfaces:**
- Consumes: Task 17; `useRegister`, `check(year)`; Task 16's handling of a refused save.
- Produces: `useTable(role)` with `rows`, `save(edits)` and `unsaved`.

- [ ] **Step 1: Write the tests:**
  - a rule without a row shows the built-in value as such; choosing another adds one row with an empty `scope`; choosing the
    built-in one again removes that row, unless it has a compared value
  - an exception is one row with its `scope`, chosen by name from the programmes and activities; a second one for the same
    scope is not offered; no `compare` for a rule that takes none
  - `year` names the activities of `acrossNewYear`, and says that an activity counted in another year is not in this one's report
  - a value the forms do not know is shown as it is written, and stays until a person changes it
  - a target's metric and programme, and a programme's direction, are choices; a coefficient is a decimal in the form the engine
    reads, whichever sign the page's language uses
  - removing a programme or direction that a row elsewhere names says where first
  - after a save the check runs, and each problem stands at its field; 412 keeps what was typed; nothing can be edited during a count
- [ ] **Step 2:** `npm test` fails. **Step 3: Implement.**
- [ ] **Step 4:** `npm run check && npm test` pass; by hand as in Task 10, and the four files of a year made from nothing on the page,
  counted, opened and saved in a spreadsheet, and edited on the page again.
- [ ] **Step 5:** README, `CLAUDE.md`, and the design's known limits as built. Commit: `Metrics page: rules and programmes`. Open pull request 7.

## After pull request 7: a desktop app

Decided by the owner on 2026-12-25, and no part of the seven pull requests above. The design's section "After the seven pull
requests" says what it is and what is open. It starts with these, in this order, each needed for the next:

1. A trial, kept out of the repository: the metrics bot's jar compiled with the popular bot's `native-image` options, a
   year counted by it and by the jar, over the same kept edit history files. The reports must be the same bytes, but for
   the times in them; time and memory are written down.
2. A short design from what the trial showed, approved by the owner.
3. A plan of its own, with the popular bot's app and the workflow `Native` as the model.
