package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import ua.org.wikimedia.mediawiki4s.bots.Shown
import ua.org.wikimedia.mediawiki4s.bots.topics.book.Entry
import ua.org.wikimedia.mediawiki4s.bots.topics.cycle.{Tested, VerdictLog}
import ua.org.wikimedia.mediawiki4s.bots.topics.measure.{Measured, TrialNumbers, Verdict}
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns, TextTable}

/** What the table of several entries says of one.
  *
  * @param verdict
  *   the verdict in a word or two
  * @param by
  *   the measure that it rests on, or why there is none
  * @param come
  *   how many certain articles come with the entry, those of all the subjects together
  * @param go
  *   how many go
  * @param first
  *   the link that moves the most
  * @param notes
  *   what stands beside the verdict
  */
private[cli] final case class TriedRow(
    entry: String,
    verdict: String,
    by: String,
    numbers: Option[TrialNumbers],
    come: Option[Int],
    go: Option[Int],
    first: Option[String],
    notes: Vector[String]
)

private[cli] object TriedRow:

  /** The row of an entry that was tried; `unknown` is why nothing is known of it. */
  def of(names: Names, tested: Tested, unknown: Option[String]): TriedRow =
    val verdict = tested.trial.verdict
    val silent = unknown.filter(_ => word(verdict) != Refused)
    TriedRow(
      VerdictLog.named(tested.entry),
      silent.fold(word(verdict))(_ => NoVerdict),
      silent.getOrElse(verdict.reason),
      Some(tested.trial.numbers),
      Some(tested.topics.map(_.certain.gained).sum),
      Some(tested.topics.map(_.certain.lost).sum),
      tested.leading.headOption.map { led =>
        val sign = if led.opened then "+" else "-"
        s"${names.link(led.cause.link)} $sign${Words.number(led.cause.articles)}"
      },
      unknown.toVector ++ TestText.warning(tested)
    )

  /** An entry of which no trial is made. */
  def untried(entry: Entry, verdict: String, why: String): TriedRow =
    TriedRow(VerdictLog.named(entry), verdict, why, None, None, None, None, Vector.empty)

  private val Refused = "refused"
  private val NoVerdict = "no verdict"

  private def word(verdict: Verdict): String = verdict match
    case Verdict.Accept(_, _, _)                 => "accepted"
    case Verdict.Refuse(_, _)                    => Refused
    case Verdict.Reject(_, _, _)                 => "rejected"
    case Verdict.LeaveOut(_, _, _)               => "left out"
    case Verdict.Unjudged(_) | Verdict.ToDiscuss => NoVerdict

/** What `test` prints of several entries. */
private[cli] object TrialsText:

  /** The table, and below it the `notes` of the entries that have some. */
  def apply(rows: Vector[TriedRow], notes: Vector[(String, Vector[String])]): Vector[String] =
    val some = notes.filter((_, told) => told.nonEmpty)
    val below =
      if some.isEmpty then Vector.empty
      else
        Vector("", "notes:") ++ some.flatMap { (entry, told) =>
          told.map(note => s"  ${Shown.line(entry)}: ${Shown.line(note)}")
        }
    head(rows.size) ++ table(rows) ++ below

  /** The longest reason that a line has whole: a refusal names every loop and pair. */
  private val MostOfReason = 90

  private def cut(reason: String): String =
    val points = reason.codePointCount(0, reason.length)
    if points <= MostOfReason then reason
    else s"${reason.take(reason.offsetByCodePoints(0, MostOfReason - 1))}…"

  private def head(count: Int): Vector[String] =
    val each = if count == 1 then "1 entry" else s"${Words.number(count)} entries"
    Vector(
      s"$each, each tried alone against today's rulebook: one that is in it by taking it out. " +
        "After an accept or a reject try the rest again, for their numbers are others then.",
      "right, found and score are the general topics' with the entry, and what it changes; come and " +
        "go are certain articles, all subjects together. The link is the one that moves the most: " +
        "of the certain lists for an entry that follows, of those with the undecided for one that " +
        "stops. A long reason is cut: for all of it, test the one entry.",
      ""
    )

  private def table(rows: Vector[TriedRow]): Vector[String] =
    def right(header: String)(of: TriedRow => Option[String]): Column[TriedRow] =
      Column.cell(header, Align.Right)(row => Cell.Text(of(row).getOrElse("")))
    def measured(header: String)(of: TrialNumbers => Option[Measured]): Column[TriedRow] =
      right(header)(_.numbers.flatMap(of).map(_.text))
    def signed(sign: String)(count: Int): String =
      if count == 0 then "0" else s"$sign${Words.number(count)}"
    TextTable(None)
      .text(
        Columns[TriedRow](
          Column.text("entry")(row => Shown.line(row.entry)),
          Column.text("verdict")(_.verdict),
          Column.text("by")(row => cut(Shown.line(row.by))),
          measured("right")(_.right),
          measured("found")(_.found),
          measured("score")(_.score),
          right("come")(_.come.map(signed("+"))),
          right("go")(_.go.map(signed("-"))),
          Column.text("first link behind it")(_.first.getOrElse(""))
        ),
        rows
      )
      .linesIterator
      .toVector
