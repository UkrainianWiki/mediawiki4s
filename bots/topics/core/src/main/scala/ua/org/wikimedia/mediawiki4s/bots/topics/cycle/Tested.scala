package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{ArticleSet, Judges, SubjectList, Trial}
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Direction
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryNode, LinkId}

/** An entry of the rulebook that says the opposite of the one on trial of `links` links. */
final case class Against(entry: String, links: Int)

/** How many articles are in a list without the entry and with it, how many come and how many go. */
final case class ListChange(before: Int, after: Int, gained: Int, lost: Int)

/** What an entry does to the lists of one subject.
  *
  * @param toDiscuss
  *   how many of the articles that come or go, in either list, are behind a link to discuss: no
  *   judge is asked about them
  */
final case class SubjectChange(
    topic: CategoryNode,
    certain: ListChange,
    possible: ListChange,
    toDiscuss: Int
):

  def isNone: Boolean = Vector(certain, possible).forall(of => of.gained == 0 && of.lost == 0)

object SubjectChange:

  /** What differs between two lists of one topic. */
  private[topics] def of(was: SubjectList, is: SubjectList): SubjectChange =
    SubjectChange(
      is.topic,
      change(was.certain, is.certain),
      change(was.possible, is.possible),
      SubjectList.unjudged(was, is).size
    )

  private def change(before: ArticleSet, after: ArticleSet): ListChange =
    val both = before.shared(after)
    ListChange(before.size, after.size, after.size - both, before.size - both)

/** What the joined judges say of the articles that come into some lists and of those that go, each
  * counted for every subject whose list it enters or leaves.
  */
final case class Moves(come: Judged, go: Judged):

  def both: Judged = come + go

  def +(other: Moves): Moves = Moves(come + other.come, go + other.go)

/** The same of the `certain` lists and of the `possible` ones, those with the undecided: an entry
  * that stops may take from the certain what stays undecided.
  */
final case class Weighed(certain: Moves, possible: Moves)

/** A link that the entry selects, with what the rulebook that has the entry says of it. */
final case class ShownLink(link: LinkId, now: Decided)

/** A link behind the change, `opened` or closed by it. */
final case class Led(cause: Cause, opened: Boolean)

/** An entry tried on a rulebook, which is not changed by it.
  *
  * @param selects
  *   how many links it speaks of
  * @param decides
  *   of how many it is the entry named for deciding them, without a topic
  * @param settles
  *   how many of these no other entry decides
  * @param against
  *   the entries of the rulebook that say the opposite of some of its links, those of the most
  *   links first
  * @param discussed
  *   what is behind the link in each subject, for a link to discuss
  * @param topics
  *   what each subject gains and loses, in the rulebook's order
  * @param weighed
  *   what the judges say of the articles that come or go, `None` for an entry that no number judges
  * @param shown
  *   links that it selects, drawn at random, for a person to read
  */
final case class Tested(
    entry: Entry,
    selects: Int,
    decides: Int,
    settles: Int,
    against: Vector[Against],
    trial: Trial,
    blame: Blame,
    discussed: Option[Discussed],
    topics: Vector[SubjectChange],
    weighed: Option[Weighed],
    shown: Vector[ShownLink]
):

  /** The links behind the change, those that move the most first: of the certain lists for an entry
    * that follows, by which it is judged, and of the possible ones for one that stops; none for a
    * line that decides no link.
    */
  def leading: Vector[Led] =
    val moved = Tested.direction(entry).map {
      case Direction.Follow => blame.certain
      case Direction.Stop   => blame.possible
    }
    moved.toVector
      .flatMap { of =>
        of.opened.causes.map(Led(_, true)) ++ of.closed.causes.map(Led(_, false))
      }
      .sortBy(led => -led.cause.articles)

object Tested:

  /** Tries `entry` on the rulebook of `decider`, whether that has it already or not.
    *
    * @param judges
    *   asked for once, while the links are decided
    * @param run
    *   the day of the graph's run, which with the entry's text chooses the links to show: the same
    *   ones each time
    * @param shown
    *   how many links to show at most
    */
  def of(decider: Decider, entry: Entry, judges: => Judges, run: LocalDate, shown: Int): Tested =
    Trials(decider, judges, run, shown)(entry)

  /** Whether the numbers judge the entry. */
  private[cycle] def isJudged(entry: Entry): Boolean = entry match
    case Entry.OfMark(Mark.Discuss(_, _, _)) => false
    case other                               => direction(other).isDefined

  /** Whether an entry follows links or stops them, `None` when it decides none. */
  private[cycle] def direction(entry: Entry): Option[Direction] = entry match
    case Entry.OfRule(rule)                          => Some(rule.direction)
    case Entry.OfMark(Mark.Link(direction, _, _, _)) => Some(direction)
    case Entry.OfMark(Mark.Lock(_, _))               => Some(Direction.Stop)
    // Until it is decided.
    case Entry.OfMark(Mark.Discuss(_, _, _)) => Some(Direction.Stop)
    case Entry.OfMark(_)                     => None

/** Draws from a list at random, the same ones for the same `seed`. */
private[topics] object Drawn:

  def apply[A](from: Vector[A], seed: String, count: Int): Vector[A] =
    Random(seed.hashCode).shuffle(from).take(count)
