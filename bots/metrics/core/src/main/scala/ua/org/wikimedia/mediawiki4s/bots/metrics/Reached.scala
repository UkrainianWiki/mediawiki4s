package ua.org.wikimedia.mediawiki4s.bots.metrics

/** The target of a report for `metric`, by its id, of one programme or of the whole year. A report
  * has one for each metric of either.
  */
final case class ReachedTarget(metric: String, programme: Option[String])

/** Which targets of a report are reached for certain, though activities may still be added to it. A
  * figure that another activity may lower is certain only once nothing of it is missing.
  *
  * Any figure may fall when a part is counted and its whole is not: the whole's people and typed
  * numbers come in place of the part's, and may be fewer. Otherwise:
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

  /** The targets of `report` that are reached whatever is counted beside it, in its order. */
  def certain(report: ReportData): Vector[ReachedTarget] =
    for
      whole <- report.whole.toVector
      target <- whole.targets
      if target.reached.value.exists(_ >= target.target) &&
        !target.reached.marks.contains(Mark.AtMost) &&
        (isWhole(target.reached) || mayOnlyGrow(target, whole, report.activities))
    yield ReachedTarget(target.metric, target.programme)

  /** Whether the figure lacks nothing. */
  private def isWhole(of: FigureData): Boolean =
    !of.marks.exists(mark => mark == Mark.Incomplete || mark == Mark.SoFar)

  private def mayOnlyGrow(
      target: TargetData,
      whole: YearData,
      counted: Vector[ActivityData]
  ): Boolean =
    val own = counted.filter(of => target.programme.forall(_ == of.programme))
    val keepsAll =
      target.programme.nonEmpty || whole.programmes.forall(of => BigDecimal(of.overlap) == 1)
    !own.exists(lacksWhole(_, counted)) &&
    Metric.of(target.metric).exists(onlyGrows(_, target.basis == Figure.Exact.id, keepsAll))

  /** Whether what the activity is a part of, followed through those that are counted, is not
    * counted itself.
    */
  private def lacksWhole(part: ActivityData, counted: Vector[ActivityData]): Boolean =
    part.within.exists(id => counted.find(_.id == id).forall(lacksWhole(_, counted)))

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
