package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, LinkSet}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** A stopped link that cuts articles off a topic.
  *
  * @param way
  *   a shortest way from the topic over the link, which is its last
  * @param judged
  *   the articles that come when it is opened, the links named before it being open already
  * @param alone
  *   the articles that come when no other link is opened
  * @param follow
  *   the entry that opens it, for the file of the topic or for the whole wiki, or why none is
  *   offered: by either count more would be clearly wrong than belongs, or alone it brings nothing
  *   that belongs
  * @param standing
  *   the line that stops it, when a line does
  */
final case class CutLink(
    link: LinkId,
    way: Vector[LinkId],
    judged: Judged,
    alone: Judged,
    follow: Either[NoLine, Mark.Link],
    standing: Option[Standing]
)

/** The first stopped link on a way from the topic to articles that come only when several links of
  * its entry are open together. Alone it brings nothing that belongs.
  *
  * @param way
  *   a shortest way from the topic over the link, which is its last
  * @param behind
  *   the articles behind it when all links of the entry are open: those that are reached from it
  *   without coming back to what the topic reaches by then. An article behind several such links
  *   counts for each
  */
final case class OuterLink(link: LinkId, way: Vector[LinkId], behind: Judged)

/** What no link of an entry brings alone.
  *
  * @param articles
  *   how many belonging articles come only when two or more links of the entry are open together,
  *   each counted once. What links bring one after another, each alone when its turn comes, is not
  *   among them
  * @param outer
  *   the outer links on the ways to them, the one with the most belonging articles behind it first
  * @param leftOut
  *   how many further outer links lead to such an article
  */
final case class Joint(articles: Int, outer: Vector[OuterLink], leftOut: Int)

/** What one entry of the rulebook cuts off one topic. The belonging articles of `judged` are those
  * of `links`, `further` and those of `joint` together.
  *
  * @param entry
  *   the entry's name ([[book.Entry.name]])
  * @param judged
  *   the articles that are in neither part of the topic's list and would be if the links that this
  *   entry stops were open: what it takes away, and what it rightly keeps out
  * @param links
  *   the links by which the most belonging articles would come, the best first
  * @param further
  *   how many belonging articles further links would bring one after another, the links named being
  *   open already: what the limit on the links leaves out
  * @param joint
  *   the belonging articles that come only when several of the links are open together, whatever
  *   the limit on the links
  */
final case class Cut(
    topic: CategoryNode,
    entry: String,
    judged: Judged,
    links: Vector[CutLink],
    further: Int,
    joint: Joint
)

/** What was found of the stopped links ([[Cuts.of]]).
  *
  * @param findings
  *   the cuts that take the most belonging articles first
  * @param leftOut
  *   how many further cuts take a belonging article
  * @param together
  *   how many belonging articles, those of all the topics, are cut off by no entry alone: they come
  *   only when the links of two or more are open
  * @param unjudged
  *   the topics that the judges do not judge, of which nothing is said here
  */
final case class Cuts(
    findings: Vector[Cut],
    leftOut: Int,
    together: Int,
    unjudged: Vector[CategoryNode]
)

/** The stopped links that take from a topic what is its own. Nobody sees a wrong stop otherwise:
  * what it cuts off is in no part of a list.
  *
  * For each topic and each entry that stops links, all the links that the entry decides for the
  * topic are opened at once, the other stops staying, and what comes into the topic is counted:
  * exactly, loops and all. An article that is reached another way was not cut. The cuts are ranked
  * by the articles that belong to the topic by the joined judges ([[measure.Judges]]), whatever
  * else they keep out, and one that takes none is no finding. An article that a line of the topic's
  * file puts inside or outside is not counted: no link decides it. Nor is a link to discuss a cut:
  * whether it stops rightly is not known yet, and so of an article behind one it is not said that
  * it belongs, also when another entry stops it too.
  *
  * The links of a cut are found one after another, the best first, until none brings a belonging
  * article alone. When an entry stops links in a row and nothing belongs to the topic between them,
  * no single one does; what is left then is told as the cut's [[Joint]], by the links where the
  * ways to it begin.
  */
