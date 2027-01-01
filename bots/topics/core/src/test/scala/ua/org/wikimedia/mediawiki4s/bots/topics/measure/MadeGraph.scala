package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

/** A made-up graph. A category's place in `categories` is its number, and an article's place in
  * `articles`, which names each one's categories, is the article's.
  */
final case class MadeGraph(
    categories: Vector[String],
    links: Vector[(String, String)],
    articles: Vector[Vector[String]]
):

  private val FirstCategory = 1000L
  private val FirstArticle = 1000000L

  private val pages: Map[String, PageId] =
    categories.zipWithIndex.map((title, at) => title -> PageId(FirstCategory + at)).toMap

  val graph: CategoryGraph =
    val builder = CategoryGraph.Builder("en.example", LocalDate.of(2026, 1, 1))
    categories.foreach(title => builder.category(pages(title), CategoryName(title)))
    articles.zipWithIndex.foreach { (of, at) =>
      val id = PageId(FirstArticle + at)
      builder.article(id, PageTitle(s"Article_${at.toString}"))
      of.foreach(title => builder.member(id, CategoryName(title)))
    }
    links.foreach((parent, child) => builder.member(pages(child), CategoryName(parent)))
    builder.result()

  def node(title: String): CategoryNode = named(CategoryName(title))

  def named(name: CategoryName): CategoryNode =
    CategoryNode(categories.indexWhere(CategoryName(_) == name))

  def nodes(titles: String*): Vector[CategoryNode] = titles.toVector.map(node(_))

  /** Every link of the graph. */
  def all: LinkSet = LinkSet.of(graph.links, (0 until graph.links).map(LinkId(_)))

  /** Every link but those of `without`, each a parent and a child. */
  def allBut(without: (String, String)*): LinkSet =
    LinkSet.of(
      graph.links,
      (0 until graph.links).map(LinkId(_)).filterNot { link =>
        val ends = (categories(graph.parent(link).value), categories(graph.child(link).value))
        without.contains(ends)
      }
    )

object MadeGraph:

  /** `count` articles, each in the categories `of`. */
  def in(count: Int, of: String*): Vector[Vector[String]] = Vector.fill(count)(of.toVector)
