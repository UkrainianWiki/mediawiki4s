package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Decider
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Subjects
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What differs between two rulebooks of the same facts.
  *
  * @param changed
  *   the links that they decide otherwise ([[Blame.changed]])
  * @param lists
  *   the topics, those of [[Blame.topics]], whose lists differ, with what comes and goes: by the
  *   links, or by the lines of the topic's file
  * @param onlyBefore
  *   the lines and rules that only the first has, also those that change neither a link nor a list
  * @param onlyAfter
  *   those that only the second has
  */
final class BookDifference private (
    val changed: Vector[ChangedLink],
    val lists: Vector[SubjectChange],
    val onlyBefore: Vector[String],
    val onlyAfter: Vector[String]
)(behind: => Blame):

  /** The links behind what comes and goes in the lists, worked out when first asked for. */
  lazy val blame: Blame = behind

object BookDifference:

  def of(before: Decider, after: Decider): BookDifference =
    val changed = Blame.changed(before, after)
    // A list is another one only by its links or by the lines of its file.
    val touched = Blame.topics(before, after).filter { topic =>
      changed.exists(_.topic.forall(_ == topic)) || spoken(before, topic) != spoken(after, topic)
    }
    val was = Subjects(before, touched)
    val is = Subjects(after, touched)
    val a = BookLines.of(before.entered)
    val b = BookLines.of(after.entered)
    def only(one: Vector[BookLine], other: Vector[BookLine]): Vector[String] =
      val alike = other.map(_.shown).toSet
      one.diff(other).map { line =>
        if alike(line.shown) then s"${line.shown}, with another text on the other side"
        else line.shown
      }
    BookDifference(
      changed,
      was.all.zip(is.all).map(SubjectChange.of).filterNot(_.isNone),
      only(a, b),
      only(b, a)
    )(Blame.of(was, is))

  private def spoken(decider: Decider, topic: CategoryNode) =
    decider.book.topics.get(topic).toVector.map(file => (file.inside, file.outside))
