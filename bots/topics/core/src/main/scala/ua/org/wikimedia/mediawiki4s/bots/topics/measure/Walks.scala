package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** What a walk down from `start` reaches: each category with its fewest steps, `start` itself at
  * none, and the articles of all of them.
  */
final class Walked private[measure] (
    graph: CategoryGraph,
    val start: CategoryNode,
    over: LinkSet,
    distances: Array[Int]
):

  /** The fewest links from `start` to `node`, `None` when no way leads there. */
  def steps(node: CategoryNode): Option[Int] =
    Some(distances(node.value)).filter(_ != Walks.Unreached)

  /** Whether a way leads to `node`. */
  def reaches(node: CategoryNode): Boolean = distances(node.value) != Walks.Unreached

  /** Whether a walk from `start` over `links` finds the same by the same ways: no link that only
    * one of the two sets has leaves from what is reached.
    */
  private[measure] def isAlsoOver(links: LinkSet): Boolean =
    !over.apart(links).exists(link => reaches(graph.parent(link)))

  /** The links of a shortest way from `start` to `node`, which is reached: none to `start` itself.
    * Of several as short it is the one whose links, from the last to the first, have the lowest
    * numbers.
    */
  def way(node: CategoryNode): Vector[LinkId] =
    @tailrec def up(at: CategoryNode, below: List[LinkId]): List[LinkId] =
      if at == start then below
      else
        val last = LinkId(lasts(at.value))
        up(graph.parent(last), last :: below)
    up(node, Nil).toVector

  /** For each category that is reached, but for `start`, the last link of its way. */
  private lazy val lasts: Array[Int] =
    val found = new Array[Int](distances.length)
    Arrays.fill(found, Walks.NoLink)
    over.foreach { link =>
      val from = distances(graph.parent(link).value)
      val child = graph.child(link).value
      // The links come by their numbers, so the first is the lowest.
      if from != Walks.Unreached && distances(child) == from + 1 && found(child) == Walks.NoLink
      then found(child) = link.value
    }
    found

  /** How many categories lie at each number of steps from `start`, from none to the most. */
  private[measure] def categoriesByStep: Vector[Int] =
    val counts = new Array[Int](distances.foldLeft(0)(_ max _) + 1)
    distances.foreach(at => if at != Walks.Unreached then counts(at) += 1)
    counts.toVector

  /** The articles of the categories reached. */
  lazy val articles: ArticleSet = Walks.articlesOf(graph, distances)

/** The walks down a graph over a set of its links. Nothing changes it, so several threads may use
  * one at once.
  */
final class Walks(graph: CategoryGraph):

  /** The walk from `start` over the links `over`. */
  def walk(start: CategoryNode, over: LinkSet): Walked =
    Walked(graph, start, over, distances(Vector(start), over))

  /** The same, or `like`, a walk over other links from the same start, when it found the same. */
  private[measure] def walk(start: CategoryNode, over: LinkSet, like: Option[Walked]): Walked =
    like.filter(_.isAlsoOver(over)).getOrElse(walk(start, over))

  /** The articles of `from` and of every category below it over the links `over`. */
  def articles(from: CategoryNode, over: LinkSet): ArticleSet = articles(Vector(from), over)

  /** The articles of the categories `from` and of every category below one of them. */
  def articles(from: Vector[CategoryNode], over: LinkSet): ArticleSet =
    Walks.articlesOf(graph, distances(from, over))

  /** For each category the fewest links to it from one of `from`, breadth first. */
  private def distances(from: Vector[CategoryNode], over: LinkSet): Array[Int] =
    require(over.links == graph.links, "the links are of another graph")
    val found = new Array[Int](graph.categories)
    Arrays.fill(found, Walks.Unreached)
    // Every category joins it once.
    val queue = new Array[Int](graph.categories)

    def add(node: Int, distance: Int, end: Int): Int =
      if found(node) != Walks.Unreached then end
      else
        found(node) = distance
        queue(end) = node
        end + 1

    @tailrec def follow(links: Range, at: Int, distance: Int, end: Int): Int =
      if at == links.end then end
      else
        val link = LinkId(at)
        val next =
          if over.contains(link) then add(graph.child(link).value, distance, end) else end
        follow(links, at + 1, distance, next)

    @tailrec def walk(at: Int, end: Int): Unit =
      if at < end then
        val node = queue(at)
        val links = graph.linksFrom(CategoryNode(node))
        walk(at + 1, follow(links, links.start, found(node) + 1, end))

    walk(0, from.foldLeft(0)((end, node) => add(node.value, 0, end)))
    found

object Walks:

  private[measure] val Unreached = -1
  private[measure] val NoLink = -1

  private[measure] def articlesOf(graph: CategoryGraph, distances: Array[Int]): ArticleSet =
    val words = new Array[Long](ArticleSet.words(graph.articles))
    graph.allCategories.filter(node => distances(node.value) != Unreached).foreach { node =>
      graph.foreachArticle(node) { article =>
        words(article.value / ArticleSet.WordArticles) |= 1L << article.value
      }
    }
    ArticleSet.ofWords(graph.articles, words)
