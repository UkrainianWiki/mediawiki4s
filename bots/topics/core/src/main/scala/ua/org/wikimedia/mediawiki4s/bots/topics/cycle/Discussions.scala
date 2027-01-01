package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.AtOnce
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Judge, Judges, SubjectList, Subjects}
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

/** What is behind a link to discuss in one topic ([[measure.Behind]]).
  *
  * @param certain
  *   how many articles the link would make certain in the topic's list
  * @param undecided
  *   how many it would bring there that would be undecided
  * @param undecidedNow
  *   how many of `certain` are undecided in the list now
  * @param judged
  *   what the joined judges say of both, `None` when they do not judge the topic
  */
final case class DiscussedIn(
    topic: CategoryNode,
    certain: Int,
    undecided: Int,
    undecidedNow: Int,
    judged: Option[Judged]
):

  def articles: Int = certain + undecided

  /** How many are in no part of the list now. */
  def onlyBehind: Int = articles - undecidedNow

/** A link to discuss.
  *
  * @param topics
  *   the topics that something is behind it for, those that would certainly have the most first; an
  *   article behind several links is counted for each of them
  */
final case class Discussed(link: LinkId, mark: Mark.Discuss, topics: Vector[DiscussedIn])

/** The links whose question is what a topic covers, which the wiki is to decide. */
object Discussions:

  /** Every link to discuss that the graph has, of `marks.tsv` and of the topics' files, the one
    * with the most articles behind it in a topic first. The topics are the subjects and those that
    * have a file.
    */
  def of(decider: Decider, judges: => Judges): Vector[Discussed] =
    val book = decider.book
    val own = book.topics.keys.toVector.sortBy(_.value).filterNot(book.subjects.contains)
    val lists = Subjects(decider, book.subjects ++ own)
    val (judging, _) = AtOnce.both(judges, lists.all)
    of(lists, judging)

  /** The same of `lists`, which begin with those of the rulebook's subjects. */
  private[cycle] def of(lists: Subjects, judges: Judges): Vector[Discussed] =
    val found = lists.all.zipWithIndex.flatMap { (list, at) => behind(list, at, judges) }
    val asked = lists.decider.wiki.discussed.toVector ++
      lists.all.flatMap(_.decisions.discussed.toVector)
    asked.distinct
      .map { (link, mark) =>
        val topics = found.collect { case Found(`link`, `mark`, in) if in.articles > 0 => in }
        Discussed(link, mark, topics.sortBy(in => (-in.certain, -in.undecided, in.topic.value)))
      }
      .sortBy(of => (-of.topics.map(_.articles).maxOption.getOrElse(0), of.link.value))

  private final case class Found(link: LinkId, mark: Mark.Discuss, in: DiscussedIn)

  private def behind(list: SubjectList, at: Int, judges: Judges): Vector[Found] =
    val judgement = judges.of(Judge.Joined, at)
    list.behind.links.map { of =>
      val now = of.certain.shared(list.behind.undecidedNow)
      val judged = judgement.map(Judged.in(of.certain | of.undecided, _))
      val in = DiscussedIn(list.topic, of.certain.size, of.undecided.size, now, judged)
      Found(of.link, of.mark, in)
    }
