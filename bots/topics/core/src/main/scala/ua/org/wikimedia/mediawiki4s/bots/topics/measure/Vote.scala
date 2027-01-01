package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Note
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.AtOnce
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
  * A reference whose tree has drifted has no voice for a general topic either: one where the topic
  * holds more than [[Vote.Drift]] times the median share of a reference's articles, as a physics
  * that holds poets and kings does. For a local topic it keeps its voice, since it may only cover
  * the country more than the others do.
  *
  * A topic is one of those the vote was made for, by its number among them. An article is judged
  * when two references that have a voice have it, and belongs when more than half of those that
  * have it put it under the topic. It is clearly wrong for the topic when it is judged and none of
  * them does: between the two, trees only differ.
  *
  * The vote says of the wiki's categories too in how many of the references with a voice each one
  * is, by its item, and in how many it is under the topic, its chance being [[Vote.Cut]] or more.
  *
  * @param subjects
  *   the topics that the vote was made for, in the order in which they are numbered
  * @param references
  *   the references, in the order in which they were asked
  */
final class Vote private[measure] (
    val subjects: Vector[CategoryNode],
    private[measure] val topics: Vector[Vote.OfTopic],
    private[measure] val references: Vector[Vote.Reference]
):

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

  /** The references with a voice for `topic` that have `article`. */
  def having(topic: Int, article: ArticleNode): Vector[String] =
    references.filter(r => r.voices(topic) && r.has.contains(article)).map(_.wiki)

