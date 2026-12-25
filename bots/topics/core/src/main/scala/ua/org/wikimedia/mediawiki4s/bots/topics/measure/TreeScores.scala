package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, LinkSet, Titles}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** The numbers of [[Scores]] that the tree and the subjects' lists give without a judge: they are
  * the same whatever articles the judges are silent about.
  */
private[measure] final case class TreeScores(
    settled: Double,
    contested: Double,
    reachCertain: Reach,
    reachPossible: Reach,
    overlapCertain: OverlapResult,
    overlapPossible: OverlapResult,
    loops: Vector[Vector[String]],
    inside: Vector[Inside],
    leaks: Int
)

private[measure] object TreeScores:

  def of(lists: Subjects): TreeScores =
    val decider = lists.decider
    val graph = decider.facts.graph
    val book = decider.book
    val wiki = decider.wiki
    val subjects = lists.all
    val general = subjects.filterNot(subject => book.local(subject.topic))

    def title(node: CategoryNode): String = Titles.spaced(graph.title(node))
    def reach(over: LinkSet): Reach = Reach.of(lists.walks, book.root, book.main, over)
    def leaks: Int =
      val walked = subjects.map(subject => subject.topic -> subject.possibleWalk).toMap
      book.foreign.count(pair => walked.get(pair.subject).exists(_.reaches(pair.category)))

    val (reaches, (overlaps, loops)) = AtOnce.both(
      AtOnce(Vector(wiki.followed, LinkSet.all(graph.links) - wiki.stopped))(reach),
      AtOnce.both(
        AtOnce(Vector[SubjectList => ArticleSet](_.certain, _.possible)) {
          Overlap.general(subjects, book)(_)
        },
        Checks.loops(graph, wiki.followed).filter(_.sizeIs > 1).map(_.map(title))
      )
    )
    TreeScores(
      settled = Shares.of(wiki.followed.size + wiki.stopped.size, graph.links),
      contested = Shares.of(wiki.contested.size, graph.links),
      reachCertain = reaches.head,
      reachPossible = reaches.last,
      overlapCertain = overlaps.head,
      overlapPossible = overlaps.last,
      loops = loops,
      inside = Checks.subjectInside(general.map(_.certainWalk), book.nested).map { (outer, inner) =>
        Inside(title(inner), title(outer))
      },
      leaks = leaks
    )
