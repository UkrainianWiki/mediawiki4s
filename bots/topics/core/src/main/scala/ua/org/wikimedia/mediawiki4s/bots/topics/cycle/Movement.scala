package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{ArticleCategories, AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, Walks}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** One topic's links before a change and after it.
  *
  * @param spoken
  *   the articles that no link decides, which are not counted
  * @param overBefore
  *   the articles that the topic reaches over the links `before`
  * @param overAfter
  *   those that it reaches over the links `after`
  */
private[cycle] final class Turn(
    walks: Walks,
    val topic: CategoryNode,
    val before: LinkSet,
    val after: LinkSet,
    val spoken: Option[ArticleSet],
    overBefore: => ArticleSet,
    overAfter: => ArticleSet
):

  private lazy val reachedBefore: ArticleSet = overBefore
  private lazy val reachedAfter: ArticleSet = overAfter

  /** The links of both: where the closing ends and the opening starts. */
  lazy val common: LinkSet = before & after

  lazy val closed: LinkSet = before - after

  lazy val opened: LinkSet = after - before

  private lazy val reachedCommon: ArticleSet =
    if closed.size == 0 then reachedBefore
    else if opened.size == 0 then reachedAfter
    else walks.articles(topic, common)

  /** The articles that the topic reaches after the change and not over the links of both. */
  def gains: Between = apart(opened, reachedAfter, reachedCommon)

  /** The articles that the topic reached before the change and does not over the links of both. */
  def losses: Between = apart(closed, reachedBefore, reachedCommon)

  /** How many counted articles are reached after the change and not before it, and the reverse. */
  def net: (Int, Int) =
    (
      apart(opened, reachedAfter, reachedBefore).counted,
      apart(closed, reachedBefore, reachedAfter).counted
    )

  /** The articles of `one` that `other` lacks, which needs one of the links `by`. */
  private def apart(by: LinkSet, one: => ArticleSet, other: => ArticleSet): Between =
    if by.size == 0 then Between(0, 0)
    else
      val moved = one - other
      val counted = spoken.fold(moved)(moved - _).size
      Between(counted, moved.size - counted)

private[cycle] object Turn:

  /** The turn of links alone, whose articles are walked to when they are asked for. */
  def walked(
      graph: CategoryGraph,
      topic: CategoryNode,
      before: LinkSet,
      after: LinkSet,
      spoken: Option[ArticleSet]
  ): Turn =
    val walks = Walks(graph)
    Turn(
      walks,
      topic,
      before,
      after,
      spoken,
      walks.articles(topic, before),
      walks.articles(topic, after)
    )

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

  def apply(
      graph: CategoryGraph,
      categoriesOf: ArticleCategories,
      turns: Vector[Turn]
  ): Closings =
    val lost = AtOnce(turns)(_.losses)
    // A topic whose links stay open loses nothing.
    val closing = turns.filter(_.closed.size > 0)
    new Closings(
      graph,
      lost.map(_.counted).sum,
      lost.map(_.leftOut).sum,
      AtOnce(closing)(OfTopic(graph, categoriesOf, _))
    )

  /** One topic, over the links still open. */
  private final case class OfTopic(
      graph: CategoryGraph,
      categoriesOf: ArticleCategories,
      turn: Turn,
      over: LinkSet,
      alone: Alone
  ):

    /** The links still to close that take articles away: the same until one of them is closed. */
    lazy val parts: Vector[(LinkId, Part)] =
      val left = turn.closed & over
      val counted = alone.articles(left, turn.spoken, categoriesOf)
      val found = Vector.newBuilder[(LinkId, Part)]
      left.foreach { link =>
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
    def apply(graph: CategoryGraph, categoriesOf: ArticleCategories, turn: Turn): OfTopic =
      OfTopic(graph, categoriesOf, turn, turn.before, Alone(graph, turn.topic, turn.before))
