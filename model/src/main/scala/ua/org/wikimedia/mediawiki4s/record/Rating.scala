package ua.org.wikimedia.mediawiki4s.record

/** How good an article is, by a wiki's own word for it. `rank` is its place in the wiki's order, 0
  * for the best; ranks of two wikis are not to be compared.
  */
final case class Quality(word: String, rank: Int)

object Quality:
  given Ordering[Quality] = Ordering.by(_.rank)

/** How much an article matters to a project, by a wiki's own word for it. `rank` is its place in
  * the wiki's order, 0 for the most important.
  */
final case class Importance(word: String, rank: Int)

object Importance:
  given Ordering[Importance] = Ordering.by(_.rank)

/** What one `project` of a wiki says of an article; `None` where it says that it is unknown. An
  * article has as many as projects have rated it, and they may differ, above all in importance.
  */
final case class Rating(
    project: String,
    quality: Option[Quality],
    importance: Option[Importance]
)

object Rating:

  /** The best quality that any project says. */
  def bestQuality(ratings: Iterable[Rating]): Option[Quality] = ratings.flatMap(_.quality).minOption

  /** What `project` says, `None` when it has not rated the article. */
  def of(ratings: Iterable[Rating], project: String): Option[Rating] =
    ratings.find(_.project == project)
