package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.time.{Instant, LocalDate}

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.Messages
import upickle.default.{ReadWriter, read as readJson, readwriter, write, writeJs}

import InstantCodec.given
import ReportCodecs.given

/** How the values of `report.json` that are no case classes are written: a mark as its id, a day as
  * ISO text.
  */
private[metrics] object ReportCodecs:

  given ReadWriter[Mark] = readwriter[String].bimap[Mark](
    _.id,
    id =>
      Mark.values
        .find(_.id == id)
        .getOrElse(throw IllegalArgumentException("a mark that is not known"))
  )

  given ReadWriter[LocalDate] =
    readwriter[String].bimap[LocalDate](_.toString, LocalDate.parse(_))

/** A figure of `metric`, by its id: `value` is `None` when it is not known, which is not 0. */
final case class FigureData(metric: String, value: Option[Long], marks: Vector[Mark])
    derives ReadWriter

/** An activity that was counted, `start` and `end` the days counted. `figures` lacks those that its
  * rows do not ask for; they have no marks of their own, as `marks` are those of the activity.
  * `wikis` are those whose accounts tell who is new, so not one that `proofread` rows alone name.
  * `typed` is the part of the figures that was typed, by the metric's id, and `notes` what
  * `notes.txt` tells of the activity.
  */
final case class ActivityData(
    id: String,
    name: String,
    programme: String,
    start: LocalDate,
    end: LocalDate,
    within: Option[String],
    wikis: Vector[String],
    figures: Vector[FigureData],
    typed: Map[String, Long],
    marks: Vector[Mark],
    notes: Vector[String]
) derives ReadWriter

/** An activity that was not counted, or whose editors could not be followed: `why`, or `None` for
  * one that was not counted because it had not begun.
  */
final case class NotCountedData(id: String, name: String, why: Option[String]) derives ReadWriter

/** An activity with days in the year that counts whole in another, `year`. */
final case class ElsewhereData(id: String, name: String, year: Int) derives ReadWriter

/** A target of the year or of one programme. `basis` is the id of the [[Figure]] it is compared
  * with, which is `reached`; `exact` is the exact count, for a metric of people. `percent` is the
  * share reached, as `report.wiki` rounds it; `None` for a target of 0 and for a figure that is not
  * known.
  */
final case class TargetData(
    metric: String,
    programme: Option[String],
    target: Long,
    basis: String,
    reached: FigureData,
    exact: Option[FigureData],
    percent: Option[Long]
) derives ReadWriter

/** A metric of people for the whole year, counted in three ways. */
final case class PeopleData(
    metric: String,
    sum: FigureData,
    method: FigureData,
    exact: FigureData
) derives ReadWriter

/** A programme's row, before the coefficients of its direction. */
final case class ProgrammeData(
    id: String,
    name: String,
    overlap: String,
    figures: Vector[FigureData]
) derives ReadWriter

/** A direction with the names of its programmes, its coefficients, as decimals, and its figures
  * after them.
  */
final case class DirectionData(
    id: String,
    name: String,
    programmes: Vector[String],
    people: String,
    organisers: String,
    partnerships: String,
    partnershipsTo: String,
    figures: Vector[FigureData]
) derives ReadWriter

/** What another value of a rule, `compare`, would give for the activity of that id. */
final case class ComparisonData(
    activity: String,
    rule: String,
    value: String,
    compare: String,
    byValue: Int,
    byCompare: Int
) derives ReadWriter

/** A setting used, for the activity or programme `scope` or, when that is empty, for all. */
final case class RuleData(scope: String, rule: String, value: String, builtIn: Boolean)
    derives ReadWriter

/** The year as a whole. `day` is the day of the year on which it was counted, `None` when that was
  * in another year, and `days` how many the year has. `content` has the organisers, the
  * partnerships, the pages, the files and the objects of contests; `marks` are those of the whole
  * year's figures together, and `notes` what the mark [[Mark.SeeNotes]] means and what else is told
  * of the totals.
  */
final case class YearData(
    day: Option[Int],
    days: Int,
    targets: Vector[TargetData],
    people: Vector[PeopleData],
    programmes: Vector[ProgrammeData],
    directions: Vector[DirectionData],
    content: Vector[FigureData],
    marks: Vector[Mark],
    notes: Vector[String]
) derives ReadWriter

/** The report as data, for a program that shows it: what `report.wiki` and `notes.txt` say, by the
  * same rules, but of who still edits only `notFollowed`, the activities whose editors could not be
  * followed: the figures are in `retention.tsv`. It names no account. `from` is the [[Fingerprint]]
  * of what it was counted from, and `keptAnswers` tells whether kept answers of any age were used.
  * `whole` is `None` for a run without the affiliate's files.
  */
final case class ReportData(
    format: Int,
    year: Int,
    countedOn: Instant,
    oldestAnswer: Option[Instant],
    keptAnswers: Boolean,
    historyVersion: Option[String],
    from: Map[String, String],
    activities: Vector[ActivityData],
    notCounted: Vector[NotCountedData],
    elsewhere: Vector[ElsewhereData],
    notFollowed: Vector[NotCountedData],
    comparisons: Vector[ComparisonData],
    rules: Vector[RuleData],
    whole: Option[YearData]
) derives ReadWriter:

  /** The file's text. */
  private[metrics] def text: String = write(this) + "\n"

