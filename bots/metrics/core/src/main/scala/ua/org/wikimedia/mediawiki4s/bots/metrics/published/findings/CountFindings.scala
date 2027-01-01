package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Affiliate
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  Level,
  Part,
  PublishedFigure,
  PublishedPart
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*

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
  import CountFindings.{added, figure, inAllOf, isOpen, Halves}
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
  yield compare(figure, counted, rounding(figure.metric)) match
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
    inAllOf(programme, metric)
      .flatMap(all => all.figure.value.map(_ - all.underOthers.fold(0L)(_.n)))
      .orElse(programme.figures.find(_.metric == metric).flatMap(_.value))

  /** The published figures of the project's directions. Two published directions of one are left
    * out: nobody knows what they share.
    */
  private val paired: Map[String, Vector[PublishedFigure]] =
    val each = for
      figure <- directions
      id <- pairing.of(figure).collect { case PairedWith.Direction(id) => id }
    yield id -> figure
    each
      .groupMap((id, _) => id)((_, figure) => figure)
      .filter((_, own) => own.map(_.key).distinct.size == 1)

  private def ofDirections: Vector[Compared] = for
    direction <- whole.directions
    figure <- paired.getOrElse(direction.id, Vector.empty)
    counted <- direction.figures.find(_.metric == figure.metric)
  yield compare(figure, counted, unit(direction, figure.metric).toLong)

  /** Twice what the rounding of its directions may add to or take from a year's figure: that of
    * each published one, and of one that is not the most there may be.
    */
  private def rounding(metric: String): Long =
    if isOfPages(metric) then 0
    else
      whole.directions
        .flatMap(direction =>
          direction.figures.find(_.metric == metric).flatMap(_.value).map { counted =>
            val most = unit(direction, metric)
            paired.getOrElse(direction.id, Vector.empty).find(_.metric == metric) match
              case Some(figure) => within(figure.figure, counted, most).getOrElse(0L)
              case None         => if most > 1 then most.toLong else 0L
          }
        )
        .sum

  /** Twice the difference, where rounding to `unit` may make it. */
  private def within(published: Long, counted: Long, unit: Int): Option[Long] =
    Some((published - counted).abs * Halves).filter(_ <= unit)

  private def unit(direction: DirectionData, metric: String): Int =
    affiliate.directions
      .find(_.id == direction.id)
      .flatMap(CoefficientFindings.scaleOf(_, metric))
      .fold(1)(_.to)

  private def ofProgrammes: Vector[Compared] = for
    row <- rows
    metric <- row.figures.map(_.metric).distinct
    if isCompared(metric) && (row.only.isDefined || isOfPages(metric)) && row.isWhole(metric)
    figure <- row.together(metric)
    counted <- wholly(row, metric).orElse(sum(metric, row.ids))
  yield compare(figure, counted, 0) match
    case Compared.Differs(_) if isAlone(row, figure) => Compared.Same
    case Compared.Differs(finding)                   =>
      val told = underOthers(row, figure, finding)
      Compared.Differs(told.copy(figures = row.of(metric)))
    case other => other

  /** Whether the figure is what the count has of the programme and of no other. */
  private def isAlone(row: PairedRows, figure: PublishedFigure): Boolean =
    whole.programmes
      .filter(of => row.only.contains(of.id))
      .exists(alone(_, figure.metric).contains(figure.figure))

  /** All that the programme has of a metric, where it has none that counts as its own. */
  private def wholly(row: PairedRows, metric: String): Option[FigureData] = for
    programme <- whole.programmes.find(of => row.only.contains(of.id))
    if programme.figures
      .find(_.metric == metric)
      .forall(of => !isOpen(of) && of.value.forall(_ == 0))
    all <- inAllOf(programme, metric)
    if isOpen(all.figure) || all.figure.value.exists(_ > 0)
  yield all.figure

  /** The programmes' figures of a metric as one, `None` when that of one is not known. */
  private def sum(metric: String, ids: Set[String]): Option[FigureData] =
    val own = whole.programmes
      .filter(of => ids(of.id))
      .flatMap(_.figures.filter(_.metric == metric))
      .filter(of => of.value.isDefined || isOpen(of))
    Option.when(own.size == ids.size)(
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
      inAll <- inAllOf(of, figure.metric)
      if inAll.figure.value.exists(all => all == figure.figure || finding.other.contains(all))
      others <- inAll.underOthers
    yield Remark.UnderOthers(others.n, others.programmes)
    finding.copy(remarks = finding.remarks ++ told)

  /** `rounding` is twice what rounding may make between the two. */
  private def compare(figure: PublishedFigure, counted: FigureData, rounding: Long): Compared =
    counted.value match
      case _ if isOpen(counted)                                            => Compared.NotYet
      case None                                                            => Compared.Same
      case Some(value) if (figure.figure - value).abs * Halves <= rounding => Compared.Same
      case Some(value)                                                     =>
        val bound = counted.marks.find(mark => mark == Mark.AtLeast || mark == Mark.AtMost)
        val isWithin = bound.exists {
          case Mark.AtLeast => figure.figure > value
          case _            => figure.figure < value
        }
        if isWithin then Compared.Same
        else
          val remarks = bound.map(Remark.Bounded(_)).toVector ++
            Option.when(counted.marks.contains(Mark.SeeNotes))(Remark.SeeNotes)
          val finding =
            Finding.of(FindingKind.Counted, figure, Some(value), Vector.empty, remarks)
          Compared.Differs(finding)

private[published] object CountFindings:

  private val Open = Set(Mark.Incomplete, Mark.Waiting, Mark.SoFar)

  private val Halves = 2

  /** All that a programme has of a metric, also what counts under others. */
  def inAllOf(programme: ProgrammeData, metric: String): Option[InAllData] =
    programme.inAll.getOrElse(Vector.empty).find(_.figure.metric == metric)

  /** Whether the figure may still become another. */
  def isOpen(figure: FigureData): Boolean = isOpen(figure.marks)

  def isOpen(marks: Vector[Mark]): Boolean = marks.exists(Open)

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
    Vector(Remark.NotCompared(figures)),
    Vector.empty
  )

  extension (whole: YearData)

    /** The year's figure of a metric, of people by the affiliate's method. */
    def figure(metric: String): Option[FigureData] =
      whole.people
        .find(_.metric == metric)
        .map(_.method)
        .orElse(whole.content.find(_.metric == metric))
