package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.time.{LocalDate, YearMonth}

import scala.math.BigDecimal.RoundingMode

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.{
  ExpenseHeading,
  ExpenseHeadings,
  ExpenseNote,
  ExpenseProblem,
  ExpenseQuestion
}
import upickle.default.ReadWriter

import BudgetJson.given

/** What only a person can tell of a column, by the id of its `question`, with values of it as
  * `examples`, none where they are not to be shown. The answer goes into the [[ColumnsView]].
  */
final case class ExpenseQuestionView(question: String, heading: String, examples: Vector[String])
    derives ReadWriter

object ExpenseQuestionView:
  private val DayOrMonth = "day-or-month"
  private val TurnedDates = "turned-dates"
  private val Thousands = "thousands"
  private val Negative = "negative"

  val Questions: Vector[String] = Vector(DayOrMonth, TurnedDates, Thousands, Negative)

  private[ui] def of(question: ExpenseQuestion): ExpenseQuestionView =
    val (id, heading, examples) = question match
      case ExpenseQuestion.DayOrMonth(heading, example) => (DayOrMonth, heading, Vector(example))
      case ExpenseQuestion.TurnedDates(heading, date, text) =>
        (TurnedDates, heading, Vector(date, text))
      case ExpenseQuestion.Thousands(heading, example) => (Thousands, heading, Vector(example))
      case ExpenseQuestion.Negative(heading, example)  => (Negative, heading, Vector(example))
    ExpenseQuestionView(id, heading, examples.filter(_.nonEmpty))

/** Why a table of expenses gives nothing: the id of the `problem`, the `values` that a person needs
  * beside it, `text` in English, and what is to be answered first. None of them has a cell, and the
  * questions have no examples: only the answer of the columns knows which may be shown.
  */
final case class ExpenseProblemView(
    problem: String,
    values: Vector[String],
    text: String,
    questions: Vector[ExpenseQuestionView]
) derives ReadWriter

object ExpenseProblemView:
  import ExpenseProblem as P

  /** The ids of the problems. */
  val Problems: Vector[String] = Vector(
    "no-file",
    "changing",
    "not-table",
    "too-big",
    "too-many-rows",
    "not-text",
    "quotes",
    "big-workbook",
    "not-opened",
    "no-sheet",
    "which-sheet",
    "no-table",
    "which-separator",
    "which-row",
    "no-row",
    "payment-row",
    "columns-again",
    "no-heading",
    "heading-twice",
    "unanswered",
    "not-looked-at"
  )

  private[ui] def of(problem: ExpenseProblem): ExpenseProblemView =
    val id = Problems(problem.ordinal)
    val values = problem match
      case P.Quotes(_, row)          => Vector(row.toString)
      case P.NoSheet(_, sheet)       => Vector(sheet)
      case P.WhichSheet(_, sheets)   => sheets
      case P.NoRow(_, row)           => Vector(row.toString)
      case P.PaymentRow(_, row)      => Vector(row.toString)
      case P.NoHeading(_, heading)   => Vector(heading)
      case P.HeadingTwice(_, column) => Vector(column)
      case _                         => Vector.empty
    val questions = problem match
      case P.Unanswered(_, asked) =>
        asked.map(of => ExpenseQuestionView.of(of).copy(examples = Vector.empty))
      case _ => Vector.empty
    ExpenseProblemView(id, values, problem.text, questions)

/** What a person should know of a table that was read, by the id of the `note`: the `heading` of
  * the column, how many `rows` it is of with the numbers of the `first` of them, the `marks` of
  * money, and how many different `values` the column has, 0 where the note is not of them. No cell
  * is told.
  */
final case class ExpenseNoteView(
    note: String,
    heading: Option[String],
    rows: Int,
    first: Vector[Int],
    marks: Vector[String],
    values: Int
) derives ReadWriter

