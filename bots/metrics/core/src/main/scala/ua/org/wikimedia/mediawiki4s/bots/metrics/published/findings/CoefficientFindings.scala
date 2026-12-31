package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.{People, Year}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Affiliate, Direction, Metric, TargetMetric}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  Level,
  PublishedFigure,
  PublishedPart,
  PublishedSum
}

/** The totals of directions whose formula has another coefficient or rounding than the affiliate's
  * direction, where that makes another figure.
  */
private[published] final class CoefficientFindings(
    of: PublishedPart,
    pairing: Pairing,
    affiliate: Affiliate
):

  def all: Vector[Finding] = for
    direction <- of.directions
    total <- of.ofDirection(Level.Direction, direction)
    sum <- total.sum
    base <- before(direction, total, sum)
    if SumFindings.isMade(total, sum, base)
    ours <- paired(total)
    scale <- CoefficientFindings.scaleOf(ours, total.metric)
    figure = Year.times(base, scale.times, scale.to)
    if figure != total.figure
  yield Finding.of(
    FindingKind.Coefficient,
    total,
    Some(figure),
    Vector.empty,
    remarks(sum, scale)
  )

  /** What the formula multiplies: the sum of the rows on its own line, or the rows themselves. */
  private def before(
      direction: String,
      total: PublishedFigure,
      sum: PublishedSum
  ): Option[Long] =
    if SumFindings.preliminary(total).isDefined then
      of.ofDirection(Level.Rows, direction).find(_.metric == total.metric).map(_.figure)
    else
      val rows = of.rowsOf(direction)
      val names = rows.map(_.key).toSet
      Option.when(
        SumFindings.takesOnly(sum, names) && !of.isUnsure(direction, total.metric)
      )(SumFindings.taken(sum, rows.filter(_.metric == total.metric)))

  private def paired(total: PublishedFigure): Option[Direction] = pairing.of(total) match
    case Some(PairedWith.Direction(id)) => affiliate.directions.find(_.id == id)
    case _                              => None

  private def remarks(sum: PublishedSum, ours: CoefficientFindings.Scale): Vector[Remark] =
    val times = sum.times.getOrElse(BigDecimal(1))
    val to = sum.roundedTo.getOrElse(1)
    Vector(
      Option.when(times != ours.times)(Remark.Coefficients(times, ours.times)),
      Option.when(to != ours.to)(Remark.Rounding(to, ours.to))
    ).flatten

private[published] object CoefficientFindings:

  /** A coefficient, and what is rounded to. */
  final case class Scale(times: BigDecimal, to: Int)

  private val AsTheyAre = Scale(BigDecimal(1), 1)

  /** Pages and files are taken as they are. */
  def scaleOf(direction: Direction, metric: String): Option[Scale] =
    TargetMetric.of(metric).toOption.collect {
      case TargetMetric.Pages(_)                          => AsTheyAre
      case _ if PublishedPart.isOfPages(metric)           => AsTheyAre
      case TargetMetric.Counted(of) if People.Metrics(of) => Scale(direction.people, Year.RoundedTo)
      case TargetMetric.Counted(Metric.Organisers)   => Scale(direction.organisers, Year.RoundedTo)
      case TargetMetric.Counted(Metric.Partnerships) =>
        Scale(direction.partnerships, direction.partnershipsTo)
    }
