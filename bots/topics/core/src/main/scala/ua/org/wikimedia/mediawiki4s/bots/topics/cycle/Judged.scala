package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Judgement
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

private[cycle] object Judged:

  /** What `judgement` says of `articles`; without one the judges are silent. */
  def of(articles: Iterator[ArticleNode], judgement: Option[Judgement]): Judged =
    articles.foldLeft(Judged(0, 0, 0, 0)) { (counted, article) =>
      val held = counted.copy(articles = counted.articles + 1)
      judgement.filter(_.judged.contains(article)).fold(held) { says =>
        if says.belonging.contains(article) then held.copy(belong = held.belong + 1)
        else if says.wrong.contains(article) then held.copy(wrong = held.wrong + 1)
        else held.copy(differ = held.differ + 1)
      }
    }

/** The articles that a finding is about, in one topic. */
final case class PerTopic(topic: CategoryNode, judged: Judged)
