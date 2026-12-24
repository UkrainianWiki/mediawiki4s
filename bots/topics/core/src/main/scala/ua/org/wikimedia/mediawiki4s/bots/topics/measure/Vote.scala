package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import java.util.concurrent.{Callable, Executors}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using

import ua.org.wikimedia.mediawiki4s.bots.topics.Titles
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Note
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  ItemId
}

/** Which articles of a wiki belong to its topics by what other wikis, the references, file under
  * them. An article of a reference is that of the wiki with the same item, and a reference's topic
  * is its category with the item of the wiki's. A reference puts an article under a topic when a
  * category of it has a chance of [[Vote.Cut]] or more to climb to it ([[Climb]]); one without the
  * topic has no voice for it. Of two pages of a wiki with one item the first by page id counts.
  *
  * A topic is one of those the vote was made for, by its number among them. An article is judged
  * when two references that have a voice have it, and belongs when more than half of those that
  * have it put it under the topic.
  *
  * The vote says of the wiki's categories too in how many of the references that have the topic
  * each one is, by its item, and in how many it is under the topic, its chance being [[Vote.Cut]]
  * or more.
  *
  * @param voices
  *   for each topic, how many references have it; one with fewer than two judges nothing
  */
final class Vote private[measure] (
    val voices: Vector[Int],
    judging: Vector[ArticleSet],
    belonging: Vector[ArticleSet],
    private[measure] val categories: Vector[Vote.CategoryCounts]
):

  /** How many references that have `topic` have `category` too. */
  def categoryVoices(topic: Int, category: CategoryNode): Int =
    categories(topic).voices(category.value)

  /** How many of those put `category` under `topic`. */
  def categoryUnder(topic: Int, category: CategoryNode): Int =
    categories(topic).under(category.value)

  /** The articles judged for `topic`. */
  def judgedOf(topic: Int): ArticleSet = judging(topic)

  /** The articles that belong to `topic`, all of them judged. */
  def belongingOf(topic: Int): ArticleSet = belonging(topic)

  def judged(topic: Int, article: ArticleNode): Boolean = judging(topic).contains(article)

  def belongs(topic: Int, article: ArticleNode): Boolean = belonging(topic).contains(article)

