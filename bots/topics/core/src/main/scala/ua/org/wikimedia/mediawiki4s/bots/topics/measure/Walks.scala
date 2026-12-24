package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** What a walk down from `start` reaches: each category with its fewest steps, `start` itself at
  * none, and the articles of all of them.
  */
final class Walked private[measure] (
    graph: CategoryGraph,
    val start: CategoryNode,
    distances: Array[Int]
):

  /** The fewest links from `start` to `node`, `None` when no way leads there. */
  def steps(node: CategoryNode): Option[Int] =
    Some(distances(node.value)).filter(_ != Walks.Unreached)

  /** Whether a way leads to `node`. */
  def reaches(node: CategoryNode): Boolean = distances(node.value) != Walks.Unreached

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
    Walked(graph, start, distances(Vector(start), over))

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

  private[measure] def articlesOf(graph: CategoryGraph, distances: Array[Int]): ArticleSet =
    val words = new Array[Long](ArticleSet.words(graph.articles))
    graph.allCategories.filter(node => distances(node.value) != Unreached).foreach { node =>
      graph.foreachArticle(node) { article =>
        words(article.value / ArticleSet.WordArticles) |= 1L << article.value
      }
    }
    ArticleSet.ofWords(graph.articles, words)