object ExpenseNoteView:
  private val MostRows = 10

  /** The ids of the notes. */
  val Notes: Vector[String] = Vector(
    "windows-1251",
    "marks-as-written",
    "other-forms",
    "not-read",
    "unknown-currency",
    "amount-above",
    "unknown-sign",
    "marks-in-fund",
    "aside",
    "maybe-lost-zero",
    "no-payments",
    "only-received",
    "mostly-received",
    "several-funds"
  )

  private[ui] def of(note: ExpenseNote): ExpenseNoteView =
    val (heading, rows, marks) = note match
      case ExpenseNote.Windows1251 | ExpenseNote.MarksAsWritten | ExpenseNote.NoPayments |
          ExpenseNote.OnlyReceived | ExpenseNote.MostlyReceived =>
        (None, Vector.empty, Vector.empty)
      case ExpenseNote.OtherForms(heading)          => (Some(heading), Vector.empty, Vector.empty)
      case ExpenseNote.NotRead(heading, rows)       => (Some(heading), rows, Vector.empty)
      case ExpenseNote.UnknownCurrency(rows)        => (None, rows, Vector.empty)
      case ExpenseNote.AmountAbove(heading, rows)   => (Some(heading), rows, Vector.empty)
      case ExpenseNote.UnknownSign(heading, rows)   => (Some(heading), rows, Vector.empty)
      case ExpenseNote.MarksInFund(heading, marks)  => (Some(heading), Vector.empty, marks)
      case ExpenseNote.Aside(rows)                  => (None, rows, Vector.empty)
      case ExpenseNote.MaybeLostZero(heading, rows) => (Some(heading), rows, Vector.empty)
      case ExpenseNote.SeveralFunds(heading, _)     => (Some(heading), Vector.empty, Vector.empty)
    val values = note match
      case ExpenseNote.SeveralFunds(_, funds) => funds
      case _                                  => 0
    ExpenseNoteView(Notes(note.ordinal), heading, rows.size, rows.take(MostRows), marks, values)

/** A column to choose from, as [[ExpenseHeading]] has it; the `proposal` is one of
  * [[ExpenseHeadingView.Columns]].
  */
final case class ExpenseHeadingView(
    name: String,
    proposal: Option[String],
    examples: Vector[String],
    questions: Vector[ExpenseQuestionView]
) derives ReadWriter

object ExpenseHeadingView:

  /** The names of the columns in a [[ColumnsView]]. */
  val Columns: Vector[String] =
    Vector(
      "date",
      "amount",
      "received",
      "line",
      "currency",
      "inFund",
      "fund",
      "year",
      "payee",
      "purpose",
      "taxNumber",
      "document",
      "ownAccount",
      "otherAccount"
    )

  private[ui] def of(heading: ExpenseHeading): ExpenseHeadingView = ExpenseHeadingView(
    heading.name,
    heading.proposal.map(of => Columns(of.ordinal)),
    heading.examples,
    heading.asked.map(ExpenseQuestionView.of)
  )

/** The columns of a file, or the `problem` for which they are not known. `head` and `separator` are
  * those by which the file was read, which go into the [[ColumnsView]]; `head` is `None` where a
  * person has to tell the row of the headings. The `notes` tell of a column with several funds,
  * also where it is proposed as the fund: it matters once a person leaves it out.
  */
final case class ExpenseHeadingsAnswer(
    problem: Option[ExpenseProblemView],
    head: Option[Int],
    separator: Option[String],
    columns: Vector[ExpenseHeadingView],
    notes: Vector[ExpenseNoteView]
) derives ReadWriter

object ExpenseHeadingsAnswer:
  private[ui] def of(read: Either[ExpenseProblem, ExpenseHeadings]): ExpenseHeadingsAnswer =
    read match
      case Left(why) =>
        ExpenseHeadingsAnswer(
          Some(ExpenseProblemView.of(why)),
          None,
          None,
          Vector.empty,
          Vector.empty
        )
      case Right(found) =>
        ExpenseHeadingsAnswer(
          None,
          ColumnsView.rowOf(found.head),
          found.separator.flatMap(ColumnsView.wordOf),
          found.columns.map(ExpenseHeadingView.of),
          found.notes.map(ExpenseNoteView.of)
        )

