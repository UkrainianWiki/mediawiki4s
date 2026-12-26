package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** What a part of a document gave. */
private[published] final case class Partly(
    figures: Vector[PublishedFigure],
    notRead: Vector[NotRead]
)

private[published] object Partly:

  val Nothing: Partly = Partly(Vector.empty, Vector.empty)

  def told(place: String, why: String): Partly = Partly(Vector.empty, Vector(NotRead(place, why)))

  def all(parts: Vector[Partly]): Partly =
    Partly(parts.flatMap(_.figures), parts.flatMap(_.notRead))
