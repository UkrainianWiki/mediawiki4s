package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decider, Decisions}
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.{AtOnce, LinkSet}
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
    of(decider, walks, topic, None)

  /** The same, `like` being the topic's list by another rulebook of the same facts: its walks are
    * taken, not copied, where no link that they come to is decided otherwise.
    */
  private[measure] def of(
      decider: Decider,
      walks: Walks,
      topic: CategoryNode,
      like: Option[SubjectList]
  ): SubjectList =
    val decisions = decider.topic(topic)
    val notStopped = LinkSet.all(decider.facts.graph.links) - decisions.stopped
    val certain = walks.walk(topic, decisions.followed, like.map(_.certainWalk))
    val possible = walks.walk(topic, notStopped, like.map(_.possibleWalk))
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

/** The lists of `topics` by the rulebook of `decider`, worked out once, all at the same time.
  * Nothing changes them, so several threads may use them at once.
  *
  * @param like
  *   the lists of the same topics by another rulebook of the same facts, whose walks are used where
  *   both rulebooks give the same
  */
private[topics] final class Subjects private (
    val decider: Decider,
    val topics: Vector[CategoryNode],
    like: Option[Subjects]
):

  def this(decider: Decider, topics: Vector[CategoryNode]) = this(decider, topics, None)

  /** The lists of all the subjects of the rulebook. */
  def this(decider: Decider) = this(decider, decider.book.subjects)

  val walks: Walks = Walks(decider.facts.graph)

  /** In the order of `topics`, for the subjects that of `subjects.tsv`. */
  lazy val all: Vector[SubjectList] =
    AtOnce(topics.zipWithIndex) { (topic, at) =>
      SubjectList.of(decider, walks, topic, like.map(_.all(at)))
    }

  /** The numbers of the lists that no judge is asked for. */
  private[measure] lazy val tree: TreeScores = TreeScores.of(this)

  /** The lists of the subjects of `other`, a decider of the same facts, which share with these what
    * is the same.
    */
  def by(other: Decider): Subjects =
    new Subjects(other, other.book.subjects, Option.when(other.book.subjects == topics)(this))
