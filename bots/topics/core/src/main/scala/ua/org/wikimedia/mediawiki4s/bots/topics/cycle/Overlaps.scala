package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Mark, Percent}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, Decider, LinkSet}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{
  ArticleNode,
  CategoryGraph,
  CategoryNode,
  LinkId
}

/** A link that brings articles which two subjects share.
  *
  * @param shared
  *   how many articles are no longer shared when it alone is stopped for both, the links named
  *   before it being stopped already
  * @param others
  *   how many further articles, which are not shared, leave one of the two with it
  * @param way
  *   a shortest way from the subject to which it brings the most of them over the link, which is
  *   its last
  * @param stop
  *   the entry that stops it for the whole wiki
  */
final case class SharedLink(
    link: LinkId,
    shared: Int,
    others: Int,
    way: Vector[LinkId],
    stop: Mark.Link
)

/** What two subjects share above their ceiling.
  *
  * @param links
  *   the links that bring the most of it, the best first
  * @param rest
  *   how many shared articles the links named do not account for
  * @param declare
  *   the entry that allows as much as they share
  */
final case class Shared(
    overlap: PairOverlap,
    links: Vector[SharedLink],
    rest: Int,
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
  */
final case class Overlaps(findings: Vector[Finding], leftOut: Int)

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
      of -> Search(graph, of).links(a, b, links)
    }.toMap
    Overlaps(
      pairs.take(count).map { case ((a, b), of) =>
        def by(measure: Measure): Option[Shared] = of.find(_.measure == measure).map(explained)
        Finding(a, b, by(Measure.Certain), by(Measure.Possible))
      },
      pairs.drop(count).size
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
    *   the articles that links bring it, at the start
    */
  private final case class Side(
      graph: CategoryGraph,
      list: SubjectList,
      over: LinkSet,
      linked: ArticleSet,
      alone: Alone
  ):

    def topic: CategoryNode = list.topic

    /** How many of `articles` only a link brings. */
    def brings(articles: ArticleSet): LinkId => Int = alone.articles(articles & linked)

    /** Whether an article leaves with `link`. */
    def loses(link: LinkId): ArticleNode => Boolean =
      val brings = alone.bringing(link)
      article => linked.contains(article) && brings(article)

    def without(link: LinkId): Side =
      val left = over - LinkSet.of(graph.links, Vector(link))
      if over.contains(link) && alone.reaches(graph.parent(link)) then
        copy(over = left, alone = Alone(graph, topic, left))
      else copy(over = left)

  private object Side:
    def apply(graph: CategoryGraph, list: SubjectList, measure: Measure): Side =
      val over = measure.over(list)
      Side(graph, list, over, list.free(measure.articles(list)), Alone(graph, list.topic, over))

  /** What a link does: how many articles are no longer shared, and how many others leave. */
  private final case class Effect(link: LinkId, shared: Int, others: Int)

  /** A link and what it takes from the shared articles of each side. */
  private final case class Candidate(link: LinkId, ofA: Int, ofB: Int):
    /** At most so many are no longer shared: one that both lose is counted twice. */
    def atMost: Int = ofA + ofB
    def atLeast: Int = ofA.max(ofB)

  /** The search for the links behind what one pair shares. */
  private final class Search(graph: CategoryGraph, of: Above):

    private val pair = of.pair

    def links(a: Side, b: Side, count: Int): Shared =
      @tailrec def next(a: Side, b: Side, left: ArticleSet, found: Vector[SharedLink]): Shared =
        val another = if found.sizeIs == count then None else best(a, b, left)
        another match
          case None         => Shared(pair, found, left.size, declare)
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
              found :+ told(a, b, left, effect)
            )
      next(a, b, of.measure.articles(a.list) & of.measure.articles(b.list), Vector.empty)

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

    private def told(a: Side, b: Side, left: ArticleSet, effect: Effect): SharedLink =
      val link = effect.link
      val parts = Vector(a, b)
        .map(side => Part(side.topic, side.alone.categories(link), side.brings(left)(link)))
        .filter(_.articles > 0)
      val over = Vector(a, b).map(side => side.topic -> side.over).toMap
      val turned = Movement.turned(graph, link, parts, over)
      val why = s"brings what $names share"
      SharedLink(
        link,
        effect.shared,
        effect.others,
        turned.way,
        Lines.link(graph, Direction.Stop, link, why)
      )

    private def names: String =
      s"${Lines.name(graph, pair.a)} and ${Lines.name(graph, pair.b)}"

    private def declare: Mark.Share =
      Mark.Share(
        graph.title(pair.a),
        graph.title(pair.b),
        Percent.atLeast(pair.share),
        s"${pair.shared.toString} articles belong to both"
      )
