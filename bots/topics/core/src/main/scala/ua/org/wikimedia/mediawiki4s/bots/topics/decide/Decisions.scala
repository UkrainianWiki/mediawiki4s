package ua.org.wikimedia.mediawiki4s.bots.topics.decide

import ua.org.wikimedia.mediawiki4s.bots.topics.book.Mark
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

/** What is decided of a link. */
enum State:
  case Followed, Stopped, Undecided

/** What decided a link.
  *
  * @param entry
  *   the entry's name, as [[book.Entry.name]] gives it: a rule's, `lock {category}`,
  *   `link {direction} {parent} > {child}` or `link discuss {parent} > {child}`
  * @param contested
  *   whether rules of both directions select the link and neither has all the other's conditions
  *   and more
  */
final case class By(entry: String, contested: Boolean)

/** The decision for each link of a graph, for the wiki or for one topic ([[Decider]]). Nothing
  * changes it.
  *
  * @param followed
  *   the links followed
  * @param stopped
  *   the links stopped, none of them followed
  * @param contested
  *   the links that are stopped because two rules disagree
  * @param discussed
  *   the stopped links that are to be discussed, with what is asked: they stop only until the wiki
  *   has decided
  * @param entry
  *   the name of the entry that decides a link that is followed or stopped
  */
final class Decisions private[topics] (
    val followed: LinkSet,
    val stopped: LinkSet,
    val contested: LinkSet,
    val discussed: Map[LinkId, Mark.Discuss],
    entry: LinkId => String
):

  /** The same, the links to discuss followed. Each is still named as decided by its line. */
  def pastDiscussed: Decisions =
    if discussed.isEmpty then this
    else
      val open = LinkSet.of(followed.links, discussed.keys)
      Decisions(followed | open, stopped - open, contested, Map.empty, entry)

  def state(link: LinkId): State =
    if followed.contains(link) then State.Followed
    else if stopped.contains(link) then State.Stopped
    else State.Undecided

  /** What decides `link`, `None` when nothing does. Worked out each time it is asked. */
  def by(link: LinkId): Option[By] =
    Option.when(state(link) != State.Undecided)(By(entry(link), contested.contains(link)))
