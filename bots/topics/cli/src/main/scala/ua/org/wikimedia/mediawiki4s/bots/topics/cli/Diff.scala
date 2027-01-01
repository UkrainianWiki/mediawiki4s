package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{
  BookDifference,
  ChangedLink,
  Decided,
  Drawn,
  RuleDifference
}
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.{Decider, Lacking, State}
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.Kept
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.dumps.categories.LinkId

/** One of the two that `diff` compares, as it was typed. */
private[cli] enum Side(val typed: String):
  case OfRule(override val typed: String, rule: Rule) extends Side(typed)
  case OfBook(override val typed: String, book: Rulebook) extends Side(typed)

/** The command that compares two rules or two rulebooks, and writes nothing. */
private[cli] final class Diff(opening: Opening, stdout: String => Unit, tell: String => Unit):

  def apply(work: Opening#Work, asked: Invocation.Diff): Unit =
    val a = side(work, asked.common, asked.a)
    val b = side(work, asked.common, asked.b)
    val text = DiffText(Names(work.graph), s"${a.typed} ${b.typed} ${Kept.stamp(work.graph.date)}")
    lazy val books = BookDifference.of(decider(work, a), decider(work, b))
    val lines = (a, b) match
      case (one: Side.OfRule, other: Side.OfRule) =>
        val difference = RuleDifference.of(work.decider, one.rule, other.rule)
        val now = work.decider.wiki
        text.rules(difference, asked.most)(link => Decided(now.state(link), now.by(link)))
      case _ => text.books(books, asked.most)
    val head = Vector(lines.head, s"A  ${a.typed}", s"B  ${b.typed}")
    val blame =
      if !asked.blame then Vector.empty
      else
        (a, b) match
          case (one: Side.OfRule, other: Side.OfRule) => behind(work, one.rule, other.rule)
          case _                                      => text.behind(books)
    stdout((head ++ lines.tail ++ blame).mkString("", "\n", "\n"))
    work.warn()
    warnings(work, a, b).foreach(tell)

  /** The links behind the way from one rule to another, each in the rulebook now, in the place of
    * both.
    */
  private def behind(work: Opening#Work, one: Rule, other: Rule): Vector[String] =
    val neither = work.decider.without(Entry.OfRule(one)).without(Entry.OfRule(other))
    val difference = BookDifference.of(
      neither.withEntry(Entry.OfRule(one)),
      neither.withEntry(Entry.OfRule(other))
    )
    val text = DiffText(Names(work.graph), "")
    Vector("", "each in the rulebook now, without the other:") ++
      text.lists(difference) ++ text.behind(difference)

  /** The rulebook that a side stands for: a rule for the one now with it. */
  private def decider(work: Opening#Work, side: Side): Decider = side match
    case Side.OfRule(_, rule) => work.decider.withEntry(Entry.OfRule(rule))
    case Side.OfBook(_, book) => if book eq work.book then work.decider else work.decider.of(book)

  private def side(work: Opening#Work, common: Common, typed: String): Side =
    if typed == Diff.Now then Side.OfBook(typed, work.book)
    else if typed.endsWith(EntryText.RuleEnding) then
      Side.OfRule(typed, EntryText.rule(Path.of(typed)))
    else
      val folder = opening.existing(Path.of(typed))
      Side.OfBook(typed, opening.rulebook(common.copy(rules = Some(folder))))

  private def warnings(work: Opening#Work, a: Side, b: Side): Vector[String] =
    val (ofA, ofB) = (decider(work, a).notes.map(_.text), decider(work, b).notes.map(_.text))
    // What both name and the run lacks makes no difference.
    val gone = ofA.diff(ofB).map(a.typed -> _) ++ ofB.diff(ofA).map(b.typed -> _)
    gone.map((typed, text) => s"warning: $typed: $text in the run") ++ Vector(a, b).flatMap {
      case Side.OfRule(typed, rule) =>
        val forbidden = work.book.refusals(Entry.OfRule(rule)).map(_.message)
        val lacking = Lacking.rules(work.statements, Vector(rule)).map(_.text)
        val topic = Option.when(rule.usesTopic) {
          "it asks for the topic, and its links are those without one"
        }
        (forbidden ++ lacking ++ topic).map(text => s"warning: $typed: $text")
      case Side.OfBook(typed, book) =>
        Lacking.rules(work.statements, book.rules).map(note => s"warning: $typed: ${note.text}")
    }

private[cli] object Diff:

  /** The word for the rulebook as it is. */
  val Now: String = "now"

/** What `diff` prints, its answer first.
  *
  * @param seed
  *   what the links to show are drawn by, when there are more than are listed
  */
private[cli] final class DiffText(names: Names, seed: String):

  def rules(of: RuleDifference, most: Int)(now: LinkId => Decided): Vector[String] =
    val both = Words.number(of.both)
    if of.onlyA.isEmpty && of.onlyB.isEmpty then
      Vector(s"A and B select the same links: ${Words.counted(of.both, "link")}")
    else
      def only(links: Vector[LinkId]) =
        if links.isEmpty then "no link" else Words.counted(links.size, "link")
      def told(link: LinkId) = s"${names.link(link)}: now ${DecidedText(now(link))}"
      val answer = s"A selects ${only(of.onlyA)} that B does not, and B selects " +
        s"${only(of.onlyB)} that A does not; both select $both"
      (answer +: listed("only in A", of.onlyA, most)(told)) ++
        listed("only in B", of.onlyB, most)(told)

  def books(of: BookDifference, most: Int): Vector[String] =
    val (wiki, single) = of.changed.partition(_.topic.isEmpty)
    val parts = Vector(State.Followed -> "followed", State.Stopped -> "stopped").flatMap {
      (state, word) =>
        val inA = wiki.filter(of => of.before.state == state)
        val inB = wiki.filter(of => of.after.state == state)
        listed(s"$word in A and not in B", inA, most)(told) ++
          listed(s"$word in B and not in A", inB, most)(told)
    }
    val ofSingle = listed("for a single subject", single, most) { of =>
      s"${of.topic.fold("")(topic => s"${names.title(topic)}: ")}${told(of)}"
    }
    (answer(of, wiki.size, single.size) +: parts) ++ ofSingle ++ lists(of) ++
      lines("only in A", of.onlyBefore) ++ lines("only in B", of.onlyAfter)

  /** The first line: whether the links, the lists and the lines differ. */
  private def answer(of: BookDifference, wiki: Int, single: Int): String =
    val links =
      if wiki + single == 0 then "every link alike"
      else
        val count = if wiki == 0 then "no link" else Words.counted(wiki, "link")
        val more =
          if single == 0 then "" else s", and ${Words.counted(single, "link")} for a single subject"
        s"$count otherwise$more"
    val lists = Option.when(of.lists.nonEmpty) {
      if of.lists.size == 1 then "the list of 1 subject differs"
      else s"the lists of ${Words.counted(of.lists.size, "subject")} differ"
    }
    def lines(count: Int) = s"${Words.counted(count, "line")} ${if count == 1 then "is" else "are"}"
    val written = (of.onlyBefore.size, of.onlyAfter.size) match
      case (0, 0) => None
      case (a, 0) => Some(s"${lines(a)} only in A")
      case (0, b) => Some(s"${lines(b)} only in B")
      case (a, b) => Some(s"${lines(a)} only in A, and ${Words.number(b)} only in B")
    val rest = lists ++ written
    if wiki + single == 0 && rest.isEmpty then
      "A and B say the same: every link, every list and every line"
    else (s"A and B decide $links" +: rest.toVector).mkString("; ")

  /** What comes and goes in the lists from A to B. */
  def lists(of: BookDifference): Vector[String] =
    if of.lists.isEmpty then Vector("", "no list changes from A to B")
    else Vector("", "the lists from A to B:") ++ ListsText(names, of.lists)

  /** The links behind the way from A to B. */
  def behind(of: BookDifference): Vector[String] =
    if of.lists.isEmpty then Vector.empty
    else if of.changed.isEmpty then
      Vector("", "no link is behind it: lines of the topics' files are")
    else
      Vector("", "the links behind what comes and goes from A to B, all subjects together:") ++
        BlameText.moves(names, of.blame)

  /** The lines and rules of one side, all of them. */
  private def lines(head: String, all: Vector[String]): Vector[String] =
    if all.isEmpty then Vector.empty
    else
      Vector("", s"$head, ${Words.counted(all.size, "line")}:") ++
        all.map(line => s"  ${Shown.line(line)}")

  private def told(of: ChangedLink): String =
    s"${names.link(of.link)}: ${DecidedText(of.before)} in A, ${DecidedText(of.after)} in B"

  private def listed[A](head: String, all: Vector[A], most: Int)(
      told: A => String
  ): Vector[String] =
    if all.isEmpty then Vector.empty
    else
      val count = Words.counted(all.size, "link")
      val title =
        if all.sizeIs <= most then s"$head, $count:"
        else s"$head, ${most.toString} of $count, drawn at random and the same each time:"
      val shown = if all.sizeIs <= most then all else Drawn(all, seed, most)
      Vector("", title) ++ shown.map(one => s"  ${told(one)}")
