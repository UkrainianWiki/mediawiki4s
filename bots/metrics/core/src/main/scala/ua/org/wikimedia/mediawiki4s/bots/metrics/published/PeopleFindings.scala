package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Metric, Year}

/** People against their parts, on each line of a published part. `directions` is how many the
  * affiliate has, each of which rounds its figures.
  */
private[published] final class PeopleFindings(of: PublishedPart, directions: Int):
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

  /** By how much a whole may differ from its parts, when each was rounded by itself. */
  private def rounding(figures: Vector[PublishedFigure]): Long =
    val isRounded = figures.forall(_.figure % Year.RoundedTo == 0)
    figures.headOption.map(_.level) match
      case Some(Level.Direction) if isRounded => Year.RoundedTo.toLong
      case Some(Level.Year) if isRounded      => Year.RoundedTo.toLong * directions.max(1)
      case _                                  => 0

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