object Vote:

  /** The least chance of a category to come to a topic for its articles to be under it. */
  private[measure] val Cut = 0.1

  /** The fewest references that judge: of a topic, and of an article. */
  private[measure] val Needed = 2

  /** A topic that holds more than so many times the median share of the references' articles is an
    * outlier in that reference.
    */
  private[measure] val Drift = 3

  /** How many references a vote takes, for the counts of [[CategoryCounts]] are bytes. */
  private val Most = Byte.MaxValue.toInt

  /** Refuses a vote of `references` references when they are more than it takes. */
  private[measure] def holds(references: Int): Unit =
    require(references <= Most, s"a vote cannot be made of more than ${Most.toString} references")

  /** A reference: the wiki's articles that it has, and the topics, by their numbers, for which it
    * has a voice.
    */
  private[measure] final case class Reference(wiki: String, has: ArticleSet, voices: Set[Int])

  /** What the vote says of one topic. */
  private[measure] final case class OfTopic(
      voices: Int,
      judged: ArticleSet,
      belonging: ArticleSet,
      wrong: ArticleSet,
      categories: CategoryCounts,
      outliers: Vector[Outlier]
  )

  /** A reference in which a topic holds far more than in the others.
    *
    * @param share
    *   the share of its articles that it has under the topic
    * @param usual
    *   the median share of the references that have the topic
    * @param voice
    *   whether it has a voice for the topic all the same, the topic being local
    */
  private[measure] final case class Outlier(
      wiki: String,
      share: Double,
      usual: Double,
      voice: Boolean
  )

  /** For one topic, two counts for each of the wiki's categories, by its number: the references
    * with a voice that have it, and those of them that put it under the topic. A byte each, for
    * there are few references, [[Most]] at most.
    */
  private[measure] final case class CategoryCounts(voices: IArray[Byte], under: IArray[Byte])

  /** What one reference says of one topic, of the wiki's articles and of its categories, the latter
    * by their numbers.
    *
    * @param wiki
    *   the reference
    * @param share
    *   the articles that it has under the topic, of all its articles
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
      share: Part,
      has: ArticleSet,
      under: ArticleSet,
      hasCategory: IArray[Boolean],
      underCategory: IArray[Boolean]
  )

  /** What one reference says: the wiki's articles it has, and its ballot for each topic, `None` for
    * one it lacks.
    */
  private final case class Poll(wiki: String, has: ArticleSet, ballots: Vector[Option[Ballot]])

  /** The vote of `references` on the articles of `main` for `topics`, its categories, with a note
    * for each topic that is not judged. The references are asked for one after another, each when
    * the one before is done with, so only one is held.
    *
    * @param local
    *   those of `topics` that are local
    * @param references
    *   each of another wiki; more than [[Most]] are an `IllegalArgumentException`
    */
  def of(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      local: Set[CategoryNode],
      references: Iterator[CategoryGraph]
  ): (Vote, Vector[Note]) =
    val items = topics.map(main.item)
    val first = firstByItem(main)
    val categoryItems = itemsOfCategories(main)
    val polls = references.zipWithIndex.map { (reference, at) =>
      holds(at + 1)
      poll(reference, items, first, categoryItems, main.articles)
    }.toVector
    val counted = AtOnce(topics.zipWithIndex) { (topic, at) =>
      count(main, local(topic), polls.map(_.ballots).flatMap(ballots => ballots(at)))
    }
    val voices = polls.map { poll =>
      val heard = topics.indices.filter { at =>
        poll.ballots(at).nonEmpty &&
        !counted(at).outliers.exists(outlier => outlier.wiki == poll.wiki && !outlier.voice)
      }
      Reference(poll.wiki, poll.has, heard.toSet)
    }
    val vote = Vote(topics, counted, voices)
    (vote, notes(main, topics, vote))

  /** Which references are outliers for a topic, and why each topic with fewer than [[Needed]]
    * voices is not judged.
    */
  private[measure] def notes(
      main: CategoryGraph,
      topics: Vector[CategoryNode],
      vote: Vote
  ): Vector[Note] =
    def note(topic: CategoryNode, message: String): Note =
      Note(s"topic ${main.name(topic).value}", None, message)
    val outliers =
      for
        (topic, of) <- topics.zip(vote.topics)
        reference <- of.outliers
      yield
        val voice =
          if reference.voice then "differs much and keeps its voice, the topic being local"
          else "has no voice"
        note(
          topic,
          s"${reference.wiki} $voice: the topic holds ${Shares.percent(reference.share)} of its " +
            s"articles, over ${Drift.toString} times the median of the reference wikis, " +
            Shares.percent(reference.usual)
        )
    // Fewer than half can be outliers, so a topic with too few voices is one that few have.
    val without = topics.zip(vote.voices).filter((_, held) => held < Needed).map { (topic, held) =>
      val why =
        if main.item(topic).isEmpty then "the category has no Wikidata item"
        else
          val have = if held == 1 then "has" else "have"
          s"${held.toString} of the reference wikis $have a category of its item, and two are needed"
      note(topic, s"no vote: $why")
    }
    outliers ++ without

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
  ): Poll =
    val there = pairs(reference, first, articles)
    val has = ArticleSet.where(articles)(article => there(article.value) >= 0)
    val byItem = categoriesByItem(reference)
    // For each category of the wiki, the reference's one with its item, or -1.
    val categories = IArray.tabulate(categoryItems.length) { at =>
      byItem.get(categoryItems(at)).fold(-1)(_.value)
    }
    val hasCategory = categories.map(_ >= 0)
    val climb = Climb(reference)
    val ballots = AtOnce(items.map(_.flatMap(item => byItem.get(item.value)))) { found =>
      found.map { topic =>
        val chances = climb.chances(topic)
        val under = articlesUnder(reference, chances)
        Ballot(
          reference.wiki,
          Part(under.count(identity), reference.articles),
          has,
          ArticleSet.where(articles) { article =>
            val other = there(article.value)
            other >= 0 && under(other)
          },
          hasCategory,
          categories.map(other => other >= 0 && Climb.isReached(chances(other), Cut))
        )
      }
    }
    Poll(reference.wiki, has, ballots)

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
    val within =
      reference.allCategories.filter(category => Climb.isReached(chances(category.value), Cut))
    within.foreach { category =>
      reference.foreachArticle(category)(article => under(article.value) = true)
    }
    IArray.unsafeFromArray(under)

  /** The ballots of the references with a voice, and the outliers. */
  private def voiced(ballots: Vector[Ballot], local: Boolean): (Vector[Ballot], Vector[Outlier]) =
    if ballots.isEmpty then (ballots, Vector.empty)
    else
      val usual = Part.usual(ballots.map(_.share))
      val (apart, steady) = ballots.partition(_.share.isOver(Drift, usual))
      val outliers =
        apart.map(ballot => Outlier(ballot.wiki, ballot.share.share, usual.share, local))
      (if local then ballots else steady, outliers)

  private def count(main: CategoryGraph, local: Boolean, all: Vector[Ballot]): OfTopic =
    val articles = main.articles
    val categories = main.categories
    val (ballots, outliers) = voiced(all, local)
    val counts = CategoryCounts(
      IArray.tabulate(categories)(at => ballots.count(_.hasCategory(at)).toByte),
      IArray.tabulate(categories)(at => ballots.count(_.underCategory(at)).toByte)
    )
    if ballots.size < Needed then
      val none = ArticleSet.empty(articles)
      OfTopic(ballots.size, none, none, none, counts, outliers)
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
      OfTopic(ballots.size, judged, belonging, wrong, counts, outliers)
