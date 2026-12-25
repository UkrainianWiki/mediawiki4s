package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.*
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, Decider, LinkSet}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode, LinkId}

/** A stopped link that cuts articles off a topic.
  *
  * @param way
  *   a shortest way from the topic over the link, which is its last
  * @param judged
  *   the articles that come when it is opened, the links named before it being open already
  * @param follow
  *   the entry that opens it, for the file of the topic or for the whole wiki
  */
final case class CutLink(link: LinkId, way: Vector[LinkId], judged: Judged, follow: Mark.Link)

/** What one entry of the rulebook cuts off one topic.
  *
  * @param entry
  *   the entry's name ([[book.Entry.name]])
  * @param judged
  *   the articles that are in neither part of the topic's list and would be if the links that this
  *   entry stops were open: what it takes away, and what it rightly keeps out
  * @param links
  *   the links by which the most belonging articles would come, the best first
  * @param rest
  *   how many belonging articles the links named do not account for
  */
final case class Cut(
    topic: CategoryNode,
    entry: String,
    judged: Judged,
    links: Vector[CutLink],
    rest: Int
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
  * file puts inside or outside is not counted: no link decides it.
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
      AtOnce(all.take(count))(_.told(links)),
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

    def told(count: Int): Cut =
      // Only what belongs is counted, so the best link is the one that loses the most of it.
      val others = ArticleSet.all(graph.articles) - list.free(judgement.belonging)
      val turn = Turn(topic, list.notStopped, list.notStopped | opened, Some(others))
      val beyond = Beyond(graph, list.possibleWalk, list.spoken)

      @tailrec def next(at: Openings, over: LinkSet, found: Vector[CutLink]): Vector[CutLink] =
        val best = if found.sizeIs == count then None else at.best
        best match
          case None      => found
          case Some(one) =>
            val open = over | LinkSet.of(graph.links, Vector(one.link))
            // What it brings stays, so the next link is judged by what it adds.
            val size = beyond.enter(Vector(graph.child(one.link)), open.contains)
            val brought = Judged.of(beyond.found(size), Some(judgement))
            val why = s"belongs to ${Lines.name(graph, topic)}; stopped by $entry"
            val follow = Lines.link(graph, Direction.Follow, one.link, why)
            next(at.done(one.link), open, found :+ CutLink(one.link, one.way, brought, follow))

      val links = next(Openings(graph, Vector(turn)), list.notStopped, Vector.empty)
      Cut(topic, entry, judged, links, judged.belong - links.map(_.judged.belong).sum)

  /** The search for the cuts of one topic. */
  private final class Cutting(decider: Decider, topic: CategoryNode, judgement: Judgement):

    private val graph = decider.facts.graph
    private val walks = Walks(graph)
    private val list = SubjectList.of(decider, walks, topic)
    private val belonging = list.free(judgement.belonging)

    private val stops: Vector[(String, Vector[LinkId])] =
      val found = Vector.newBuilder[(String, LinkId)]
      list.decisions.stopped.foreach { link =>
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
      val whole = walks.articles(topic, LinkSet.all(graph.links))
      OfTopic(cuts, ((whole & belonging) - list.possible - alone).size)
