package ua.org.wikimedia.mediawiki4s.bots.topics.list

import java.lang.Long as JavaLong
import java.util.{Arrays, PriorityQueue}

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decisions, State}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** The ways from a topic's category to an article's ([[Explain.ways]]).
  *
  * @param ways
  *   the ways over links that are not stopped, the shortest first, no category twice in one; an
  *   empty way for an article of the topic's own category
  * @param more
  *   whether there may be ways that are not given: more than were asked for, or more than the
  *   search went through. `false` when `closed` is given, since no way is open then
  * @param closed
  *   when every way has a stopped link, the shortest of them; the article is below the topic, but
  *   nothing open leads to it. `None` when there is an open way, given in `ways` or not (`most` is
  *   0, or the search ran out of its work), and when the article is not below the topic at all.
  *   Only when `ways` is empty and `closed` is `None` does `more` tell those two apart: `true` when
  *   there may be an open way, `false` when the article is not below the topic
  */
final case class Ways(ways: Vector[Vector[LinkId]], more: Boolean, closed: Option[Closed])

/** A way that stops close.
  *
  * @param stops
  *   the way's stopped links, from the topic down
  */
final case class Closed(way: Vector[LinkId], stops: Vector[StoppedAt])

/** A stopped link and the entry that stops it. */
final case class StoppedAt(link: LinkId, entry: String)

/** Where an article stands to a topic, and the ways to it, the one that the list gives first. */
final case class Explained(placed: Placed, ways: Ways)

/** Why an article is in a topic's list, or is not. */
object Explain:

  /** Where `article` stands in `list`, that of the category `topic`, and at most `most` ways to it,
    * at least 1. The list's own way comes first, for a shorter one may have more undecided links.
    */
  def article(
      graph: CategoryGraph,
      decisions: Decisions,
      list: TopicList,
      topic: CategoryNode,
      article: ArticleNode,
      most: Int
  ): Explained =
    val placed = list.placed(article)
    val found = ways(graph, decisions, topic, article, most)
    val ordered = placed.way.fold(found.ways)(own => own +: found.ways.filterNot(_ == own))
    val more = found.more || ordered.size > most
    Explained(placed, found.copy(ways = ordered.take(most), more = more))

  /** How many links a search for ways looks at, at most: a tangle of categories has more ways than
    * can be gone through.
    */
  private val MaxWork = 1000000

  private val Unreachable = -1

  /** The ways from the category `topic` to a category of `article`, at most `most` of them. */
  def ways(
      graph: CategoryGraph,
      decisions: Decisions,
      topic: CategoryNode,
      article: ArticleNode,
      most: Int
  ): Ways =
    val ends = holding(graph, article)
    val open: LinkId => Boolean = decisions.state(_) != State.Stopped
    val distances = towards(graph, ends, open)
    if distances(topic.value) == Unreachable then
      Ways(Vector.empty, false, closed(graph, decisions, topic, ends))
    else
      val (found, more) = search(graph, open, topic, distances, most)
      Ways(found, more, None)

  /** The categories that hold `article` itself. */
  private def holding(graph: CategoryGraph, article: ArticleNode): Vector[CategoryNode] =
    graph.allCategories.filter { node =>
      // The graph has no list of an article's categories.
      val held = mutable.ArrayBuilder.make[Int]
      graph.foreachArticle(node)(held += _.value)
      Arrays.binarySearch(held.result(), article.value) >= 0
    }.toVector

  /** For each category, how many links of `open` it takes from it to one of `ends`, or
    * [[Unreachable]].
    */
  private def towards(
      graph: CategoryGraph,
      ends: Vector[CategoryNode],
      open: LinkId => Boolean
  ): Array[Int] =
    val distances = Array.fill(graph.categories)(Unreachable)
    ends.foreach(end => distances(end.value) = 0)
    @tailrec def up(below: Vector[CategoryNode], distance: Int): Unit =
      if below.nonEmpty then
        val above = Vector.newBuilder[CategoryNode]
        below.foreach { node =>
          graph.linksTo(node).filter(open).foreach { link =>
            val parent = graph.parent(link)
            if distances(parent.value) == Unreachable then
              distances(parent.value) = distance
              above += parent
          }
        }
        up(above.result(), distance + 1)
    up(ends, 1)
    distances

  /** A way that the search has come along: it may go on.
    *
    * @param estimate
    *   the links of the shortest way it can end as
    * @param order
    *   when it was found, which orders ways of one estimate and length
    * @param links
    *   the links come along, the last first
    */
  private final case class Trail(
      estimate: Int,
      order: Long,
      at: CategoryNode,
      length: Int,
      links: List[LinkId]
  )

  /** The ways from `topic`, the shortest first, and whether there may be more. Ways are gone along
    * in the order of the shortest way each can still end as, through categories from which an end
    * can be reached only, and of those the longest first: so one way is gone to its end before the
    * others of its length are begun, of which there may be more than could be gone through.
    */
  private def search(
      graph: CategoryGraph,
      open: LinkId => Boolean,
      topic: CategoryNode,
      distances: Array[Int],
      most: Int
  ): (Vector[Vector[LinkId]], Boolean) =
    val queue = PriorityQueue[Trail] { (a, b) =>
      if a.estimate != b.estimate then Integer.compare(a.estimate, b.estimate)
      else if a.length != b.length then Integer.compare(b.length, a.length)
      else JavaLong.compare(a.order, b.order)
    }
    queue.add(Trail(distances(topic.value), 0, topic, 0, Nil)): Unit

    def visited(trail: Trail, node: CategoryNode): Boolean =
      node == topic || trail.links.exists(graph.child(_) == node)

    @tailrec def go(
        found: Vector[Vector[LinkId]],
        work: Int,
        order: Long
    ): (Vector[Vector[LinkId]], Boolean) =
      if found.size >= most || queue.isEmpty then (found, !queue.isEmpty)
      else if work >= MaxWork then (found, true)
      else
        val trail = queue.poll()
        val ended = distances(trail.at.value) == 0
        val links = graph.linksFrom(trail.at)
        val next = links.foldLeft(order) { (order, number) =>
          val link = LinkId(number)
          val child = graph.child(link)
          val distance = distances(child.value)
          if distance == Unreachable || !open(link) || visited(trail, child) then order
          else
            val length = trail.length + 1
            queue.add(
              Trail(length + distance, order + 1, child, length, link :: trail.links)
            ): Unit
            order + 1
        }
        go(if ended then found :+ trail.links.reverse.toVector else found, work + links.size, next)

    go(Vector.empty, 0, 0)

  /** The shortest way from `topic` to one of `ends` over all links, of two the one that leaves by
    * the lower link number first; `None` when there is none.
    */
  private def closed(
      graph: CategoryGraph,
      decisions: Decisions,
      topic: CategoryNode,
      ends: Vector[CategoryNode]
  ): Option[Closed] =
    val distances = towards(graph, ends, _ => true)
    @tailrec def down(at: CategoryNode, way: Vector[LinkId]): Vector[LinkId] =
      val distance = distances(at.value)
      if distance == 0 then way
      else
        val link = graph
          .linksFrom(at)
          .map(LinkId(_))
          .find(link => distances(graph.child(link).value) == distance - 1)
          .get
        down(graph.child(link), way :+ link)
    Option.when(distances(topic.value) != Unreachable) {
      val way = down(topic, Vector.empty)
      val stops = for
        link <- way if decisions.state(link) == State.Stopped
        by <- decisions.by(link)
      yield StoppedAt(link, by.entry)
      Closed(way, stops)
    }