/** How many `rows` of a table stand in another `table` too, by its name. */
final case class OverlapView(table: String, rows: Int) derives ReadWriter

object OverlapView:

  /** The other tables that have rows of the table of this `name`, the most rows first. */
  private[ui] def of(name: String, repeated: Vector[Repeated]): Vector[OverlapView] =
    repeated
      .filter(of => of.table != of.other)
      .collect {
        case of if of.table == name => of.other -> of.rows
        case of if of.other == name => of.table -> of.rows
      }
      .groupMapReduce((other, _) => other)((_, rows) => rows)(_ + _)
      .toVector
      .sortBy((other, rows) => (-rows, other))
      .map(OverlapView(_, _))

/** A table that was chosen, by the `name` that `replaces` of another has, with how many `rows` it
  * gave, or the `problem` for which it gave none. It is `replaced` when another stands in its
  * place, so that none of its rows is counted. `totals` are the rows that add up others, and
  * `zeroInFund` those counted by a rate since they have a 0 in the fund's currency. `onLines` are
  * the rows counted on lines, and `notOnLines` those of money paid that are not, or not whole; the
  * others were received, or are not from a grant. `first` and `last` are the days that it reaches,
  * `None` for one that is replaced or gave no day until today. `again` are its rows that are equal
  * to another of it, and `overlaps` tells of those that other tables have too: a newer statement
  * may take the place of an older one. Where this one is taken away, those of `countAgain` are
  * counted again, in whose place it stands.
  */
final case class ExpenseTableView(
    name: String,
    asked: ExpenseTableAsked,
    problem: Option[ExpenseProblemView],
    rows: Int,
    onLines: Int,
    notOnLines: Int,
    first: Option[LocalDate],
    last: Option[LocalDate],
    replaced: Boolean,
    totals: Int,
    zeroInFund: Int,
    again: Int,
    overlaps: Vector[OverlapView],
    countAgain: Vector[String],
    notes: Vector[ExpenseNoteView]
) derives ReadWriter

object ExpenseTableView:
  private[ui] def of(
      table: TableGave,
      placed: Option[PlacedExpenses],
      replacing: Replacing
  ): ExpenseTableView =
    val name = table.asked.name
    val read = table.gave.toOption
    val rows = placed.flatMap(_.ofTables.get(name))
    val repeated = placed.fold(Vector.empty)(_.repeated)
    // Who was paid may stand in the names of columns that a payment gave.
    val asked = table.gave match
      case Left(ExpenseProblem.PaymentRow(_, _)) => table.asked.again
      case _                                     => table.asked
    ExpenseTableView(
      name,
      asked,
      table.gave.left.toOption.map(ExpenseProblemView.of),
      read.fold(0)(_.rows.size),
      rows.fold(0)(_.onLines),
      rows.fold(0)(_.notOnLines),
      rows.flatMap(_.first),
      rows.flatMap(_.last),
      placed.exists(_.replaced.contains(name)),
      read.fold(0)(_.totals.size),
      placed.flatMap(_.zeroInFund.get(name)).getOrElse(0),
      repeated.filter(of => of.table == name && of.other == name).map(_.rows).sum,
      OverlapView.of(name, repeated),
      replacing.countAgain(name),
      (read.toVector.flatMap(_.notes) ++ placed
        .flatMap(_.maybeLostZero.get(name))
        .zip(table.asked.columns.line)
        .map((rows, heading) => ExpenseNote.MaybeLostZero(heading, rows))).map(ExpenseNoteView.of)
    )

/** The tables of a project: the `version` that a change of them gives back, the `files` of the
  * folder that can be chosen, and the `problem` for which `project.json` names none, in English.
  * `filesProblem` is one of [[ExpenseTablesView.FilesProblems]] where nobody can tell which files
  * can be chosen: then none is offered. `toSaveAgain` are the files that may be tables but are not
  * read, `.xls` and `.dbf`: a person has to save them as `.xlsx` or `.csv`.
  */
