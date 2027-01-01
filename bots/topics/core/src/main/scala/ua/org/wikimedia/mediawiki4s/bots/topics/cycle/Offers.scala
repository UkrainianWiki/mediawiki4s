package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

/** Why a finding offers no line for its link. */
enum NoLine:

  /** More of what would come to `topic` is clearly wrong than belongs. */
  case MoreWrong(topic: CategoryNode)

  /** Of what would come no article is judged to belong. */
  case NoneBelong

  /** Alone the link brings nothing that belongs: links told before it must be open too. */
  case NeedsOthers

  /** These topics would get articles, and no judge speaks of them. */
  case NoJudge(topics: Vector[CategoryNode])

  /** Alone the stop takes no clearly wrong article away: links told before it must be stopped too.
    */
  case NeedsStops

  /** Alone the stop ends no sharing of the two topics: links told before it must be stopped too. */
  case SharesStay

  /** The topic would lose more that belongs than it is rid of clearly wrong articles. */
  case LosesMore

/** A `link` line that stands for a link already: two for one link in one file are a mistake, so a
  * new one takes its place.
  *
  * @param topic
  *   the topic in whose file it stands, where it wins over `marks.tsv`; `None` for `marks.tsv`
  */
final case class Standing(mark: Mark.OfLink, topic: Option[CategoryNode])

object Standing:

  /** The line that decides `link` for `topic`, if a line does. */
  def of(decider: Decider, topic: CategoryNode, link: LinkId): Option[Standing] =
    val book = decider.book
    book.topics
      .get(topic)
      .flatMap(_.links.get(link))
      .map(Standing(_, Some(topic)))
      .orElse(book.links.get(link).map(Standing(_, None)))
