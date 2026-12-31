package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Basis,
  InputFile,
  Metric,
  Target,
  TargetMetric
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Mark
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns}

/** How a figure of `totals.tsv` was reached. */
private[metrics] enum Figure(val id: String):
  /** The activities' numbers added. */
  case Sum extends Figure("sum")

  /** The affiliate's method; for a programme its row, before the coefficients of its direction. */
  case Method extends Figure("method")

  /** The distinct accounts and the typed people. */
  case Exact extends Figure("exact")

  /** The distinct accounts of `exact` alone. */
  case ExactAccounts extends Figure("exact_accounts")

  /** Pages, files and objects, each once, and the typed ones. */
  case Count extends Figure("count")

  /** All that a programme has ([[InAll]]), by the affiliate's method or counted; its other figures
    * but the exact one lack what only a part of an activity in another programme gives.
    */
  case InAll extends Figure("in_all")

/** A row of `totals.tsv`: a figure of a programme or, without one, of the whole affiliate; `value`
  * is `None` where it is not known, and `targetYear` the year that the `target` was set for.
  */
private[metrics] final case class Total(
    programme: Option[String],
    metric: TargetMetric,
    figure: Figure,
    value: Option[Long],
    bound: Option[Bound],
    target: Option[Long],
    targetYear: Option[Int]
)

/** The rows of `totals.tsv` and its columns. */
private[metrics] object Totals:

  private val OfPeople = Metric.inOrder(People.Metrics)
  private val ByMethod = OfPeople ++ Vector(Metric.Organisers, Metric.Partnerships)

  /** How the figure that a target is compared with is reached; that of a programme is of all that
    * it has.
    */
  def figureOf(target: Target): Figure = target.metric match
    case TargetMetric.Counted(metric) => figureOf(metric, target.basis)
    case TargetMetric.Pages(_)        => Figure.Count

  /** The figure that a target of the metric would be compared with. */
  def figureOf(metric: Metric, basis: Basis): Figure =
    if !ByMethod.contains(metric) then Figure.Count
    else if People.Metrics(metric) && basis == Basis.Exact then Figure.Exact
    else Figure.Method

  /** The year's rows, each programme's, and those that only a target asks for. */
  def of(year: YearCount): Vector[Total] =
    val own = whole(year) ++ year.programmes.flatMap(programme(year, _))
    val targets = year.targets.map(row => key(row, rowOf(row.target)) -> row.target).toMap
    val asked = year.targets.flatMap(ofTarget)
    val known = own.map(key).toSet
    (own ++ asked.filterNot(row => known(key(row))))
      .map { row =>
        val target = targets.get(key(row))
        row.copy(target = target.map(_.target), targetYear = target.map(_.year))
      }

  /** The figure of the row that a target stands in. */
  private def rowOf(target: Target): Figure = figureOf(target) match
    case figure @ (Figure.Method | Figure.Count) =>
      target.programme.fold(figure)(_ => Figure.InAll)
    case figure => figure

  private def whole(year: YearCount): Vector[Total] =
    def row(metric: Metric, figure: Figure, value: Option[Long]) =
      ofMetric(None, metric, figure, value, year.bounds.of(None, metric, year.newUnknown))
    val people = ByMethod.flatMap { metric =>
      val added = Vector(
        row(metric, Figure.Sum, year.sum.of(metric)),
        row(metric, Figure.Method, year.method.of(metric))
      )
      val exact = Option.when(People.Metrics(metric))(
        row(metric, Figure.Exact, year.exact.of(metric))
      )
      val accounts = year.exact
        .accounts(metric)
        .map(n => row(metric, Figure.ExactAccounts, Some(n.toLong)))
      added ++ exact ++ accounts
    }
    people ++ content(None, year.contentMetrics(None), year.content)

  private def programme(year: YearCount, row: ProgrammeRow): Vector[Total] =
    val id = Some(row.programme.id)
    ByMethod.map(metric =>
      val bound = year.bounds.of(Some(Set(row.programme.id)), metric, row.newUnknown)
      ofMetric(id, metric, Figure.Method, row.figures.of(metric), bound)
    ) ++ content(id, year.contentMetrics(id), row.content) ++
      Metric
        .inOrder(ByMethod.toSet ++ year.contentMetrics(id) ++ row.inAll.content.keySet)
        .map(metric =>
          val bound = year.bounds.inAll(row.programme.id, metric, row.inAll.newUnknown)
          ofMetric(id, metric, Figure.InAll, row.inAll.of(metric), bound)
        )

  private def content(
      programme: Option[String],
      metrics: Set[Metric],
      found: Map[Metric, Long]
  ): Vector[Total] =
    Metric
      .inOrder(metrics)
      .map(metric => ofMetric(programme, metric, Figure.Count, found.get(metric), None))

  private def ofTarget(row: TargetRow): Vector[Total] =
    val metric = row.target.metric
    val exact = Option.when(metric.metrics.exists(People.Metrics))(Figure.Exact -> row.exact)
    (Vector(rowOf(row.target) -> row.reached) ++ exact).distinct
      .map((figure, value) => total(row.target.programme, metric, figure, value, row.bound))

  private def ofMetric(
      programme: Option[String],
      metric: Metric,
      figure: Figure,
      value: Option[Long],
      bound: Option[Bound]
  ): Total = total(programme, TargetMetric.Counted(metric), figure, value, bound)

  private def total(
      programme: Option[String],
      metric: TargetMetric,
      figure: Figure,
      value: Option[Long],
      bound: Option[Bound]
  ): Total = Total(programme, metric, figure, value, bound.filter(_ => value.nonEmpty), None, None)

  private def key(row: Total): (Option[String], TargetMetric, Figure) =
    (row.programme, row.metric, row.figure)

  private def key(row: TargetRow, figure: Figure): (Option[String], TargetMetric, Figure) =
    (row.target.programme, row.target.metric, figure)

  /** The columns, for the rows of `year`. */
  def columns(year: YearCount): Columns[Total] =
    def said(is: Boolean): String = if is then InputFile.Yes else InputFile.No
    def among(row: Total): Option[Set[String]] = row.programme.map(Set(_))
    def isDoubtful(row: Total) =
      val doubtful = (row.programme, row.figure) match
        case (Some(id), Figure.InAll | Figure.Exact) => year.doubtfulInAll(id)
        case _                                       => year.doubtful(among(row))
      row.metric.metrics.exists(doubtful)
    def isIncomplete(row: Total) = year.isIncomplete(among(row), row.metric.metrics)
    Columns[Total](
      Column.optionalText("programme")(_.programme),
      Column.text("metric")(_.metric.id),
      Column.text("figure")(_.figure.id),
      Column.optionalLong("value")(_.value),
      Column.optionalText("bound")(
        _.bound.map {
          case Bound.AtLeast => Mark.AtLeast.id
          case Bound.AtMost  => Mark.AtMost.id
        }
      ),
      Column.optionalLong("target")(_.target),
      Column.optionalLong("target_year")(_.targetYear.map(_.toLong)),
      Column.text("incomplete")(row => said(isIncomplete(row))),
      Column.text("final")(row => said(!isIncomplete(row) && !year.isOpen(among(row)))),
      Column.text("see_notes")(row => said(isDoubtful(row)))
    )
