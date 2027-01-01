package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Statement, TopicFile}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{Facts, Property, StatementSource, Statements}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Filed, FiledArticle, FiledGraph, VoteWikis}
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** Made-up wikis with articles that a line of a topic's file puts inside or outside. */
object MadeLines:

  private val Wiki = "en.example"
  private val InsideClass = ItemId(8)
  private val OutsideClass = ItemId(9)

  def inside(in: String*): FiledArticle = FiledArticle(Some(1), in.toVector)

  def outside(in: String*): FiledArticle = FiledArticle(Some(2), in.toVector)

  /** `count` articles of which no line speaks. */
  def plain(count: Int, in: String*): Vector[FiledArticle] =
    Vector.fill(count)(FiledArticle(None, in.toVector))

  def graph(
      titles: Vector[String],
      links: Vector[(String, String)],
      articles: Vector[FiledArticle]
  ): FiledGraph =
    FiledGraph(Wiki, VoteWikis.Day, titles.map(Filed(_, None)), links, articles)

  def facts(made: FiledGraph): Facts =
    val statements = Statements.builder(Wiki, VoteWikis.Day, StatementSource.forRules(Wiki))
    statements.add(Property.InstanceOf, ItemId(1), InsideClass)
    statements.add(Property.InstanceOf, ItemId(2), OutsideClass)
    Facts(made.graph, statements.result())

  /** The file that says so for `topic`. */
  def file(topic: String): TopicFile =
    def line(of: ItemId) = Vector(Statement(Property.InstanceOf, of, false, "made up"))
    TopicFile(
      CategoryName(topic),
      Vector.empty,
      line(InsideClass),
      line(OutsideClass),
      Vector.empty,
      None,
      None
    )
