package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Metric, Target, TargetMetric}

/** The published targets against those of the project's file. A target that only the file has is
  * not told: the page and the sheet need not have the same ones.
  */
private[published] final class TargetFindings(
    targets: Vector[Target],
    year: Vector[PublishedFigure],
    rows: Vector[PairedRows]
):

  def all: Vector[Finding] =
    if targets.isEmpty then Vector.empty
    else
      val ofYear = differing(year, None, year)
      val ofProgrammes = for
        row <- rows
        id <- Option.when(row.ids.size == 1)(row.ids.head).toVector
        finding <- differing(figuresOf(row), Some(id), row.figures)
      yield finding
      val (missing, others) = ofProgrammes.partition(_.other.isEmpty)
      ofYear ++ others ++ missing.groupBy(_.metric).values.map(together)

  /** Those of a programme. Of several names of it only pages and files can be added. */
  private def figuresOf(row: PairedRows): Vector[PublishedFigure] =
    row.figures
      .map(_.metric)
      .distinct
      .filter(metric =>
        (row.only.isDefined || TargetFindings.isAdded(metric)) && row.isWhole(metric)
      )
      .flatMap(row.together)

  /** `each` are the published figures that `figures` were added up of. */
  private def differing(
      figures: Vector[PublishedFigure],
      programme: Option[String],
      each: Vector[PublishedFigure]
  ) =
    val ours = targets
      .filter(_.programme == programme)
      .map(of => of.metric -> of.target)
      .toMap
    for
      figure <- joined(figures, ours.keySet)
      metric <- TargetMetric.of(figure.metric).toOption.toVector
      other = known(metric, ours)
      if figure.figure > 0 && !other.contains(figure.figure) && !isApart(metric, ours)
      remarks = if other.isEmpty then alone(metric, ours) else Vector.empty
    yield Finding
      .of(FindingKind.TargetDiffers, figure, other, Vector.empty, remarks)
      .copy(figures = madeOf(figure.metric, metric, each))

  /** Those of the metric, or where the report has it as its parts alone, those of the parts. */
  private def madeOf(
      name: String,
      metric: TargetMetric,
      each: Vector[PublishedFigure]
  ): Vector[PublishedFigure] =
    val own = each.filter(_.metric == name)
    val parts = metric.metrics.map(_.id).toSet
    if own.nonEmpty then own else each.filter(of => parts(of.metric))

  /** The file's targets for a part of `metric`, which are none for the whole of it. */
  private def alone(metric: TargetMetric, ours: Map[TargetMetric, Long]): Vector[Remark] =
    TargetFindings
      .partsOf(metric)
      .flatMap(part => ours.get(part).map(Remark.TargetAlone(part.id, _)))

  /** The file's target; for pages created and improved together those of each, added. */
  private def known(metric: TargetMetric, ours: Map[TargetMetric, Long]): Option[Long] =
    val parts = TargetFindings.partsOf(metric)
    val both =
      Option.when(parts.nonEmpty && parts.forall(ours.contains))(parts.flatMap(ours.get).sum)
    ours.get(metric).orElse(both)

  /** Whether the file has only the two together of which `metric` is one, so that nothing can be
    * said of one alone.
    */
  private def isApart(metric: TargetMetric, ours: Map[TargetMetric, Long]): Boolean =
    !ours.contains(metric) && TargetFindings.togetherOf(metric).exists(ours.contains)

  /** The published figures, and as one those of pages created and improved, where the file has one
    * target for both and the report has not.
    */
  private def joined(
      figures: Vector[PublishedFigure],
      ours: Set[TargetMetric]
  ): Vector[PublishedFigure] =
    val both = for
      pages <- ours.toVector.collect { case pages: TargetMetric.Pages => pages }
      if !figures.exists(_.metric == pages.id)
      parts = figures.filter(of => pages.metrics.exists(_.id == of.metric))
      if parts.size == pages.metrics.size
      first <- parts.headOption
    yield first.copy(metric = pages.id, figure = parts.map(_.figure).sum)
    figures ++ both

  /** One finding for the programmes that have no target of a metric in the file. */
  private def together(missing: Vector[Finding]): Finding =
    val names = missing.flatMap(of => of.name.zip(of.published))
    val all = names.map((_, figure) => figure).sum
    missing.head.copy(
      name = None,
      direction = None,
      published = Some(all),
      names = names,
      place = None,
      remarks = Vector.empty,
      comments = Vector.empty,
      isSmall = Finding.isSmall(all, all),
      figures = missing.flatMap(_.figures)
    )

private[published] object TargetFindings:

  /** Whether the metric is of pages or files, whose figures under several names can be added. */
  private def isAdded(metric: String): Boolean =
    TargetMetric.of(metric).exists(_.metrics.forall(of => PublishedPart.isOfPages(of.id)))

  /** Those that the target is for together, none for one of a single metric. */
  private def partsOf(metric: TargetMetric): Vector[TargetMetric] = metric match
    case TargetMetric.Pages(_)   => metric.metrics.toVector.map(TargetMetric.Counted(_))
    case TargetMetric.Counted(_) => Vector.empty

  private def togetherOf(metric: TargetMetric): Option[TargetMetric] = metric match
    case TargetMetric.Counted(Metric.PagesCreated(project))  => Some(TargetMetric.Pages(project))
    case TargetMetric.Counted(Metric.PagesImproved(project)) => Some(TargetMetric.Pages(project))
    case _                                                   => None
