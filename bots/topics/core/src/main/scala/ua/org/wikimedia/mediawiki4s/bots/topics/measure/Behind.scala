package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decisions
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, LinkId}

/** What comes over one link to discuss when all of them are open. An article may come over several.
  *
  * @param certain
  *   the articles it would make certain
  * @param undecided
  *   those it would bring that would be undecided
  */
private[topics] final case class BehindLink(
    link: LinkId,
    mark: Mark.Discuss,
    certain: ArticleSet,
    undecided: ArticleSet
):

  def articles: Int = certain.size + undecided.size

/** The articles that stand otherwise in a topic's list than they would if exactly the links to
  * discuss were followed. None of them is certain now, and nobody has said yet that it is not the
  * topic's. One that a line of the topic's file speaks of is not among them.
  *
  * @param certain
  *   those that would be certainly in the list
  * @param undecided
  *   those that would be undecided, and are in no part of the list now
  * @param undecidedNow
  *   those of `certain` that an undecided link brings now: they stay in that part of the list
  */
private[topics] final class Behind private (
    val certain: ArticleSet,
    val undecided: ArticleSet,
    val undecidedNow: ArticleSet,
    linked: => Vector[BehindLink]
):

  /** Each article once. What the judges say of them is no praise and no blame for the topic. */
  val all: ArticleSet = certain | undecided

  /** The links to discuss that the topic would reach, those with the most articles behind them
    * first; one behind which there is nothing new too. Worked out when first asked for.
    */
  lazy val links: Vector[BehindLink] = linked

private[topics] object Behind:

  /** What is behind the links to discuss of `decisions`.
    *
    * @param certain
    *   the walk from the topic over the followed links
    * @param possible
    *   the walk over all links that are not stopped
    * @param spoken
    *   the articles that no link decides
    */
  def of(
      graph: CategoryGraph,
      walks: Walks,
      decisions: Decisions,
      certain: Walked,
      possible: Walked,
      spoken: Option[ArticleSet]
  ): Behind =
    val asked = decisions.discussed
    if !asked.keys.exists(link => possible.reaches(graph.parent(link))) then
      val none = ArticleSet.empty(graph.articles)
      Behind(none, none, none, Vector.empty)
    else
      val past = decisions.pastDiscussed
      val open = LinkSet.all(graph.links) - past.stopped
      val sure = walks.walk(possible.start, past.followed)
      val reached = walks.walk(possible.start, open)
      def free(articles: ArticleSet): ArticleSet = spoken.fold(articles)(articles - _)
      val raised = free(sure.articles - certain.articles)
      val brought = free(reached.articles - possible.articles) - raised
      def links: Vector[BehindLink] =
        asked.toVector
          .filter((link, _) => reached.reaches(graph.parent(link)))
          .map { (link, mark) =>
            val child = graph.child(link)
            // Over a link that is reached by undecided links only, nothing becomes certain.
            val own =
              if sure.reaches(graph.parent(link)) then walks.articles(child, past.followed) & raised
              else raised - raised
            BehindLink(
              link,
              mark,
              own,
              walks.articles(child, open) & brought
            )
          }
          .sortBy(of => (-of.articles, of.link.value))
      Behind(raised, brought, raised & possible.articles, links)
