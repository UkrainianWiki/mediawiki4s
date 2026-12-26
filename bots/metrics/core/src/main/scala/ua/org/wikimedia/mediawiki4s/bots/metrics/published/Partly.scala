package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** What a part of a document, or some of several documents, gave, and what was not read of it. */
private[published] final case class Partly[+A](found: Vector[A], notRead: Vector[NotRead])

private[published] object Partly:

  val Nothing: Partly[Nothing] = Partly(Vector.empty, Vector.empty)

  def told(place: String, reason: Reason, values: String*): Partly[Nothing] =
    Partly(Vector.empty, Vector(NotRead(place, reason, values.toVector)))

  def all[A](parts: Vector[Partly[A]]): Partly[A] =
    Partly(parts.flatMap(_.found), parts.flatMap(_.notRead))
