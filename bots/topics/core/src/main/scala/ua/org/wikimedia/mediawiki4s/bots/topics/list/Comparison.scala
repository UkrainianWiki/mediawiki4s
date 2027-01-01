package ua.org.wikimedia.mediawiki4s.bots.topics.list

import ua.org.wikimedia.mediawiki4s.bots.topics.project.{TheirArticle, TheirProject}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  ArticleRatings,
  CategoryGraph,
  ItemId
}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns}
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Where an article of a project of another wiki stands in a topic's list. */
enum Beside(val word: String):
  case Certain extends Beside(Part.Certain.word)
  case Undecided extends Beside(Part.Undecided.word)
  case Contradictory extends Beside(Part.Contradictory.word)

  /** The article is here, and the topic does not bring it or leaves it out. */
  case Elsewhere extends Beside("elsewhere")

  /** No article here has the item. */
  case Missing extends Beside("missing")

/** A project of another wiki beside a topic's list, article by article, matched by their Wikidata
  * items.
  *
  * @param rows
  *   its articles that have an item, by their importance there, their quality there, then their
  *   title there
  * @param withoutItem
  *   how many have none, so that nothing can be said of them
  * @param hasImportance
  *   whether the project says of any of its articles how much it matters
  */
final case class Comparison(
    rows: Vector[Comparison.Row],
    withoutItem: Int,
    hasImportance: Boolean
):

  /** How many articles stand in each place, zeros too. */
  def counts: Map[Beside, Int] =
    val found = rows.groupMapReduce(_.part)(_ => 1)(_ + _)
    Beside.values.map(part => part -> found.getOrElse(part, 0)).toMap

object Comparison:

  /** An article here: its page, and what the projects of this wiki say of it, as a row of the
    * topic's list has it.
    */
  final case class Ours(
      pageId: PageId,
      title: PageTitle,
      quality: Option[String],
      importance: Option[String]
  )

  /** A row of a comparison's file. What the other wiki says is in `theirs` and in columns of its
    * own, and never stands for what this one does not say.
    */
  final case class Row(part: Beside, item: ItemId, theirs: TheirArticle, ours: Option[Ours])

  val columns: Columns[Row] = Columns[Row](
    Column.text("part")(_.part.word),
    Column.optionalLong("page_id")(_.ours.map(_.pageId.value)),
    Column.optionalText("title")(_.ours.map(_.title.value)),
    Column.text("item")(_.item.text),
    Column.text("their_title")(_.theirs.title.value),
    Column.optionalText("their_quality")(_.theirs.quality),
    Column.optionalText("their_importance")(_.theirs.importance),
    Column.optionalText("quality")(_.ours.flatMap(_.quality)),
    Column.optionalText("importance")(_.ours.flatMap(_.importance))
  )

  /** @param ratings
    *   what the projects of this wiki say, as `list` was made with
    */
  def of(
      graph: CategoryGraph,
      list: TopicList,
      ratings: Option[ArticleRatings],
      theirs: TheirProject
  ): Comparison =
    val wanted = theirs.articles.flatMap(_.item).toSet
    def standing(node: ArticleNode): Beside = place(list.placed(node).part)
    // Two articles may have one item, one of them by mistake: the one that stands best is taken.
    val here = graph.allArticles
      .flatMap(node => graph.articleItem(node).filter(wanted).map(_ -> node))
      .toVector
      .groupMapReduce((item, _) => item)((_, node) => node) { (first, second) =>
        if standing(second).ordinal < standing(first).ordinal then second else first
      }
    def ours(node: ArticleNode): Ours =
      val id = graph.articleId(node)
      val grades = Grades.of(ratings.fold(Vector.empty)(_.of(id)), list.project.used)
      Ours(id, graph.articleTitle(node), grades.quality, grades.importance)
    val rows =
      for
        article <- theirs.articles
        item <- article.item
      yield
        val node = here.get(item)
        val part = node.fold(Beside.Missing)(standing)
        Row(part, item, article, node.map(ours))
    Comparison(
      rows.sortBy(row => TheirWords.order(row.theirs)),
      theirs.withoutItem,
      theirs.articles.flatMap(_.importance).exists(TheirWords.isImportance)
    )

  private def place(part: Option[Part]): Beside = part match
    case Some(Part.Certain)       => Beside.Certain
    case Some(Part.Undecided)     => Beside.Undecided
    case Some(Part.Contradictory) => Beside.Contradictory
    case None                     => Beside.Elsewhere

/** The words of the English Wikipedia's projects, which many wikis with the same extension use too.
  * They order the rows, and tell whether a project gives an importance at all. A word that is not
  * among them is written as it is.
  */
private[topics] object TheirWords:

  private val Qualities = Vector("FA", "FL", "A", "GA", "B", "C", "Start", "Stub", "List")
  private val Importances = Vector("Top", "High", "Mid", "Low", "Bottom")

  /** What a project writes that has not said how much an article matters. */
  private val NoImportance = Set("Unknown", "NA")

  def isImportance(word: String): Boolean = !NoImportance(word)

  /** The best first; another word after these, and none last. */
  def order(article: TheirArticle): (Int, Int, String) =
    (
      rank(Importances, article.importance),
      rank(Qualities, article.quality),
      article.title.value
    )

  private def rank(words: Vector[String], word: Option[String]): Int =
    word.fold(words.size + 1) { said =>
      val at = words.indexOf(said)
      if at < 0 then words.size else at
    }
