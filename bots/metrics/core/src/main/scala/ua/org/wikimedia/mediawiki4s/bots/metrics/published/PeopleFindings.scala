package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Metric, Year}

/** People against their parts, on each line of a published part. `beside` are the documents of the
  * same part, which may tell how a year's directions were rounded where `of` does not, and
  * `directions` how many the affiliate has.
  */
private[published] final class PeopleFindings(
    of: PublishedPart,
    beside: Vector[PublishedPart],
    directions: Int
):
  import PeopleFindings.{Mismatch, PartsOf}

  def all: Vector[Finding] =
    val each = for
      line <- of.lines
      (whole, parts) <- PartsOf.toVector
      one <- mismatch(line, whole, parts)
    yield one
    each.filterNot(isInherited(_, each)).map(_.finding)

  private def mismatch(
      line: Vector[PublishedFigure],
      metric: String,
      parts: Vector[String]
  ): Option[Mismatch] =
    val found = parts.flatMap(part => line.find(_.metric == part))
    line.find(_.metric == metric).flatMap { whole =>
      val tolerance = rounding(whole +: found)
      if found.size == parts.size then
        val sum = found.map(_.figure).sum
        Option.when((whole.figure - sum).abs > tolerance)(Mismatch(whole, found, sum))
      else
        found
          .find(_.figure > whole.figure + tolerance)
          .map(part => Mismatch(whole, Vector(part), part.figure))
    }

  /** By how much a whole may differ from its parts, when each was rounded by itself: a year by what
    * all of its directions make.
    */
  private def rounding(figures: Vector[PublishedFigure]): Long =
    val metrics = figures.map(_.metric)
    figures.headOption.map(_.level) match
      case Some(Level.Direction) => PeopleFindings.rounding(figures)
      case Some(Level.Year)      =>
        (of +: beside).find(_.directions.nonEmpty) match
          case Some(sheet) => sheet.directions.map(ofDirection(sheet, _, metrics)).sum
          case None        => Year.RoundedTo.toLong * directions.max(1)
      case _ => 0

  private def ofDirection(sheet: PublishedPart, name: String, metrics: Vector[String]): Long =
    val totals = sheet.ofDirection(Level.Direction, name).filter(of => metrics.contains(of.metric))
    if totals.size == metrics.size then PeopleFindings.rounding(totals)
    else Year.RoundedTo.toLong

  /** Whether a total only adds up what is found on the lines that it is made of. */
  private def isInherited(one: Mismatch, all: Vector[Mismatch]): Boolean =
    def below(level: Level) = all.filter(other =>
      other.whole.level == level && other.whole.metric == one.whole.metric &&
        (one.whole.level == Level.Year ||
          other.whole.direction.map(PublishedPart.key) ==
          one.whole.direction.map(PublishedPart.key))
    )
    one.whole.level match
      case Level.Programme => false
      case Level.Rows      => below(Level.Programme).map(_.excess).sum == one.excess
      case Level.Direction => below(Level.Rows).nonEmpty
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

  /** By how much a total of a direction may differ from its parts, by what each is rounded to.
    * Where all are rounded alike, that is once.
    */
  private def rounding(totals: Vector[PublishedFigure]): Long =
    val units = totals.map(unit(_).toLong)
    if units.distinct.size == 1 then units.head else units.sum / Halves

  /** What a total is rounded to; without its formula tens where it may be. */
  private def unit(total: PublishedFigure): Int = total.sum match
    case Some(sum)                                  => sum.roundedTo.getOrElse(1)
    case None if total.figure % Year.RoundedTo == 0 => Year.RoundedTo
    case None                                       => 1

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
