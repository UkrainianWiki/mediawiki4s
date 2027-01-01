package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, Property}
import ua.org.wikimedia.mediawiki4s.bots.topics.list.{Settling, Walk}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{ArticleNode, CategoryGraph, ItemId, LinkId}

/** What the two categories of a link have in common. */
enum Common:

  /** A word of both names, in lower case. */
  case Word(word: String)

  /** A statement of both items, or, with `ofTopic`, of the main topics of both. */
  case Fact(property: Property, value: ItemId, ofTopic: Boolean)

  /** Nothing that is looked for: such a link is a gap of its own. */
  case Nothing

/** An undecided link that would settle articles.
  *
  * @param articles
  *   how many articles become certain when it alone is followed, those of all the topics together
  * @param judged
  *   what the joined judges say of those in the topics that they judge
  * @param toDiscuss
  *   how many of these are behind a link to discuss, of which the judges are not asked
  * @param unjudged
  *   how many are in topics without a judge
  * @param opens
  *   the topics for which a lock or a rule stops the link now and that the entry would bring
  *   articles too, since it wins over both; the one with the most first. `articles` and what the
  *   judges say of them are of the other topics
  * @param follow
  *   the entry that follows it, which holds for every topic, or why none is offered: a topic that
  *   would get articles, one of `opens` too, has no judge, or would get more that are clearly wrong
  *   than belong, or no article is judged to belong
  */
final case class GapLink(
    link: LinkId,
    articles: Int,
    judged: Judged,
    toDiscuss: Int,
    unjudged: Int,
    opens: Vector[PerTopic],
    follow: Either[NoLine, Mark.Link]
):

  /** What the judges say of all that the entry would settle, for the topics of `opens` too. */
  def settled: Judged = opens.map(_.judged).foldLeft(judged)(_ + _)

/** Undecided links that have something in common, and what following them would settle.
  *
  * @param links
  *   those that alone settle the most, the best first
  * @param linksLeftOut
  *   how many further links it has
  * @param articles
  *   how many articles become certain when all its links are followed, each once for a topic; one
  *   that two topics gain counts twice
  * @param topics
  *   those articles by topic, with what the joined judges say of them, the topic with the most
  *   first
  */
final case class Gap(
    common: Common,
    links: Vector[GapLink],
    linksLeftOut: Int,
    articles: Int,
    topics: Vector[PerTopic]
)

/** What was found of the undecided links ([[Gaps.of]]).
  *
  * @param findings
  *   the gaps with the most articles first
  * @param leftOut
  *   how many further gaps would settle an article
  */
final case class Gaps(findings: Vector[Gap], leftOut: Int)

/** The undecided links that would bring the most articles into the topics' certain parts, grouped
  * by what their categories have in common, since a group may be settled by one rule.
  *
  * A link counts when it leads from a category that is certainly in a topic to one that is not and
  * would settle an article there ([[Settling]], which a topic's list shows too). It is in one group
  * ([[Commons]]). For a group all its links are followed at once in every topic for which they are
  * undecided, and the articles that become certain are counted: exactly, loops and all. So an
  * article that two of the links bring counts once, and what one link opens to another of the group
  * counts too. An article that a line of a topic's file puts inside or outside is not counted: no
  * link decides it. One that is behind a link to discuss as well counts, but the judges are not
  * asked about it.
  *
  * A link that is offered for `marks.tsv` is looked at for every topic again: its line wins over
  * the locks and rules that stop it for some, so what it opens there counts for the offer, though
  * not for the rank. Counted is what becomes certain; where a stop is opened, more may come as
  * undecided.
  *
  * The gaps are ranked by all their articles, so what the judges say of these is to be read before
  * anything is followed.
  */
