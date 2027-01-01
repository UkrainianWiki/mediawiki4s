package ua.org.wikimedia.mediawiki4s.bots.topics

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, Property, StatementSource, Statements}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, ItemId}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}

/** A category of a [[SmallWiki]]: its name, its item's number and how many articles are in it.
  */
final case class SmallCategory(name: CategoryName, item: Option[Long], articles: Int)

/** A link of a [[SmallWiki]], its ends by their places in `categories`. */
final case class SmallLink(parent: Int, child: Int)

/** A statement of a [[SmallWiki]], its items by their numbers. */
final case class SmallStatement(property: Property, item: Long, value: Long)

/** Made-up categories, links and statements, small enough to read. A category's place in
  * `categories` is its number in the graph.
  */
final case class SmallWiki(
    categories: Vector[SmallCategory],
    links: Vector[SmallLink],
    statements: Vector[SmallStatement]
):

  private val FirstCategory = 1000L
  private val FirstArticle = 1000000L
  private val Day = LocalDate.of(2026, 1, 1)

  def graph: CategoryGraph =
    val builder = CategoryGraph.Builder("en.example", Day)
    categories.zipWithIndex.foreach { (category, at) =>
      val id = PageId(FirstCategory + at)
      builder.category(id, category.name)
      category.item.foreach(item => builder.item(id, ItemId(item)))
    }
    val owners = categories.flatMap(category => Vector.fill(category.articles)(category.name))
    owners.zipWithIndex.foreach { (name, at) =>
      val id = PageId(FirstArticle + at)
      builder.article(id, PageTitle(s"Article ${at.toString}"))
      builder.member(id, name)
    }
    links.foreach { link =>
      builder.member(PageId(FirstCategory + link.child), categories(link.parent).name)
    }
    builder.result()

  def facts: Facts =
    val builder = Statements.builder("en.example", Day, StatementSource.forRules("en.example"))
    statements.foreach { statement =>
      builder.add(statement.property, ItemId(statement.item), ItemId(statement.value))
    }
    Facts(graph, builder.result())

  /** The number in the graph of the category called `title`. */
  def node(title: String): CategoryNode =
    CategoryNode(categories.indexWhere(_.name == CategoryName(title)))
