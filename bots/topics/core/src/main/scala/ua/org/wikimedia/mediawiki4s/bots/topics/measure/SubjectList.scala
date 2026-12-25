package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.{AtOnce, Decider, Decisions, LinkSet}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** A subject's list as numbers: what its links reach, and what the lines of its file make of that.
  *
  * @param notStopped
  *   the links by which the possible articles come, all but the stopped ones; the certain ones come
  *   by the followed links of `decisions`
  * @param certain
  *   the articles that are certainly in the list
  * @param possible
  *   those and the undecided ones
  * @param lined
  *   the articles that a line of the subject's file puts inside or outside, `None` without such a
  *   line: no link decides them
  * @param behind
  *   the articles that only links to discuss keep out of it, or out of its certain part
  */
private[topics] final case class SubjectList(
    topic: CategoryNode,
    decisions: Decisions,
    notStopped: LinkSet,
    certainWalk: Walked,
    possibleWalk: Walked,
    certain: ArticleSet,
    possible: ArticleSet,
    lined: Option[Lined],
    behind: Behind
):

  /** The articles that no link decides. */
  def spoken: Option[ArticleSet] = lined.map(_.all)

  /** Those of `set` that links decide. */
  def free(set: ArticleSet): ArticleSet = spoken.fold(set)(set - _)

private[topics] object SubjectList:

  /** The articles that come into either part of a topic's list or go out of it, from `was` to `is`,
    * and are behind a link to discuss on one of the two sides: no judge is asked about them.
    */
  def unjudged(was: SubjectList, is: SubjectList): ArticleSet =
    def moved(before: ArticleSet, after: ArticleSet) = (before - after) | (after - before)
    (moved(was.certain, is.certain) | moved(was.possible, is.possible)) & behind(was, is)

  /** The articles behind a link to discuss on one of the two sides. */
  def behind(was: SubjectList, is: SubjectList): ArticleSet = was.behind.all | is.behind.all

  /** The list of the category `topic` by the rulebook of `decider`. */
  def of(decider: Decider, walks: Walks, topic: CategoryNode): SubjectList =
    val decisions = decider.topic(topic)
    val notStopped = LinkSet.all(decider.facts.graph.links) - decisions.stopped
    val certain = walks.walk(topic, decisions.followed)
    val possible = walks.walk(topic, notStopped)
    val lined = Lined.of(decider, topic)
    // As TopicList applies them: an article that both speak of is undecided.
    SubjectList(
      topic,
      decisions,
      notStopped,
      certain,
      possible,
      lined.fold(certain.articles)(of => (certain.articles | of.inside) - of.outside),
      lined.fold(possible.articles)(of => (possible.articles - of.outside) | of.inside),
      lined,
      Behind.of(decider.facts.graph, walks, decisions, certain, possible, lined.map(_.all))
    )

/** The lists of `topics` by the rulebook of `decider`, worked out once, all at the same time. */
private[topics] final class Subjects(val decider: Decider, val topics: Vector[CategoryNode]):

  /** The lists of all the subjects of the rulebook. */
  def this(decider: Decider) = this(decider, decider.book.subjects)

  val walks: Walks = Walks(decider.facts.graph)

  /** In the order of `topics`, for the subjects that of `subjects.tsv`. */
  lazy val all: Vector[SubjectList] =
    AtOnce(topics)(SubjectList.of(decider, walks, _))
