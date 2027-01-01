package ua.org.wikimedia.mediawiki4s.bots.metrics

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.ActivityCount
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{
  Activity,
  Affiliate,
  Direction,
  Programme,
  Target
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{Counted, Labels, ReportData}
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.Failure

/** A made-up year of which activities are still to be counted. */
trait YearSoFar extends MadeUpYear:

  protected def named(id: String, programme: String = "contests", within: String = ""): Activity =
    Contest.copy(
      id = id,
      programme = programme,
      within = Some(within).filter(_.nonEmpty),
      sources = Vector.empty
    )

  /** An affiliate whose two programmes keep `overlap` of their editors. */
  protected def affiliate(overlap: BigDecimal, targets: Target*): Affiliate = Affiliate(
    Vector("contests", "community").map(id => Programme(id, id, "content", overlap, None)),
    Vector(Direction("content", "Content", 1, 1, 1, 10)),
    targets.toVector
  )

  /** The report of the activities `counted`, while the others of `all` wait. */
  protected def report(of: Affiliate, counted: Set[String])(all: ActivityCount*): ReportData =
    val (now, later) = all.toVector.partition(count => counted(count.activity.id))
    dataOf(this.counted(now*).copy(failed = later.map(_.activity -> Failure.Waiting)), of)

  protected def dataOf(counted: Counted, of: Affiliate): ReportData =
    ReportData.of(
      counted,
      Some(yearOf(counted, of)),
      Labels.English,
      Today,
      keptAnswers = false,
      historyAllowed = true,
      Map.empty
    )