object ReportData:

  /** The number of the file's form: another one when a reader of this one would not understand it.
    */
  val Format: Int = 1

  val FileName: String = "report.json"

  /** The report in `text`; `None` for one of another format and for a text that is no report, also
    * when a `null` stands where a value must be: a text or a list read from one is `null` itself,
    * and a number read from one gives other JSON.
    */
  def read(text: String): Option[ReportData] =
    try
      val json = ujson.read(text)
      Option
        .when(json("format").num == Format)(readJson[ReportData](json))
        .filter(data => isWhole(data) && writeJs(data) == json)
    catch case NonFatal(_) => None

  /** Whether no value in `of` is `null`. */
  private def isWhole(of: Any): Boolean = Option(of).exists {
    case several: Iterable[?] => several.forall(isWhole)
    case parts: Product       => parts.productIterator.forall(isWhole)
    case _                    => true
  }

  /** The report of `counted` and, when the affiliate's files were given, of its `year`. */
  private[metrics] def of(
      counted: Counted,
      year: Option[YearCount],
      labels: Messages,
      today: LocalDate,
      keptAnswers: Boolean,
      from: Map[String, String]
  ): ReportData =
    def withWhy(failed: Vector[(Activity, String)]) =
      failed.map((activity, why) => NotCountedData(activity.id, activity.name, Some(why)))
    val notBegun =
      counted.notBegun.map(activity => NotCountedData(activity.id, activity.name, None))
    ReportData(
      Format,
      counted.year,
      counted.countedOn,
      counted.oldestAnswer,
      keptAnswers,
      counted.historyOfYear.map(_.text),
      from,
      counted.counts.map(activity(counted, _)),
      withWhy(counted.failed) ++ notBegun,
      counted.leftOut.map((activity, year) => ElsewhereData(activity.id, activity.name, year)),
      withWhy(counted.retention.failed),
      counted.counts.flatMap(count => count.comparisons.map(comparison(count.activity, _))),
      for
        (scope, rule, value, builtIn) <- counted.rules
        if counted.tellsRule(rule)
      yield RuleData(scope, rule, value, builtIn),
      year.map(whole(_, counted, labels, today))
    )

  private def activity(counted: Counted, count: ActivityCount): ActivityData =
    val of = count.activity
    ActivityData(
      of.id,
      of.name,
      of.programme,
      of.firstCounted,
      of.lastCounted,
      of.within,
      of.wikis,
      Shown
        .ofActivity(count)
        .map(metric => FigureData(metric.id, count.value(metric), Vector.empty)),
      count.typed.map((metric, n) => metric.id -> n),
      Marks.ofActivity(counted, count),
      Report.notesOf(counted, count)
    )

  private def comparison(activity: Activity, of: Comparison): ComparisonData =
    ComparisonData(activity.id, of.rule.id, of.value, of.compare, of.byValue, of.byCompare)

  private def whole(
      year: YearCount,
      counted: Counted,
      labels: Messages,
      today: LocalDate
  ): YearData =
    /** A figure of some programmes or, without any given, of the year. */
    def figure(programmes: Option[Set[String]], bound: Option[Bound])(
        metric: Metric,
        value: Option[Long]
    ) =
      val known = bound.filter(_ => value.nonEmpty)
      FigureData(metric.id, value, Marks.of(year, programmes, Set(metric), known))
    def ofYear(metric: Metric, value: Option[Long]) =
      figure(None, Bound.of(metric, year.newUnknown))(metric, value)
    val content = Shown.ofYear(year)
    val targets = year.targets.map { row =>
      val metric = row.target.metric
      val of = figure(row.target.programme.map(Set(_)), row.bound)(metric, _)
      TargetData(
        metric.id,
        row.target.programme,
        row.target.target,
        Totals.figureOf(row.target).id,
        of(row.reached),
        Option.when(People.Metrics(metric))(of(row.exact)),
        Shown.percent(row.target.target, row.reached, row.bound)
      )
    }
    val programmes = year.programmes.map { row =>
      val of = row.programme
      ProgrammeData(
        of.id,
        of.name,
        Shown.coefficient(of.overlap),
        Shown
          .ofProgrammes(year)
          .map(metric =>
            val bound = Bound.of(metric, row.newUnknown)
            figure(Some(Set(of.id)), bound)(metric, Shown.value(row, metric))
          )
      )
    }
    val directions = year.directions.map { row =>
      val of = row.direction
      val own = Shown.programmesOf(year, row)
      DirectionData(
        of.id,
        of.name,
        own.map(_.name),
        Shown.coefficient(of.people),
        Shown.coefficient(of.organisers),
        Shown.coefficient(of.partnerships),
        of.partnershipsTo.toString,
        Shown
          .ofDirections(year)
          .map(metric =>
            val bound = Bound.of(metric, row.newUnknown)
            figure(Some(own.map(_.id).toSet), bound)(metric, row.figures.of(metric))
          )
      )
    }
    YearData(
      Shown.dayOf(counted.year, today),
      LocalDate.ofYearDay(counted.year, 1).lengthOfYear,
      targets,
      Shown.OfPeople.map(metric =>
        PeopleData(
          metric.id,
          ofYear(metric, year.sum.of(metric)),
          ofYear(metric, year.method.of(metric)),
          ofYear(metric, year.exact.of(metric))
        )
      ),
      programmes,
      directions,
      content.map(metric => ofYear(metric, Shown.value(year, metric))),
      Marks.of(year, None, (Shown.OfPeople ++ content).toSet, None),
      YearNotes.of(year, counted, labels, identity)
    )
