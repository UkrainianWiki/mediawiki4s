package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Metric
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.FundTable
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  Level,
  NotRead,
  Part,
  PublishedFigure,
  PublishedPart
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.{
  FigureData,
  Mark,
  ProgrammeData,
  ReportData,
  YearData
}

/** What only the published results have, or only the count. What may stand on the other side after
  * all is not told: something not read or not paired, or an activity that is still to be counted.
  * `parts` are the results of every document, and `isWhole` tells whether `notRead` is known.
  */
private[published] final class OneSideFindings(
    report: ReportData,
    whole: YearData,
    pairing: Pairing,
    parts: Vector[PublishedPart],
    notRead: Vector[NotRead],
    isWhole: Boolean,
    year: Vector[PublishedFigure],
    rows: Vector[PairedRows]
):
  import CountFindings.{figure, inAllOf, isOpen}
  import PublishedPart.{isCompared, isOfPages}

  def all: Vector[Finding] =
    onlyPublishedOfYear ++ onlyCountedOfYear ++ rows.flatMap(onlyPublished) ++
      onlyCounted ++ rows.flatMap(onlyCountedOf)

  /** The documents with a row for each programme. */
  private val sheets = parts.filter(_.programmes.nonEmpty)

  private val isWholeOpen = isOpen(whole.marks)

  private val onlyPublishedOfYear: Vector[Finding] =
    if isWholeOpen then Vector.empty
    else
      year
        .filter(of => of.figure > 0 && isCompared(of.metric) && isNowhere(of.metric, whole.figure))
        .map(onlyPublished)

  /** Whether the count, by its `figure` of a metric, has none of it. Where it could not tell who
    * was new, all are in the bound of those who returned, so nothing is said of new editors.
    */
  private def isNowhere(metric: String, figure: String => Option[FigureData]): Boolean =
    val isNotTold = metric == Metric.NewEditors.id &&
      figure(Metric.ReturningEditors.id).exists(_.marks.contains(Mark.AtMost))
    !isNotTold && figure(metric).forall(of => of.value.isEmpty && !isOpen(of))

  private def onlyPublished(figure: PublishedFigure): Finding =
    val others = Option.when(report.elsewhere.nonEmpty)(
      Remark.InOtherYears(report.elsewhere.map(_.name))
    )
    Finding.of(FindingKind.OnlyPublished, figure, None, Vector.empty, others.toVector)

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
    !isWhole || parts.exists(_.told.nonEmpty) || notRead.exists(_.place.startsWith(table.place))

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
    Vector.empty,
    Vector.empty
  )

  private def programmesOf(row: PairedRows): Vector[ProgrammeData] =
    whole.programmes.filter(of => row.ids(of.id))

  private def onlyPublished(row: PairedRows): Vector[Finding] =
    val filled = row.figures.filter(of => of.figure > 0 && isCompared(of.metric))
    if !row.ids.exists(hasActivity) then
      Option
        .when(filled.nonEmpty && isWholeRegister)(
          filled.map(of => of.metric -> of.figure)
        )
        .map(programme(FindingKind.OnlyPublished, row.name, filled.head.direction, _))
        .map(_.copy(figures = filled))
        .toVector
    else
      val toldOfYear = onlyPublishedOfYear.flatMap(_.metric).toSet
      for
        metric <- filled.map(_.metric).distinct
        if row.only.isDefined || isOfPages(metric)
        if !toldOfYear(metric) && row.ids.forall(isAllCounted)
        if programmesOf(row).forall(of => isNowhere(metric, figureOf(of, _)))
        figure <- row.together(metric)
      yield onlyPublished(figure).copy(figures = row.of(metric))

  /** Whether every activity that may be a programme's is told with it: one that was not counted may
    * lack its programme, and one that counts in another year does.
    */
  private def isWholeRegister: Boolean =
    report.elsewhere.isEmpty && report.notCounted.forall(_.programme.isDefined)

  /** A programme's figure, or without one that of all it has, also under others. */
  private def figureOf(programme: ProgrammeData, metric: String): Option[FigureData] =
    programme.figures
      .find(of => of.metric == metric && (of.value.isDefined || isOpen(of)))
      .orElse(inAllOf(programme, metric).map(_.figure))

  private def hasActivity(programme: String): Boolean =
    isCounted(programme) || report.notCounted.exists(_.programme.contains(programme))

  /** Whether nothing of the programme is still to be counted, which may have any metric. */
  private def isAllCounted(programme: String): Boolean =
    isCounted(programme) &&
      report.notCounted.forall(_.programme.exists(_ != programme)) &&
      !whole.programmes.filter(_.id == programme).exists(_.figures.exists(isOpen))

  private def isCounted(programme: String): Boolean =
    report.activities.exists(_.programme == programme)

  /** Those of the count that no published row is paired with. */
  private def onlyCounted: Vector[Finding] =
    val isSure =
      sheets.nonEmpty && !sheets.exists(_.hasUnreadRows) && pairing.unpaired.programmes.isEmpty
    val published = rows.flatMap(_.ids).toSet
    for
      own <- if isSure then whole.programmes else Vector.empty
      if !published(own.id)
      figures = own.figures
        .filterNot(mayBeLess)
        .flatMap(data => data.value.filter(_ > 0).map(data.metric -> _))
      if figures.nonEmpty
    yield programme(FindingKind.OnlyCounted, own.name, None, figures)

  /** Whether the counted figure may be none after all. */
  private def mayBeLess(counted: FigureData): Boolean =
    isOpen(counted) || counted.marks.contains(Mark.AtMost)

  private def programme(
      kind: FindingKind,
      name: String,
      direction: Option[String],
      figures: Vector[(String, Long)]
  ): Finding =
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
      Vector.empty,
      Vector.empty
    )

  /** What a row has no figure of, though its sheet has a column of it and none that may be another
    * of it.
    */
  private def onlyCountedOf(row: PairedRows): Vector[Finding] =
    val first = row.figures.headOption
    val direction = first.flatMap(_.direction)
    val within = first.flatMap(_.directionKey)
    val tabs = row.figures.flatMap(_.cell).map(_.tab).toSet
    val own = sheets.filter(_.tab.exists(tabs))
    def isRead(metric: String) =
      val having = own.filter(_.figures.exists(_.metric == metric))
      having.nonEmpty && !own.exists(_.hasUnknownColumn) && !having.exists(of =>
        within.fold(of.isTold(metric))(of.isTold(_, metric))
      )
    for
      programme <- row.only.toVector.flatMap(id => whole.programmes.filter(_.id == id))
      counted <- programme.figures
      value <- counted.value.filter(_ > 0)
      metric = counted.metric
      if isCompared(metric) && row.of(metric).isEmpty && isRead(metric) && !row.mayLack(metric)
      if !mayBeLess(counted)
    yield counts(Level.Programme, Some(row.name), direction, metric, value)
