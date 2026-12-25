package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE

import scala.util.Random

import ua.org.wikimedia.mediawiki4s.bots.topics.*
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{
  ArticleSet,
  Judges,
  SubjectList,
  Subjects,
  Trial
}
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
    val before = Subjects(decider.without(entry))
    val after = Subjects(decider.withEntry(entry))
    val (judging, _) = AtOnce.both(judges, (before.all, after.all))
    val (trial, blame) =
      AtOnce.both(Trial.of(before, after, entry, judging), Blame.of(before, after))
    val selected = selection(after.decider, entry)
    val links = selected.toVector
    // Without the entry, and without what it takes the place of: a mark is in `before` still.
    val rest =
      if decider.entered.replaced(entry).isEmpty then before.decider
      else after.decider.without(entry)
    val was = rest.wiki
    val is = after.decider.wiki
    val decided = links.filter(link => is.by(link).exists(_.entry == entry.name))
    Tested(
      entry = entry,
      selects = links.size,
      decides = decided.size,
      settles = decided.count(was.state(_) == State.Undecided),
      against = against(rest, entry, selected),
      trial = trial,
      blame = blame,
      discussed = entry match
        case Entry.OfMark(mark: Mark.Discuss) =>
          Discussions.of(after, judging).find(_.mark == mark)
        case _ => None
      ,
      topics = before.all.zip(after.all).map(SubjectChange.of),
      shown = Drawn(links, s"${VerdictLog.sha256(entry)} ${run.format(BASIC_ISO_DATE)}", shown)
        .map(link => ShownLink(link, Decided(is.state(link), is.by(link))))
    )

  /** Whether an entry follows links or stops them, `None` when it decides none. */
  private def direction(entry: Entry): Option[Direction] = entry match
    case Entry.OfRule(rule)                          => Some(rule.direction)
    case Entry.OfMark(Mark.Link(direction, _, _, _)) => Some(direction)
    case Entry.OfMark(Mark.Lock(_, _))               => Some(Direction.Stop)
    // Until it is decided.
    case Entry.OfMark(Mark.Discuss(_, _, _)) => Some(Direction.Stop)
    case Entry.OfMark(_)                     => None

  /** The links that `entry` speaks of, one of the decider's rulebook. */
  private def selection(decider: Decider, entry: Entry): LinkSet =
    val graph = decider.facts.graph
    val book = decider.book
    entry match
      case Entry.OfRule(rule)                             => decider.selects(rule)
      case Entry.OfMark(mark: (Mark.Link | Mark.Discuss)) =>
        LinkSet.of(graph.links, book.links.collect { case (link, `mark`) => link })
      case Entry.OfMark(mark: Mark.Lock) =>
        val nodes = book.locks.collect { case (node, `mark`) => node }
        LinkSet.of(graph.links, nodes.flatMap(graph.linksFrom(_).map(LinkId(_))))
      case Entry.OfMark(_) => LinkSet.empty(graph.links)

  private def against(decider: Decider, entry: Entry, selected: LinkSet): Vector[Against] =
    val book = decider.book
    val others = book.rules.map(Entry.OfRule(_)) ++
      (book.locks.values ++ book.links.values).map(Entry.OfMark(_))
    others
      .filter(other => direction(other).exists(way => !direction(entry).contains(way)))
      .map(other => Against(other.name, (selection(decider, other) & selected).size))
      .filter(_.links > 0)
      .sortBy(one => (-one.links, one.entry))

/** Draws from a list at random, the same ones for the same `seed`. */
private[topics] object Drawn:

  def apply[A](from: Vector[A], seed: String, count: Int): Vector[A] =
    Random(seed.hashCode).shuffle(from).take(count)
