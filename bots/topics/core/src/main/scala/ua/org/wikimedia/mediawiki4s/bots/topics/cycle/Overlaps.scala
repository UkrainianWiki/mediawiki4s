package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, Percent}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** What a subject loses when a link is stopped: articles that the two share, and others. */
final case class Losing(topic: CategoryNode, shared: Int, others: Int):
  def articles: Int = shared + others

/** What the stop of a link does to what two subjects share.
  *
  * @param shared
  *   how many articles are no longer shared
  * @param from
  *   the subjects that lose articles, one or both, with how many shared ones each loses and how
  *   many that are not shared; the one that loses the most shared ones first. An article that both
  *   lose is counted for each
  */
final case class Loss(shared: Int, from: Vector[Losing])

/** A link that brings articles which two subjects share.
  *
  * @param shared
  *   how many articles are no longer shared when it alone is stopped for both, the links named
  *   before it being stopped already
  * @param from
  *   the subjects that lose articles, one or both, with how many shared ones each loses and how
  *   many that are not shared; the one that loses the most shared ones first. An article that both
  *   lose is counted for each
  * @param alone
  *   what its stop does when no other link is stopped
  * @param way
  *   a shortest way from the subject to which it brings the most of them over the link, which is
  *   its last
  * @param stop
  *   the entry that stops it, or why none is offered: alone it ends no sharing. In `marks.tsv` it
  *   does so for every topic, in a subject's file for that one
  * @param standing
  *   the lines that decide the link for these subjects already
  */
final case class SharedLink(
    link: LinkId,
    shared: Int,
    from: Vector[Losing],
    alone: Loss,
    way: Vector[LinkId],
    stop: Either[NoLine, Mark.Link],
    standing: Vector[Standing]
):

  /** How many further articles, which are not shared, leave the two with it. */
  def others: Int = from.map(_.others).sum

/** What two subjects share above their ceiling. What they share is what the links named bring,
  * `further`, `together` and `staying`.
  *
  * @param links
  *   the links that bring the most of it, the best first
  * @param further
  *   how many shared articles are left each of which some one further link, stopped alone, would
  *   take away
  * @param together
  *   how many are left that no link brings alone once those named are stopped: they go only when
  *   several more are. It depends on the limit, since each further link named may move articles out
  *   of it; what a cut tells of links that must open together ([[Joint]]) does not
  * @param staying
  *   how many stay shared whatever is stopped: both subjects hold them in their own categories or
  *   by a line of their files
  * @param declare
  *   the entry that allows as much as they share. A pair has one ceiling, for its certain and its
  *   possible articles alike, so the entry of the possible ones mostly silences the certain ones
  *   too
  */
final case class Shared(
    overlap: PairOverlap,
    links: Vector[SharedLink],
    further: Int,
    together: Int,
    staying: Int,
    declare: Mark.Share
)

/** Two subjects that share more than they may, in their certain articles, in their possible ones,
  * or in both.
  */
final case class Finding(
    a: CategoryNode,
    b: CategoryNode,
    certain: Option[Shared],
    possible: Option[Shared]
)

/** What was found of the subjects' overlap ([[Overlaps.of]]).
  *
  * @param findings
  *   the pairs that share the most certain articles above their ceiling first, then those that
  *   share the most possible ones
  * @param leftOut
  *   how many further pairs are above their ceiling
  * @param local
  *   the local subjects, which are compared with none
  */
final case class Overlaps(findings: Vector[Finding], leftOut: Int, local: Vector[CategoryNode])

/** Why two subjects share more than they may.
  *
  * The overlap is the one that is measured ([[measure.Overlap]]): general subjects only, no nested
  * pair, each pair against its own ceiling. For a pair above it the link is sought without which
  * the most articles are no longer shared, since one of the two, or both, lose them; it is taken,
  * and the rest counted again without it. Every count is exact, loops and all. Of links that bring
  * as many the one is taken that costs the fewest other articles, which is the lowest of several in
  * a row: below it only what is shared is left.
  *
  * An article that a line of a subject's file puts inside stays there whatever is stopped.
  */
