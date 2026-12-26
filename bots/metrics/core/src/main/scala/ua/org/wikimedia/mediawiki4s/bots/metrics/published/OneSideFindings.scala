package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  FigureData,
  Metric,
  ProgrammeData,
  ReportData,
  YearData
}

/** What only the published results have, or only the count. What may stand on the other side after
  * all is not told: something not read or not paired, or an activity that is still to be counted.
  * `sheet` has the programmes, `parts` are the results of every document.
  */
private[published] final class OneSideFindings(
    report: ReportData,
    whole: YearData,
    pairing: Pairing,
    parts: Vector[PublishedPart],
    notRead: Vector[NotRead],
    year: Vector[PublishedFigure],
    sheet: Option[PublishedPart],
    rows: Vector[PairedRows]
):
  import CountFindings.{figure, isOpen}
  import PublishedPart.{isCompared, isOfPages}

  def all: Vector[Finding] =
    onlyPublishedOfYear ++ onlyCountedOfYear ++ rows.flatMap(onlyPublished) ++
      sheet.toVector.flatMap(of => onlyCounted(of) ++ rows.flatMap(onlyCountedOf(of, _)))

  private val isWholeOpen = whole.marks.exists(mark => isOpen(FigureData("", None, Vector(mark))))

  private val onlyPublishedOfYear: Vector[Finding] =
    if isWholeOpen then Vector.empty
    else
      year
        .filter(of => of.figure > 0 && isCompared(of.metric) && isNowhere(of.metric, whole.figure))
        .map(one(FindingKind.OnlyPublished, _))

  /** Whether the count, by its `figure` of a metric, has none of it. Where it could not tell who
    * was new, all are in the bound of those who returned, so nothing is said of new editors.
    */
  private def isNowhere(metric: String, figure: String => Option[FigureData]): Boolean =
    val isNotTold = metric == Metric.NewEditors.id &&
      figure(Metric.ReturningEditors.id).exists(_.marks.exists(CountFindings.IsAtMost))
    !isNotTold && figure(metric).forall(of => of.value.isEmpty && !isOpen(of))

  private def one(kind: FindingKind, figure: PublishedFigure): Finding =
    Finding.of(kind, figure, None, Vector.empty, Vector.empty)

  /** A figure of the count that the report has not; that of people is made of others, so that only
    * what is not is told.
    */
  private def onlyCountedOfYear: Vector[Finding] =
    val published = parts.flatMap(_.figures).map(_.metric).toSet
    for
      counted <- if year.isEmpty || isWholeOpen then Vector.empty else whole.content
      value <- counted.value.filter(_ > 0)
      if isCompared(counted.metric) && !published(counted.metric) && !mayBeUnread(counted.metric)
    yield counts(Level.Year, None, None, counted.metric, value)

  /** Whether the page's table that would have the metric, or a tab, has something not read. */
  private def mayBeUnread(metric: String): Boolean =
    val table =
      if isOfPages(metric) then FundTable.Projects
      else if metric == Metric.Partnerships.id then FundTable.Others
      else FundTable.People
    parts.exists(_.told.nonEmpty) || notRead.exists(_.place.startsWith(table.place))

  private def counts(
      level: Level,
      name: Option[String],
      direction: Option[String],
      metric: String,
      value: Long
  ): Finding = Finding(
    FindingKind.OnlyCounted,
    Part.Result,
    level,
    name,
    direction,
    Some(metric),
    None,
    Some(value),
    Vector.empty,
    None,
    Vector.empty,
    Finding.isSmall(value, value),
    Vector.empty
  )

  private def programmesOf(row: PairedRows): Vector[ProgrammeData] =
    whole.programmes.filter(of => row.ids(of.id))

  private def onlyPublished(row: PairedRows): Vector[Finding] =
    val filled = row.figures.filter(of => of.figure > 0 && isCompared(of.metric))
    if !row.ids.exists(hasActivity) then
      Option
        .when(filled.nonEmpty && report.notCounted.forall(_.programme.isDefined))(
          filled.map(of => of.metric -> of.figure)
        )
        .map(programme(FindingKind.OnlyPublished, row.name, filled.head.direction, _))
        .toVector
    else
      val toldOfYear = onlyPublishedOfYear.flatMap(_.metric).toSet
      for
        metric <- filled.map(_.metric).distinct
        if row.only.isDefined || isOfPages(metric)
        if !toldOfYear(metric) && row.ids.forall(isWhole)
        if programmesOf(row).forall(of => isNowhere(metric, id => of.figures.find(_.metric == id)))
        figure <- row.together(metric)
      yield one(FindingKind.OnlyPublished, figure)

  private def hasActivity(programme: String): Boolean =
    isCounted(programme) || report.notCounted.exists(_.programme.contains(programme))

  /** Whether nothing of the programme is still to be counted, which may have any metric. */
  private def isWhole(programme: String): Boolean =
    isCounted(programme) &&
      report.notCounted.forall(_.programme.exists(_ != programme)) &&
      !whole.programmes.filter(_.id == programme).exists(_.figures.exists(isOpen))

  private def isCounted(programme: String): Boolean =
    report.activities.exists(_.programme == programme)

  /** Those of the count that no row of the sheet is paired with. */
  private def onlyCounted(of: PublishedPart): Vector[Finding] =
    val isSure = !of.hasUnreadRows && pairing.unpaired.programmes.isEmpty
    val published = rows.flatMap(_.ids).toSet
    for
      own <- if isSure then whole.programmes else Vector.empty
      if !published(own.id)
      figures = own.figures.flatMap(data => data.value.filter(_ > 0).map(data.metric -> _))
      if figures.nonEmpty
    yield programme(FindingKind.OnlyCounted, own.name, None, figures)

  private def programme(
      kind: FindingKind,
      name: String,
      direction: Option[String],
      figures: Vector[(String, Long)]
  ): Finding =
    val largest = figures.map((_, figure) => figure).max
    Finding(
      kind,
      Part.Result,
      Level.Programme,
      Some(name),
      direction,
      None,
      None,
      None,
      figures,
      None,
      Vector.empty,
      Finding.isSmall(largest, largest),
      Vector.empty
    )

  /** What a row has no figure of, though the sheet has a column of it. */
  private def onlyCountedOf(of: PublishedPart, row: PairedRows): Vector[Finding] =
    val columns = of.figures.map(_.metric).toSet
    val direction = row.figures.headOption.flatMap(_.direction)
    def isRead(metric: String) =
      direction.fold(!of.isTold(metric))(in => !of.isTold(PublishedPart.key(in), metric))
    for
      own <- row.only.toVector.flatMap(id => whole.programmes.filter(_.id == id))
      counted <- own.figures
      value <- counted.value.filter(_ > 0)
      metric = counted.metric
      if isCompared(metric) && columns(metric) && row.of(metric).isEmpty && isRead(metric)
      if !isOpen(counted) && !counted.marks.exists(CountFindings.IsAtMost)
    yield counts(Level.Programme, Some(row.name), direction, metric, value)
