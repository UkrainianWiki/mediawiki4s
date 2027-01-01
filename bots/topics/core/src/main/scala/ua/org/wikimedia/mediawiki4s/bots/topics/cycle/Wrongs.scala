package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryNode, LinkId}

/** A clearly wrong article, and why it is. */
final case class WrongArticle(article: ArticleNode, why: WhyWrong)

/** A link further down a way than the marked one, and what stopping it instead would do.
  *
  * @param brings
  *   how many clearly wrong articles only it brings
  * @param loses
  *   how many that belong only it brings
  */
final case class Lower(link: LinkId, brings: Int, loses: Int)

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
  * @param lower
  *   the links of `way` below the marked one, in its order, each counted as if it were stopped in
  *   the place of the marked one: where a person may cut lower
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
    lower: Vector[Lower],
    examples: Vector[WrongArticle],
    relations: Relations,
    stop: Mark,
    follow: Mark
)

/** A marked link that brings no clearly wrong article alone, though places that are mostly clearly
  * wrong lie behind it: what they hold comes by other ways too, so stopping it takes nothing away.
  *
  * @param way
  *   a shortest way from the topic over the link to the one of the places with the most wrong
  *   articles of its own; the topic first
  * @param marked
  *   the place in `way` of the category that the link leads to
  * @param places
  *   how many such places have it on their way
  * @param holds
  *   how many clearly wrong articles these hold themselves, each counted once
  * @param lower
  *   as in [[Wrong]]
  */
final case class Silent(
    link: LinkId,
    way: Vector[Tally],
    marked: Int,
    places: Int,
    holds: Int,
    lower: Vector[Lower]
)

/** What was found for a topic ([[Wrongs.of]]).
  *
  * @param whole
  *   how many clearly wrong articles the topic has before anything is stopped, those left out that
  *   no link decides
  * @param findings
  *   the links, those that bring the most first
  * @param further
  *   how many further links bring a wrong article alone once the findings are stopped: what the
  *   limit on the findings leaves out
  * @param silent
  *   the marked links that bring none alone once the findings are stopped, those whose places hold
  *   the most wrong articles first
  * @param silentHold
  *   how many wrong articles the places of all of these hold themselves, each counted once
  * @param unmarked
  *   the ways to the places that are mostly clearly wrong and on whose way no link is marked, since
  *   the share that belongs falls nowhere on it beyond its error, be it at first or once some of
  *   the findings are stopped and the way is another; the topic first, the place last, the places
  *   with the most wrong articles of their own first. The topic's own category may be one
  * @param unmarkedHold
  *   how many wrong articles those places hold themselves, each counted once
  * @param toDiscuss
  *   how many further clearly wrong articles of the list are behind a link to discuss as well, and
  *   are left out of all the other numbers
  */
final case class Wrongs(
    whole: Int,
    findings: Vector[Wrong],
    further: Int,
    silent: Vector[Silent],
    silentHold: Int,
    unmarked: Vector[Vector[Tally]],
    unmarkedHold: Int,
    toDiscuss: Int
):

  /** How many wrong articles are left once all the findings are stopped. */
  def left: Int = whole - findings.map(_.brings).sum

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
  * left that come by two ways or more; the marked links on their ways are told apart ([[Silent]]).
  *
  * An article that a line of the topic's file puts inside or outside is not counted: no link
  * decides it. Nor is one that is behind a link to discuss, whatever other way brings it: whether
  * it is wrong is the question.
  */
