package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, ItemId}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

/** A made-up category, its item's number too. */
final case class Filed(title: String, item: Option[Long])

/** A made-up article: its item's number and the categories it is in. Its place in the graph's
  * articles is its number.
  */
final case class FiledArticle(item: Option[Long], in: Vector[String])

/** A made-up wiki of one run whose pages have items, for the vote. */
final case class FiledGraph(
    wiki: String,
    day: LocalDate,
    categories: Vector[Filed],
    links: Vector[(String, String)],
    articles: Vector[FiledArticle]
):

  private val FirstCategory = 1000L
  private val FirstArticle = 1000000L

  private val pages: Map[String, PageId] =
    categories.zipWithIndex.map((c, at) => c.title -> PageId(FirstCategory + at)).toMap

  val graph: CategoryGraph =
    val builder = CategoryGraph.Builder(wiki, day)
    categories.foreach { category =>
      builder.category(pages(category.title), CategoryName(category.title))
      category.item.foreach(item => builder.item(pages(category.title), ItemId(item)))
    }
    articles.zipWithIndex.foreach { (article, at) =>
      val id = PageId(FirstArticle + at)
      builder.article(id, PageTitle(s"Article_${at.toString}"))
      article.item.foreach(item => builder.item(id, ItemId(item)))
      article.in.foreach(title => builder.member(id, CategoryName(title)))
    }
    links.foreach((parent, child) => builder.member(pages(child), CategoryName(parent)))
    builder.result()

  def node(title: String): CategoryNode = CategoryNode(categories.indexWhere(_.title == title))
