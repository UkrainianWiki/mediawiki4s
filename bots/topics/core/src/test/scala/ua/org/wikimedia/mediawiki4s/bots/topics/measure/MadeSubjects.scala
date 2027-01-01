package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.*
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{
  Facts,
  Property,
  StatementSource,
  Statements,
  Wanted
}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode, ItemId}
import ua.org.wikimedia.mediawiki4s.title.CategoryName

/** A made-up statement, its items by their numbers. */
final case class MadeStatement(property: Property, item: Long, value: Long)

/** A made-up wiki with subjects, whose categories are "Chemistry", "Physics" and so on, and with
  * statements to judge its articles by. The category of a subject has the item 1000 and more, and
  * its main topic is the item of `subjects`.
  *
  * @param subjects
  *   the subjects' titles and the items of what they are about, `None` for a category whose item
  *   says nothing
  * @param articles
  *   the articles' items, in the order of the articles' numbers
  * @param local
  *   those of the subjects that are local
  */
final case class MadeSubjects(
    subjects: Vector[(String, Option[Long])],
    articles: Vector[Long],
    statements: Vector[MadeStatement],
    local: Set[String]
):

  private val Wiki = "uk.example"
  private val FirstCategory = 1000L

  private val made = FiledGraph(
    Wiki,
    VoteWikis.Day,
    subjects.zipWithIndex.map { case ((title, _), at) => Filed(title, Some(FirstCategory + at)) },
    Vector.empty,
    articles.map(item => FiledArticle(Some(item), Vector.empty))
  )

  def node(title: String): CategoryNode = made.node(title)

  def facts(fetched: Vector[Wanted]): Facts =
    val builder = Statements.builder(Wiki, VoteWikis.Day, fetched)
    subjects.zipWithIndex.foreach { case ((_, about), at) =>
      about.foreach { item =>
        builder.add(Property.MainTopic, ItemId(FirstCategory + at), ItemId(item))
      }
    }
    statements.foreach(s => builder.add(s.property, ItemId(s.item), ItemId(s.value)))
    Facts(made.graph, builder.result())

  def facts: Facts =
    facts(StatementSource.forRules(Wiki) ++ StatementSource.forJudging(Wiki))

  /** The book of the subjects with these lines. */
  def book(marks: Vector[Mark], concepts: Vector[Concept]): ResolvedBook =
    val (resolved, _) = Rulebook(
      WikiFile(Wiki, "Category", CategoryName("Root"), Vector.empty, None),
      Vector.empty,
      marks,
      Vector.empty,
      subjects.map((title, _) => CategoryName(title)),
      Vector.empty,
      Vector.empty,
      concepts,
      local.map(CategoryName(_)),
      None,
      "version",
      Map.empty
    ).resolve(made.graph)
    resolved

  def typed(marks: Vector[Mark], concepts: Vector[Concept]): Typed =
    val (typed, _) = Typed.of(facts, book(marks, concepts))
    typed.getOrElse(sys.error("nothing is judged"))

  /** The number of the article of `item`. */
  def article(item: Long): ArticleNode = ArticleNode(articles.indexOf(item))

  /** The items of the articles in `set`. */
  def items(set: ArticleSet): Vector[Long] =
    articles.indices.toVector.filter(at => set.contains(ArticleNode(at))).map(articles)
