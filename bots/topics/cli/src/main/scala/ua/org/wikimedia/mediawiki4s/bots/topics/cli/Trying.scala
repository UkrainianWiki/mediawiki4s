package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.io.IOException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, MarksText, Note, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.decide.Lacking
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Verdict
import ua.org.wikimedia.mediawiki4s.bots.topics.prepare.Kept
import ua.org.wikimedia.mediawiki4s.bots.topics.rule.Rule
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** An entry that `accept` does not take. The answer has been given; this ends the command. */
private[cli] final case class NotAccepted() extends RuntimeException("nothing is written")

/** Why `accept` does not take an entry. */
private[cli] object Barred:

  private val All = "To accept it all the same, say why with --reason"

  /** What bars an entry of the verdict `verdict`, which takes the place of `replaced`, and for
    * which a person gives `reason` or none. Of the articles that come or go with it `unjudged` are
    * behind links to discuss, so the verdict does not speak of them. With `unknown`, why nothing is
    * known of the entry, the numbers are not asked, but for a refusal.
    */
  def by(
      verdict: Verdict,
      unknown: Option[String],
      unjudged: Int,
      replaced: Option[String],
      reason: Option[String]
  ): Option[String] =
    val against = verdict match
      case Verdict.Refuse(why, _)      => Some(s"the numbers refuse it: $why")
      case _ if unknown.isDefined      => unknown
      case Verdict.Reject(why, _, _)   => Some(s"the numbers reject it: $why")
      case Verdict.LeaveOut(why, _, _) => Some(s"the numbers would leave it out: $why")
      case _                           => None
    verdict match
      case Verdict.Refuse(_, _) =>
        val rest = reason.fold("")(_ => ". No reason changes that, and yours is not taken")
        against.map(_ + rest)
      case _ =>
        val old = replaced.map(text => s"it replaces $text")
        val silent = Option.when(unjudged > 0) {
          s"${Words.number(unjudged)} of the articles that come or go are behind links to discuss, " +
            "so the numbers do not judge them"
        }
        val both = (against ++ silent ++ old).mkString("; and ")
        Option.when(both.nonEmpty && reason.isEmpty)(s"$both. $All")

