package ua.org.wikimedia.mediawiki4s.bots.topics.cycle

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.util.Locale

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{Entry, Mark, Rulebook}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Measured, Scores, Trial, TrialNumbers}
import ua.org.wikimedia.mediawiki4s.tables.*

/** What a person decided of an entry. */
enum Ruling(val word: String):
  case Accepted extends Ruling("accepted")
  case Rejected extends Ruling("rejected")

/** The numbers of a line of the log, each of the rulebook without the entry and with it, such as
  * `0.7120 to 0.7132`; empty where nothing is judged.
  *
  * @param right
  *   the mean over the general topics that have a judged certain article on both sides, as `test`
  *   prints it ([[measure.Trial.numbers]])
  * @param found
  *   the mean over the general topics that the judges judge, as `score` is
  * @param reach
  *   the share of the articles that followed links reach from the main subjects, from the root when
  *   the rulebook has none
  * @param overlap
  *   the share of all articles that are in the lists of two general topics or more, undecided ones
  *   too
  * @param settled
  *   the share of the links that are followed or stopped
  * @param leftOut
  *   how many judged articles are left out of `right`, `found` and `score` on both sides, being
  *   behind links to discuss ([[measure.Scores.leftOutJudged]]): lines with another number here are
  *   not to be compared
  */
final case class LogNumbers(
    right: String,
    found: String,
    score: String,
    reach: String,
    overlap: String,
    settled: String,
    leftOut: String
)

object LogNumbers:

  def of(trial: Trial): LogNumbers =
    import trial.{after, before}
    def told(of: Scores => Option[Double]): String =
      of(before).zip(of(after)).fold("")((was, is) => s"${number(was)} to ${number(is)}")
    def voted(of: TrialNumbers => Option[Measured]): String =
      of(trial.numbers).fold("")(by => s"${number(by.was)} to ${number(by.now)}")
    LogNumbers(
      right = voted(_.right),
      found = voted(_.found),
      score = voted(_.score),
      reach = told(scores => scores.reachCertain.subjects.orElse(Some(scores.reachCertain.root))),
      overlap = told(scores => Some(scores.overlapPossible.ofAll)),
      settled = told(scores => Some(scores.settled)),
      leftOut = after.leftOutJudged.toString
    )

  private def number(value: Double): String = String.format(Locale.ROOT, "%.4f", value)

/** A line of `log.tsv`: an entry that a person accepted or rejected.
  *
  * @param run
  *   the day of the dumps' run it was tried on
  * @param rulebook
  *   the version of the rulebook it was tried on
  * @param entry
  *   its name, [[VerdictLog.named]]
  * @param sha256
  *   of its text, [[VerdictLog.sha256]]
  * @param reason
  *   what the person said, the verdict of the numbers and the first links behind the change
  */
final case class LogLine(
    date: LocalDate,
    run: LocalDate,
    rulebook: String,
    ruling: Ruling,
    entry: String,
    sha256: String,
    numbers: LogNumbers,
    reason: String
)

/** The log of a rulebook, `log.tsv` in its folder: a header, then a line for every entry that was
  * accepted or rejected, the newest last. A line is added and none is changed. The rulebook's
  * reader does not read it.
  */