object Vote:

  /** The least chance of a category to come to a topic for its articles to be under it. */
  private[measure] val Cut = 0.1

  /** The fewest references that judge: of a topic, and of an article. */
  private[measure] val Needed = 2

  /** For one topic, two counts for each of the wiki's categories, by its number: the references
    * that have it, and those that put it under the topic. A byte each, for there are few
    * references.
    */
  private[measure] final case class CategoryCounts(voices: IArray[Byte], under: IArray[Byte])

  /** What one reference says of one topic, of the wiki's articles and of its categories, the latter
    * by their numbers.
    *
    * @param has
    *   the articles it has
    * @param under
    *   those of them it puts under the topic
    * @param hasCategory
    *   whether it has each category
    * @param underCategory
    *   whether it puts each under the topic
    */
  private final case class Ballot(
      has: ArticleSet,
      under: ArticleSet,
      hasCategory: IArray[Boolean],
      underCategory: IArray[Boolean]
  )

  /** The vote of `references` on the articles of `main` for `topics`, its categories, with a note
    * for each topic that is not judged. The references are asked for one after another, each when
    * the one before is done with, so only one is held.
    */
  def of(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      references: Iterator[CategoryGraph]
  ): (Vote, Vector[Note]) =
    val items = topics.map(main.item)
    val first = firstByItem(main)
    val categoryItems = itemsOfCategories(main)
    // For each reference, what it says of each topic, `None` for one it lacks.
    val polls =
      references.map(poll(_, items, first, categoryItems, main.articles)).toVector
    val counted = atOnce(items.indices.toVector) { topic =>
      count(main.articles, main.categories, polls.flatMap(ballots => ballots(topic)))
    }
    val vote = Vote(
      counted.map(_.voices),
      counted.map(_.judged),
      counted.map(_.belonging),
      counted.map(_.categories)
    )
    (vote, notes(main, topics, vote.voices))

  /** Why each topic with fewer than [[Needed]] voices is not judged. */
  private[measure] def notes(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      voices: Vector[Int]
  ): Vector[Note] =
    topics.zip(voices).filter((_, held) => held < Needed).map { (topic, held) =>
      val why =
        if main.item(topic).isEmpty then "the category has no Wikidata item"
        else
          val have = if held == 1 then "has" else "have"
          s"${held.toString} of the reference wikis $have a category of its item, and two are needed"
      Note(s"topic ${Titles.spaced(main.title(topic))}", None, s"no vote: $why")
    }

  /** The first article of each item, by page id. */
  private def firstByItem(main: CategoryGraph): collection.Map[Long, Int] =
    val first = mutable.LongMap.empty[Int]
    main.allArticles.foreach { article =>
      main.articleItem(article).foreach { item =>
        first.getOrElseUpdate(item.value, article.value): Unit
      }
    }
    first

  /** For each category, by its number, the number of its item, or 0 when it has none or a category
    * with a lower page id has the same.
    */
  private def itemsOfCategories(main: CategoryGraph): IArray[Long] =
    val taken = mutable.HashSet.empty[Long]
    val items = new Array[Long](main.categories)
    main.allCategories.foreach { category =>
      main.item(category).filter(item => taken.add(item.value)).foreach { item =>
        items(category.value) = item.value
      }
    }
    IArray.unsafeFromArray(items)

  private def poll(
      reference: CategoryGraph,
      items: Vector[Option[ItemId]],
      first: collection.Map[Long, Int],
      categoryItems: IArray[Long],
      articles: Int
  ): Vector[Option[Ballot]] =
    val there = pairs(reference, first, articles)
    val has = ArticleSet.where(articles)(article => there(article.value) >= 0)
    val byItem = categoriesByItem(reference)
    // For each category of the wiki, the reference's one with its item, or -1.
    val categories = IArray.tabulate(categoryItems.length) { at =>
      byItem.get(categoryItems(at)).fold(-1)(_.value)
    }
    val hasCategory = categories.map(_ >= 0)
    val climb = Climb(reference)
    atOnce(items.map(_.flatMap(item => byItem.get(item.value)))) { found =>
      found.map { topic =>
        val chances = climb.chances(topic)
        val under = articlesUnder(reference, chances)
        Ballot(
          has,
          ArticleSet.where(articles) { article =>
            val other = there(article.value)
            other >= 0 && under(other)
          },
          hasCategory,
          categories.map(other => other >= 0 && chances(other) >= Cut)
        )
      }
    }

  /** For each article of the wiki, the reference's one with its item, or -1. */
  private def pairs(
      reference: CategoryGraph,
      first: collection.Map[Long, Int],
      articles: Int
  ): Array[Int] =
    val there = Array.fill(articles)(-1)
    reference.allArticles.foreach { other =>
      reference.articleItem(other).flatMap(item => first.get(item.value)).foreach { article =>
        if there(article) < 0 then there(article) = other.value
      }
    }
    there

  /** The first category of each item, by page id. */
  private def categoriesByItem(reference: CategoryGraph): collection.Map[Long, CategoryNode] =
    val found = mutable.LongMap.empty[CategoryNode]
    reference.allCategories.foreach { category =>
      reference.item(category).foreach { item =>
        found.getOrElseUpdate(item.value, category): Unit
      }
    }
    found

  /** Whether each article of the reference, by its number, is in a category whose chance is at
    * least [[Cut]].
    */
  private def articlesUnder(
      reference: CategoryGraph,
      chances: IArray[Double]
  ): IArray[Boolean] =
    val under = new Array[Boolean](reference.articles)
    reference.allCategories.filter(category => chances(category.value) >= Cut).foreach { category =>
      reference.foreachArticle(category)(article => under(article.value) = true)
    }
    IArray.unsafeFromArray(under)

  private final case class Counted(
      voices: Int,
      judged: ArticleSet,
      belonging: ArticleSet,
      categories: CategoryCounts
  )

  private def count(articles: Int, categories: Int, ballots: Vector[Ballot]): Counted =
    val counts = CategoryCounts(
      IArray.tabulate(categories)(at => ballots.count(_.hasCategory(at)).toByte),
      IArray.tabulate(categories)(at => ballots.count(_.underCategory(at)).toByte)
    )
    if ballots.size < Needed then
      val none = ArticleSet.where(articles)(_ => false)
      Counted(ballots.size, none, none, counts)
    else
      def having(article: ArticleNode): Int = ballots.count(_.has.contains(article))
      val judged = ArticleSet.where(articles)(having(_) >= Needed)
      val belonging = ArticleSet.where(articles) { article =>
        val under = ballots.count(_.under.contains(article))
        judged.contains(article) && under > having(article) - under
      }
      Counted(ballots.size, judged, belonging, counts)

  /** `run` of every item, as many at a time as there are processors, in the items' order. */
  private def atOnce[A, B](items: Vector[A])(run: A => B): Vector[B] =
    val tasks = items.map[Callable[B]](item => () => run(item))
    Using.resource(Executors.newFixedThreadPool(Runtime.getRuntime.availableProcessors)) { pool =>
      pool.invokeAll(tasks.asJava).asScala.map(_.get).toVector
    }