/** The commands that try an entry of the rulebook, and that accept or reject it. */
private[cli] final class Trying(
    today: () => LocalDate,
    stdout: String => Unit,
    tell: String => Unit
):

  import Trying.*

  /** Tries the entry that `typed` names, and writes nothing. */
  def test(work: Opening#Work, folder: Path, typed: String): Unit =
    val lines = logged(folder)
    val asked = read(work, typed)
    present(work, asked.entry)
    unfetched(work, Vector(asked.entry))
    val earlier = VerdictLog.rejection(lines, asked.entry).toVector.map(TestText.before)
    val forbidden = work.book.refusals(asked.entry)
    if forbidden.nonEmpty then
      answer(earlier ++ Vector(s"would be refused: ${forbids(forbidden)}", named(asked.entry)))
    else
      val tested = tried(work, asked.entry)
      val verdict = tested.trial.verdict
      answer(
        (earlier :+ TestText.would(verdict, unknown(work, asked.entry))) ++ TestText.warning(
          tested
        ) ++ about(asked) ++
          TestText(Names(work.graph), tested)
      )
    after(work)

  /** Tries each of the entries that `typed` names on the rulebook as it is, and writes nothing. */
  def testEach(work: Opening#Work, folder: Path, typed: Vector[String]): Unit =
    val asked = typed.map(read(work, _))
    asked.foreach(of => present(work, of.entry))
    // Two texts of one rule have one name in the rulebook, so the files tell them apart.
    val names = typed.zip(asked).map { (text, of) =>
      val name = VerdictLog.named(of.entry)
      val alike = asked.map(_.entry).filter(VerdictLog.named(_) == name).distinct
      if alike.size == 1 then name else text
    }
    table(work, folder, names.zip(asked))

  /** The same of every entry of the rulebook, in its order: its rules, then its marks. */
  def testAll(work: Opening#Work, folder: Path): Unit =
    val book = work.book
    val entries = book.rules.map(Entry.OfRule(_)) ++ book.marks.map(Entry.OfMark(_))
    table(work, folder, entries.map(of => VerdictLog.named(of) -> Asked(of, true, None, None)))

  /** The table of the entries asked for, each under the name beside it. */
  private def table(work: Opening#Work, folder: Path, typed: Vector[(String, Asked)]): Unit =
    val asked = typed.map((_, of) => of)
    val lines = logged(folder)
    unfetched(work, asked.map(_.entry).distinct)
    val barred = asked.map(of => of -> untried(work, of.entry))
    val trials = Trials(work.decider, work.judges, work.graph.date, ToRead)
    val names = Names(work.graph)
    // An entry that is typed twice is tried once.
    val open = barred.collect { case (of, None) => of.entry }.distinct
    val rowOf = (of: Tested) => TriedRow.of(names, of, unknown(work, of.entry))
    val tried = open.zip(trials.all(open)(rowOf)).toMap
    val rows = typed.zip(barred).map { case ((name, _), (of, why)) =>
      why.getOrElse(tried(of.entry)).copy(entry = name)
    }
    val notes = asked.zip(rows).map { (of, row) =>
      val earlier = VerdictLog.rejection(lines, of.entry).map(TestText.before)
      val replaced = of.replaced.map(old => s"replaces: ${TestText.old(old)}")
      row.entry -> (earlier.toVector ++ replaced ++ compared(of) ++ unused(of) ++ row.notes)
    }
    answer(TrialsText(rows, notes.distinct))
    after(work)

  /** The row of an entry that no trial is made of, `None` for one to try. */
  private def untried(work: Opening#Work, entry: Entry): Option[TriedRow] =
    val gone = missing(work, entry)
    val forbidden = work.book.refusals(entry)
    if gone.nonEmpty then
      Some(TriedRow.untried(entry, "not tried", s"${gone.mkString("; ")} in the run"))
    else Option.when(forbidden.nonEmpty)(TriedRow.untried(entry, "refused", forbids(forbidden)))

  /** The lines of the log, none when it cannot be read, which is told. */
  private def logged(folder: Path): Vector[LogLine] = logOf(folder) match
    case Right(log)   => log.lines
    case Left(unread) =>
      tell(
        s"warning: ${VerdictLog.Name} cannot be read, so whether the entry was rejected before " +
          s"is not known: ${unread.why}"
      )
      Vector.empty

  /** Writes the entry into the rulebook and a line into its log, unless the numbers or the
    * rulebook's own lines are against it.
    */
  def accept(work: Opening#Work, folder: Path, typed: String, reason: Option[String]): Unit =
    val log = needed(folder)
    val asked = read(work, typed)
    present(work, asked.entry)
    unfetched(work, Vector(asked.entry))
    val forbidden = work.book.refusals(asked.entry)
    if forbidden.nonEmpty then
      refuse(work, Vector(s"not accepted: ${forbids(forbidden)}", named(asked.entry)))
    else
      val tested = tried(work, asked.entry)
      val verdict = tested.trial.verdict
      val text = TestText(Names(work.graph), tested)
      val old = asked.replaced.map(TestText.old)
      val silent = unknown(work, asked.entry)
      Barred.by(verdict, silent, tested.trial.unjudged, old, reason) match
        case Some(why) =>
          refuse(work, (s"not accepted: $why" +: about(asked)) ++ text)
        case None =>
          val replaced = old.map(entry => s"replaced: $entry")
          val said = reason.getOrElse(unsaid(verdict, asked.entry))
          val date = today()
          val line = lineOf(work, asked, tested, Ruling.Accepted, date)(said, _)
          val file = Rulebook.fileOf(asked.entry)
          val plan = write(work, folder, log, asked.entry) {
            val kept = replacedText(folder, asked, date)
            val change = Option.when(!asked.held)(added(folder, work.book, asked.entry))
            Planned(
              kept.map(_.change).toVector ++ change,
              line(
                replaced.map(text => text + kept.fold("")(of => s"; it is now ${of.path}")).toVector
              ),
              kept.map(of => s"the text that was there is now ${of.path}, which no command reads")
            )
          }
          val written =
            if asked.held then
              s"it was in $file already: only a line in ${VerdictLog.Name} is written"
            else
              s"written: $file, and a line in ${VerdictLog.Name}" +
                plan.told.fold("")(told => s"; $told")
          val took = TestText.accepted(verdict, silent, reason) +: TestText.warning(tested)
          answer(
            (took :+ written) ++ replaced ++ compared(asked) ++
              (named(asked.entry) +: unused(asked).toVector) ++ text
          )
          after(work)

  /** Takes the entry out of the rulebook, when it is there, and writes a line into its log. A
    * rule's file is kept in a folder that no command reads. An entry that an `except` line names is
    * refused before anything is written: a command killed on the way would leave a rulebook that
    * cannot be read.
    */
  def reject(work: Opening#Work, folder: Path, typed: String, reason: String): Unit =
    val log = needed(folder)
    val asked = read(work, typed)
    val excepting = if asked.held then work.book.excepting(asked.entry) else Vector.empty
    if excepting.nonEmpty then
      throw NotWritten("an except line names the entry; take that line out first", excepting)
    unfetched(work, Vector(asked.entry))
    val tested = tried(work, asked.entry)
    val date = today()
    val line = lineOf(work, asked, tested, Ruling.Rejected, date)(reason, _)
    val plan = write(work, folder, log, asked.entry) {
      if !asked.held then Planned(Vector.empty, line(Vector.empty), None)
      else
        asked.entry match
          case Entry.OfRule(rule) =>
            val kept = free(folder, rule.name, date)
            Planned(
              moved(folder, rule, kept),
              line(Vector(s"taken out: it is now $kept")),
              Some(
                s"taken out: ${Rulebook.fileOf(asked.entry)} is now $kept, which no command reads"
              )
            )
          case Entry.OfMark(mark) =>
            val change = marks(folder, asked.entry)(MarksText.without(_, mark, work.book.wiki))
            Planned(
              Vector(change),
              line(Vector(s"taken out: ${TestText.old(asked.entry)}")),
              Some(s"taken out of ${Rulebook.fileOf(asked.entry)}")
            )
    }
    val written = plan.told.fold(
      s"it was not in the rulebook: only a line in ${VerdictLog.Name} is written"
    )(told => s"$told, and a line in ${VerdictLog.Name} is written")
    val had = asked.entry match
      case Entry.OfMark(mark) if asked.held => Some(s"it had the reason: ${mark.reason}")
      case _ => asked.replaced.map(old => s"what is there stays: ${TestText.old(old)}")
    val numbers = lacked(work, asked.entry) match
      case Some(why) => Vector(why, named(asked.entry))
      case None      =>
        val would = TestText.would(tested.trial.verdict, unknown(work, asked.entry))
        (s"the numbers: $would" +: TestText.warning(tested)) ++
          compared(asked) ++ (named(asked.entry) +: TestText(Names(work.graph), tested))
    answer(Vector(s"rejected: $reason", written) ++ had ++ numbers)
    after(work)

  private def refuse(work: Opening#Work, lines: Vector[String]): Unit =
    answer(lines)
    after(work)
    throw NotAccepted()

  private def answer(lines: Vector[String]): Unit = stdout(lines.mkString("", "\n", "\n"))

  /** What is told after the answer. */
  private def after(work: Opening#Work): Unit =
    work.warn()
    work.judgeNotes.foreach(tell)

  /** Tells, before anything is tried or written, which statements the `entries` ask for that are
    * not fetched.
    */
  private def unfetched(work: Opening#Work, entries: Vector[Entry]): Unit =
    lacking(work, entries).foreach(note => tell(s"warning: ${note.text}"))

  private def lacking(work: Opening#Work, entries: Vector[Entry]): Vector[Note] =
    Lacking.rules(work.statements, entries.collect { case Entry.OfRule(rule) => rule })

  /** Why nothing is known of an entry, when not all that it asks for is fetched. */
  private def unknown(work: Opening#Work, entry: Entry): Option[String] =
    val notes = lacking(work, Vector(entry)).map(_.message)
    Option.when(notes.nonEmpty) {
      "nothing is known of it, as not all the statements that it asks for are fetched " +
        s"(${notes.mkString("; ")}); the numbers and links are without them"
    }

  private def tried(work: Opening#Work, entry: Entry): Tested =
    Tested.of(work.decider, entry, work.judges, work.graph.date, ToRead)

  private def forbids(errors: Vector[ReadError]): String =
    s"the rulebook's own lines forbid it: ${errors.map(_.message).distinct.mkString("; ")}"

  private def named(entry: Entry): String = Words.line("entry", VerdictLog.named(entry))

  /** What the entry is, and what the rulebook has of it before anything is written. */
  private def about(asked: Asked): Vector[String] =
    val file = Rulebook.fileOf(asked.entry)
    val there = asked.entry match
      case Entry.OfRule(_) if asked.held    => Some(s"it is in the rulebook already, in $file")
      case Entry.OfMark(mark) if asked.held =>
        Some(s"it is in $file already, with the reason: ${mark.reason}")
      case _ => asked.replaced.map(old => s"replaces: ${TestText.old(old)}")
    (named(asked.entry) +: there.toVector) ++ compared(asked) ++ unused(asked)

  /** That the numbers of a rule's text do not set it beside the one that the rulebook has. */
  private def compared(asked: Asked): Option[String] =
    neither(asked).map(text => s"$text; to compare the two, use diff")

  private def neither(asked: Asked): Option[String] = asked.entry match
    case Entry.OfRule(_) if asked.replaced.isDefined =>
      Some("the numbers are of the rulebook without either text and with this one")
    case _ => None

  /** That the words of a typed mark are not those that the rulebook's own keeps. */
  private def unused(asked: Asked): Option[String] = asked.entry match
    case Entry.OfMark(mark) =>
      asked.unused.map { typed =>
        s"the mark keeps its reason, ${mark.reason}; the one typed is not taken: $typed"
      }
    case Entry.OfRule(_) => None

  /** What the log has for a person's reason when none is given. */
  private def unsaid(verdict: Verdict, entry: Entry): String = (verdict, entry) match
    case (Verdict.Unjudged(_) | Verdict.ToDiscuss, Entry.OfMark(mark)) => mark.reason
    case _                                                             => "as the numbers say"

  // Reading the entry

  /** The entry that `typed` names: the rulebook's own, when it has one that says the same. */
  private def read(work: Opening#Work, typed: String): Asked =
    val entry =
      if typed.endsWith(EntryText.RuleEnding) then Entry.OfRule(EntryText.rule(Path.of(typed)))
      else
        Mark
          .read(EntryText.line(typed), work.book.wiki)
          .fold(
            error => throw UsageError(s"the entry cannot be read: ${error.message}"),
            Entry.OfMark(_)
          )
    val own = work.book.held(entry)
    val unused = (entry, own) match
      case (Entry.OfMark(typed), Some(Entry.OfMark(mark))) if typed.reason != mark.reason =>
        Some(typed.reason)
      case _ => None
    Asked(own.getOrElse(entry), own.isDefined, work.book.replaced(entry), unused)

  /** Refuses an entry that names what the run lacks. */
  private def present(work: Opening#Work, entry: Entry): Unit =
    val own = missing(work, entry)
    if own.nonEmpty then throw UsageError(s"${own.mkString("; ")} in the run")

  /** That no trial says anything of an entry that names what the run lacks. */
  private def lacked(work: Opening#Work, entry: Entry): Option[String] =
    val gone = missing(work, entry)
    Option.when(gone.nonEmpty)(s"not tried: ${gone.mkString("; ")} in the run")

  /** What the entry names and the run lacks. */
  private def missing(work: Opening#Work, entry: Entry): Vector[String] =
    val having = work.decider.withEntry(entry).notes.map(_.message)
    having.diff(work.decider.without(entry).notes.map(_.message))

  // Writing

  /** The rulebook's log, or why it cannot be read. */
  private def logOf(folder: Path): Either[Unread, Log] =
    val file = folder.resolve(VerdictLog.Name)
    try
      val was = Outputs.textOf(file)
      VerdictLog
        .read(was.getOrElse(""))
        .map(Log(file, was, _))
        .left
        .map(error => Unread(error.text, NotWritten("the log has errors", Vector(error))))
    catch
      case error: IOException =>
        val why = SafeError.describe(error)
        val message = s"nothing is written: ${VerdictLog.Name} could not be read ($why)"
        Left(Unread(why, Undone(message, s"${VerdictLog.Name} could not be read ($why)", error)))

  /** The log for a command that writes to it. */
  private def needed(folder: Path): Log = logOf(folder).fold(unread => throw unread.error, identity)

  private def lineOf(
      work: Opening#Work,
      asked: Asked,
      tested: Tested,
      ruling: Ruling,
      date: LocalDate
  )(
      reason: String,
      besides: Vector[String]
  ): LogLine =
    val said = reason +: besides
    LogLine(
      date = date,
      run = work.graph.date,
      rulebook = work.book.version,
      ruling = ruling,
      entry = VerdictLog.named(tested.entry),
      sha256 = VerdictLog.sha256(tested.entry),
      numbers = LogNumbers.of(tested.trial),
      reason = lacked(work, asked.entry) match
        case Some(why) => (said :+ why).mkString(TestText.Between)
        case None      =>
          val besides = said ++ neither(asked)
          TestText.logged(Names(work.graph), tested, unknown(work, asked.entry), besides)
    )

  private def added(folder: Path, book: Rulebook, entry: Entry): Change = entry match
    case Entry.OfRule(rule) =>
      val file = ruleFile(folder, rule)
      Change(file, Outputs.textOf(file), Some(rule.text))
    case Entry.OfMark(mark) => marks(folder, entry)(MarksText.withMark(_, mark, book.wiki))

  /** The file of `rule`, refused when it is a link: what that leads to may be another rule. */
  private def ruleFile(folder: Path, rule: Rule): Path =
    val name = Rulebook.fileOf(Entry.OfRule(rule))
    val file = folder.resolve(name)
    if Files.isSymbolicLink(file) then
      val why = s"$name is a link, and the file that it leads to would be changed; put a file in " +
        "its place first"
      throw NotWritten(why, Vector.empty)
    file

  private def marks(folder: Path, entry: Entry)(changed: String => String): Change =
    val file = folder.resolve(Rulebook.fileOf(entry))
    val was = Outputs.textOf(file)
    Change(file, was, Some(changed(was.getOrElse(""))))

  /** The rule's file moved to `kept`, first there and then gone from its place. */
  private def moved(folder: Path, rule: Rule, kept: String): Vector[Change] =
    val file = ruleFile(folder, rule)
    val was = Outputs.textOf(file)
    Vector(Change(folder.resolve(kept), None, was), Change(file, was, None))

  /** The text of the rule's file that the rule asked for replaces, to be kept as a rejected one. */
  private def replacedText(folder: Path, asked: Asked, date: LocalDate): Option[KeptText] =
    (asked.entry, asked.replaced) match
      case (Entry.OfRule(rule), Some(_)) =>
        val path = free(folder, rule.name, date)
        val was = Outputs.textOf(folder.resolve(Rulebook.fileOf(asked.entry)))
        Some(KeptText(path, Change(folder.resolve(path), None, was)))
      case _ => None

  /** Where a text of the rule named `name` that leaves the rulebook is kept: under its name, with
    * the day when that is there already, and with a number when this is too.
    */
  private def free(folder: Path, name: String, date: LocalDate): String =
    val dated = s"$name-${Kept.stamp(date)}"
    val names = Iterator(name, dated) ++ Iterator.from(Second).map(at => s"$dated-${at.toString}")
    names
      .map(Rulebook.rejectedFile)
      .dropWhile(path => !Files.notExists(folder.resolve(path), NOFOLLOW_LINKS))
      .next()

  /** Writes all that `planned` gives or nothing, while no other command writes to the rulebook, and
    * nothing when the rulebook could not be read after it, or would not be the one of before with
    * the accepted `entry`, or without the rejected one. The line is added to the log as it is now,
    * `read` being the log as it was before the entry was tried. A rulebook that somebody changed
    * since then, or a log that has more than new lines, is left as it is.
    */
  private def write(work: Opening#Work, folder: Path, read: Log, entry: Entry)(
      planned: => Planned
  ): Planned =
    RulebookLock.holding(folder, Patience) {
      def changed(what: String) =
        throw NotWritten(s"$what was changed meanwhile; try again", Vector.empty)
      val log = needed(folder)
      if !log.text.startsWith(read.text) then changed(VerdictLog.Name)
      val plan = planned
      // After the files are read: what changes from here on differs from what the plan was made of.
      if !Rulebook.read(folder).exists(_.version == work.book.version) then changed("the rulebook")
      Outputs.together(plan.changes :+ log.added(plan.line)) {
        Rulebook.read(folder) match
          case Left(errors) =>
            val why = "the rulebook could not be read with this change"
            throw NotWritten(why, errors.toList.toVector)
          case Right(book) =>
            val expected =
              if plan.line.ruling == Ruling.Accepted then work.book.withEntry(entry)
              else if work.book.held(entry).isDefined then work.book.without(entry)
              else work.book
            if !book.says(expected) then
              val why = "the rulebook would differ by more than the entry, or not by it"
              throw NotWritten(why, Vector.empty)
      }
      plan
    }

private[cli] object Trying:

  /** How many links are shown for a person to read. */
  private val ToRead = 20

  /** The number of the second rule of one name that is rejected on one day. */
  private val Second = 2

  /** How long a command waits for another one that writes, which takes much less. */
  private val Patience = 30.seconds

  /** An entry as a command takes it.
    *
    * @param held
    *   whether the rulebook has it
    * @param replaced
    *   what the rulebook has in its place
    * @param unused
    *   the reason that was typed with a mark which the rulebook has with another reason
    */
  private final case class Asked(
      entry: Entry,
      held: Boolean,
      replaced: Option[Entry],
      unused: Option[String]
  )

  /** The log as it was read. */
  private final case class Log(file: Path, was: Option[String], lines: Vector[LogLine]):
    def text: String = was.getOrElse("")
    def added(line: LogLine): Change = Change(file, was, Some(VerdictLog.added(text, line)))

  /** Why a log cannot be read, and what ends a command that has to write to it. */
  private final case class Unread(why: String, error: RuntimeException)

  /** A text that is kept at `path` in the rulebook's folder, and the change that puts it there. */
  private final case class KeptText(path: String, change: Change)

  /** What a command writes besides the log, its line there, and what is told of the first. */
  private final case class Planned(
      changes: Vector[Change],
      line: LogLine,
      told: Option[String]
  )
