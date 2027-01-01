package ua.org.wikimedia.mediawiki4s.bots.topics.list

import java.lang.Long as JavaLong

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decisions, State}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** An undecided link from a category that is certainly in a topic, and how many articles that are
  * not certain yet are below it over followed links.
  */
final case class Settling(link: LinkId, articles: Int)

private[topics] object Settling:

  /** How many links are named. */
  val Most: Int = 10

  // The categories below that are walked at once, a bit of a Long for each.
  private val AtOnce = JavaLong.SIZE

  /** The first [[Most]] of [[all]]. */
  def most(
      graph: CategoryGraph,
      decisions: Decisions,
      walk: Walk,
      open: Int => Boolean
  ): Vector[Settling] = all(graph, decisions, walk, open).take(Most)

  /** Every link that would settle an article, those that would settle the most first, the lower
    * link number first of two that would settle as many.
    *
    * @param walk
    *   the topic's walk
    * @param open
    *   whether an article, by its number, is not certain yet and may become so
    */
  def all(
      graph: CategoryGraph,
      decisions: Decisions,
      walk: Walk,
      open: Int => Boolean
  ): Vector[Settling] =
    val links = graph.allCategories
      .filter(walk.certain)
      .flatMap(graph.linksFrom(_).iterator.map(LinkId(_)))
      .filter { link =>
        decisions.state(link) == State.Undecided && !walk.certain(graph.child(link))
      }
      .toVector
    val count = Count(graph, decisions, walk, open)
    val below = links
      .map(graph.child(_))
      .distinct
      .grouped(AtOnce)
      .flatMap(children => children.zip(count(children)))
      .toMap
    links
      .map(link => Settling(link, below(graph.child(link))))
      .filter(_.articles > 0)
      .sortBy(settling => (-settling.articles, settling.link.value))

  /** Counts, for some categories at once, the open articles below each: a category's and an
    * article's `Long` has the bit of each of them that reaches it, so the categories below are
    * walked once for all, loops included.
    */
  private final class Count(
      graph: CategoryGraph,
      decisions: Decisions,
      walk: Walk,
      open: Int => Boolean
  ):

    private val categories = new Array[Long](graph.categories)
    private val articles = new Array[Long](graph.articles)

    /** The counts of at most [[AtOnce]] categories, in their order. */
    def apply(from: Vector[CategoryNode]): Vector[Int] =
      val reached = spread(from)
      val held = mutable.ArrayBuilder.make[Int]
      reached.foreach { node =>
        graph.foreachArticle(node) { article =>
          if open(article.value) then
            if articles(article.value) == 0 then held += article.value
            articles(article.value) |= categories(node.value)
        }
      }
      val counts = new Array[Int](from.size)
      held.result().foreach { article =>
        @tailrec def bits(left: Long): Unit =
          if left != 0 then
            counts(JavaLong.numberOfTrailingZeros(left)) += 1
            bits(left & (left - 1))
        bits(articles(article))
        articles(article) = 0
      }
      reached.foreach(node => categories(node.value) = 0)
      counts.toVector

    /** Gives every category below `from` over followed links, `from` too, the bits of those of
      * `from` that reach it, and returns them.
      */
    private def spread(from: Vector[CategoryNode]): collection.Set[CategoryNode] =
      val reached = mutable.LinkedHashSet.empty[CategoryNode]
      val waiting = mutable.LinkedHashSet.empty[CategoryNode]

      def give(node: CategoryNode, bits: Long): Unit =
        val joined = categories(node.value) | bits
        if joined != categories(node.value) then
          categories(node.value) = joined
          reached += node
          waiting += node

      @tailrec def walkDown(): Unit =
        if waiting.nonEmpty then
          val node = waiting.head
          waiting -= node
          graph.linksFrom(node).foreach { number =>
            val link = LinkId(number)
            val child = graph.child(link)
            if decisions.state(link) == State.Followed && !walk.certain(child) then
              give(child, categories(node.value))
          }
          walkDown()

      from.zipWithIndex.foreach((node, at) => give(node, 1L << at))
      walkDown()
      reached
