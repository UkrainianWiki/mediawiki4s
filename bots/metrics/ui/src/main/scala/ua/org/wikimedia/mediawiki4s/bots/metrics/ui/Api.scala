package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.{Instant, LocalDate}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.{Finding, Reached, ReachedTarget}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings.ProgrammeName
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.ListedSizes
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.ReportCodecs.given
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.ReportData
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.FailureKind
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run.*
import upickle.default.{ReadWriter, Writer, macroRW, readwriter}

/** Why a request was not done. It never holds a path. */
final case class Refusal(why: String) derives ReadWriter

/** A file a project may have: its role, its name and whether it is there. */
final case class FileView(role: String, file: String, there: Boolean) derives ReadWriter

/** The project as the page opens it. `settingsProblem` tells why `project.json` holds no settings,
  * when it does not, and `cannotCount` why no count can be started. `fromFolder` tells whether the
  * counts read the edit history files from a folder of dumps, and so download none.
  */
final case class ProjectView(
    name: String,
    settings: Settings,
    languages: Vector[String],
    files: Vector[FileView],
    years: Vector[Int],
    reports: Vector[Int],
    cannotCount: Option[String],
    settingsProblem: Option[String],
    fromFolder: Boolean
)

/** The table of one of the project's files. */
final case class DocumentView(
    role: String,
    file: String,
    columns: Vector[String],
    rows: Vector[TableRow]
)

/** A list of names, under the name by which it was asked. It holds accounts. */
final case class NamesView(file: String, text: String) derives ReadWriter

/** A problem of an input file. `role` is a [[Role]]'s id or a constant of
  * [[ProblemView$ ProblemView]]. `file` is the file's name without its folder, but for an accounts
  * file the name that the register gives it, which `api/names` takes as one encoded segment; only
  * one named by a whole path has its name alone. `folder` is where a file of a report lies in the
  * project's folder, as `report-2025/local`, and that of one of the budget; it is not told of any
  * other file.
  */
final case class ProblemView(
    role: String,
    file: String,
    folder: Option[String],
    line: Option[Long],
    column: Option[String],
    message: String
) derives ReadWriter

object ProblemView:

  /** A file of the report's folder. */
  val Report: String = "report"

  /** A list of accounts that the register names. */
  val Names: String = "names"

  /** A table of the published reports. */
  val Published: String = "published"

  /** A table of the budget. */
  val Budget: String = "budget"

  val Other: String = "other"

  /** The page's words for the engine's problems that advise the command line. */
  val WouldWriteOver: String =
    "a count would write its report over this file: keep it out of the report's folder, with no " +
      "link to it from there, and name an accounts file that you move anew in the register"
  val WouldLose: String =
    "this table holds decisions or notes of an earlier count, which a new count would lose: " +
      "rename it to differences.tsv, in the same folder, to count with them, or move it out of " +
      "that folder to count without them"

/** The names of the project's files that a count does not use until those of `missing` are there
  * too. It then writes no report of the year.
  */
final case class NotUsedView(files: Vector[String], missing: Vector[String]) derives ReadWriter

/** What a check found. `keptAside` tells that a table of an earlier count was kept aside and none
  * is in its place, whether or not it holds a decision. `notUsed` is no problem: a count can start.
  * `targetYears` are the years that a count can be compared with the targets of, ascending.
  */
final case class CheckView(
    problems: Vector[ProblemView],
    keptAside: Boolean,
    notUsed: Option[NotUsedView],
    targetYears: Vector[Int]
) derives ReadWriter

/** What a report lacks. `part` is how much it has of the activities that had begun; `partial` tells
  * whether a person left something out, `failed` whether something failed, and `laterEdits` whether
  * a person left out who stayed for an activity that is counted all the same.
  */
final case class LacksView(part: PartView, partial: Boolean, failed: Boolean, laterEdits: Boolean)

object LacksView:
  private[ui] def of(report: ReportData): LacksView =
    val withWhy = (report.notCounted ++ report.notFollowed).filter(_.why.nonEmpty)
    val (skipped, failed) = withWhy.partition(_.failure.contains(FailureKind.Skipped))
    val notCounted = report.notCounted.map(_.id).toSet
    LacksView(
      PartView.of(report),
      skipped.nonEmpty,
      failed.nonEmpty,
      report.notFollowed.exists(one =>
        one.failure.contains(FailureKind.Skipped) && !notCounted(one.id)
      )
    )

