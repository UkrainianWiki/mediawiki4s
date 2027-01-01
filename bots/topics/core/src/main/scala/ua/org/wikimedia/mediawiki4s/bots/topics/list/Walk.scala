package ua.org.wikimedia.mediawiki4s.bots.topics.list

import java.lang.Long as JavaLong
import java.util.{Arrays, PriorityQueue}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decisions, State}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** The best way from a topic's category to every category that links which are not stopped reach:
  * the one with the fewest undecided links, then the shortest, and of two such the one whose last
  * link has the lower number. So a category that followed links reach has the shortest way over
  * them.
  *
  * A way is kept as the link each category is reached by, and put together when it is asked for.
  */
private[topics] final class Walk private (
    graph: CategoryGraph,
    costs: Array[Long],
    via: Array[Int]
):

  /** Whether `node` is reached. */
  def reached(node: CategoryNode): Boolean = costs(node.value) != Walk.Unreached

  /** Whether followed links reach `node`. */
  def certain(node: CategoryNode): Boolean = costs(node.value) < Walk.OneUndecided

  /** The links of the way to `node`, which is reached: none to the topic's own category. */
  def way(node: CategoryNode): Vector[LinkId] =
    @tailrec def up(at: Int, below: List[LinkId]): List[LinkId] =
      if via(at) == Walk.NoLink then below
      else
        val link = LinkId(via(at))
        up(graph.parent(link).value, link :: below)
    up(node.value, Nil).toVector

  /** For each article, by its number, the category of the best way that ends in it, or
    * [[Walk.NoCategory]] when none of its categories is reached.
    */
  def articles: Array[Int] =
    val best = new Array[Int](graph.articles)
    Arrays.fill(best, Walk.NoCategory)
    graph.allCategories.filter(reached).foreach { node =>
      graph.foreachArticle(node) { article =>
        val held = best(article.value)
        if held == Walk.NoCategory || better(node.value, held) then best(article.value) = node.value
      }
    }
    best

  private def better(one: Int, other: Int): Boolean =
    costs(one) < costs(other) || (costs(one) == costs(other) && via(one) < via(other))

private[topics] object Walk:

  /** An article that no category of the walk holds. */
  val NoCategory: Int = -1

  private val NoLink = -1
  private val Unreached = Long.MaxValue

  // A way's cost: how many undecided links it has in the upper half, how long it is in the lower,
  // so that the lower cost is the better way.
  private val OneLink = 1L
  private val OneUndecided = 1L << Integer.SIZE

  private final case class Entry(cost: Long, node: Int)

  /** The walk from `topic` over the links that `decisions` do not stop. */
  def apply(graph: CategoryGraph, decisions: Decisions, topic: CategoryNode): Walk =
    val costs = new Array[Long](graph.categories)
    Arrays.fill(costs, Unreached)
    val via = new Array[Int](graph.categories)
    Arrays.fill(via, NoLink)
    val queue = PriorityQueue[Entry]((a, b) => JavaLong.compare(a.cost, b.cost))
    costs(topic.value) = 0
    queue.add(Entry(0, topic.value)): Unit

    def relax(link: LinkId, cost: Long): Unit =
      val child = graph.child(link).value
      if cost < costs(child) then
        costs(child) = cost
        via(child) = link.value
        queue.add(Entry(cost, child)): Unit
      // Every parent that gives this cost is walked before the child is, so the lowest link wins.
      else if cost == costs(child) && link.value < via(child) then via(child) = link.value

    @tailrec def walk(): Unit =
      if !queue.isEmpty then
        val next = queue.poll()
        if next.cost == costs(next.node) then
          graph.linksFrom(CategoryNode(next.node)).foreach { number =>
            val link = LinkId(number)
            decisions.state(link) match
              case State.Followed  => relax(link, next.cost + OneLink)
              case State.Undecided => relax(link, next.cost + OneUndecided + OneLink)
              case State.Stopped   => ()
          }
        walk()

    walk()
    new Walk(graph, costs, via)
