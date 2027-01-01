package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** How much of the wiki the tree reaches, each a share of all the articles of the graph.
  *
  * @param root
  *   those under the root category, its own included
  * @param subjects
  *   those under at least one main subject, `None` when no main subject is named
  */
final case class Reach(root: Double, subjects: Option[Double])

object Reach:

  /** The reach over the links `over`. A root that the graph lacks reaches nothing. */
  def of(
      walks: Walks,
      root: Option[CategoryNode],
      main: Vector[CategoryNode],
      over: LinkSet
  ): Reach =
    def share(from: Vector[CategoryNode]): Double =
      val found = walks.articles(from, over)
      Shares.of(found.size, found.articles)
    Reach(share(root.toVector), Option.when(main.nonEmpty)(share(main)))