object VerdictLog:

  val Name: String = "log.tsv"

  private val Break = "\n"

  // What `linesIterator` or a reader of lines may take for a break, and what moves a terminal.
  private val Controls = "[\\p{Cntrl}\\x{85}\\x{2028}\\x{2029}]"

  private val columns: Columns[LogLine] = Columns(
    Column.text("date")(line => day(line.date)),
    Column.text("run")(line => day(line.run)),
    Column.text("rulebook")(_.rulebook),
    Column.text("verdict")(_.ruling.word),
    Column.text("entry")(line => plain(line.entry)),
    Column.text("sha256")(_.sha256),
    Column.text("right")(_.numbers.right),
    Column.text("found")(_.numbers.found),
    Column.text("score")(_.numbers.score),
    Column.text("reach")(_.numbers.reach),
    Column.text("overlap")(_.numbers.overlap),
    Column.text("settled")(_.numbers.settled),
    Column.text("left_out")(_.numbers.leftOut),
    Column.text("reason")(line => plain(line.reason))
  )

  private object Read:
    val date: Field[LocalDate] = dayOf("date")
    val run: Field[LocalDate] = dayOf("run")
    val rulebook: Field[String] = Field.text("rulebook")
    val ruling: Field[Ruling] = Field("verdict", true, readRuling, None)
    val entry: Field[String] = Field.text("entry")
    val sha256: Field[String] = Field.text("sha256")
    val reason: Field[String] = Field.text("reason")
    val numbers: Vector[Field[String]] =
      Vector("right", "found", "score", "reach", "overlap", "settled", "left_out").map(any)
    val all: Vector[Field[?]] =
      Vector(date, run, rulebook, ruling, entry, sha256, reason) ++ numbers

  /** How the log names an entry: a rule by its file in the rulebook, a mark by what it says, a
    * `share` with its ceiling and its pair in one order.
    */
  def named(entry: Entry): String = entry match
    case Entry.OfRule(_)    => Rulebook.fileOf(entry)
    case Entry.OfMark(mark) =>
      mark.ordered match
        case share: Mark.Share => s"${share.name} ${share.ceiling.text}"
        case other             => other.name

  /** SHA-256 of the entry's text: of a rule its whole file, of a mark its line without the reason,
    * so that other words for the same mark do not make it another, nor the order of a `share`'s
    * pair.
    */
  def sha256(entry: Entry): String =
    val text = entry match
      case Entry.OfRule(rule) => rule.text
      case Entry.OfMark(mark) => mark.ordered.claim
    val digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8))
    digest.map(byte => f"$byte%02x").mkString

  /** The log's text with `line` after all that is there; an empty one gets its header first. */
  def added(text: String, line: LogLine): String =
    val own = Tsv.text(columns, Vector(line))
    if text.isBlank then own
    else
      val ended = if text.endsWith(Break) then text else text + Break
      ended + own.linesWithSeparators.drop(1).mkString

  /** The lines of the log's text, or why one of them, or the header, cannot be read. */
  def read(text: String): Either[ReadError, Vector[LogLine]] =
    Tsv.records(text.linesIterator, Name, Read.all, ReadOptions.Default).flatMap { records =>
      records.map(line).foldLeft[Either[ReadError, Vector[LogLine]]](Right(Vector.empty)) {
        (held, line) => held.flatMap(lines => line.map(lines :+ _))
      }
    }

  /** The last line about `entry` with the very same text, when it was rejected then. */
  def rejection(lines: Vector[LogLine], entry: Entry): Option[LogLine] =
    val hash = sha256(entry)
    lines.findLast(_.sha256 == hash).filter(_.ruling == Ruling.Rejected)

  private def line(record: Record): Either[ReadError, LogLine] =
    for
      date <- record(Read.date)
      run <- record(Read.run)
      rulebook <- record(Read.rulebook)
      ruling <- record(Read.ruling)
      entry <- record(Read.entry)
      sha256 <- record(Read.sha256)
      numbers <- numbers(record)
      reason <- record(Read.reason)
    yield LogLine(date, run, rulebook, ruling, entry, sha256, numbers, reason)

  private def numbers(record: Record): Either[ReadError, LogNumbers] =
    def number(name: String) = record(any(name))
    for
      right <- number("right")
      found <- number("found")
      score <- number("score")
      reach <- number("reach")
      overlap <- number("overlap")
      settled <- number("settled")
      leftOut <- number("left_out")
    yield LogNumbers(right, found, score, reach, overlap, settled, leftOut)

  /** A column that must be there and whose cell may be empty. */
  private def any(header: String): Field[String] = Field(header, true, Right(_), None)

  private def dayOf(header: String): Field[LocalDate] =
    Field(
      header,
      true,
      cell =>
        Try(LocalDate.parse(cell, BASIC_ISO_DATE)).toOption
          .toRight(s"$cell is not a day, such as 20261201"),
      None
    )

  private def readRuling(cell: String): Either[String, Ruling] =
    Ruling.values
      .find(_.word == cell)
      .toRight(s"$cell is not ${Ruling.values.map(_.word).mkString(" or ")}")

  private def day(date: LocalDate): String = date.format(BASIC_ISO_DATE)

  /** `text` on one line. */
  private def plain(text: String): String = text.replaceAll(Controls, " ").trim
