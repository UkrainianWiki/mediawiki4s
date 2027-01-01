package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, Judgement}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode}

/** Some articles and what the joined judges say of them, for one topic.
  *
  * @param articles
  *   how many there are, those of which the judges say nothing too
  * @param belong
  *   how many belong to the topic
  * @param differ
  *   how many are judged and neither belong nor are clearly wrong
  * @param wrong
  *   how many are clearly wrong
  */
final case class Judged(articles: Int, belong: Int, differ: Int, wrong: Int):

  /** Of how many the judges say nothing. */
  def silent: Int = articles - belong - differ - wrong

  /** Whether so few are judged that the numbers say little. */
  def isThin: Boolean = judged * Judged.Enough < articles

  /** Of how many the judges say something. */
  def judged: Int = articles - silent

  /** Whether more is clearly wrong than belongs. */
  def moreWrong: Boolean = wrong > belong

  /** Whether more belongs than is clearly wrong. */
  def moreBelong: Boolean = belong > wrong

  /** Both together; an article of two topics is counted for each. */
  def +(other: Judged): Judged =
    Judged(
      articles + other.articles,
      belong + other.belong,
      differ + other.differ,
      wrong + other.wrong
    )

object Judged:

  /** One article in so many must be judged for the numbers to speak for all of them. */
  private val Enough = 10

  /** No articles. */
  val none: Judged = Judged(0, 0, 0, 0)

  /** What `judgement` says of the articles of a set. */
  private[cycle] def in(articles: ArticleSet, judgement: Judgement): Judged =
    val belong = articles.shared(judgement.belonging)
    val wrong = articles.shared(judgement.wrong)
    Judged(articles.size, belong, articles.shared(judgement.judged) - belong - wrong, wrong)

  /** What `judgement` says of `articles`; without one the judges are silent. */
  private[cycle] def of(articles: Iterator[ArticleNode], judgement: Option[Judgement]): Judged =
    articles.foldLeft(none) { (counted, article) =>
      val held = counted.copy(articles = counted.articles + 1)
      judgement.filter(_.judged.contains(article)).fold(held) { says =>
        if says.belonging.contains(article) then held.copy(belong = held.belong + 1)
        else if says.wrong.contains(article) then held.copy(wrong = held.wrong + 1)
        else held.copy(differ = held.differ + 1)
      }
    }

/** The articles that a finding is about, in one topic.
  *
  * @param toDiscuss
  *   how many of them are behind a link to discuss, of which the judges are not asked
  */
final case class PerTopic(topic: CategoryNode, judged: Judged, toDiscuss: Int)
