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
  * A reference whose tree has drifted has no voice for a topic either: one where the topic holds
  * more than [[Vote.Drift]] times the median share of a reference's articles, as a physics that
  * holds poets and kings does.
  *
  * A topic is one of those the vote was made for, by its number among them. An article is judged
  * when two references that have a voice have it, and belongs when more than half of those that
  * have it put it under the topic. It is clearly wrong for the topic when it is judged and none of
  * them does: between the two, trees only differ.
  *
  * The vote says of the wiki's categories too in how many of the references with a voice each one
  * is, by its item, and in how many it is under the topic, its chance being [[Vote.Cut]] or more.
  */
final class Vote private[measure] (private[measure] val topics: Vector[Vote.OfTopic]):

  /** For each topic, how many references have a voice; one with fewer than two judges nothing. */
  val voices: Vector[Int] = topics.map(_.voices)

  /** How many references with a voice for `topic` have `category`. */
  def categoryVoices(topic: Int, category: CategoryNode): Int =
    topics(topic).categories.voices(category.value)

  /** How many of those put `category` under `topic`. */
  def categoryUnder(topic: Int, category: CategoryNode): Int =
    topics(topic).categories.under(category.value)

  /** The articles judged for `topic`. */
  def judgedOf(topic: Int): ArticleSet = topics(topic).judged

  /** The articles that belong to `topic`, all of them judged. */
  def belongingOf(topic: Int): ArticleSet = topics(topic).belonging

  /** The articles that are clearly wrong for `topic`, all of them judged. */
  def wrongOf(topic: Int): ArticleSet = topics(topic).wrong

  def judged(topic: Int, article: ArticleNode): Boolean = judgedOf(topic).contains(article)

  def belongs(topic: Int, article: ArticleNode): Boolean = belongingOf(topic).contains(article)

object Vote:

  /** The least chance of a category to come to a topic for its articles to be under it. */
  private[measure] val Cut = 0.1

  /** The fewest references that judge: of a topic, and of an article. */
  private[measure] val Needed = 2

  /** A reference has no voice for a topic that holds more than so many times the median share of
    * the references' articles.
    */
  private[measure] val Drift = 3

  /** What the vote says of one topic. */
  private[measure] final case class OfTopic(
      voices: Int,
      judged: ArticleSet,
      belonging: ArticleSet,
      wrong: ArticleSet,
      categories: CategoryCounts,
      drifted: Vector[Drifted]
  )

  /** A reference that has a topic and no voice for it, since the topic's tree has drifted there.
    *
    * @param share
    *   the share of its articles that it has under the topic
    * @param usual
    *   the median share of the references that have the topic
    */
  private[measure] final case class Drifted(wiki: String, share: Double, usual: Double)

  /** For one topic, two counts for each of the wiki's categories, by its number: the references
    * with a voice that have it, and those of them that put it under the topic. A byte each, for
    * there are few references.
    */
  private[measure] final case class CategoryCounts(voices: IArray[Byte], under: IArray[Byte])

  /** What one reference says of one topic, of the wiki's articles and of its categories, the latter
    * by their numbers.
    *
    * @param wiki
    *   the reference
    * @param share
    *   the share of all its articles that it has under the topic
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
      wiki: String,
      share: Double,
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
    val vote = Vote(counted)
    (vote, notes(main, topics, vote))

  /** Which references have no voice for a topic since they have drifted, and why each topic with
    * fewer than [[Needed]] voices is not judged.
    */
  private[measure] def notes(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      vote: Vote
  ): Vector[Note] =
    def note(topic: CategoryNode, message: String): Note =
      Note(s"topic ${Titles.spaced(main.title(topic))}", None, message)
    val drifted =
      for
        (topic, of) <- topics.zip(vote.topics)
        reference <- of.drifted
      yield note(
        topic,
        s"${reference.wiki} has no voice: the topic holds ${Shares.percent(reference.share)} of its " +
          s"articles, over ${Drift.toString} times the median of the reference wikis, " +
          Shares.percent(reference.usual)
      )
    // Fewer than half can have drifted, so a topic with too few voices is one that few have.
    val without = topics.zip(vote.voices).filter((_, held) => held < Needed).map { (topic, held) =>
      val why =
        if main.item(topic).isEmpty then "the category has no Wikidata item"
        else
          val have = if held == 1 then "has" else "have"
          s"${held.toString} of the reference wikis $have a category of its item, and two are needed"
      note(topic, s"no vote: $why")
    }
    drifted ++ without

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
          reference.wiki,
          Shares.of(under.count(identity), reference.articles),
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

  /** The references that have the topic, those with a voice first, then those that have drifted. */
  private def voiced(ballots: Vector[Ballot]): (Vector[Ballot], Vector[Drifted]) =
    if ballots.isEmpty then (ballots, Vector.empty)
    else
      val shares = ballots.map(_.share).sorted
      val usual = Median.of(shares.size, shares(_))
      val (drifted, steady) = ballots.partition(_.share > Drift * usual)
      (steady, drifted.map(ballot => Drifted(ballot.wiki, ballot.share, usual)))

  private def count(articles: Int, categories: Int, all: Vector[Ballot]): OfTopic =
    val (ballots, drifted) = voiced(all)
    val counts = CategoryCounts(
      IArray.tabulate(categories)(at => ballots.count(_.hasCategory(at)).toByte),
      IArray.tabulate(categories)(at => ballots.count(_.underCategory(at)).toByte)
    )
    if ballots.size < Needed then
      val none = ArticleSet.where(articles)(_ => false)
      OfTopic(ballots.size, none, none, none, counts, drifted)
    else
      def having(article: ArticleNode): Int = ballots.count(_.has.contains(article))
      def under(article: ArticleNode): Int = ballots.count(_.under.contains(article))
      val judged = ArticleSet.where(articles)(having(_) >= Needed)
      val belonging = ArticleSet.where(articles) { article =>
        val inside = under(article)
        judged.contains(article) && inside > having(article) - inside
      }
      val wrong =
        ArticleSet.where(articles)(article => judged.contains(article) && under(article) == 0)
      OfTopic(ballots.size, judged, belonging, wrong, counts, drifted)

  /** `run` of every item, as many at a time as there are processors, in the items' order. */
  private def atOnce[A, B](items: Vector[A])(run: A => B): Vector[B] =
    val tasks = items.map[Callable[B]](item => () => run(item))
    Using.resource(Executors.newFixedThreadPool(Runtime.getRuntime.availableProcessors)) { pool =>
      pool.invokeAll(tasks.asJava).asScala.map(_.get).toVector
    }