/** The report of a year. `report` is there when `state` is [[ReportView.Ready]], and `changed` then
  * has the keys of the inputs and settings that are not as they were counted
  * ([[ua.org.wikimedia.mediawiki4s.bots.metrics.run.Fingerprint Fingerprint]]). `files` are the
  * names that `files/{name}` gives now, and `newer` those of the report's files, `people.tsv` too,
  * that were changed after `report.json`, so that they may say something else. `certain` has the
  * targets that are reached whatever is counted beside what the report has
  * ([[ua.org.wikimedia.mediawiki4s.bots.metrics.count.Reached Reached]]). `lacks` tells what the
  * report is without, and `estimated` has by the id of each programme the metrics whose figure by
  * the affiliate's method is an estimate; the others are plain sums ([[ReportData.estimated]]).
  */
final case class ReportView(
    state: String,
    report: Option[ReportData],
    changed: Vector[String],
    files: Vector[String],
    newer: Vector[String],
    certain: Vector[ReachedTarget],
    lacks: Option[LacksView],
    estimated: Map[String, Vector[String]]
)

object ReportView:

  /** That of a report which is in memory alone, so without files. */
  private[ui] def inMemory(data: ReportData, changed: Vector[String]): ReportView =
    of(Some(data), changed, Vector.empty, Vector.empty)

  /** That of the `data` of a report, `None` for one that cannot be read. */
  private[ui] def of(
      data: Option[ReportData],
      changed: Vector[String],
      files: Vector[String],
      newer: Vector[String]
  ): ReportView =
    ReportView(
      if data.isEmpty then Old else Ready,
      data,
      changed,
      files,
      newer,
      data.fold(Vector.empty)(Reached.certain),
      data.map(LacksView.of),
      data.fold(Map.empty)(_.estimated)
    )

  val Ready: String = "ready"

  /** The folder has no `report.json` of its year that can be read: it is missing, broken, or of an
    * earlier version or another year.
    */
  val Old: String = "old"

/** The report of the last count, which is kept in memory since the year has one already: `existing`
  * tells how much that has, `None` when it cannot be read. The `report` has no files.
  */
final case class HeldReportView(report: ReportView, existing: Option[PartView])

/** The report of what a count that runs has so far, which is in no file: it says `waiting` of what
  * is not counted yet. `number` is the one that [[RunView.live]] tells.
  */
final case class LiveReportView(number: Int, report: ReportView)

/** An account of an activity; `countsAs` is the id of a metric, as `new_editors`. */
final case class PersonView(account: String, countsAs: String) derives ReadWriter

/** Whom an activity counted; nobody for one that the report's people lack. It holds accounts. */
final case class PeopleView(activity: String, people: Vector[PersonView]) derives ReadWriter

/** One thing found of an account: `date` the ISO day that the `kind` is about, `works` the first of
  * its files or articles as one text, and `more` how many others there are.
  */
final case class FoundView(kind: String, date: Option[String], works: String, more: Int)
    derives ReadWriter

object FoundView:

  private val Registered = "registered"

  /** No wiki of the activity tells the day. */
  private val RegisteredUnknown = "registered-unknown"

  /** A wiki of the activity has the account without a day, as one of long ago. */
  private val RegisteredLongAgo = "registered-long-ago"

  /** The day that another wiki tells of an account that one has as of long ago. */
  private val RegisteredElsewhere = "registered-elsewhere"
  private val Unified = "unified"
  private val UnifiedUnknown = "unified-unknown"

  /** Whether the account edited before the day; `EditedUnknown` when it is not known. */
  private val Edited = "edited"
  private val NotEdited = "not-edited"
  private val EditedUnknown = "edited-unknown"
  private val Works = "works"

  val Kinds: Vector[String] = Vector(
    Registered,
    RegisteredUnknown,
    RegisteredLongAgo,
    RegisteredElsewhere,
    Unified,
    UnifiedUnknown,
    Edited,
    NotEdited,
    EditedUnknown,
    Works
  )

  private[ui] def of(finding: Finding): Vector[FoundView] =
    def on(kind: String, day: LocalDate) = FoundView(kind, Some(day.toString), "", 0)
    def undated(kind: String) = FoundView(kind, None, "", 0)
    finding match
      case Finding.Registered(day, true) =>
        undated(RegisteredLongAgo) +: day.map(on(RegisteredElsewhere, _)).toVector
      case Finding.Registered(day, false) =>
        Vector(day.fold(undated(RegisteredUnknown))(on(Registered, _)))
      case Finding.Unified(day) =>
        Vector(day.fold(undated(UnifiedUnknown))(on(Unified, _)))
      case Finding.Edited(before, known) =>
        val kind = known.fold(EditedUnknown)(edited => if edited then Edited else NotEdited)
        Vector(on(kind, before))
      case Finding.Works(titles, more) => Vector(FoundView(Works, None, titles, more))

/** What two values of a rule, `value` and `compare`, say of an account: `byValue` and `byCompare`
  * whether each counts it. `detail` is what the bot wrote of it, in English, and `found` the same
  * as data, empty when that text tells something else.
  */
