package ua.org.wikimedia.mediawiki4s.bots.metrics.report

import java.time.{Instant, LocalDate}

import scala.util.Try
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.count.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Activity, Metric, TargetMetric}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.{CachedReads, InstantCodec}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{Failure, FailureKind}
import upickle.default.{ReadWriter, read as readJson, readwriter, write, writeJs}

import InstantCodec.given
import ReportCodecs.given

/** How the values of `report.json` that are no case classes are written: a mark and the like as its
  * id, a day as ISO text.
  */
private[metrics] object ReportCodecs:

  given ReadWriter[Mark] = byId(Mark.values.toVector, _.id)

  given ReadWriter[Completeness] = byId(Completeness.values.toVector, _.id)

  given ReadWriter[FailureKind] = byId(FailureKind.values.toVector, _.id)

  private def byId[A](values: Vector[A], id: A => String): ReadWriter[A] =
    readwriter[String].bimap[A](
      id,
      text =>
        values
          .find(id(_) == text)
          .getOrElse(throw IllegalArgumentException("a word that is not known"))
    )

  given ReadWriter[LocalDate] =
    readwriter[String].bimap[LocalDate](_.toString, LocalDate.parse(_))

/** A figure of `metric`, by its id: `value` is `None` when it is not known, which is not 0. */
final case class FigureData(metric: String, value: Option[Long], marks: Vector[Mark])
    derives ReadWriter

object FigureData:

  /** The figures shown of an activity, whose marks stand beside it and not beside each. */
  private[metrics] def of(count: ActivityCount): Vector[FigureData] =
    Shown.ofActivity(count).map(metric => FigureData(metric.id, count.value(metric), Vector.empty))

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

/** What a report lacks, and whether a new count may give it; `id` is its name in the data. */
enum Completeness(val id: String):

  /** Every figure has all that it counts. */
  case Complete extends Completeness("complete")

  /** Something has the mark [[Mark.Incomplete]], but nothing failed: a new count may lack the same,
    * as when a contest's page does not tell a number.
    */
  case Gaps extends Completeness("gaps")

  /** Something failed or was skipped, for which the run ended as [[Outcome.Incomplete]]. */
  case CountAgain extends Completeness("count-again")

/** An activity that was not counted, or whose editors could not be followed: `why`, the name of an
  * error or that a person skipped it, with the kind of the `failure`. Both are `None` for one that
  * was not counted because it had not begun. `within`, what it is a part of, and its `programme`
  * are told only in the report of a part of the year's activities ([[Reached]] needs them), so that
  * every other one is written as before.
  */
final case class NotCountedData(
    id: String,
    name: String,
    why: Option[String],
    failure: Option[FailureKind],
    within: Option[String] = None,
    programme: Option[String] = None
) derives ReadWriter

/** An activity with days in the year that counts whole in another, `year`. */
final case class ElsewhereData(id: String, name: String, year: Int) derives ReadWriter

/** How many, `n`, of a programme's figure count in the year's totals by activities of other
  * programmes, by the names of these.
  */
final case class UnderOthersData(n: Long, programmes: Vector[String]) derives ReadWriter

/** A figure of all that a programme has, also by the parts of activities in other programmes: what
  * a target of the programme is compared with. `exact` is the exact count, for a metric of people,
  * and `underOthers` is of the `figure`, `None` when none of it counts under another programme.
  */
final case class InAllData(
    figure: FigureData,
    exact: Option[FigureData],
    underOthers: Option[UnderOthersData]
) derives ReadWriter

/** A target of the whole affiliate or of one programme. `year` is the one it was set for, which is
  * another than the report's when a person chose so; a report written before targets had years
  * lacks it. `basis` is the id of the [[Figure]] by which `reached`, what it is compared with, was
  * counted; `exact` is the exact count, for a metric of people. For a programme both are of all
  * that it has, and `underOthers` is as in [[InAllData]]; those of a report whose programmes have
  * no [[ProgrammeData.inAll]] lack what counts under other programmes. `percent` is the share
  * reached, as `report.wiki` rounds it; `None` for a target of 0 and for a figure that is not
  * known.
  */