object Gaps:

  /** The `count` gaps with the most articles, each with at most `links` of its links. */
  def of(decider: Decider, judges: Judges, count: Int, links: Int): Gaps =
    val graph = decider.facts.graph
    val walks = Walks(graph)
    val topics = AtOnce(decider.book.subjects.zipWithIndex) { (topic, at) =>
      OfTopic(
        graph,
        SubjectList.of(decider, walks, topic),
        judges.of(Judge.Joined, at),
        decider.book.topics.get(topic).fold(Set.empty)(_.links.keySet)
      )
    }
    val alone = topics
      .flatMap(_.settling)
      .groupMapReduce(_.link)(_.articles)(_ + _)
    val groups = Commons(decider.facts)
      .grouped(alone.keys.toVector.sortBy(_.value))
      .zipWithIndex
      .map { case ((common, of), at) => Group(common, at, of) }
    // For each link the number of its group.
    val groupOf = Array.fill(graph.links)(NoGroup)
    groups.foreach(group => group.links.foreach(link => groupOf(link.value) = group.number))
    def isIn(group: Group)(link: LinkId): Boolean = groupOf(link.value) == group.number
    // One link opens nothing to another: what it settles is counted already.
    val (single, several) = groups.partition(_.links.sizeIs == 1)
    val counted = AtOnce(topics)(topic => several.map(group => topic.gains(group, isIn(group))))
    val whole = single.map(group => group -> alone(group.links.head)) ++
      several.zipWithIndex.map((group, at) => group -> counted.map(_(at)).sum)
    val ranked = whole.sortBy((group, articles) => (-articles, group.links.head.value))
    val first = ranked.take(count)
    val judged = AtOnce(topics)(topic => first.map((group, _) => topic.judged(group, isIn(group))))
    def best(group: Group): Vector[LinkId] =
      group.links.sortBy(link => (-alone(link), link.value))
    val named = first.flatMap((group, _) => best(group).take(links))
    val gained = AtOnce(topics)(topic => named.map(link => link -> topic.alone(link))).flatten
      .collect { case (link, Some(gain)) => link -> gain }
      .groupMap((link, _) => link)((_, gain) => gain)
    val findings = first.zipWithIndex.map { case ((group, articles), at) =>
      Gap(
        group.common,
        best(group)
          .take(links)
          .map(link => told(graph, link, alone(link), gained.getOrElse(link, Vector.empty))),
        group.links.drop(links).size,
        articles,
        judged
          .map(_(at))
          .filter(_.judged.articles > 0)
          .sortBy(of => (-of.judged.articles, of.topic.value))
      )
    }
    Gaps(findings, ranked.drop(count).size)

  /** What a line that follows a link for every topic brings to one.
    *
    * @param opens
    *   whether the link is stopped for the topic now, and not undecided
    */
  private final case class Gain(of: PerTopic, isJudged: Boolean, opens: Boolean)

  private def told(
      graph: CategoryGraph,
      link: LinkId,
      articles: Int,
      gains: Vector[Gain]
  ): GapLink =
    val (judged, others) = gains.partition(_.isJudged)
    val (stopped, undecided) = gains.partition(_.opens)
    val (known, unknown) = undecided.partition(_.isJudged)
    def sum(gains: Vector[Gain]): Judged =
      gains.map(_.of.judged).foldLeft(Judged.none)(_ + _)
    val settled = sum(gains)
    val flooded = judged.map(_.of).filter(_.judged.moreWrong)
    val follow =
      if others.nonEmpty then Left(NoLine.NoJudge(others.map(_.of.topic)))
      else if flooded.nonEmpty then
        Left(NoLine.MoreWrong(flooded.maxBy(of => of.judged.wrong - of.judged.belong).topic))
      else if settled.belong == 0 then Left(NoLine.NoneBelong)
      else
        val why = s"settles ${settled.articles.toString} articles: ${Lines.numbers(settled)}"
        Right(Lines.link(graph, Direction.Follow, link, why))
    GapLink(
      link,
      articles,
      sum(known),
      known.map(_.of.toDiscuss).sum,
      sum(unknown).articles,
      stopped.map(_.of).sortBy(of => (-of.judged.articles, of.topic.value)),
      follow
    )

  /** The number of a link that is in no group. */
  private val NoGroup = -1

  /** Links that have something in common. */
  private final case class Group(common: Common, number: Int, links: Vector[LinkId])

  /** One topic's certain part, and what following links would add to it. `own` are the links that
    * lines of its file decide, whatever `marks.tsv` says.
    */
  private final class OfTopic(
      graph: CategoryGraph,
      list: SubjectList,
      says: Option[Judgement],
      own: Set[LinkId]
  ):

    private val behind = list.behind.all
    private val judgement = says.map(_.without(behind))

    private val decisions = list.decisions
    private val beyond = Beyond(graph, list.certainWalk, list.spoken)

    /** What each undecided link alone settles. */
    val settling: Vector[Settling] =
      val decided = list.spoken.fold(list.certainWalk.articles)(list.certainWalk.articles | _)
      Settling.all(
        graph,
        decisions,
        Walk(graph, decisions, list.topic),
        at => !decided.contains(ArticleNode(at))
      )

    /** How many articles the links of `group` settle together. */
    def gains(group: Group, isIn: LinkId => Boolean): Int = followed(group, isIn)(_.articles)

    /** What a line of `marks.tsv` that follows `link` settles, `None` when that is nothing. It wins
      * over locks and rules, and changes what is decided of no other link.
      */
    def alone(link: LinkId): Option[Gain] =
      Option
        .when(!own(link))(entered(Vector(link), _ == link)(perTopic))
        .filter(_.judged.articles > 0)
        .map(Gain(_, says.isDefined, decisions.stopped.contains(link)))

    def judged(group: Group, isIn: LinkId => Boolean): PerTopic = followed(group, isIn)(perTopic)

    private def perTopic(size: Beyond.Size): PerTopic =
      val judged = Judged.of(beyond.found(size), judgement)
      PerTopic(list.topic, judged, beyond.found(size).count(behind.contains))

    private def followed[A](group: Group, isIn: LinkId => Boolean)(read: Beyond.Size => A): A =
      def undecided(link: LinkId): Boolean = !decisions.stopped.contains(link)
      entered(group.links.filter(undecided), link => isIn(link) && undecided(link))(read)

    /** Reads what `links` bring when they are followed beside those that are. */
    private def entered[A](links: Vector[LinkId], isIn: LinkId => Boolean)(
        read: Beyond.Size => A
    ): A =
      val size = beyond.enter(
        links.filter(beyond.leadsOut).map(graph.child(_)),
        link => decisions.followed.contains(link) || isIn(link)
      )
      val told = read(size)
      beyond.leave(size)
      told
