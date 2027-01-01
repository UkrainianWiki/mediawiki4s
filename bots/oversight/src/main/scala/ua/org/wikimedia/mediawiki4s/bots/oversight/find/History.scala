package ua.org.wikimedia.mediawiki4s.bots.oversight.find

import ua.org.wikimedia.mediawiki4s.bots.oversight.site.{Rev, SiteReader}
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import ua.org.wikimedia.mediawiki4s.id.RevisionId

/** Whether a revision carries a sensitive string (`Unknown`: its text could not be read). */
enum Carry:
  case Yes, No, Unknown

object History:

  /** Decides, for each revision of one page, whether it carries a string of `matcher`. `revs` is
    * oldest first; the first is the base (the last revision before the window, or the page's
    * first). The full text is read only at the base, after a revision that could not be read, and
    * where the diff to the previous revision cannot be seen or touches a word of a pattern in its
    * changed lines or in the unchanged lines shown around them (a line put inside, or taken from
    * between, the parts of a string split over lines changes no line that holds a word of it).
    */
  def carriers(
      revs: Vector[Rev],
      matcher: Matcher,
      reader: SiteReader
  ): Map[RevisionId, Carry] =
    if revs.isEmpty then Map.empty
    else
      def carryOf(id: RevisionId): Carry =
        reader.content(Vector(id)).get(id).flatten match
          case Some(text) => if matcher.matches(text) then Carry.Yes else Carry.No
          case None       => Carry.Unknown

      def step(prev: Rev, next: Rev, state: Carry): Carry =
        if state == Carry.Unknown then carryOf(next.revId)
        else
          reader.diff(prev.revId, next.revId) match
            case Some(d) if !matcher.fragmentHit(d.removed ++ d.added ++ d.context) => state
            case _ => carryOf(next.revId)

      val first = revs.head
      val firstCarry = carryOf(first.revId)
      val start = Carries(Map(first.revId -> firstCarry), firstCarry)
      revs
        .zip(revs.tail)
        .foldLeft(start) { case (seen, (prev, next)) =>
          val c = step(prev, next, seen.last)
          Carries(seen.byRev.updated(next.revId, c), c)
        }
        .byRev

  /** The carry of each revision read so far, and of the last one. */
  private final case class Carries(byRev: Map[RevisionId, Carry], last: Carry)
