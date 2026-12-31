package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.Year
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Metric
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{Level, PublishedFigure, PublishedPart}

/** People against their parts, on each line of a published part. `beside` are the documents of the
  * same part, which may tell how a year's directions were rounded where `of` does not, and
  * `directions` how many the affiliate has, 0 where that is not known.
  */
private[published] final class PeopleFindings(
    of: PublishedPart,
    beside: Vector[PublishedPart],
    directions: Int
):
  import PeopleFindings.{isInTens, Allowed, HalfOfTen, Mismatch, PartsOf}

  def all: Vector[Finding] =
    val each = for
      line <- of.lines
      if !line.exists(_.level == Level.Year) || isYearKnown
      (whole, parts) <- PartsOf.toVector
      one <- mismatch(line, whole, parts)
    yield one
    each.filterNot(one => isInherited(one, each) || isOfOwnFormula(one)).map(_.finding)

  /** Whether anything tells how many directions a year adds up, each of them rounded by itself. */
  private val isYearKnown: Boolean =
    directions > 0 || (of +: beside).exists(_.directions.nonEmpty)

  /** Whether a figure of a programme's row may rightly be another than its parts make. The totals
    * that inherit it are not told of either.
    */
  private def isOfOwnFormula(one: Mismatch): Boolean =
    (one.whole +: one.parts).exists(of.hasOwnFormula)

  private def mismatch(
      line: Vector[PublishedFigure],
      metric: String,
      parts: Vector[String]
  ): Option[Mismatch] =
    val found = parts.flatMap(part => line.find(_.metric == part))
    line.find(_.metric == metric).flatMap { whole =>
      if found.size == parts.size then
        val sum = found.map(_.figure).sum
        val tolerance = rounding(whole +: found, Allowed.ForSum)
        Option.when((whole.figure - sum).abs > tolerance)(Mismatch(whole, found, sum))
      else
        found
          .find(part =>
            part.figure > whole.figure + rounding(Vector(whole, part), Allowed.ForOrder)
          )
          .map(part => Mismatch(whole, Vector(part), part.figure))
    }

  /** By how much a whole may differ from its parts, when each was rounded by itself: a year by what
    * all of its directions make, and by what its own figures do where they were rounded once more.
    */
  private def rounding(figures: Vector[PublishedFigure], allowed: Allowed): Long =
    figures.headOption.map(_.level) match
      case Some(Level.Direction) => allowed.of(figures)
      case Some(Level.Year)      =>
        (of +: beside).find(_.directions.nonEmpty) match
          case Some(sheet) =>
            val made = sheet.directions.map(ofDirection(sheet, _, figures.map(_.metric), allowed))
            val again = if isRoundedAgain(figures, sheet) then HalfOfTen * figures.size else 0L
            // What rounding left in its order stays so when it is rounded again.
            if made.sum == 0 then 0 else made.sum + again
          case None =>
            if allowed == Allowed.ForOrder && directions <= 1 && figures.forall(isInTens) then 0
            else allowed.most * directions.max(1)
      case _ => 0

  private def ofDirection(
      sheet: PublishedPart,
      name: String,
      metrics: Vector[String],
      allowed: Allowed
  ): Long =
    val totals = sheet.ofDirection(Level.Direction, name).filter(of => metrics.contains(of.metric))
    if totals.size == metrics.size then allowed.of(totals) else allowed.most

  /** Whether the figures may be those of the `sheet` rounded to tens: all are, and not the same. */
  private def isRoundedAgain(figures: Vector[PublishedFigure], sheet: PublishedPart): Boolean =
    figures.forall(of => of.sum.isEmpty && isInTens(of)) &&
      !figures.forall(of =>
        sheet.ofYear.exists(own => own.metric == of.metric && own.figure == of.figure)
      )

  /** Whether what a direction's total differs by is what the sum of its `rows` does, by the
    * coefficient of the formulas. Where they tell none, it is no more than that.
    */
  private def isMadeOf(total: Mismatch, rows: Mismatch): Boolean =
    val figures = total.whole +: total.parts
    val tolerance = HalfOfTen * figures.size
    val times = figures.map(_.sum.map(_.times.getOrElse(BigDecimal(1)))).distinct
    (total.parts.size != rows.parts.size) || (times match
      case Vector(Some(one)) => (one * rows.excess - total.excess).abs <= tolerance
      case _                 =>
        total.excess.sign == rows.excess.sign &&
        total.excess.abs <= rows.excess.abs + tolerance)

  /** Whether a total only adds up what is found on the lines that it is made of. */
  private def isInherited(one: Mismatch, all: Vector[Mismatch]): Boolean =
    def below(level: Level) = all.filter(other =>
      other.whole.level == level && other.whole.metric == one.whole.metric &&
        (one.whole.level == Level.Year ||
          other.whole.directionKey == one.whole.directionKey)
    )
    one.whole.level match
      case Level.Programme => false
      case Level.Rows      => below(Level.Programme).map(_.excess).sum == one.excess
      case Level.Direction => below(Level.Rows).exists(isMadeOf(one, _))
      case Level.Year      =>
        val lower = below(Level.Direction)
        lower.nonEmpty && (lower.map(_.excess).sum - one.excess).abs <=
          Year.RoundedTo.toLong * directions.max(1)

private[published] object PeopleFindings:

  /** What a metric of people is the sum of. */
  val PartsOf: Map[String, Vector[String]] = Map(
    Metric.Editors.id -> Vector(Metric.NewEditors.id, Metric.ReturningEditors.id),
    Metric.Participants.id -> Vector(Metric.Editors.id, Metric.NonEditors.id)
  )

  private val Halves = 2

  /** What rounding turns a figure into another by, at most. */
  private val HalfOfTen: Long = Year.RoundedTo.toLong / Halves

  /** By how much a total of a direction may differ from what it is held against, `most` where it is
    * not known what each is rounded to.
    */
  private enum Allowed(val most: Long):

    /** From the sum of its parts. Where all are rounded alike, that is once. */
    case ForSum extends Allowed(Year.RoundedTo.toLong)

    /** From one part that is larger. Rounding keeps the order of two that are rounded alike. */
    case ForOrder extends Allowed(HalfOfTen)

    def of(totals: Vector[PublishedFigure]): Long =
      val units = totals.map(unit(_).toLong)
      val isAlike = units.distinct.size == 1
      this match
        case ForSum if isAlike   => units.head
        case ForOrder if isAlike => 0
        case _                   => units.sum / Halves

  private def isInTens(figure: PublishedFigure): Boolean = figure.figure % Year.RoundedTo == 0

  /** What a total is rounded to; without its formula tens where it may be. */
  private def unit(total: PublishedFigure): Int = total.sum match
    case Some(sum)               => sum.roundedTo.getOrElse(1)
    case None if isInTens(total) => Year.RoundedTo
    case None                    => 1

  /** A whole that is not the `sum` of its `parts`, or is less than the one there is. */
  private final case class Mismatch(
      whole: PublishedFigure,
      parts: Vector[PublishedFigure],
      sum: Long
  ):
    def excess: Long = sum - whole.figure
    def finding: Finding =
      val names = parts.map(part => part.metric -> part.figure)
      val made = Finding.of(FindingKind.PeopleParts, whole, Some(sum), names, Vector.empty)
      made.copy(comments = (made.comments ++ parts.flatMap(_.comment)).distinct)
