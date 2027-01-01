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
  * @param takes
  *   the articles that leave the topic when the link is stopped, the links found before it being
  *   stopped already
  * @param alone
  *   the articles that leave when no other link is stopped
  * @param lower
  *   the links of `way` below the marked one, in its order, each counted as if it were stopped in
  *   the place of the marked one: where a person may cut lower
  * @param examples
  *   [[Wrongs.Examples]] of the wrong ones, or all when there are fewer
  * @param relations
  *   what Wikidata says of the two categories' main topics
  * @param stop
  *   the entry that stops the link, for the topic's file or for the whole wiki, or why none is
  *   offered: by either count more that belongs would leave than is clearly wrong, or alone it
  *   takes no wrong article away. What other topics lose by it is not counted
  * @param standing
  *   the line that decides the link for the topic already, when a line does
  */
final case class Wrong(
    link: LinkId,
    way: Vector[Tally],
    marked: Int,
    takes: Judged,
    alone: Judged,
    lower: Vector[Lower],
    examples: Vector[WrongArticle],
    relations: Relations,
    stop: Either[NoLine, Mark],
    standing: Option[Standing]
):

  /** How many clearly wrong articles leave. */
  def brings: Int = takes.wrong

  /** How many that belong leave with them. */
  def loses: Int = takes.belong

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

/** Clearly wrong articles for which no link is marked, since none of their categories that the
  * topic reaches is mostly clearly wrong.
  *
  * @param mixed
  *   those with a category that has enough judged articles, of which as many or more belong
  * @param few
  *   those whose categories all have too few ([[Slide.fewest]])
  */
final case class Unplaced(mixed: Int, few: Int):
  def articles: Int = mixed + few

/** What was found for a topic ([[Wrongs.of]]). What is left once the findings are stopped comes by
  * links that the limit leaves out, by the ways of `silent` and `unmarked`, or is `unplaced`.
  *
  * @param marked
  *   how many links were marked at first: only these were looked at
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
  *   the ways to the places that are mostly clearly wrong, are still reached once the findings are
  *   stopped, and on whose way no link is marked, since the share that belongs falls nowhere on it
  *   beyond its error; the topic first, the place last, the places with the most wrong articles of
  *   their own first. The topic's own category may be one
  * @param unmarkedHold
  *   how many wrong articles those places hold themselves, each counted once
  * @param unplaced
  *   the wrong articles left that are in none of these places
  * @param toDiscuss
  *   how many further clearly wrong articles of the list are behind a link to discuss as well, and
  *   are left out of all the other numbers
  */
final case class Wrongs(
    whole: Int,
    marked: Int,
    findings: Vector[Wrong],
    further: Int,
    silent: Vector[Silent],
    silentHold: Int,
    unmarked: Vector[Vector[Tally]],
    unmarkedHold: Int,
    unplaced: Unplaced,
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

  /** Of a category's own articles so many must belong or be clearly wrong for it to be told whether
    * it is mostly wrong.
    */
  val Enough: Int = Slide.Usual.fewest

  /** What is said of a topic that the judges do not judge: nothing. */
  val Nothing: Wrongs =
    Wrongs(0, 0, Vector.empty, 0, Vector.empty, 0, Vector.empty, 0, Unplaced(0, 0), 0)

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
    private val reachable = list.free(list.possible)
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
      val walked = list.possibleWalk.articles
      val whole = walked.shared(wrong)
      val toDiscuss = (walked & behind).shared(says.wrong)

      val start = Alone(graph, subject, open)

      @tailrec def next(over: LinkSet, found: Vector[Wrong], seen: Option[Int]): Wrongs =
        val reached = places(over)
        val alone = if found.isEmpty then start else Alone(graph, subject, over)
        val stopping = Stopping(alone.articles(wrong), alone.articles(belonging))
        val links = marked(stopping, reached)
        val atFirst = seen.getOrElse(links.size)
        val (bringing, silent) = links.partition(_.brings > 0)
        val best = bringing.minByOption(one => (-one.brings, one.loses, one.link.value))
        best.filter(_ => found.sizeIs < count) match
          case Some(one) =>
            next(
              over - LinkSet.of(graph.links, Vector(one.link)),
              found :+ told(start, alone, stopping, one),
              Some(atFirst)
            )
          case None =>
            // A place can lose its mark when a link is stopped and its way is another.
            val without = reached.filter(_.link.isEmpty)
            Wrongs(
              whole,
              atFirst,
              found,
              bringing.size,
              silent
                .map(quiet(stopping, _))
                .sortBy(one => (-one.holds, one.way.size, one.link.value)),
              holding(silent.flatMap(_.places).map(_.end)),
              without
                .sortBy(place => (-place.end.wrong, place.end.category.value))
                .map(_.way),
              holding(without.map(_.end)),
              unplaced(walks.walk(subject, over)),
              toDiscuss
            )
      next(open, Vector.empty, None)

    /** The wrong articles that are reached, but in no place that is mostly wrong. */
    private def unplaced(walked: Walked): Unplaced =
      val placed = new Array[Boolean](graph.articles)
      val mixed = new Array[Boolean](graph.articles)
      tallies.iterator.filter(tally => walked.reaches(tally.category)).foreach { tally =>
        val says =
          if slide.foreign(tally) then Some(placed)
          else if slide.isJudged(tally) then Some(mixed)
          else None
        says.foreach(of => graph.foreachArticle(tally.category)(at => of(at.value) = true))
      }
      val left = ArticleSet.where(graph.articles) { at =>
        walked.articles.contains(at) && wrong.contains(at) && !placed(at.value)
      }
      val inMixed = ArticleSet.where(graph.articles)(at => left.contains(at) && mixed(at.value))
      Unplaced(inMixed.size, left.size - inMixed.size)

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

    /** The finding; `start` has what each link brings when nothing is stopped, `now` what it does
      * without those found before.
      */
    private def told(start: Alone, now: Alone, stopping: Stopping, one: Marked): Wrong =
      def brought(by: Alone): Judged =
        Judged.of(by.broughtBy(one.link, reachable).iterator, Some(judgement))
      val takes = brought(now)
      val alone = if start eq now then takes else brought(start)
      Wrong(
        link = one.link,
        way = one.first.way,
        marked = one.at,
        takes = takes,
        alone = alone,
        lower = lower(stopping, one),
        examples = examples(now.broughtBy(one.link, wrong)),
        relations = Relation.of(graph, decider.facts.statements, one.link),
        stop =
          if takes.moreBelong || alone.moreBelong then Left(NoLine.LosesMore)
          else if alone.wrong == 0 then Left(NoLine.NeedsStops)
          else Right(stop(one.link)),
        standing = Standing.of(decider, subject, one.link)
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

    private def stop(link: LinkId): Mark =
      Lines.link(graph, Direction.Stop, link, s"leads out of ${Lines.name(graph, subject)}")
