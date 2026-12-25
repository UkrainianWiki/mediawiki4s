package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.metrics.ReportData
import upickle.default.{ReadWriter, Writer, macroRW, readwriter}

/** Why a request was not done. It never holds a path. */
final case class Refusal(why: String) derives ReadWriter

/** A file a project may have: its role, its name and whether it is there. */
final case class FileView(role: String, file: String, there: Boolean) derives ReadWriter

/** The project as the page opens it. `settingsProblem` tells why `project.json` holds no settings,
  * when it does not, and `cannotCount` why no count can be started.
  */
final case class ProjectView(
    name: String,
    settings: Settings,
    languages: Vector[String],
    files: Vector[FileView],
    years: Vector[Int],
    reports: Vector[Int],
    cannotCount: Option[String],
    settingsProblem: Option[String]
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
  * project's folder, as `report-2025/local`; it is not told of any other file.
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
  */
final case class CheckView(
    problems: Vector[ProblemView],
    keptAside: Boolean,
    notUsed: Option[NotUsedView]
) derives ReadWriter

/** The report of a year. `report` is there when `state` is [[ReportView.Ready]], and `changed` then
  * has the keys of the inputs and settings that are not as they were counted
  * ([[ua.org.wikimedia.mediawiki4s.bots.metrics.Fingerprint Fingerprint]]). `files` are the names
  * that `files/{name}` gives now, and `newer` those of the report's files, `people.tsv` too, that
  * were changed after `report.json`, so that they may say something else.
  */
final case class ReportView(
    state: String,
    report: Option[ReportData],
    changed: Vector[String],
    files: Vector[String],
    newer: Vector[String]
)

object ReportView:

  val Ready: String = "ready"

  /** The folder has no `report.json` of its year that can be read: it is missing, broken, or of an
    * earlier version or another year.
    */
  val Old: String = "old"

/** An account of an activity; `countsAs` is the id of a metric, as `new_editors`. */
final case class PersonView(account: String, countsAs: String) derives ReadWriter

/** Whom an activity counted; nobody for one that the report's people lack. It holds accounts. */
final case class PeopleView(activity: String, people: Vector[PersonView]) derives ReadWriter

/** What a check asks. */
final case class CheckRequest(year: Int)

/** What a count asks. */
final case class RunRequest(year: Int, keep: Boolean, history: Boolean)

/** The JSON of the API: how its answers are written and its requests read. */
object Api:

  private val YearKey = "year"

  given ReadWriter[Instant] = readwriter[String].bimap[Instant](_.toString, Instant.parse(_))
  given ReadWriter[Settings] = macroRW
  given ReadWriter[TableRow] = macroRW
  given ReadWriter[ProjectView] = macroRW
  given ReadWriter[DocumentView] = macroRW
  given ReadWriter[StepView] = macroRW
  given ReadWriter[RunActivity] = macroRW
  given ReadWriter[RunView] = macroRW
  given ReadWriter[ReportView] = macroRW

  def text[A: Writer](view: A): String = upickle.default.write(view)

  /** The settings in `body`; `None` for a body that does not hold them. */
  def settings(body: Vector[Byte]): Option[Settings] =
    parsed(body)(json => Settings(json("zone").str, json("language").str))

  def checkRequest(body: Vector[Byte]): Option[CheckRequest] =
    parsed(body)(json => CheckRequest(year(json)))

  def runRequest(body: Vector[Byte]): Option[RunRequest] =
    parsed(body)(json => RunRequest(year(json), json("keep").bool, json("history").bool))

  /** What `read` takes of the JSON in `body`, by hand, since a derived reader takes `null` for a
    * text.
    */
  private def parsed[A](body: Vector[Byte])(read: ujson.Value => A): Option[A] =
    try Some(read(ujson.read(body.toArray)))
    catch case NonFatal(_) => None

  private def year(json: ujson.Value): Int =
    val number = json(YearKey).num
    if number != number.toInt.toDouble then
      throw IllegalArgumentException("a year is a whole number")
    number.toInt