final case class ExpenseTablesView(
    version: String,
    files: Vector[String],
    filesProblem: Option[String],
    toSaveAgain: Vector[String],
    chosen: Vector[ExpenseTableView],
    problem: Option[String]
) derives ReadWriter

object ExpenseTablesView:

  /** The register does not read, which may name any file as a list of accounts. */
  private[ui] val RegisterNotRead = "register-not-read"

  val FilesProblems: Vector[String] = Vector(RegisterNotRead)

final case class MoneyView(currency: String, amount: BigDecimal) derives ReadWriter

/** Rows added up by currency, and how many have no sum that is known. */
final case class TallyView(rows: Int, sums: Vector[MoneyView], unsummed: Int) derives ReadWriter

object TallyView:
  private[ui] def of(tally: Tally): TallyView = TallyView(
    tally.rows,
    tally.sums.toVector.sortBy((currency, _) => currency).map(MoneyView(_, _)),
    tally.unsummed
  )

/** Rows that are not counted for one `reason`, the id of an [[UnusedReason]]; the money `received`
  * is apart from what was `paid`. They are counted once a person puts them on a line where that is
  * what each `needsLine` for. The `fund` and the `year` are `None` where they are not known, and
  * the year for a fund that is not looked at by year.
  */
final case class UnusedView(
    fund: Option[String],
    year: Option[Int],
    reason: String,
    needsLine: Boolean,
    paid: TallyView,
    received: TallyView
) derives ReadWriter

object UnusedView:
  private[ui] def of(unused: Unused): UnusedView = UnusedView(
    unused.fund,
    unused.year,
    unused.reason.id,
    unused.reason.needsLine,
    TallyView.of(unused.paid),
    TallyView.of(unused.received)
  )

/** All rows of the year that are not counted, for whatever reason: while something was `paid` among
  * them, what was spent is at least what is known.
  */
final case class UncountedView(paid: TallyView, received: TallyView) derives ReadWriter

object UncountedView:
  private[ui] def of(unused: Vector[Unused]): UncountedView = UncountedView(
    TallyView.of(unused.map(_.paid).foldLeft(Tally.Nothing)(_ + _)),
    TallyView.of(unused.map(_.received).foldLeft(Tally.Nothing)(_ + _))
  )

/** What a spreadsheet made of a line's number: `kind` is a constant of
  * [[ChangedNumberView$ ChangedNumberView]], `numbers` what it may have been, and `text` says it in
  * English, with what helps.
  */
final case class ChangedNumberView(kind: String, numbers: Vector[String], text: String)
    derives ReadWriter

object ChangedNumberView:
  private val LostZero = "lost-zero"
  private val Date = "date"

  val Kinds: Vector[String] = Vector(LostZero, Date)

  private[ui] def of(changed: ChangedNumber): ChangedNumberView = changed match
    case ChangedNumber.LostZero(numbers) => ChangedNumberView(LostZero, numbers, changed.text)
    case ChangedNumber.Date(typed)       => ChangedNumberView(Date, typed, changed.text)

/** A way in which the tables name a line that is not known. `likely` are the keys of three lines at
  * most, empty where none is alike and `None` where they were not looked for.
  */
final case class WrittenWayView(
    fund: String,
    year: Option[Int],
    written: String,
    rows: TallyView,
    first: LocalDate,
    last: LocalDate,
    changed: Option[ChangedNumberView],
    likely: Option[Vector[String]]
) derives ReadWriter

object WrittenWayView:
  private[ui] def of(way: WrittenWay): WrittenWayView = WrittenWayView(
    way.fund,
    way.year,
    way.written,
    TallyView.of(way.rows),
    way.first,
    way.last,
    way.changed.map(ChangedNumberView.of),
    way.likely.map(_.map(_.value))
  )

