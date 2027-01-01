package ua.org.wikimedia.mediawiki4s.bots.topics.list

import ua.org.wikimedia.mediawiki4s.bots.topics.book.OwnProject
import ua.org.wikimedia.mediawiki4s.dumps.categories.ArticleRatings
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The project of the wiki whose ratings of a topic's articles are the topic's own. */
enum TopicProject:

  /** The one that the topic's file names. */
  case Named(project: String)

  /** The one that has the name of the topic's category. */
  case OfItsName(project: String)

  /** The topic's file says that there is none. */
  case NotWanted

  /** None is known. `likely` is only for a person to look at: it is not used. */
  case Unknown(likely: Option[LikelyProject])

  /** The project whose ratings are used. */
  def used: Option[String] = this match
    case Named(project)         => Some(project)
    case OfItsName(project)     => Some(project)
    case NotWanted | Unknown(_) => None

/** A project that rates much of what a topic has, and little else.
  *
  * @param common
  *   how many of the topic's certain articles it has rated
  * @param articles
  *   how many certain articles the topic has
  * @param rated
  *   how many articles it has rated in all
  */
final case class LikelyProject(project: String, common: Int, articles: Int, rated: Int):

  /** From 0 to 1, the harmonic mean of the two shares: that of the topic's articles and that of the
    * project's. A project with a wide subject has a large first one and a small second one.
    */
  def score: Double = LikelyProject.Both * common / (articles + rated)

object LikelyProject:

  private val Both = 2.0

  /** A project is told only above this score. In 26 topics of the Ukrainian Wikipedia (run of
    * 2026-12-01) the nine without a project of their own had 0.20 at most.
    */
  private[topics] val Least = 0.2

object TopicProject:

  /** @param topic
    *   the name of the topic's category
    * @param line
    *   the `project` line of its file
    * @param certain
    *   its certain articles
    */
  private[topics] def of(
      topic: String,
      line: Option[OwnProject],
      certain: => Iterator[PageId],
      ratings: Option[ArticleRatings]
  ): TopicProject = line match
    case Some(OwnProject.Named(project)) => Named(project)
    case Some(OwnProject.NoProject)      => NotWanted
    case None                            =>
      ratings.fold(Unknown(None)): all =>
        if all.projects(topic) then OfItsName(topic) else Unknown(likely(certain.toVector, all))

  /** The project with the best score; of two that are alike, the first by name. */
  private def likely(certain: Vector[PageId], ratings: ArticleRatings): Option[LikelyProject] =
    certain
      .flatMap(ratings.of(_).map(_.project))
      .groupMapReduce(identity)(_ => 1)(_ + _)
      .map: (project, common) =>
        LikelyProject(project, common, certain.size, ratings.ratedBy(project))
      .filter(_.score > LikelyProject.Least)
      .toVector
      .sortBy(found => (-found.score, found.project))
      .headOption
