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
  *   what Wikidata says of the two categories' main topics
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
    relations: Relations,
    stop: Mark,
    follow: Mark
)

/** What was found for a topic ([[Wrongs.of]]).
  *
  * @param findings
  *   the links, those that bring the most first
  * @param unmarked
  *   the ways to the places that are mostly clearly wrong and on whose way no link is marked, since
  *   the share that belongs falls nowhere on it beyond its error, be it at first or once some of
  *   the findings are stopped and the way is another; the topic first, the place last, the places
  *   with the most wrong articles of their own first. The topic's own category may be one
  */
final case class Wrongs(findings: Vector[Wrong], unmarked: Vector[Vector[Tally]])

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
  def of(decider: Decider, judges: Judges, topic: Int, count: Int): Wrongs =
    of(decider, judges, topic, count, Slide.Usual)

  /** At most `count` findings by `slide`. */
  private[cycle] def of(
      decider: Decider,
      judges: Judges,
      topic: Int,
      count: Int,
      slide: Slide
  ): Wrongs =
    judges.of(Judge.Joined, topic).fold(Wrongs(Vector.empty, Vector.empty)) { judgement =>
      Search(decider, judges, topic, judgement, slide).first(count)
    }

  /** A place that `way` should not have come to, its last, and the way's marked link with the place
    * in the way that it leads to, `None` when none is marked.
    */
  private final case class Place(way: Vector[Tally], link: Option[(LinkId, Int)]):
    def end: Tally = way.last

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

    def first(count: Int): Wrongs =
      @tailrec def next(
          over: LinkSet,
          found: Vector[Wrong],
          unmarked: Map[CategoryNode, Vector[Tally]]
      ): Wrongs =
        val reached = places(over)
        // A place can lose its mark when a link is stopped and another way to it is the shortest.
        val without = unmarked ++ reached
          .filter(place => place.link.isEmpty && !unmarked.contains(place.end.category))
          .map(place => place.end.category -> place.way)
        val another = if found.sizeIs == count then None else best(over, reached)
        another match
          case Some(one) =>
            next(over - LinkSet.of(graph.links, Vector(one.link)), found :+ one, without)
          case None =>
            val ways =
              without.values.toVector.sortBy(way => (-way.last.wrong, way.last.category.value))
            Wrongs(found, ways)
      next(LinkSet.all(graph.links) - decider.topic(subject).stopped, Vector.empty, Map.empty)

    /** The finding that brings the most over the links `over`, by which `reached` are reached. */
    private def best(over: LinkSet, reached: Vector[Place]): Option[Wrong] =
      val alone = Alone(graph, subject, over)
      val brings = alone.articles(wrong)
      val loses = alone.articles(belonging)
      reached
        .flatMap(place => place.link.map((link, at) => (link, at, place)))
        .groupBy((link, _, _) => link)
        .toVector
        .map((link, places) => (link, brings(link), places))
        .filter((_, wrongs, _) => wrongs > 0)
        .minByOption((link, wrongs, _) => (-wrongs, loses(link), link.value))
        .map { (link, wrongs, places) =>
          val (_, marked, place) = places.minBy { (_, _, place) =>
            (-place.end.wrong, place.way.size, place.end.category.value)
          }
          Wrong(
            link = link,
            way = place.way,
            marked = marked,
            brings = wrongs,
            loses = loses(link),
            examples = examples(alone.broughtBy(link, wrong)),
            relations = Relation.of(graph, decider.facts.statements, link),
            stop = entry(link, Direction.Stop, "leads out of"),
            follow = entry(link, Direction.Follow, "belongs here, though it leads out of")
          )
        }

    /** Every foreign place that is reached over the links `over`. */
    private def places(over: LinkSet): Vector[Place] =
      val walked = walks.walk(subject, over)
      val foreign = tallies.iterator.filter { tally =>
        slide.foreign(tally) && walked.reaches(tally.category)
      }.toVector
      AtOnce(foreign.grouped(ReadAtOnce).toVector)(_.map(place(walked, _))).flatten

    private def place(walked: Walked, end: Tally): Place =
      val links = walked.way(end.category)
      val way = tallies(subject.value) +: links.map(link => tallies(graph.child(link).value))
      // The first link leads to the way's second category.
      Place(way, slide.mark(way).map(at => links(at - 1) -> at))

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