/** How many `rows` of a fund may stand in two tables, which is not known, so that all are counted,
  * or again in one, whose name is then both.
  */
final case class RepeatedView(
    fund: String,
    table: String,
    other: String,
    counted: Boolean,
    rows: Int
) derives ReadWriter

object RepeatedView:
  private[ui] def of(repeated: Repeated): RepeatedView = RepeatedView(
    repeated.fund,
    repeated.table,
    repeated.other,
    repeated.areCounted,
    repeated.rows
  )

/** So many `payments` stand in both tables for certain, and are counted once. */
final case class JoinedView(table: String, other: String, payments: Int) derives ReadWriter

object JoinedView:
  private[ui] def of(joined: Joined): JoinedView =
    JoinedView(joined.table, joined.other, joined.payments)

/** What was spent of all funds in the year, in the local money that was paid; `others` are the rows
  * that are not in the `sum`, which is `None` where no row is in it, as without a `currency`.
  * `missingFunds` are the ids of the funds that have a line in the year and of whose spending no
  * table tells anything: with one of them the sum is `atLeast` what is given.
  */
final case class AllSpentView(
    currency: Option[String],
    sum: Option[BigDecimal],
    rows: Int,
    others: TallyView,
    missingFunds: Vector[String],
    atLeast: Boolean
) derives ReadWriter

object AllSpentView:
  private[ui] def of(all: AllSpent): AllSpentView = AllSpentView(
    all.currency,
    all.sum,
    all.rows,
    TallyView.of(all.others),
    all.missing,
    all.isAtLeast
  )

/** One of a `currency` is `rate` of the `local` one in a `period`, `2026-03` or `2026`. */
final case class RateView(currency: String, local: String, period: String, rate: BigDecimal)
    derives ReadWriter

object RateView:
  private[ui] def of(rate: LocalRate): RateView =
    RateView(rate.currency, rate.local, rate.period.written, rate.rate)

/** How many `rows` of a `month`, as `2026-03`, are not counted for want of a rate. */
final case class MonthRowsView(month: String, rows: Int) derives ReadWriter

/** A rate that payments need, as a [[RateView]] would name it: how much of the `local` money is one
  * of the `currency`, in each of these `months` or in their years. `rows` are those of them all.
  */
final case class RateNeededView(
    currency: String,
    local: String,
    rows: Int,
    months: Vector[MonthRowsView]
) derives ReadWriter

object RateNeededView:

  /** Those of a `year`, where the project's `local` money is known by its rates or tables. */
  private[ui] def of(spending: Spending, year: Int, budget: Budget): Vector[RateNeededView] =
    val currencies = budget.funds.map(fund => fund.id -> fund.currency).toMap
    val needed = for
      lacking <- spending.placed.ratesLacking.filter(_.isToldIn(year, budget))
      fund <- currencies.get(lacking.fund)
      // One of the fund's money is so much of what was paid, unless the fund is in local money.
      (currency, local) =
        if spending.local.contains(fund) then (lacking.currency, fund)
        else (fund, lacking.currency)
    yield (currency, local, lacking.month, lacking.rows)
    needed
      .groupMap((currency, local, _, _) => (currency, local))((_, _, month, rows) => month -> rows)
      .toVector
      .sortBy((currencies, _) => currencies)
      .map { case ((currency, local), all) =>
        val months = all
          .groupMapReduce((month, _) => month)((_, rows) => rows)(_ + _)
          .toVector
          .sortBy((month, _) => month)
        RateNeededView(
          currency,
          local,
          months.map((_, rows) => rows).sum,
          months.map((month, rows) => MonthRowsView(month.toString, rows))
        )
      }

/** A rate that a workbook has, for a person to keep: `where` is its address or the file's name. */
final case class ProposedRateView(rate: RateView, where: String, sheet: String) derives ReadWriter

