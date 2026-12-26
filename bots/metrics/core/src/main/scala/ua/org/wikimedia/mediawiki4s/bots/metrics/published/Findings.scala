package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  Affiliate,
  ReportData,
  Target,
  TargetMetric,
  YearData
}

/** What does not add up in a published report, what differs from the count, and what only one of
  * the two has. A finding accuses somebody's report, so whatever is not certain gives none.
  */
object Findings:

  /** The findings of a `year`'s published `figures`: what does not add up in the report itself,
    * then what differs from the count, then the targets, those that the file lacks last; of each
    * those with the largest share first, and the small ones after them. `notRead` is what was not
    * read beside the figures, and `None` where that is not known: then nothing is found of what a
    * sheet has, since it may have something that did not read. `report` the year's count, without
    * which nothing is compared with it, and `targets` those of the file, of which the year's are
    * taken.
    */
  def of(
      year: Int,
      figures: Vector[PublishedFigure],
      notRead: Option[Vector[NotRead]],
      pairs: Pairs,
      affiliate: Affiliate,
      report: Option[ReportData],
      targets: Vector[Target]
  ): Vector[Finding] =
    val pairing = pairs.pairing(figures, affiliate)
    val parts = PublishedPart.all(
      if notRead.isDefined then figures else sure(figures),
      notRead.getOrElse(Vector.empty)
    )
    val isWhole = notRead.isDefined || !figures.exists(isOfForm)
    val counts =
      report.filter(_.year == year).flatMap(of => of.whole.map(whole => Counts(of, whole)))
    val inside = parts.flatMap(part =>
      SumFindings(part, inOthers(counts.map(_.whole), pairing, _)).all ++
        CoefficientFindings(part, pairing, affiliate).all ++
        PeopleFindings(
          part,
          parts.filter(_.part == part.part),
          affiliate.directions.size
        ).all
    )
    val (results, plans) = parts.partition(_.part == Part.Result)
    val aimed = Lines.of(plans, pairing)
    val all = inside ++ pageAndSheet(results) ++ pageAndSheet(plans) ++
      counts.toVector.flatMap(
        against(_, results, notRead.getOrElse(Vector.empty), isWhole, pairing, affiliate)
      ) ++
      TargetFindings(targets.filter(_.year == year), aimed.year, aimed.rows).all
    all
      .distinctBy(same)
      .sortBy(of => (of.group.ordinal, of.isSmall, -of.share, -of.difference, of.key))

  /** The published figures that `finding` is of: where several were added up all of them, and of a
    * figure that the page and a sheet both have the one that the finding's place tells. None for
    * one of what only the count has.
    */
  def figuresOf(finding: Finding, figures: Vector[PublishedFigure]): Vector[PublishedFigure] =
    val same = figures.filter(of => of.part == finding.part && of.level == finding.level)
    val named = ofMetric(finding, same).filter(isWithin(finding, _))
    val placed = named.filter(of => finding.place.contains(of.place))
    finding.kind match
      case FindingKind.OnlyCounted                            => Vector.empty
      case FindingKind.PageAndSheet                           => named
      case _ if finding.published.contains(sumOf(placed))     => placed
      case _ if finding.level == Level.Year && placed.isEmpty => Vector.empty
      case _                                                  => named

  private def sumOf(figures: Vector[PublishedFigure]): Long = figures.map(_.figure).sum

  /** Whether a figure is of the year, the direction or one of the programmes of `finding`. */
  private def isWithin(finding: Finding, figure: PublishedFigure): Boolean =
    val name = KeptCell.key(figure.name)
    def isIn(names: Vector[String]) = names.exists(KeptCell.key(_) == name)
    val isNamed = finding.name.map(KeptCell.key) match
      // Without a name of its own the finding is of several, which it names.
      case None         => isIn(finding.names.map((of, _) => of))
      case Some(`name`) =>
        figure.direction.map(KeptCell.key) == finding.direction.map(KeptCell.key)
      case _ => finding.name.map(PairedRows.namesIn).exists(isIn)
    finding.level == Level.Year || isNamed

  /** The figures of the finding's metric; for a target of pages created and improved together those
    * of each too.
    */
  private def ofMetric(finding: Finding, of: Vector[PublishedFigure]): Vector[PublishedFigure] =
    finding.metric.fold(of) { metric =>
      val parts =
        TargetMetric.of(metric).fold(_ => Vector.empty, _.metrics.toVector.map(_.id))
      of.filter(figure => figure.metric == metric || parts.contains(figure.metric))
    }

  /** Those that lean on nothing that may not have been read: none in a cell, nor what a person
    * added to a sheet that has such.
    */
  private def sure(figures: Vector[PublishedFigure]): Vector[PublishedFigure] =
    val isOfSheet = figures.exists(PublishedTable.cellOf(_).isDefined)
    figures.filter(of =>
      PublishedTable.cellOf(of).isEmpty && (of.level == Level.Year || !isOfSheet)
    )

  /** Whether a form read the figure, and no person typed it. */
  private def isOfForm(figure: PublishedFigure): Boolean =
    PublishedTable.cellOf(figure).isDefined ||
      FundTable.values.exists(table => figure.place.startsWith(table.place))

  /** The finding as another is the same: what the page and a sheet both have of the year, with the
    * same figures, is told once, of the page.
    */
  private def same(of: Finding): Finding =
    if of.level == Level.Year then
      of.copy(place = None, comments = Vector.empty, remarks = Vector.empty)
    else of

  /** A report with the figures of its whole year. */
  private final case class Counts(report: ReportData, whole: YearData)

  /** The figures of every document that are compared with something else, each once: the page's
    * before those of a sheet.
    */
  private final case class Lines(
      year: Vector[PublishedFigure],
      directions: Vector[PublishedFigure],
      rows: Vector[PairedRows]
  )

  private object Lines:
    def of(parts: Vector[PublishedPart], pairing: Pairing): Lines = Lines(
      parts.flatMap(_.ofYear).distinctBy(_.metric),
      once(parts, Level.Direction, pairing),
      PairedRows.all(once(parts, Level.Programme, pairing), pairing, parts)
    )

    /** The figures of a level, of a document those that none before it has. One name that is paired
      * otherwise in another direction is another.
      */
    private def once(
        parts: Vector[PublishedPart],
        level: Level,
        pairing: Pairing
    ): Vector[PublishedFigure] =
      def named(of: PublishedFigure) = (KeptCell.key(of.name), of.metric, pairing.of(of))
      parts.foldLeft(Vector.empty[PublishedFigure]) { (before, part) =>
        val known = before.map(named).toSet
        before ++ part.figures.filter(of => of.level == level && !known(named(of)))
      }

  private def against(
      counts: Counts,
      results: Vector[PublishedPart],
      notRead: Vector[NotRead],
      isWhole: Boolean,
      pairing: Pairing,
      affiliate: Affiliate
  ): Vector[Finding] =
    val lines = Lines.of(results, pairing)
    CountFindings(counts.whole, affiliate, pairing, lines.year, lines.directions, lines.rows).all ++
      OneSideFindings(
        counts.report,
        counts.whole,
        pairing,
        results,
        notRead,
        isWhole,
        lines.year,
        lines.rows
      ).all

  /** One metric of the year with two figures, in the page and in a sheet. */
  private def pageAndSheet(parts: Vector[PublishedPart]): Vector[Finding] =
    val (sheets, pages) = parts.partition(_.tab.isDefined)
    for
      page <- pages
      sheet <- sheets
      published <- page.ofYear
      other <- sheet.ofYear.find(_.metric == published.metric)
      if other.figure != published.figure
      comments = (published.comment ++ other.comment).toVector.distinct
    yield Finding
      .of(FindingKind.PageAndSheet, published, Some(other.figure), Vector.empty, Vector.empty)
      .copy(place = Some(other.place), comments = comments)

  /** What the count knows of a programme's figure that a total takes away: that nothing else counts
    * it, or how much of the programme does count under others.
    */
  private def inOthers(
      whole: Option[YearData],
      pairing: Pairing,
      row: PublishedFigure
  ): Option[Remark] =
    for
      year <- whole
      id <- pairing.of(row).collect { case PairedWith.Programmes(Vector(id)) => id }
      programme <- year.programmes.find(_.id == id)
      inAll <- CountFindings.inAllOf(programme, row.metric)
      if !CountFindings.isOpen(inAll.figure)
      value <- inAll.figure.value
      others = inAll.underOthers
      n = others.fold(0L)(_.n)
      // As much may count under others as does not, and then either may be what is taken away.
      told <- (value - n == row.figure, n >= row.figure) match
        case (true, false) => Some(Remark.NowhereElse)
        case (false, true) => others.map(of => Remark.UnderOthers(of.n, of.programmes))
        case _             => None
    yield told