final case class ComparedView(
    value: String,
    compare: String,
    byValue: Boolean,
    byCompare: Boolean,
    detail: String,
    found: Vector[FoundView]
) derives ReadWriter

object ComparedView:

  private[ui] def of(found: Difference): ComparedView =
    ComparedView(
      found.value,
      found.compare,
      found.byValue,
      found.byCompare,
      found.detail,
      Finding.read(found.rule, found.detail).flatMap(FoundView.of)
    )

/** An account on which a person decides for one rule of one activity, with every value compared,
  * none for a decision that meets no difference now. `wikis` are those to look at its edits on,
  * `rule` is the id of a rule and `verdict` the word of one. `canDecide` is false for a named
  * editor, on whom there can be a reason and no verdict: `lists` are those that may name that
  * account, empty for any other rule. `activityName` is `None` and `programme`, an id, empty when
  * nothing tells them. It holds an account.
  */
final case class CardView(
    activity: String,
    activityName: Option[String],
    programme: String,
    wikis: Vector[String],
    rule: String,
    account: String,
    compared: Vector[ComparedView],
    verdict: Option[String],
    reason: String,
    canDecide: Boolean,
    lists: Vector[EditorList]
) derives ReadWriter

object CardView:

  given ReadWriter[EditorList] = macroRW

  /** The cards of `file`: those with a difference in the file's order, then the others. `about`
    * tells of an activity for a rule.
    */
  private[ui] def of(
      file: DifferencesFile,
      about: (String, RuleName) => AboutActivity
  ): Vector[CardView] =
    val differences = file.differences.groupBy(Decisions.key)
    val decided = file.decisions.map(decision => Decisions.key(decision) -> decision).toMap
    val keys = file.differences.map(Decisions.key) ++ file.decisions.map(Decisions.key)
    keys.distinct.map { case key @ (activity, rule, account) =>
      val of = about(activity, rule)
      val decision = decided.get(key)
      CardView(
        activity,
        of.name,
        of.programme,
        of.wikis,
        rule.id,
        account,
        differences.getOrElse(key, Vector.empty).map(ComparedView.of),
        decision.flatMap(_.verdict).map(_.word),
        decision.fold("")(_.reason),
        canDecide(rule),
        of.lists
      )
    }

  /** How many cards of `file` have a difference on which a person can decide and has not. */
  private[ui] def undecided(file: DifferencesFile): Int =
    val decided = file.decisions.filter(_.verdict.nonEmpty).map(Decisions.key).toSet
    file.differences
      .filter(found => canDecide(found.rule))
      .map(Decisions.key)
      .distinct
      .count(!decided(_))

  private def canDecide(rule: RuleName): Boolean = rule != RuleName.Named

/** The differences and decisions of a year's report. It holds accounts. `version` is that of the
  * file read, which a save gives back, and empty when there is none or it is not opened.
  * `undecided` counts the cards with a difference on which a person can decide and has not.
  * `notInFigures` tells that the decisions are not those that the report was counted with,
  * `hasMore` that the file holds what a save would not keep, `compares` whether a value is compared
  * in the year, also when the rules cannot be read, and `keptAside` that there is no table but one
  * of an earlier count that can be put back. A file that cannot be read has `problems` and no
  * cards.
  */
final case class DecisionsView(
    version: String,
    cards: Vector[CardView],
    undecided: Int,
    notInFigures: Boolean,
    hasMore: Boolean,
    compares: Boolean,
    keptAside: Boolean,
    problems: Vector[ProblemView]
) derives ReadWriter

/** The number that [[DecisionsView]] has as `undecided`, alone, so that it names nobody; `None`
  * without a report or a table that can be read.
  */
final case class UndecidedView(undecided: Option[Int])

/** What a person says on one card of the table's `version`. */
final case class DecisionRequest(
    version: String,
    activity: String,
    rule: String,
    account: String,
    verdict: Option[Verdict],
    reason: String
)

/** What a check asks. */
final case class CheckRequest(year: Int)

/** What a count asks. `targetsOf` is the year whose targets a person chose to compare with, `None`
  * for the year's own.
  */
final case class RunRequest(year: Int, keep: Boolean, history: Boolean, targetsOf: Option[Int])