object Cuts:

  /** The `count` cuts that take the most, each with at most `links` of its links. */
  def of(decider: Decider, judges: Judges, count: Int, links: Int): Cuts =
    val topics = decider.book.subjects.zipWithIndex
    val judged = topics.flatMap { (topic, at) =>
      judges.of(Judge.Joined, at).map(judgement => topic -> judgement)
    }
    val cutting = AtOnce(judged)((topic, judgement) => Cutting(decider, topic, judgement).result())
    val all = cutting
      .flatMap(_.cuts)
      .sortBy(cut => (-cut.judged.belong, cut.judged.wrong, cut.topic.value, cut.entry))
    Cuts(
      AtOnce(all.take(count))(_.told(decider, links)),
      all.drop(count).size,
      cutting.map(_.together).sum,
      topics.map((topic, _) => topic).filterNot(judged.map((topic, _) => topic).toSet)
    )

  /** The cuts of a topic, and how many belonging articles none of them takes alone. */
  private final case class OfTopic(cuts: Vector[Found], together: Int)

  /** A cut whose links are not told yet.
    *
    * @param opened
    *   the links that the entry stops
    */
  private final case class Found(
      graph: CategoryGraph,
      list: SubjectList,
      judgement: Judgement,
      entry: String,
      judged: Judged,
      opened: LinkSet
  ):

    def topic: CategoryNode = list.topic

    def told(decider: Decider, count: Int): Cut =
      // Only what belongs is counted, so the best link is the one that loses the most of it.
      val others = ArticleSet.all(graph.articles) - list.free(judgement.belonging)
      val turn = Turn.walked(graph, topic, list.notStopped, list.notStopped | opened, Some(others))
      val beyond = Beyond(graph, list.possibleWalk, list.spoken)
      // Nothing that it enters stays.
      val apart = Beyond(graph, list.possibleWalk, list.spoken)

      def alone(link: LinkId): Judged =
        if !apart.leadsOut(link) then Judged.none
        else
          val size = apart.enter(
            Vector(graph.child(link)),
            l => l == link || list.notStopped.contains(l)
          )
          val judged = Judged.of(apart.found(size), Some(judgement))
          apart.leave(size)
          judged

      @tailrec def next(at: Openings, before: Opened): Opened =
        at.best match
          case None      => before
          case Some(one) =>
            val over = before.over | LinkSet.of(graph.links, Vector(one.link))
            // What it brings stays, so the next link is judged by what it adds.
            val size = beyond.enter(Vector(graph.child(one.link)), over.contains)
            val brought = Judged.of(beyond.found(size), Some(judgement))
            val after =
              if before.links.sizeIs < count then
                val single = alone(one.link)
                val named = CutLink(
                  one.link,
                  one.way,
                  brought,
                  single,
                  follow(one.link, brought, single),
                  Standing.of(decider, topic, one.link)
                )
                Opened(over, before.links :+ named, before.further)
              else Opened(over, before.links, before.further + brought.belong)
            next(at.done(one.link), after)

      val end = next(Openings(graph, Vector(turn)), Opened(list.notStopped, Vector.empty, 0))
      val rest = judged.belong - end.links.map(_.judged.belong).sum - end.further
      val outer = if rest == 0 then Vector.empty else outerLinks(beyond, end.over)
      Cut(
        topic,
        entry,
        judged,
        end.links,
        end.further,
        Joint(
          rest,
          outer.take(count).map((link, behind) => outerLink(link, behind, end.over)),
          outer.drop(count).size
        )
      )

    /** The closed links out of what `beyond` reaches over `over` that have belonging articles
      * behind them, and what is there.
      */
    private def outerLinks(beyond: Beyond, over: LinkSet): Vector[(LinkId, Judged)] =
      val all = over | opened
      val found = Vector.newBuilder[LinkId]
      (opened - over).foreach(link => if beyond.leadsOut(link) then found += link)
      found
        .result()
        .groupBy(graph.child(_))
        .toVector
        .flatMap { (child, links) =>
          val size = beyond.enter(Vector(child), all.contains)
          val behind = Judged.of(beyond.found(size), Some(judgement))
          beyond.leave(size)
          links.map(_ -> behind)
        }
        .filter((_, behind) => behind.belong > 0)
        .sortBy((link, behind) => (-behind.belong, behind.wrong, link.value))

    private def outerLink(link: LinkId, behind: Judged, over: LinkSet): OuterLink =
      val way = Walks(graph).walk(topic, over).way(graph.parent(link)) :+ link
      OuterLink(link, way, behind)

    private def follow(link: LinkId, brought: Judged, alone: Judged): Either[NoLine, Mark.Link] =
      if brought.moreWrong || alone.moreWrong then Left(NoLine.MoreWrong(topic))
      else if alone.belong == 0 then Left(NoLine.NeedsOthers)
      else
        val why = s"brings to ${Lines.name(graph, topic)}: ${Lines.numbers(alone)}; " +
          s"was stopped by $entry"
        Right(Lines.link(graph, Direction.Follow, link, why))

  /** The links opened so far for a cut.
    *
    * @param over
    *   all that is open
    * @param links
    *   those that are named
    * @param further
    *   how many belonging articles the others brought
    */
  private final case class Opened(over: LinkSet, links: Vector[CutLink], further: Int)

  /** The search for the cuts of one topic. */
  private final class Cutting(decider: Decider, topic: CategoryNode, says: Judgement):

    private val graph = decider.facts.graph
    private val walks = Walks(graph)
    private val list = SubjectList.of(decider, walks, topic)
    private val judgement = says.without(list.behind.all)
    private val discussed = LinkSet.of(graph.links, list.decisions.discussed.keys)
    private val belonging = list.free(judgement.belonging)

    private val stops: Vector[(String, Vector[LinkId])] =
      val found = Vector.newBuilder[(String, LinkId)]
      (list.decisions.stopped - discussed).foreach { link =>
        list.decisions.by(link).foreach(by => found += by.entry -> link)
      }
      found.result().groupMap((entry, _) => entry)((_, link) => link).toVector

    def result(): OfTopic =
      val beyond = Beyond(graph, list.possibleWalk, list.spoken)
      // The belonging articles that one entry alone cuts off.
      val single = new Array[Boolean](graph.articles)
      val cuts = stops.flatMap { (entry, links) =>
        val opened = LinkSet.of(graph.links, links)
        val starts = links.filter(beyond.leadsOut).map(graph.child(_))
        val size = beyond.enter(starts, l => list.notStopped.contains(l) || opened.contains(l))
        val judged = Judged.of(beyond.found(size), Some(judgement))
        beyond.found(size).filter(belonging.contains).foreach(at => single(at.value) = true)
        beyond.leave(size)
        Option.when(judged.belong > 0)(Found(graph, list, judgement, entry, judged, opened))
      }
      val alone = ArticleSet.where(graph.articles)(at => single(at.value))
      val whole = walks.articles(topic, LinkSet.all(graph.links) - discussed)
      OfTopic(cuts, ((whole & belonging) - list.possible - alone).size)
