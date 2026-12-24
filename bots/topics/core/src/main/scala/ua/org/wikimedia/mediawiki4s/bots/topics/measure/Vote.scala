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
  * @param voices
  *   for each topic, how many references have it; one with fewer than two judges nothing
  */
final class Vote private[measure] (
    val voices: Vector[Int],
    judging: Vector[ArticleSet],
    belonging: Vector[ArticleSet]
):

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

  /** What one reference says of one topic, both sets being of the wiki's articles.
    *
    * @param has
    *   those it has
    * @param under
    *   those of them it puts under the topic
    */
  private final case class Ballot(has: ArticleSet, under: ArticleSet)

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
    // For each reference, what it says of each topic, `None` for one it lacks.
    val polls = references.map(poll(_, items, first, main.articles)).toVector
    val counted = atOnce(items.indices.toVector) { topic =>
      count(main.articles, polls.flatMap(ballots => ballots(topic)))
    }
    val vote = Vote(counted.map(_.voices), counted.map(_.judged), counted.map(_.belonging))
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

  private def poll(
      reference: CategoryGraph,
      items: Vector[Option[ItemId]],
      first: collection.Map[Long, Int],
      articles: Int
  ): Vector[Option[Ballot]] =
    val there = pairs(reference, first, articles)
    val has = ArticleSet.where(articles)(article => there(article.value) >= 0)
    val categories = categoriesOf(reference, items)
    val climb = Climb(reference)
    atOnce(categories) { category =>
      category.map { topic =>
        val under = articlesUnder(reference, climb.chances(topic))
        Ballot(
          has,
          ArticleSet.where(articles) { article =>
            val other = there(article.value)
            other >= 0 && under(other)
          }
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

  /** For each item, the reference's category of it. */
  private def categoriesOf(
      reference: CategoryGraph,
      items: Vector[Option[ItemId]]
  ): Vector[Option[CategoryNode]] =
    val wanted = items.flatten.map(_.value).toSet
    val found = mutable.LongMap.empty[CategoryNode]
    reference.allCategories.foreach { category =>
      reference.item(category).map(_.value).filter(wanted).foreach { item =>
        found.getOrElseUpdate(item, category): Unit
      }
    }
    items.map(_.flatMap(item => found.get(item.value)))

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

  private final case class Counted(voices: Int, judged: ArticleSet, belonging: ArticleSet)

  private def count(articles: Int, ballots: Vector[Ballot]): Counted =
    if ballots.size < Needed then
      val none = ArticleSet.where(articles)(_ => false)
      Counted(ballots.size, none, none)
    else
      def having(article: ArticleNode): Int = ballots.count(_.has.contains(article))
      val judged = ArticleSet.where(articles)(having(_) >= Needed)
      val belonging = ArticleSet.where(articles) { article =>
        val under = ballots.count(_.under.contains(article))
        judged.contains(article) && under > having(article) - under
      }
      Counted(ballots.size, judged, belonging)

  /** `run` of every item, as many at a time as there are processors, in the items' order. */
  private def atOnce[A, B](items: Vector[A])(run: A => B): Vector[B] =
    val tasks = items.map[Callable[B]](item => () => run(item))
    Using.resource(Executors.newFixedThreadPool(Runtime.getRuntime.availableProcessors)) { pool =>
      pool.invokeAll(tasks.asJava).asScala.map(_.get).toVector
    }