object Wrongs:

  /** How many wrong articles a finding shows. */
  val Examples: Int = 3

  /** What is said of a topic that the judges do not judge: nothing. */
  val Nothing: Wrongs = Wrongs(0, Vector.empty, 0, Vector.empty, 0, Vector.empty, 0, 0)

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
    judges.of(Judge.Joined, topic).fold(Nothing) { judgement =>
      Search(decider, judges, topic, judgement, slide).first(count)
    }

  /** A place that `way` should not have come to, its last, and the way's marked link with the place
    * in the way that it leads to, `None` when none is marked.
    */
  private final case class Place(
      way: Vector[Tally],
      links: Vector[LinkId],
      link: Option[(LinkId, Int)]
  ):
    def end: Tally = way.last

  /** How many clearly wrong articles, and how many that belong, each link brings alone. */
  private final case class Stopping(wrong: LinkId => Int, belonging: LinkId => Int)

  /** A marked link with what it brings alone and the places that have it on their way.
    *
    * @param at
    *   the place in the way of `first` that it leads to
    * @param first
    *   the place with the most wrong articles of its own, of several the nearest
    */
  private final case class Marked(
      link: LinkId,
      brings: Int,
      loses: Int,
      at: Int,
      first: Place,
      places: Vector[Place]
  )

  private final class Search(
      decider: Decider,
      judges: Judges,
      topic: Int,
      says: Judgement,
      slide: Slide
  ):

    private val graph = decider.facts.graph
    private val subject = decider.book.subjects(topic)
    private val walks = Walks(graph)
    private val list = SubjectList.of(decider, walks, subject)
    private val behind = list.behind.all
    private val judgement = says.without(behind)
    private val belonging = list.free(judgement.belonging)
    private val wrong = list.free(judgement.wrong)
    private val tallies: Array[Tally] =
      val differing = list.free(judgement.judged) - belonging - wrong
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
      val open = list.notStopped
      val reachable = list.possibleWalk.articles
      val whole = reachable.shared(wrong)
      val toDiscuss = (reachable & behind).shared(says.wrong)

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
        val alone = Alone(graph, subject, over)
        val stopping = Stopping(alone.articles(wrong), alone.articles(belonging))
        val (bringing, silent) = marked(stopping, reached).partition(_.brings > 0)
        val best = bringing.minByOption(one => (-one.brings, one.loses, one.link.value))
        best.filter(_ => found.sizeIs < count) match
          case Some(one) =>
            next(
              over - LinkSet.of(graph.links, Vector(one.link)),
              found :+ told(alone, stopping, one),
              without
            )
          case None =>
            Wrongs(
              whole,
              found,
              bringing.size,
              silent
                .map(quiet(stopping, _))
                .sortBy(one => (-one.holds, one.way.size, one.link.value)),
              holding(silent.flatMap(_.places).map(_.end)),
              without.values.toVector.sortBy(way => (-way.last.wrong, way.last.category.value)),
              holding(without.values.map(_.last).toVector),
              toDiscuss
            )
      next(open, Vector.empty, Map.empty)

    /** The marked links on the ways to `reached`. */
    private def marked(stopping: Stopping, reached: Vector[Place]): Vector[Marked] =
      reached
        .flatMap(place => place.link.map((link, at) => (link, at, place)))
        .groupBy((link, _, _) => link)
        .toVector
        .map { (link, of) =>
          val (_, at, first) = of.minBy { (_, _, place) =>
            (-place.end.wrong, place.way.size, place.end.category.value)
          }
          val places = of.map((_, _, place) => place)
          Marked(link, stopping.wrong(link), stopping.belonging(link), at, first, places)
        }

    /** The links after the marked one on the way of its first place. */
    private def lower(stopping: Stopping, one: Marked): Vector[Lower] =
      // The link into the way's category of the number `at` is the one before that.
      one.first.links.drop(one.at).map { link =>
        Lower(link, stopping.wrong(link), stopping.belonging(link))
      }

    private def told(alone: Alone, stopping: Stopping, one: Marked): Wrong =
      Wrong(
        link = one.link,
        way = one.first.way,
        marked = one.at,
        brings = one.brings,
        loses = one.loses,
        lower = lower(stopping, one),
        examples = examples(alone.broughtBy(one.link, wrong)),
        relations = Relation.of(graph, decider.facts.statements, one.link),
        stop = entry(one.link, Direction.Stop, "leads out of"),
        follow = entry(one.link, Direction.Follow, "belongs here, though it leads out of")
      )

    private def quiet(stopping: Stopping, one: Marked): Silent =
      val holds = holding(one.places.map(_.end))
      Silent(one.link, one.first.way, one.at, one.places.size, holds, lower(stopping, one))

    /** How many wrong articles are in the categories of `places` themselves, each counted once. */
    private def holding(places: Vector[Tally]): Int =
      val held = mutable.BitSet.empty
      places.foreach { place =>
        graph.foreachArticle(place.category) { article =>
          if wrong.contains(article) then held += article.value
        }
      }
      held.size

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
      Place(way, links, slide.mark(way).map(at => links(at - 1) -> at))

    /** Some of `brought` from its start, its middle and so on, since neighbours are often alike. */
    private def examples(brought: Vector[ArticleNode]): Vector[WrongArticle] =
      val shown = brought.size.min(Examples)
      (0 until shown).toVector.map(at => brought(at * brought.size / shown)).flatMap { article =>
        judges.whyWrong(topic, article).map(WrongArticle(article, _))
      }

    private def entry(link: LinkId, direction: Direction, why: String): Mark =
      Lines.link(graph, direction, link, s"$why ${Lines.name(graph, subject)}")
