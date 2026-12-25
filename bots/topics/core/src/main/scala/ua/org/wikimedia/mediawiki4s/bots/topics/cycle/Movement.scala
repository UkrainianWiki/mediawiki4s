package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, Walks}
import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** One topic's links before a change and after it.
  *
  * @param spoken
  *   the articles that no link decides, which are not counted
  */
private[cycle] final case class Turn(
    topic: CategoryNode,
    before: LinkSet,
    after: LinkSet,
    spoken: Option[ArticleSet]
):

  /** The links of both: where the closing ends and the opening starts. */
  def common: LinkSet = before & after

  def closed: LinkSet = before - after

  def opened: LinkSet = after - before

  /** The articles that the topic reaches over `more` and not over the links of both. */
  def between(walks: Walks, more: LinkSet): Between = apart(walks, more, common)

  /** How many counted articles are reached after the change and not before it, and the reverse. */
  def net(walks: Walks): (Int, Int) =
    (apart(walks, after, before).counted, apart(walks, before, after).counted)

  private def apart(walks: Walks, over: LinkSet, without: LinkSet): Between =
    if (over - without).size == 0 then Between(0, 0)
    else
      val moved = walks.articles(topic, over) - walks.articles(topic, without)
      val counted = spoken.fold(moved)(moved - _).size
      Between(counted, moved.size - counted)

/** Articles that a topic has by some links and not by others: those counted, and those that no link
  * decides.
  */
private[cycle] final case class Between(counted: Int, leftOut: Int)

/** The closing or the opening of links, for all the topics, one after another. */
private[cycle] trait Movement:

  /** How many articles it moves when all is done, those of all the topics together. */
  def whole: Int

  /** How many articles it moves too that no link decides. */
  def leftOut: Int

  /** Of the links not done the one that alone moves the most articles now, of several the first by
    * its number; `None` when none moves any.
    */
  def best: Option[Turned]

  /** The movement with `link` done; this one is not used any more. */
  def done(link: LinkId): Movement

private[cycle] object Movement:

  /** What `link` does by its `parts`, over the links `over` of a topic.
    *
    * @param over
    *   the links before `link` is opened or closed
    */
  def turned(
      graph: CategoryGraph,
      link: LinkId,
      parts: Vector[Part],
      over: CategoryNode => LinkSet
  ): Turned =
    val sorted = parts.sortBy(part => (-part.articles, part.topic.value))
    val way = sorted.headOption.fold(Vector.empty) { first =>
      Walks(graph).walk(first.topic, over(first.topic)).way(graph.parent(link)) :+ link
    }
    Turned(link, sorted, way)

/** The closing of links: what a link takes away is what only it brings ([[Alone]]). */
private[cycle] final class Closings private (
    graph: CategoryGraph,
    val whole: Int,
    val leftOut: Int,
    topics: Vector[Closings.OfTopic]
) extends Movement:

  def best: Option[Turned] =
    val parts = AtOnce(topics)(_.parts).flatten
    parts
      .groupMap((link, _) => link)((_, part) => part)
      .minByOption((link, of) => (-of.map(_.articles).sum, link.value))
      .map { (link, of) =>
        val over = topics.map(topic => topic.turn.topic -> topic.over).toMap
        Movement.turned(graph, link, of, over)
      }

  def done(link: LinkId): Closings =
    new Closings(graph, whole, leftOut, AtOnce(topics)(_.without(link)))

private[cycle] object Closings:

  def apply(graph: CategoryGraph, turns: Vector[Turn]): Closings =
    val walks = Walks(graph)
    val lost = AtOnce(turns)(turn => turn.between(walks, turn.before))
    // A topic whose links stay open loses nothing.
    val closing = turns.filter(_.closed.size > 0)
    new Closings(
      graph,
      lost.map(_.counted).sum,
      lost.map(_.leftOut).sum,
      AtOnce(closing)(OfTopic(graph, _))
    )

  /** One topic, over the links still open. */
  private final case class OfTopic(
      graph: CategoryGraph,
      turn: Turn,
      over: LinkSet,
      alone: Alone
  ):

    /** The links still to close that take articles away. */
    def parts: Vector[(LinkId, Part)] =
      val counted = alone.articles(turn.spoken.fold(ArticleSet.all(graph.articles)) {
        ArticleSet.all(graph.articles) - _
      })
      val found = Vector.newBuilder[(LinkId, Part)]
      (turn.closed & over).foreach { link =>
        val articles = counted(link)
        if articles > 0 then found += link -> Part(turn.topic, alone.categories(link), articles)
      }
      found.result()

    /** The topic with `link` closed, when it is one to close for this topic. */
    def without(link: LinkId): OfTopic =
      if !(turn.closed.contains(link) && over.contains(link)) then this
      else
        val left = over - LinkSet.of(graph.links, Vector(link))
        // What cannot be reached closes nothing.
        if alone.reaches(graph.parent(link)) then
          copy(over = left, alone = Alone(graph, turn.topic, left))
        else copy(over = left)

  private object OfTopic:
    def apply(graph: CategoryGraph, turn: Turn): OfTopic =
      OfTopic(graph, turn, turn.before, Alone(graph, turn.topic, turn.before))