final case class TargetData(
    year: Option[Int],
    metric: String,
    programme: Option[String],
    target: Long,
    basis: String,
    reached: FigureData,
    exact: Option[FigureData],
    percent: Option[Long],
    underOthers: Option[UnderOthersData]
) derives ReadWriter

/** A metric of people for the whole year, counted in three ways. */
final case class PeopleData(
    metric: String,
    sum: FigureData,
    method: FigureData,
    exact: FigureData
) derives ReadWriter

/** A programme's row, before the coefficients of its `direction`, an id. `section` is the part of
  * the affiliate's own report that it stands in, `None` without one. `figures` are those that the
  * direction is made of, without what a part of an activity in another programme gives, and `inAll`
  * those with it. A report written before there were these three lacks them.
  */
final case class ProgrammeData(
    id: String,
    name: String,
    direction: Option[String],
    section: Option[String],
    overlap: String,
    figures: Vector[FigureData],
    inAll: Option[Vector[InAllData]]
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
  * of what it was counted from. `keptAnswers` tells whether kept answers of any age were used, and
  * `oldAnswers` whether one of them was more than a day old at the count. `historyAllowed` tells
  * whether the run might use the edit history files, and `historyVersion` which it read, `None`
  * also when no activity needed any. `whole` is `None` for a run without the affiliate's files. A
  * file of another shape, such as one that lacks a field added since, is read as none, and the
  * local page then asks for a new count; only the places of the programmes, all that they have, and
  * the years of the targets with what counts under others may be missing.
  */
final case class ReportData(
    format: Int,
    year: Int,
    countedOn: Instant,
    oldestAnswer: Option[Instant],
    keptAnswers: Boolean,
    oldAnswers: Boolean,
    completeness: Completeness,
    historyAllowed: Boolean,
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

  /** The metrics of each programme, by its id, whose figure by the affiliate's method is an
    * estimate by the programme's coefficient; its other figures are plain sums. A coefficient that
    * is no number, as somebody has changed the file, is taken to change them. The figures of a
    * direction and of the year by the method are all estimates.
    */
  def estimated: Map[String, Vector[String]] =
    whole
      .fold(Vector.empty)(_.programmes)
      .map { of =>
        val isPlain = Try(BigDecimal(of.overlap)).toOption.contains(BigDecimal(1))
        of.id -> (if isPlain then Vector.empty else Year.Overlapped.map(_.id).toVector.sorted)
      }
      .toMap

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
      val json = withAdded(ujson.read(text))
      Option
        .when(json("format").num == Format)(readJson[ReportData](json))
        .filter(data => isWhole(data) && writeJs(data) == json)
    catch case NonFatal(_) => None

  private val WholeKey = "whole"
  private val ProgrammesKey = "programmes"
  private val TargetsKey = "targets"

  /** What the programmes of a report written earlier lack. */
  private val ProgrammeKeys = Vector("direction", "section", "inAll")

  /** What its targets lack. */
  private val TargetKeys = Vector("year", "underOthers")

  /** `json`, a report, with a `null` for each of these that a programme or a target of it lacks. */
  private def withAdded(json: ujson.Value): ujson.Value =
    for
      whole <- json(WholeKey).objOpt
      (list, keys) <- Vector(ProgrammesKey -> ProgrammeKeys, TargetsKey -> TargetKeys)
      rows <- whole.get(list).flatMap(_.arrOpt)
      row <- rows.flatMap(_.objOpt)
      key <- keys
      if !row.contains(key)
    do row(key) = ujson.Null
    json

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
      historyAllowed: Boolean,
      from: Map[String, String]
  ): ReportData =
    def withWhy(failed: Vector[(Activity, Failure)]) = failed.map((activity, of) =>
      NotCountedData(activity.id, activity.name, Some(of.why), Some(of.kind))
    )
    val notBegun =
      counted.notBegun.map(activity => NotCountedData(activity.id, activity.name, None, None))
    val notCounted = withWhy(counted.failed) ++ notBegun
    val missing = counted.failed.map((activity, _) => activity) ++ counted.notBegun
    val placed = notCounted
      .zip(missing)
      .map((of, activity) =>
        of.copy(within = activity.within, programme = Some(activity.programme))
      )
    val activities = counted.counts.map(activity(counted, _))
    val ofYear = year.map(whole(_, counted, labels, today))
    ReportData(
      Format,
      counted.year,
      counted.countedOn,
      counted.oldestAnswer,
      keptAnswers,
      keptAnswers && counted.oldestAnswer.exists(isOld(_, counted.countedOn)),
      completenessOf(counted, activities, ofYear),
      historyAllowed,
      counted.historyOfYear.map(_.text),
      from,
      activities,
      if counted.incomplete.isOfPart then placed else notCounted,
      counted.leftOut.map((activity, year) => ElsewhereData(activity.id, activity.name, year)),
      withWhy(counted.retention.failed),
      counted.counts.flatMap(count => count.comparisons.map(comparison(count.activity, _))),
      for
        (scope, rule, value, builtIn) <- counted.rules
        if counted.tellsRule(rule)
      yield RuleData(scope, rule, value, builtIn),
      ofYear
    )

  /** Whether an answer read at `read` was more than a day old at `countedOn`. */
  private def isOld(read: Instant, countedOn: Instant): Boolean =
    read.plus(CachedReads.MaxAge).isBefore(countedOn)

  private def completenessOf(
      counted: Counted,
      activities: Vector[ActivityData],
      year: Option[YearData]
  ): Completeness =
    val marked = activities.exists(_.marks.contains(Mark.Incomplete)) ||
      year.exists(_.marks.contains(Mark.Incomplete))
    // The question that the run's outcome asks, so that the two never differ.
    if counted.hasFailures then Completeness.CountAgain
    else if marked then Completeness.Gaps
    else Completeness.Complete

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
      FigureData.of(count),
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
        metric: TargetMetric,
        value: Option[Long]
    ) =
      val known = bound.filter(_ => value.nonEmpty)
      FigureData(metric.id, value, Marks.of(year, programmes, metric.metrics, known))
    def ofYear(metric: Metric, value: Option[Long]) =
      val bound = year.bounds.of(None, metric, year.newUnknown)
      figure(None, bound)(TargetMetric.Counted(metric), value)

    /** A figure of all that a programme has. */
    def inAll(programme: String, bound: Option[Bound])(
        metric: TargetMetric,
        value: Option[Long]
    ) =
      val known = bound.filter(_ => value.nonEmpty)
      FigureData(metric.id, value, Marks.inAll(year, programme, metric.metrics, known))
    def underOthers(of: UnderOthers) = UnderOthersData(of.n, of.programmes.map(_.name))
    val content = Shown.ofYear(year)
    val targets = year.targets.map { row =>
      val metric = row.target.metric
      def of(value: Option[Long]) = row.target.programme.fold(
        figure(None, row.bound)(metric, value)
      )(id => inAll(id, row.bound)(metric, value))
      TargetData(
        Some(row.target.year),
        metric.id,
        row.target.programme,
        row.target.target,
        Totals.figureOf(row.target).id,
        of(row.reached),
        Option.when(metric.metrics.exists(People.Metrics))(of(row.exact)),
        Shown.percent(row.target.target, row.reached, row.bound),
        row.underOthers.map(underOthers)
      )
    }
    val programmes = year.programmes.map { row =>
      val of = row.programme
      ProgrammeData(
        of.id,
        of.name,
        Some(of.direction),
        of.section,
        Shown.coefficient(of.overlap),
        Shown
          .ofProgrammes(year)
          .map(metric =>
            val own = Some(Set(of.id))
            val bound = year.bounds.of(own, metric, row.newUnknown)
            figure(own, bound)(TargetMetric.Counted(metric), Shown.value(row, metric))
          ),
        Some(
          Shown
            .inAll(year)
            .map { metric =>
              val bound = year.bounds.inAll(of.id, metric, row.inAll.newUnknown)
              val all = inAll(of.id, bound)(TargetMetric.Counted(metric), _)
              InAllData(
                all(row.inAll.of(metric)),
                Option.when(People.Metrics(metric))(all(row.inAll.exact.of(metric))),
                row.inAll.underOthers.get(metric).map(underOthers)
              )
            }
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
            val ids = Some(own.map(_.id).toSet)
            val bound = year.bounds.of(ids, metric, row.newUnknown)
            figure(ids, bound)(TargetMetric.Counted(metric), row.figures.of(metric))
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