object ProposedRateView:

  /** The rate of the year in the workbook of a `reading`, unless `had` has one of these currencies
    * for the year.
    */
  private[ui] def of(reading: BudgetReading, had: Rates): Option[ProposedRateView] =
    val period = RatePeriod.Year(reading.year)
    for
      currency <- reading.read.currency
      local <- reading.read.local
      rate <- reading.read.rate
      if rate.signum > 0 && currency != local
      if !had.all.exists(of =>
        of.period == period && Set(of.currency, of.local) == Set(currency, local)
      )
      where <- reading.of match
        case SourceOf.Address(url) => Some(url)
        case SourceOf.File(name)   => Some(name)
        case SourceOf.Typed        => None
    yield ProposedRateView(
      RateView.of(LocalRate(currency, local, period, rate)),
      where,
      reading.sheet
    )

/** What the accounting writes for the line of a `key`, by a person's word; it is `gone` when the
  * budget has no such line any more.
  */
final case class LinePairView(
    fund: String,
    year: Option[Int],
    written: String,
    key: String,
    gone: Boolean
) derives ReadWriter

/** Money moved between two lines, by their keys. `at` is its place in the file, which its removal
  * gives back with all but `outsideFund`: that tells a day before the fund's first or after its
  * last, which may be a slip.
  */
final case class MoveView(
    at: Int,
    date: LocalDate,
    from: String,
    to: String,
    amount: BigDecimal,
    reason: String,
    outsideFund: Boolean
) derives ReadWriter

object MoveView:
  private[ui] def of(move: Move, at: Int, fund: Fund): MoveView = MoveView(
    at,
    move.date,
    move.from.value,
    move.to.value,
    move.amount,
    move.reason,
    move.date.isBefore(fund.first) || move.date.isAfter(fund.last)
  )

/** What was spent in a `month`, as `2026-03`. */
final case class MonthView(month: String, amount: BigDecimal) derives ReadWriter

object MonthView:
  private[ui] def of(month: YearMonth, amount: BigDecimal): MonthView =
    MonthView(month.toString, inCents(amount))

/** What was spent, `atLeast` this where payments are not counted, a table did not read or the
  * tables begin late.
  */
final case class SpentView(amount: BigDecimal, atLeast: Boolean) derives ReadWriter

object SpentView:
  private[ui] def of(amount: BigDecimal, fund: FundView): SpentView =
    SpentView(inCents(amount), fund.isSpentAtLeast)

/** What is left, less than nothing where more was spent than there was. It is `atMost` this where
  * what was spent is at least what is known.
  */
final case class LeftView(amount: BigDecimal, atMost: Boolean) derives ReadWriter

object LeftView:

  /** The sum is made with what was spent as [[SpentView]] shows it, so that they add up. */
  private[ui] def of(figures: LineFigures, fund: FundView): Option[LeftView] =
    for
      left <- figures.left
      spent <- figures.spent
    yield LeftView(inCents(left + spent - inCents(spent)), fund.isSpentAtLeast)

/** What a line would have once a move is made: what was `granted` with all that was moved, and what
  * is `left` of it, each `None` where it is not known. It is `over` as a line is.
  */
final case class LineAfterView(
    granted: Option[BigDecimal],
    left: Option[LeftView],
    over: Boolean
) derives ReadWriter

object LineAfterView:
  private[ui] def of(view: LineView, fund: FundView): LineAfterView = LineAfterView(
    view.figures.granted
      .filterNot(_ => view.atLeast(Fills.Granted))
      .map(_ + view.figures.moved.getOrElse(BigDecimal(0))),
    LeftView.of(view.figures, fund),
    view.isOver
  )

/** A move that is not made yet: what the line `from` and the line `to` would have after it. */
final case class MoveTriedView(from: LineAfterView, to: LineAfterView) derives ReadWriter

private val Cents = 2

/** A sum that a rate made has many digits, of which none after the cents says anything. */
private[ui] def inCents(sum: BigDecimal): BigDecimal =
  if sum.scale > Cents then sum.setScale(Cents, RoundingMode.HALF_UP) else sum
