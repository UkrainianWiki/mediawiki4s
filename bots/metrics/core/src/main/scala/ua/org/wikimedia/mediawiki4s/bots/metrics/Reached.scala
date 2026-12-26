package ua.org.wikimedia.mediawiki4s.bots.metrics

import scala.annotation.tailrec
import scala.util.Try

/** The target of a report for `metric`, by its id, of one programme or of the whole year. A report
  * has one for each metric of either.
  */
final case class ReachedTarget(metric: String, programme: Option[String])

/** Which targets of a report are reached for certain, though activities may still be added to it. A
  * figure that another activity may lower is certain only once nothing of it is missing.
  *
  * Any figure may fall when a part is counted and its whole is not: the whole's people and typed
  * numbers come in place of the part's, and may be fewer. To a programme's target only a whole of
  * the same programme does that, as the target is compared with the programme's own activities
  * alone ([[InAll]]). Otherwise:
  *
  *   - New editors, organisers, partnerships, pages created and files only grow: they are numbers
  *     added up, or accounts, pages and files that are each counted once.
  *   - The editors only grow by the exact count, and by the method in a programme. In the year's
  *     total by the method the returning and the new ones are rounded each by itself, so it may
  *     fall where a programme keeps only a part of its editors.
  *   - The participants by the method are as the editors. By the exact count somebody who took part
  *     without an edit may be found among the editors that a whole typed, and so be told no more.
  *   - The non-editors only grow by the method. By the exact count one of them may have edited in
  *     another activity.
  *   - The returning editors may fall by both: one of them may be new in another activity.
  *   - The pages improved may fall, as one may be created in another activity, and the objects, as
  *     another activity may read a later revision of the same page.
  */
object Reached:

  /** The targets of `report` that are reached whatever is counted beside it, in its order; none of
    * a report that makes no sense, as somebody has changed its file.
    */
  def certain(report: ReportData): Vector[ReachedTarget] =
    for
      whole <- report.whole.toVector
      overlaps <- overlapsOf(whole).toVector
      within = (report.notCounted.map(of => of.id -> of.within) ++
        report.activities.map(of => of.id -> of.within)).toMap
      if !within.keys.exists(isInCircle(_, within))
      target <- whole.targets
      if target.reached.value.exists(_ >= target.target) &&
        !target.reached.marks.contains(Mark.AtMost) &&
        (isWhole(target.reached) || mayOnlyGrow(target, overlaps, report))
    yield ReachedTarget(target.metric, target.programme)

  /** What part of its editors each programme keeps; `None` when one is no number. */
  private def overlapsOf(whole: YearData): Option[Vector[BigDecimal]] =
    Try(whole.programmes.map(of => BigDecimal(of.overlap))).toOption

  /** Whether what an activity is within, and what that is within, leads back to one of them, by
    * what each activity of the report, counted or not, is `within`.
    */
  @tailrec private def isInCircle(
      id: String,
      within: Map[String, Option[String]],
      seen: Set[String] = Set.empty
  ): Boolean =
    if seen(id) then true
    else
      within.get(id).flatten match
        case Some(whole) => isInCircle(whole, within, seen + id)
        case None        => false

  /** Whether the figure lacks nothing. */
  private def isWhole(of: FigureData): Boolean =
    !of.marks.exists(mark => mark == Mark.Incomplete || mark == Mark.SoFar)

  private def mayOnlyGrow(
      target: TargetData,
      overlaps: Vector[BigDecimal],
      report: ReportData
  ): Boolean =
    val own = report.activities.filter(of => target.programme.forall(_ == of.programme))
    val keepsAll = target.programme.nonEmpty || overlaps.forall(_ == 1)
    !own.exists(of => lacksWhole(of.within, target.programme, report)) &&
    Metric.of(target.metric).exists(onlyGrows(_, target.basis == Figure.Exact.id, keepsAll))

  /** Whether what an activity is `within`, or what that is within and so on, is not counted and
    * would bring its numbers in place of the activity's to a target of `programme`, or of the year
    * without one. An activity that the report does not tell enough of is taken to.
    */
  @tailrec private def lacksWhole(
      within: Option[String],
      programme: Option[String],
      report: ReportData
  ): Boolean =
    within match
      case None     => false
      case Some(id) =>
        report.activities.find(_.id == id) match
          case Some(whole) => lacksWhole(whole.within, programme, report)
          case None        =>
            val other = report.notCounted
              .find(_.id == id)
              .filter(_.programme.exists(of => programme.exists(_ != of)))
            other match
              case Some(whole) => lacksWhole(whole.within, programme, report)
              case None        => true

  /** `keepsAll` tells that no programme's editors are cut before they are rounded for the year. */
  private def onlyGrows(metric: Metric, exact: Boolean, keepsAll: Boolean): Boolean =
    metric match
      case Metric.NewEditors | Metric.Organisers | Metric.Partnerships | Metric.Files |
          Metric.PagesCreated(_) =>
        true
      case Metric.Editors      => exact || keepsAll
      case Metric.Participants => !exact && keepsAll
      case Metric.NonEditors   => !exact
      case _                   => false