object Overlaps:

  /** The `count` pairs that share the most, each with at most `links` links for what is certain and
    * as many for what is possible.
    */
  def of(decider: Decider, count: Int, links: Int): Overlaps =
    val graph = decider.facts.graph
    val walks = Walks(graph)
    val lists = AtOnce(decider.book.subjects)(SubjectList.of(decider, walks, _))
    val ofTopic = lists.map(list => list.topic -> list).toMap
    val above = Measure.values.toVector.flatMap { measure =>
      Overlap
        .general(lists, decider.book)(measure.articles)
        .above
        .map(pair => (pair.a, pair.b) -> Above(measure, pair))
    }
    val pairs = above
      .groupMap((pair, _) => pair)((_, of) => of)
      .toVector
      .sortBy { case ((a, b), of) =>
        (-shared(of, Measure.Certain), -shared(of, Measure.Possible), a.value, b.value)
      }
    val told = pairs.take(count).flatMap((_, of) => of)
    // Several pairs start from one subject's links.
    val starts =
      AtOnce(told.flatMap(of => Vector(of.pair.a, of.pair.b).map(_ -> of.measure)).distinct) {
        (topic, measure) => (topic, measure) -> Side(graph, ofTopic(topic), measure)
      }.toMap
    val explained = AtOnce(told) { of =>
      val a = starts((of.pair.a, of.measure))
      val b = starts((of.pair.b, of.measure))
      of -> Search(decider, of).links(a, b, links)
    }.toMap
    Overlaps(
      pairs.take(count).map { case ((a, b), of) =>
        def by(measure: Measure): Option[Shared] = of.find(_.measure == measure).map(explained)
        Finding(a, b, by(Measure.Certain), by(Measure.Possible))
      },
      pairs.drop(count).size,
      decider.book.subjects.filter(decider.book.local)
    )

  /** The two parts of a list that are compared. */
  private enum Measure(
      val articles: SubjectList => ArticleSet,
      val over: SubjectList => LinkSet
  ):
    case Certain extends Measure(_.certain, _.decisions.followed)
    case Possible extends Measure(_.possible, _.notStopped)

  private final case class Above(measure: Measure, pair: PairOverlap)

  private def shared(of: Vector[Above], measure: Measure): Int =
    of.find(_.measure == measure).fold(0)(_.pair.shared)

  /** One of the two subjects, over the links still open.
    *
    * @param linked
    *   the articles of its list, at the start, that no line of its file speaks of
    * @param own
    *   the articles in the subject's own category
    */
  private final case class Side(
      graph: CategoryGraph,
      list: SubjectList,
      over: LinkSet,
      linked: ArticleSet,
      own: ArticleSet,
      alone: Alone
  ):

    def topic: CategoryNode = list.topic

    /** How many of `articles` only a link brings. */
    def brings(articles: ArticleSet): LinkId => Int = alone.articles(articles & linked)

    /** Whether an article leaves with `link`. */
    def loses(link: LinkId): ArticleNode => Boolean =
      val brings = alone.bringing(link)
      article => linked.contains(article) && brings(article)

    /** Whether an article leaves with some one link. */
    def mayLose(article: ArticleNode): Boolean =
      linked.contains(article) && alone.bySomeLink(article)

    /** Whether an article stays whatever is stopped: a line of the file puts it inside, or it is in
      * the subject's own category.
      */
    def keeps(article: ArticleNode): Boolean = !linked.contains(article) || own.contains(article)

    def without(link: LinkId): Side =
      val left = over - LinkSet.of(graph.links, Vector(link))
      if over.contains(link) && alone.reaches(graph.parent(link)) then
        copy(over = left, alone = Alone(graph, topic, left))
      else copy(over = left)

  private object Side:
    def apply(graph: CategoryGraph, list: SubjectList, measure: Measure): Side =
      val over = measure.over(list)
      val linked = list.free(measure.articles(list))
      val own = Walks(graph).articles(list.topic, LinkSet.empty(graph.links))
      Side(graph, list, over, linked, own, Alone(graph, list.topic, over))

  /** What a link does: how many articles are no longer shared, and how many others leave. */
  private final case class Effect(link: LinkId, shared: Int, others: Int)

  /** A link and what it takes from the shared articles of each side. */
  private final case class Candidate(link: LinkId, ofA: Int, ofB: Int):
    /** At most so many are no longer shared: one that both lose is counted twice. */
    def atMost: Int = ofA + ofB
    def atLeast: Int = ofA.max(ofB)

  /** The search for the links behind what one pair shares. */
  private final class Search(decider: Decider, of: Above):

    private val graph = decider.facts.graph
    private val pair = of.pair

    def links(startA: Side, startB: Side, count: Int): Shared =
      val all = of.measure.articles(startA.list) & of.measure.articles(startB.list)
      val start = Losses(startA, startB, all)

      @tailrec def next(a: Side, b: Side, left: ArticleSet, found: Vector[SharedLink]): Shared =
        val another = if found.sizeIs == count then None else best(a, b, left)
        another match
          case None         => shared(a, b, left, found)
          case Some(effect) =>
            val fromA = a.loses(effect.link)
            val fromB = b.loses(effect.link)
            val leaving = ArticleSet.where(graph.articles) { article =>
              left.contains(article) && (fromA(article) || fromB(article))
            }
            next(
              a.without(effect.link),
              b.without(effect.link),
              left - leaving,
              found :+ told(a, b, left, effect, start)
            )
      next(startA, startB, all, Vector.empty)

    /** What is told of the pair when `left` is still shared after the links `found`. */
    private def shared(
        a: Side,
        b: Side,
        left: ArticleSet,
        found: Vector[SharedLink]
    ): Shared =
      def count(holds: ArticleNode => Boolean): Int =
        ArticleSet.where(graph.articles)(at => left.contains(at) && holds(at)).size
      val further = count(at => a.mayLose(at) || b.mayLose(at))
      val staying = count(at => a.keeps(at) && b.keeps(at))
      Shared(pair, found, further, left.size - further - staying, staying, declare)

    /** The link that brings the most of `left`, which both hold. */
    private def best(a: Side, b: Side, left: ArticleSet): Option[Effect] =
      val ofA = a.brings(left)
      val ofB = b.brings(left)
      val found = Vector.newBuilder[Candidate]
      (a.over | b.over).foreach { link =>
        val candidate = Candidate(link, ofA(link), ofB(link))
        if candidate.atMost > 0 then found += candidate
      }
      val candidates = found.result()
      candidates.map(_.atLeast).maxOption.flatMap { least =>
        // The others cannot bring as many.
        val counted = candidates.filter(_.atMost >= least).map { candidate =>
          candidate.link -> (candidate.atMost - twice(a, b, left, candidate))
        }
        val most = counted.map((_, shared) => shared).max
        val othersA = a.brings(a.linked - left)
        val othersB = b.brings(b.linked - left)
        counted
          .collect { case (link, `most`) => Effect(link, most, othersA(link) + othersB(link)) }
          .minByOption(effect => (effect.others, effect.link.value))
      }

    /** What each link takes from the two when it alone is stopped, `left` being shared. */
    private final class Losses(a: Side, b: Side, left: ArticleSet):

      private lazy val bring = Vector(a, b).map { side =>
        (side.topic, side.brings(left), side.brings(side.linked - left))
      }

      def from(link: LinkId): Vector[Losing] =
        bring
          .map((topic, shared, others) => Losing(topic, shared(link), others(link)))
          .filter(_.articles > 0)
          .sortBy(losing => (-losing.shared, -losing.others, losing.topic.value))

      def of(link: LinkId): Loss =
        val losing = from(link)
        def by(side: Side): Int = losing.find(_.topic == side.topic).fold(0)(_.shared)
        val candidate = Candidate(link, by(a), by(b))
        Loss(candidate.atMost - twice(a, b, left, candidate), losing)

    /** How many articles both sides lose with the candidate's link. */
    private def twice(a: Side, b: Side, left: ArticleSet, candidate: Candidate): Int =
      if candidate.ofA == 0 || candidate.ofB == 0 then 0
      else
        val fromA = a.loses(candidate.link)
        val fromB = b.loses(candidate.link)
        // A count over a callback.
        var both = 0 // scalafix:ok DisableSyntax.var
        left.foreach(article => if fromA(article) && fromB(article) then both += 1)
        both

    /** The link of `effect`; `start` has what each does when nothing else is stopped. */
    private def told(
        a: Side,
        b: Side,
        left: ArticleSet,
        effect: Effect,
        start: Losses
    ): SharedLink =
      val link = effect.link
      val parts = Vector(a, b)
        .map(side => Part(side.topic, side.alone.categories(link), side.brings(left)(link)))
        .filter(_.articles > 0)
      val over = Vector(a, b).map(side => side.topic -> side.over).toMap
      val turned = Movement.turned(graph, link, parts, over)
      val why = s"brings what $names share"
      val from = Losses(a, b, left).from(link)
      val alone = start.of(link)
      SharedLink(
        link,
        effect.shared,
        from,
        alone,
        turned.way,
        if alone.shared == 0 then Left(NoLine.SharesStay)
        else Right(Lines.link(graph, Direction.Stop, link, why)),
        (from ++ alone.from)
          .map(_.topic)
          .distinct
          .flatMap(Standing.of(decider, _, link))
          .distinct
      )

    private def names: String =
      s"${Lines.name(graph, pair.a)} and ${Lines.name(graph, pair.b)}"

    private def declare: Mark.Share =
      Mark.Share(
        graph.name(pair.a),
        graph.name(pair.b),
        Percent.atLeast(pair.share),
        s"${pair.shared.toString} articles belong to both"
      )
