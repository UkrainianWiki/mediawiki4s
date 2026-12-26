package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Finding as _, *}

/** The published results against the count, by the affiliate's method: `year` those of the year,
  * `directions` and `rows` those of directions and programmes. A figure that is not complete yet is
  * not compared, which one finding tells for all.
  */
private[published] final class CountFindings(
    whole: YearData,
    affiliate: Affiliate,
    pairing: Pairing,
    year: Vector[PublishedFigure],
    directions: Vector[PublishedFigure],
    rows: Vector[PairedRows]
):
  import CountFindings.{added, figure, isOpen}
  import PublishedPart.{isCompared, isOfPages}

  /** What a comparison gave. */
  private enum Compared:
    case Same, NotYet
    case Differs(finding: Finding)

  def all: Vector[Finding] =
    val each = ofYear ++ ofDirections ++ ofProgrammes
    val notYet = each.count(_ == Compared.NotYet)
    each.collect { case Compared.Differs(finding) => finding } ++
      Option.when(notYet > 0)(CountFindings.notCompared(notYet))

  private def ofYear: Vector[Compared] = for
    figure <- year
    if isCompared(figure.metric)
    counted <- whole.figure(figure.metric)
  yield compare(figure, counted, Year.RoundedTo) match
    case Compared.Differs(finding) => Compared.Differs(once(figure, counted, finding))
    case other                     => other

  /** A year has a page once: `finding` with how much of the difference that is. */
  private def once(figure: PublishedFigure, counted: FigureData, finding: Finding): Finding =
    val having = whole.programmes
      .flatMap(of => alone(of, figure.metric).map(of.name -> _))
      .filter((_, n) => n > 0)
    val value = counted.value.getOrElse(0L)
    val explained = (added(having) - value).min(figure.figure - value)
    if isOfPages(figure.metric) && explained > 0 then
      finding.copy(names = having, remarks = finding.remarks :+ Remark.OnceInYear(explained))
    else finding

  /** What a programme has of a metric without what counts under others too: its published row may
    * have no more, since a total would have that twice.
    */
  private def alone(programme: ProgrammeData, metric: String): Option[Long] =
    val inAll = programme.inAll.getOrElse(Vector.empty).find(_.figure.metric == metric)
    inAll
      .flatMap(all => all.figure.value.map(_ - all.underOthers.fold(0L)(_.n)))
      .orElse(programme.figures.find(_.metric == metric).flatMap(_.value))

  private def ofDirections: Vector[Compared] =
    val paired = for
      figure <- directions
      id <- pairing.of(figure).collect { case PairedWith.Direction(id) => id }
    yield id -> figure
    for
      (id, own) <- paired.groupMap((id, _) => id)((_, figure) => figure).toVector
      // Two published directions of one are in no comparison: nobody knows what they share.
      if own.map(of => PublishedPart.key(of.name)).distinct.size == 1
      direction <- whole.directions.filter(_.id == id)
      figure <- own
      counted <- direction.figures.find(_.metric == figure.metric)
    yield compare(figure, counted, unit(direction, figure.metric))

  private def unit(direction: DirectionData, metric: String): Int =
    affiliate.directions
      .find(_.id == direction.id)
      .flatMap(CoefficientFindings.scaleOf(_, metric))
      .fold(1)(_.to)

  private def ofProgrammes: Vector[Compared] = for
    row <- rows
    metric <- row.figures.map(_.metric).distinct
    if isCompared(metric) && (row.only.isDefined || isOfPages(metric))
    figure <- row.together(metric)
    counted <- sum(metric, whole.programmes.filter(of => row.ids(of.id)))
  yield compare(figure, counted, 1) match
    case Compared.Differs(_) if isAlone(row, figure) => Compared.Same
    case Compared.Differs(finding) => Compared.Differs(underOthers(row, figure, finding))
    case other                     => other

  /** Whether the figure is what the count has of the programme and of no other. */
  private def isAlone(row: PairedRows, figure: PublishedFigure): Boolean =
    whole.programmes
      .filter(of => row.only.contains(of.id))
      .exists(alone(_, figure.metric).contains(figure.figure))

  /** The programmes' figures of a metric as one, `None` when none of them has any. */
  private def sum(metric: String, programmes: Vector[ProgrammeData]): Option[FigureData] =
    val own = programmes.flatMap(_.figures.filter(_.metric == metric))
    Option.when(own.nonEmpty)(
      FigureData(
        metric,
        Option(own.flatMap(_.value)).filter(_.nonEmpty).map(_.sum),
        own.flatMap(_.marks).distinct
      )
    )

  /** Tells it of a figure that is of all that the programme has. */
  private def underOthers(row: PairedRows, figure: PublishedFigure, finding: Finding): Finding =
    val told = for
      id <- row.only
      of <- whole.programmes.find(_.id == id)
      inAll <- of.inAll.getOrElse(Vector.empty).find(_.figure.metric == figure.metric)
      if inAll.figure.value.contains(figure.figure)
      others <- inAll.underOthers
    yield Remark.UnderOthers(others.n, others.programmes)
    finding.copy(remarks = finding.remarks ++ told)

  /** `unit` is what the count rounds to, by which a published figure may differ. */
  private def compare(figure: PublishedFigure, counted: FigureData, unit: Int): Compared =
    def isRounded(value: Long) = Year.times(figure.figure, 1, unit) == value
    counted.value match
      case _ if isOpen(counted)                                         => Compared.NotYet
      case None                                                         => Compared.Same
      case Some(value) if value == figure.figure                        => Compared.Same
      case Some(value) if isRounded(value) && !isOfPages(figure.metric) => Compared.Same
      case Some(value)                                                  =>
        val bound = counted.marks.find(mark => mark == Mark.AtLeast || mark == Mark.AtMost)
        val isWithin = bound.exists {
          case Mark.AtLeast => figure.figure > value
          case _            => figure.figure < value
        }
        if isWithin then Compared.Same
        else
          val remarks = bound.map(Remark.Bounded(_)).toVector
          val finding =
            Finding.of(FindingKind.Counted, figure, Some(value), Vector.empty, remarks)
          Compared.Differs(finding)

private[published] object CountFindings:

  private val Open = Set(Mark.Incomplete, Mark.Waiting, Mark.SoFar)

  /** A figure that may be 0. */
  val IsAtMost: Set[Mark] = Set(Mark.AtMost)

  /** Whether the figure may still become another. */
  def isOpen(figure: FigureData): Boolean = figure.marks.exists(Open)

  private def added(of: Vector[(String, Long)]): Long = of.map((_, figure) => figure).sum

  private def notCompared(figures: Int): Finding = Finding(
    FindingKind.Counted,
    Part.Result,
    Level.Year,
    None,
    None,
    None,
    None,
    None,
    Vector.empty,
    None,
    Vector.empty,
    false,
    Vector(Remark.NotCompared(figures))
  )

  extension (whole: YearData)

    /** The year's figure of a metric, of people by the affiliate's method. */
    def figure(metric: String): Option[FigureData] =
      whole.people
        .find(_.metric == metric)
        .map(_.method)
        .orElse(whole.content.find(_.metric == metric))
