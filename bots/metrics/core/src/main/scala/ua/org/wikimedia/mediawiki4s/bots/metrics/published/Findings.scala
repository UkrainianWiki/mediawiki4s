package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Affiliate, ReportData, Target, YearData}

/** What does not add up in a published report, what differs from the count, and what only one of
  * the two has. A finding accuses somebody's report, so whatever is not certain gives none.
  */
object Findings:

  /** The findings of a year's published `figures`, those with the largest share first and the small
    * ones after them. `notRead` is what was not read beside the figures, `report` the year's count,
    * without which nothing is compared with it, and `targets` those of the year.
    */
  def of(
      figures: Vector[PublishedFigure],
      notRead: Vector[NotRead],
      pairs: Pairs,
      affiliate: Affiliate,
      report: Option[ReportData],
      targets: Vector[Target]
  ): Vector[Finding] =
    val pairing = pairs.pairing(figures, affiliate)
    val parts = PublishedPart.all(figures, notRead)
    val year = report.flatMap(of => of.whole.map(whole => Counts(of, whole)))
    val inside = parts.flatMap(part =>
      SumFindings(part, inOthers(year.map(_.whole), pairing, _)).all ++
        CoefficientFindings(part, pairing, affiliate).all ++
        PeopleFindings(part, affiliate.directions.size).all
    )
    val (results, plans) = parts.partition(_.part == Part.Result)
    val aimed = Lines.of(plans, pairing)
    val all = inside ++ pageAndSheet(results) ++ pageAndSheet(plans) ++
      year.toVector.flatMap(against(_, results, notRead, pairing, affiliate)) ++
      TargetFindings(targets, aimed.year, aimed.rows).all
    // What the page and the sheet both have is told of the page.
    all.distinctBy(_.key).sortBy(of => (of.isSmall, -of.share, -of.difference, of.key))

  /** A report with the figures of its whole year. */
  private final case class Counts(report: ReportData, whole: YearData)

  /** The figures of every document that are compared with something else, each once: the page's
    * before those of a sheet. The programmes are of the first document that has any, `sheet`.
    */
  private final case class Lines(
      year: Vector[PublishedFigure],
      directions: Vector[PublishedFigure],
      sheet: Option[PublishedPart],
      rows: Vector[PairedRows]
  )

  private object Lines:
    def of(parts: Vector[PublishedPart], pairing: Pairing): Lines =
      val sheet = parts.find(_.programmes.nonEmpty)
      Lines(
        parts.flatMap(_.ofYear).distinctBy(_.metric),
        parts
          .find(part => part.figures.exists(_.level == Level.Direction))
          .toVector
          .flatMap(_.figures.filter(_.level == Level.Direction)),
        sheet,
        PairedRows.all(sheet.toVector.flatMap(_.programmes), pairing)
      )

  private def against(
      counts: Counts,
      results: Vector[PublishedPart],
      notRead: Vector[NotRead],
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
        lines.year,
        lines.sheet,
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
      inAll <- programme.inAll.getOrElse(Vector.empty).find(_.figure.metric == row.metric)
      if !CountFindings.isOpen(inAll.figure)
      value <- inAll.figure.value
      others = inAll.underOthers
      n = others.fold(0L)(_.n)
      told <-
        if value - n == row.figure then Some(Remark.NowhereElse)
        else others.filter(_.n >= row.figure).map(of => Remark.UnderOthers(of.n, of.programmes))
    yield told
