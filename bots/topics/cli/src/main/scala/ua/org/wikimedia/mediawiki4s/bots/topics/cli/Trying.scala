package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.nio.file.{Files, Path}
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.topics.Lacking
import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, MarksText, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.*
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.Verdict
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** An entry that `accept` does not take. The answer has been given; this ends the command. */
private[cli] final case class NotAccepted() extends RuntimeException("nothing is written")

/** Why `accept` does not take an entry. */
private[cli] object Barred:

  /** What bars an entry of the verdict `verdict`, for which a person gives `reason` or none. */
  def by(verdict: Verdict, reason: Option[String]): Option[String] = verdict match
    case refused: Verdict.Refuse => Some(s"the numbers refuse it: ${refused.reason}")
    case rejected: Verdict.Reject if reason.isEmpty =>
      Some(
        s"the numbers reject it: ${rejected.reason}. To accept it all the same, say why with " +
          "--reason"
      )
    case _ => None

/** The commands that try an entry of the rulebook, and that accept or reject it. */
private[cli] final class Trying(
    today: () => LocalDate,
    stdout: String => Unit,
    tell: String => Unit
):

  import Trying.{Asked, ToRead}

  /** Tries the entry that `typed` names, and writes nothing. */
  def test(work: Opening#Work, folder: Path, typed: String): Unit =
    val log = logOf(folder)
    val asked = read(work, typed)
    present(work, asked.entry)
    val earlier = VerdictLog.rejection(log.lines, asked.entry).toVector.map(TestText.before)
    val forbidden = work.book.refusals(asked.entry)
    if forbidden.nonEmpty then
      answer(earlier ++ Vector(s"would be refused: ${forbids(forbidden)}", named(asked.entry)))
    else
      val tested = tried(work, asked.entry)
      answer(
        (earlier :+ TestText.would(tested.trial.verdict)) ++ TestText.warning(
          tested.trial.verdict
        ) ++
          about(asked) ++ TestText(Names(work.graph), tested)
      )
    after(work, asked.entry)

  /** Writes the entry into the rulebook and a line into its log, unless the numbers or the
    * rulebook's own lines are against it.
    */
  def accept(work: Opening#Work, folder: Path, typed: String, reason: Option[String]): Unit =
    val log = logOf(folder)
    val asked = read(work, typed)
    present(work, asked.entry)
    val forbidden = work.book.refusals(asked.entry)
    if forbidden.nonEmpty then
      refuse(work, asked, Vector(s"not accepted: ${forbids(forbidden)}", named(asked.entry)))
    else
      val tested = tried(work, asked.entry)
      val verdict = tested.trial.verdict
      val text = TestText(Names(work.graph), tested)
      Barred.by(verdict, reason) match
        case Some(why) =>
          refuse(work, asked, (s"not accepted: $why" +: about(asked)) ++ text)
        case None =>
          val line = lineOf(work, tested, Ruling.Accepted, reason.getOrElse("as the numbers say"))
          val change = Option.when(!asked.held)(added(folder, work.book, asked.entry))
          write(work, folder, change.toVector :+ log.added(line))
          val file = Rulebook.fileOf(asked.entry)
          val written =
            if asked.held then
              s"it was in $file already: only a line in ${VerdictLog.Name} is written"
            else s"written: $file, and a line in ${VerdictLog.Name}"
          val took = TestText.accepted(verdict, reason) +: TestText.warning(verdict)
          answer((took :+ written) ++ about(asked.copy(held = false)) ++ text)
          after(work, asked.entry)

  /** Takes the entry out of the rulebook, when it is there, and writes a line into its log. */
  def reject(work: Opening#Work, folder: Path, typed: String, reason: String): Unit =
    val log = logOf(folder)
    val asked = read(work, typed)
    val tested = tried(work, asked.entry)
    val line = lineOf(work, tested, Ruling.Rejected, reason)
    val change = Option.when(asked.held)(removed(folder, work.book, asked.entry))
    write(work, folder, change.toVector :+ log.added(line))
    val written =
      if asked.held then
        s"taken out of ${Rulebook.fileOf(asked.entry)}, and a line in ${VerdictLog.Name} is written"
      else s"it was not in the rulebook: only a line in ${VerdictLog.Name} is written"
    val verdict = tested.trial.verdict
    answer(
      Vector(s"rejected: $reason", written, s"the numbers: ${TestText.would(verdict)}") ++
        TestText.warning(verdict) ++ about(asked.copy(held = false)) ++
        TestText(Names(work.graph), tested)
    )
    after(work, asked.entry)

  private def refuse(work: Opening#Work, asked: Asked, lines: Vector[String]): Unit =
    answer(lines)
    after(work, asked.entry)
    throw NotAccepted()

  private def answer(lines: Vector[String]): Unit = stdout(lines.mkString("", "\n", "\n"))

  /** What is told after the answer. */
  private def after(work: Opening#Work, entry: Entry): Unit =
    work.warn()
    val lacking = entry match
      case Entry.OfRule(rule) => Lacking.rules(work.statements, Vector(rule))
      case Entry.OfMark(_)    => Vector.empty
    lacking.foreach(note => tell(s"warning: ${note.text}"))
    work.judgeNotes.foreach(tell)

  private def tried(work: Opening#Work, entry: Entry): Tested =
    Tested.of(work.decider, entry, work.judges, work.graph.date, ToRead)

  private def forbids(errors: Vector[ReadError]): String =
    s"the rulebook's own lines forbid it: ${errors.map(_.message).mkString("; ")}"

  private def named(entry: Entry): String = Words.line("entry", VerdictLog.named(entry))

  /** What the entry is, and that the rulebook has it, or has another of its name. */
  private def about(asked: Asked): Vector[String] =
    val file = Rulebook.fileOf(asked.entry)
    val there = asked.entry match
      case Entry.OfRule(_) if asked.held    => Some(s"it is in the rulebook already, in $file")
      case Entry.OfMark(mark) if asked.held =>
        Some(s"it is in $file already, with the reason: ${mark.reason}")
      case _ if asked.replaces =>
        Some(
          s"$file has another text now: the numbers are of the rulebook without it and with this " +
            "one; to compare the two, use diff"
        )
      case _ => None
    named(asked.entry) +: there.toVector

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
    val replaces = entry match
      case Entry.OfRule(rule) => own.isEmpty && work.book.rules.exists(_.name == rule.name)
      case Entry.OfMark(_)    => false
    Asked(own.getOrElse(entry), own.isDefined, replaces)

  /** Refuses an entry that names what the run lacks. */
  private def present(work: Opening#Work, entry: Entry): Unit =
    val missing = work.decider.withEntry(entry).notes.map(_.message)
    val known = work.decider.without(entry).notes.map(_.message)
    val own = missing.diff(known)
    if own.nonEmpty then throw UsageError(s"${own.mkString("; ")} in the run")

  // Writing

  private final case class Log(file: Path, text: String, lines: Vector[LogLine]):
    def added(line: LogLine): Change = Change(file, Some(VerdictLog.added(text, line)))

  private def logOf(folder: Path): Log =
    val file = folder.resolve(VerdictLog.Name)
    val text = if Files.exists(file) then Files.readString(file) else ""
    Log(file, text, VerdictLog.read(text).fold(e => throw BookErrors(Vector(e)), identity))

  private def lineOf(
      work: Opening#Work,
      tested: Tested,
      ruling: Ruling,
      reason: String
  ): LogLine =
    LogLine(
      date = today(),
      run = work.graph.date,
      rulebook = work.book.version,
      ruling = ruling,
      entry = VerdictLog.named(tested.entry),
      sha256 = VerdictLog.sha256(tested.entry),
      numbers = LogNumbers.of(tested.trial.before, tested.trial.after),
      reason = TestText.logged(Names(work.graph), tested, reason)
    )

  private def added(folder: Path, book: Rulebook, entry: Entry): Change = entry match
    case Entry.OfRule(rule) => Change(folder.resolve(Rulebook.fileOf(entry)), Some(rule.text))
    case Entry.OfMark(mark) => marks(folder, entry)(MarksText.withMark(_, mark, book.wiki))

  private def removed(folder: Path, book: Rulebook, entry: Entry): Change = entry match
    case Entry.OfRule(_)    => Change(folder.resolve(Rulebook.fileOf(entry)), None)
    case Entry.OfMark(mark) => marks(folder, entry)(MarksText.without(_, mark, book.wiki))

  private def marks(folder: Path, entry: Entry)(changed: String => String): Change =
    val file = folder.resolve(Rulebook.fileOf(entry))
    Change(file, Some(changed(if Files.exists(file) then Files.readString(file) else "")))

  /** Writes all of `changes` or none, and none when the rulebook could not be read after them, or
    * was changed by somebody while the entry was tried.
    */
  private def write(work: Opening#Work, folder: Path, changes: Vector[Change]): Unit =
    if !Rulebook.read(folder).exists(_.version == work.book.version) then
      throw UsageError("the rulebook was changed meanwhile, and nothing is written: try again")
    Outputs.together(changes) {
      Rulebook.read(folder).left.foreach(errors => throw BookErrors(errors.toList.toVector))
    }

private[cli] object Trying:

  /** How many links are shown for a person to read. */
  private val ToRead = 20

  /** An entry as a command takes it.
    *
    * @param held
    *   whether the rulebook has it
    * @param replaces
    *   whether the rulebook has a rule of its name with another text
    */
  private final case class Asked(entry: Entry, held: Boolean, replaces: Boolean)
