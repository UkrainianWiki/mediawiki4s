package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import java.time.{DateTimeException, LocalDate}

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.RuleName

/** What was found of an account on which two values of a rule disagree. A differences file has its
  * [[text]], in English, and [[Finding.read]] gives it back from there.
  */
private[metrics] enum Finding:

  /** The earliest day `on` which a wiki of the activity registered the account, `None` when no wiki
    * tells one; `undated` when a wiki has it without a date, as one of long ago.
    */
  case Registered(on: Option[LocalDate], undated: Boolean)

  /** The day of the unified account; `None` when it is not known. */
  case Unified(on: Option[LocalDate])

  /** Whether the account edited any wiki before the day `before`; `None` when it is not known. */
  case Edited(before: LocalDate, known: Option[Boolean])

  /** The first of the files or articles, as one text, and how many `more` there are. */
  case Works(titles: String, more: Int)

  def text: String = this match
    case Registered(on, undated) =>
      // Either may be what decides, so both are said.
      val unknown =
        if undated then Some(Finding.LongAgo)
        else Option.when(on.isEmpty)(Finding.UnknownDate)
      s"registered ${(on.map(_.toString) ++ unknown).mkString(", ")}"
    case Unified(on) =>
      s"unified account registered ${on.fold(Finding.UnknownDate)(_.toString)}"
    case Edited(before, known) =>
      val edited = known match
        case Some(true)  => "edited"
        case Some(false) => "no edit"
        case None        => "not known whether edited"
      s"$edited before ${before.toString}"
    case Works(titles, 0)    => titles
    case Works(titles, more) => s"$titles${Finding.Separator}and ${more.toString} more"

private[metrics] object Finding:

  /** How many files or pages are named. */
  private val NamedWorks = 10
  private val Separator = "; "
  private val UnknownDate = "on an unknown date"
  private val LongAgo = s"$UnknownDate, so long ago"

  private val Day = """(\d{4}-\d{2}-\d{2})"""
  private val OnDay = s"registered $Day".r
  private val OnDayAndLongAgo = s"registered $Day, $LongAgo".r
  private val UnifiedOnDay = s"unified account registered $Day".r
  private val EditedBefore = s"edited before $Day".r
  private val NoEditBefore = s"no edit before $Day".r
  private val UnknownBefore = s"not known whether edited before $Day".r
  private val WithMore = raw"(.+)${Regex.quote(Separator)}and (\d+) more".r

  def works(titles: Vector[String]): Finding =
    Works(titles.take(NamedWorks).mkString(Separator), (titles.size - NamedWorks).max(0))

  /** The text of all `findings`, each once. */
  def text(findings: Vector[Finding]): String = findings.distinct.map(_.text).mkString(Separator)

  /** What `text` says of an account for `rule`; nothing when any of it is no text of a finding, as
    * all that is said for the rule `named`.
    */
  def read(rule: RuleName, text: String): Vector[Finding] = rule match
    case RuleName.New =>
      val read = text.split(Separator).toVector.map(ofNew)
      if read.contains(None) then Vector.empty else read.flatten
    case RuleName.PhotoPerson | RuleName.Improved | RuleName.Tagged =>
      text match
        case ""                                            => Vector.empty
        case WithMore(titles, more) if mayHaveMore(titles) =>
          more.toIntOption.map(Works(titles, _)).toVector
        case titles => Vector(Works(titles, 0))
    case _ => Vector.empty

  /** Whether there may be more than `titles`: only after so many is their number told, and with
    * fewer it is the end of a title. A title may hold the separator too, so there can be more
    * parts.
    */
  private def mayHaveMore(titles: String): Boolean =
    titles.split(Separator).length >= NamedWorks

  /** The texts that hold no day, each with its finding. */
  private val WithoutDay: Map[String, Finding] =
    Vector(Registered(None, undated = false), Registered(None, undated = true), Unified(None))
      .map(finding => finding.text -> finding)
      .toMap

  private def ofNew(text: String): Option[Finding] = text match
    case OnDay(on)           => day(on).map(at => Registered(Some(at), undated = false))
    case OnDayAndLongAgo(on) => day(on).map(at => Registered(Some(at), undated = true))
    case UnifiedOnDay(on)    => day(on).map(at => Unified(Some(at)))
    case EditedBefore(on)    => day(on).map(Edited(_, Some(true)))
    case NoEditBefore(on)    => day(on).map(Edited(_, Some(false)))
    case UnknownBefore(on)   => day(on).map(Edited(_, None))
    case other               => WithoutDay.get(other)

  private def day(text: String): Option[LocalDate] =
    try Some(LocalDate.parse(text))
    catch case _: DateTimeException => None