/** The JSON of the API: how its answers are written and its requests read. */
object Api:

  private val YearKey = "year"
  private val TargetsOfKey = "targetsOf"

  given ReadWriter[Instant] = readwriter[String].bimap[Instant](_.toString, Instant.parse(_))
  given ReadWriter[Links] = readwriter[ujson.Value].bimap[Links](Links.json, Links.asked)
  given ReadWriter[Settings] = macroRW
  given ReadWriter[TableRow] = macroRW
  given ReadWriter[ProjectView] = macroRW
  given ReadWriter[DocumentView] = macroRW
  given ReadWriter[StepView] = macroRW
  given ReadWriter[ProgrammePlace] = macroRW
  given ReadWriter[ListedSizes] = macroRW
  given ReadWriter[RowsView] = macroRW
  given ReadWriter[ActivityStepView] = macroRW
  given ReadWriter[PassView] = macroRW
  given ReadWriter[ProgressView] = macroRW
  given ReadWriter[HistoryView] = macroRW
  given ReadWriter[RunActivity] = macroRW
  given ReadWriter[PartView] = macroRW
  given ReadWriter[UndecidedView] = macroRW
  given ReadWriter[RunView] = macroRW
  given ReadWriter[ReachedTarget] = macroRW
  given ReadWriter[LacksView] = macroRW
  given ReadWriter[ReportView] = macroRW
  given ReadWriter[LiveReportView] = macroRW
  given ReadWriter[HeldReportView] = macroRW

  def text[A: Writer](view: A): String = upickle.default.write(view)

  /** The settings in `body`; `None` for a body that does not hold them. */
  def settings(body: Vector[Byte]): Option[Settings] =
    parsed(body)(json =>
      Settings(json("zone").str, json("language").str, Links.asked(json("links")))
    )

  def checkRequest(body: Vector[Byte]): Option[CheckRequest] =
    parsed(body)(json => CheckRequest(year(json, YearKey)))

  def runRequest(body: Vector[Byte]): Option[RunRequest] =
    parsed(body)(json =>
      RunRequest(
        year(json, YearKey),
        json("keep").bool,
        json("history").bool,
        json.obj.get(TargetsOfKey).map(_ => year(json, TargetsOfKey))
      )
    )

  def decisionRequest(body: Vector[Byte]): Option[DecisionRequest] =
    parsed(body)(json =>
      DecisionRequest(
        json("version").str,
        json("activity").str,
        json("rule").str,
        json("account").str,
        json("verdict") match
          case ujson.Null => None
          case word       =>
            val verdict = Verdict.of(word.str)
            if verdict.isEmpty then throw IllegalArgumentException("a word that is no verdict")
            verdict
        ,
        json("reason").str
      )
    )

  /** The id of a reading that waits. */
  def readAsked(body: Vector[Byte]): Option[String] = parsed(body)(_("read").str)

  def pairRequest(body: Vector[Byte]): Option[PairRequest] =
    parsed(body)(json =>
      PairRequest(
        json("version").str,
        json("figures").str,
        ProgrammeName(json("name").str, unlessNull(json("direction"))(_.str)),
        unlessNull(json("programmes"))(_.arr.map(_.str).toVector)
      )
    )

  def directionPairRequest(body: Vector[Byte]): Option[DirectionPairRequest] =
    parsed(body)(json =>
      DirectionPairRequest(
        json("version").str,
        json("figures").str,
        json("name").str,
        unlessNull(json("directions")) { ids =>
          if ids.arr.sizeIs > 1 then
            throw IllegalArgumentException("a direction is one of the project's")
          ids.arr.headOption.map(_.str)
        }
      )
    )

  /** None that names no finding. */
  def explainRequest(body: Vector[Byte]): Option[ExplainRequest] =
    parsed(body)(json =>
      ExplainRequest(
        json("version").str,
        json("findings").arr
          .map(finding =>
            FindingRef(
              finding("key").str,
              unlessNull(finding("published"))(long),
              unlessNull(finding("counted"))(long)
            )
          )
          .toVector,
        json("reason").str
      )
    ).filter(_.findings.nonEmpty)

  /** The name of a workbook, `None` within for none. */
  def workbookAsked(body: Vector[Byte]): Option[Option[String]] =
    parsed(body)(json => unlessNull(json("file"))(_.str))

  private[ui] def unlessNull[A](json: ujson.Value)(read: ujson.Value => A): Option[A] =
    Option.unless(json.isNull)(read(json))

  /** A number as the API gives it: one too large for JavaScript is a text. */
  private def long(json: ujson.Value): Long =
    json.strOpt.fold(BigDecimal(json.num).toLongExact)(_.toLong)

  /** The id of the activity that something is said of. */
  def activityAsked(body: Vector[Byte]): Option[String] = parsed(body)(_("activity").str)

  /** An object that asks nothing more. */
  def nothingAsked(body: Vector[Byte]): Option[Unit] = parsed(body)(json => json.obj: Unit)

  /** What `read` takes of the JSON in `body`, by hand, since a derived reader takes `null` for a
    * text.
    */
  private[ui] def parsed[A](body: Vector[Byte])(read: ujson.Value => A): Option[A] =
    try Some(read(ujson.read(body.toArray)))
    catch case NonFatal(_) => None

  private[ui] def year(json: ujson.Value, key: String): Int =
    val number = json(key).num
    if number != number.toInt.toDouble then
      throw IllegalArgumentException("a year is a whole number")
    number.toInt
