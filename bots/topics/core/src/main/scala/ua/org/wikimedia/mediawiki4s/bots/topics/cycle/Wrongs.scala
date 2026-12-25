package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, Decider, LinkSet, Titles}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode, LinkId}

/** A clearly wrong article, and why it is. */
final case class WrongArticle(article: ArticleNode, why: WhyWrong)

/** A link by which clearly wrong articles come into a topic.
  *
  * @param link
  *   the marked link
  * @param way
  *   a shortest way from the topic over the link to a place that is mostly clearly wrong, of such
  *   places the one with the most wrong articles of its own; the topic first
  * @param marked
  *   the place in `way` of the category that the link leads to
  * @param brings
  *   how many clearly wrong articles leave the topic when the link is stopped, the links found
  *   before it being stopped already
  * @param loses
  *   how many that belong leave with them
  * @param examples
  *   [[Wrongs.Examples]] of the wrong ones, or all when there are fewer
  * @param relations
  *   what Wikidata says of the two categories' main topics, empty when nothing
  * @param stop
  *   the entry that stops the link for the whole wiki
  * @param follow
  *   the entry for the file of a topic that wants the link all the same
  */
final case class Wrong(
    link: LinkId,
    way: Vector[Tally],
    marked: Int,
    brings: Int,
    loses: Int,
    examples: Vector[WrongArticle],
    relations: Vector[Relation],
    stop: Mark,
    follow: Mark
)

/** What brings clearly wrong articles into a topic: where its ways leave it, and what each such
  * place costs.
  *
  * Clearly wrong, and belonging, is what the joined judges say ([[measure.Judges]]) of the topic's
  * possible articles: those reached over the links that are not stopped. That other wikis file a
  * category elsewhere is no finding: only a place whose own articles are more often clearly wrong
  * than belonging is one. The link by which a shortest way to such a place leaves the topic is
  * marked ([[Slide]]), and the ways with the same marked link are one finding.
  *
  * The link that alone brings the most wrong articles is taken first, of several the one that costs
  * the fewest belonging ones; then all is counted again with that link stopped, ways and marks too.
  * So what the findings bring may be added up: it is what leaves the topic when all of them are
  * stopped. The search ends when no marked link brings a wrong article alone, though some may be
  * left that come by two ways or more.
  *
  * An article that a line of the topic's file puts inside or outside is not counted: no link
  * decides it.
  */
object Wrongs:

  /** How many wrong articles a finding shows. */
  val Examples: Int = 3

  /** How many ways a thread reads in one go. */
  private val ReadAtOnce = 500

  /** At most `count` findings for the rulebook's subject of the number `topic`, those that bring
    * the most first; none when the judges do not judge it.
    */
  def of(decider: Decider, judges: Judges, topic: Int, count: Int): Vector[Wrong] =
    of(decider, judges, topic, count, Slide.Usual)

  private[cycle] def of(
      decider: Decider,
      judges: Judges,
      topic: Int,
      count: Int,
      slide: Slide
  ): Vector[Wrong] =
    judges.of(Judge.Joined, topic).fold(Vector.empty) { judgement =>
      Search(decider, judges, topic, judgement, slide).first(count)
    }

  /** A place that a way should not have come to, by its own category, and the way's marked link. */
  private final case class Place(link: LinkId, way: Vector[Tally], marked: Int)

  private final class Search(
      decider: Decider,
      judges: Judges,
      topic: Int,
      judgement: Judgement,
      slide: Slide
  ):

    private val graph = decider.facts.graph
    private val subject = decider.book.subjects(topic)
    private val walks = Walks(graph)
    private val spoken = Lined.of(decider, subject).map(_.all)

    private def free(set: ArticleSet): ArticleSet = spoken.fold(set)(set - _)

    private val belonging = free(judgement.belonging)
    private val wrong = free(judgement.wrong)
    private val tallies: Array[Tally] =
      val differing = free(judgement.judged) - belonging - wrong
      graph.allCategories.map(tally(_, differing)).toArray

    private def tally(node: CategoryNode, differing: ArticleSet): Tally =
      val articles = Vector.newBuilder[ArticleNode]
      graph.foreachArticle(node)(articles += _)
      val own = articles.result()
      Tally(
        node,
        belong = own.count(belonging.contains),
        differ = own.count(differing.contains),
        wrong = own.count(wrong.contains)
      )

    def first(count: Int): Vector[Wrong] =
      @tailrec def next(over: LinkSet, found: Vector[Wrong]): Vector[Wrong] =
        if found.sizeIs == count then found
        else
          best(over) match
            case None      => found
            case Some(one) => next(over - LinkSet.of(graph.links, Vector(one.link)), found :+ one)
      next(LinkSet.all(graph.links) - decider.topic(subject).stopped, Vector.empty)

    /** The finding that brings the most over the links `over`. */
    private def best(over: LinkSet): Option[Wrong] =
      val alone = Alone(graph, subject, over)
      val brings = alone.articles(wrong)
      val loses = alone.articles(belonging)
      places(over)
        .groupBy(_.link)
        .toVector
        .map((link, places) => (link, brings(link), places))
        .filter((_, wrongs, _) => wrongs > 0)
        .minByOption((link, wrongs, _) => (-wrongs, loses(link), link.value))
        .map { (link, wrongs, places) =>
          val place = places.minBy(p => (-p.way.last.wrong, p.way.size, p.way.last.category.value))
          Wrong(
            link = link,
            way = place.way,
            marked = place.marked,
            brings = wrongs,
            loses = loses(link),
            examples = examples(alone.broughtBy(link, wrong)),
            relations = Relation.of(graph, decider.facts.statements, link),
            stop = entry(link, Direction.Stop, "leads out of"),
            follow = entry(link, Direction.Follow, "belongs here, though it leads out of")
          )
        }

    private def places(over: LinkSet): Vector[Place] =
      val walked = walks.walk(subject, over)
      val foreign = tallies.iterator.filter { tally =>
        slide.foreign(tally) && walked.reaches(tally.category)
      }.toVector
      AtOnce(foreign.grouped(ReadAtOnce).toVector)(_.flatMap(place(walked, _))).flatten

    private def place(walked: Walked, end: Tally): Option[Place] =
      val links = walked.way(end.category)
      val way = tallies(subject.value) +: links.map(link => tallies(graph.child(link).value))
      // The first link leads to the way's second category.
      slide.mark(way).filter(_ > 0).map(at => Place(links(at - 1), way, at))

    /** Some of `brought` from its start, its middle and so on, since neighbours are often alike. */
    private def examples(brought: Vector[ArticleNode]): Vector[WrongArticle] =
      val shown = brought.size.min(Examples)
      (0 until shown).toVector.map(at => brought(at * brought.size / shown)).flatMap { article =>
        judges.whyWrong(topic, article).map(WrongArticle(article, _))
      }

    private def entry(link: LinkId, direction: Direction, why: String): Mark =
      Mark.Link(
        direction,
        graph.title(graph.parent(link)),
        graph.title(graph.child(link)),
        s"$why ${Titles.spaced(graph.title(subject))}"
      )
