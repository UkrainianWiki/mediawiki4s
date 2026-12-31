package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.{LineAt, Unshown}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile.{
  cell,
  filled,
  problem as problemOf
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** Money moved `from` a line `to` another of the same fund and year, in the fund's currency. The
  * `reason` is empty where nobody gave one.
  */
final case class Move(
    date: LocalDate,
    fund: String,
    year: Option[Int],
    from: LineKey,
    to: LineKey,
    amount: BigDecimal,
    reason: String
) extends Unshown

/** Why a person cannot move money so. `text` names no line and no sum. */
enum MoveProblem(val text: String):

  /** The fund has no such line in the year, or it is the total. */
  case NoLine extends MoveProblem("the budget has no such line in this fund and year")
  case NotAmount
      extends MoveProblem(
        "amount: the amount that is moved is a sum in the fund's currency with two digits at most " +
          "after its point, as in 1234.50"
      )
  case NotAbove extends MoveProblem("amount: the amount that is moved is a sum above 0")

  /** Its day is before the fund's first, or after its last. */
  case OutsideFund extends MoveProblem("date: the day is outside the time of the fund")
  case InFuture extends MoveProblem("date: the day is after today")
  case NoReason extends MoveProblem("reason: a move needs its reason")
  case SameLine extends MoveProblem("to: the money is moved to the line that it is from")

  /** Of the two lines one stands under the other. */
  case OnePart
      extends MoveProblem(
        "to: one of the lines is a part of the other, whose sum has it already: choose two lines " +
          "of which none stands under the other"
      )

/** The TSV file of the moves, `moves.tsv` in the budget's folder. A person may edit it. */
object Move:

  val FileName: String = "moves.tsv"

  private val DateColumn = "date"
  private val FromColumn = "from"
  private val ToColumn = "to"
  private val AmountColumn = "amount"
  private val ReasonColumn = "reason"

  private val Written = Columns[Move](
    KeptBudget.text(DateColumn)(_.date.toString),
    KeptBudget.text(KeptBudget.FundColumn)(_.fund),
    Column.optionalInt(KeptBudget.YearColumn)(_.year),
    KeptBudget.text(FromColumn)(_.from.value),
    KeptBudget.text(ToColumn)(_.to.value),
    Column.decimal(AmountColumn)(_.amount),
    KeptBudget.text(ReasonColumn)(_.reason)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** Why a `move` that a person gives `today` cannot be made in the `budget`. One that leaves a
    * line less than nothing can be: [[BudgetCheck.OverBudget]] tells it.
    */
  def problem(move: Move, budget: Budget, today: LocalDate): Option[MoveProblem] =
    val above = budget.lines
      .filter(line => line.fund == move.fund && line.year == move.year && !line.isTotal)
      .map(line => line.key -> line.under)
      .toMap
    def isUnder(line: LineKey, other: LineKey): Boolean =
      above.get(line).flatten.exists(of => of == other || isUnder(of, other))
    val fund = budget.funds.find(_.id == move.fund)
    if !above.contains(move.from) || !above.contains(move.to) then Some(MoveProblem.NoLine)
    else if move.from == move.to then Some(MoveProblem.SameLine)
    else if isUnder(move.from, move.to) || isUnder(move.to, move.from) then
      Some(MoveProblem.OnePart)
    else if move.amount.signum <= 0 then Some(MoveProblem.NotAbove)
    else if fund.exists(of => move.date.isBefore(of.first) || move.date.isAfter(of.last)) then
      Some(MoveProblem.OutsideFund)
    else if move.date.isAfter(today) then Some(MoveProblem.InFuture)
    else Option.when(move.reason.isBlank)(MoveProblem.NoReason)

  private val Cents = 2

  /** The amount that somebody wrote, in the fund's `currency`; nobody moves a part of a cent. */
  def amount(text: String, currency: Option[String]): Either[MoveProblem, BigDecimal] =
    CellAmount
      .read(text, currency)
      .filter(_.bigDecimal.stripTrailingZeros.scale <= Cents)
      .filterNot(_ => currency.exists(KeptBudget.isInOther(text, _)))
      .toRight(MoveProblem.NotAmount)

  /** The file's text; a reason stands on one line. */
  def write(moves: Vector[Move]): String = Tsv.text(Written, moves)

  /** The moves of the file's `bytes`, whose lines the `budget` must have, or every problem of it,
    * which quotes no cell.
    */
  def read(bytes: Array[Byte], budget: Budget): Checked[Vector[Move]] =
    val lines = budget.lines
      .filterNot(_.isTotal)
      .map(line => LineAt(line.fund, line.year, line.key))
      .toSet
    InputFile
      .kept(Path.of(FileName), bytes, Header, Vector.empty)
      .flatMap(KeptBudget.checked(_, move(_, budget, lines), _ => Vector.empty))

  private def move(record: Record, budget: Budget, lines: Set[LineAt]): Checked[Move] =
    val date = KeptBudget.date(record, DateColumn)
    val fund = KeptBudget.fundOf(record, budget)
    val year = KeptBudget.yearOf(record, fund.toOption)
    // Its lines are looked at only among those of a fund and year that are known.
    val place = fund.toOption.zip(year.toOption)
    def line(column: String): Either[ReadError, LineKey] =
      filled(record, column)
        .flatMap(KeptBudget.keyOf(record, column, _))
        .filterOrElse(
          key => place.forall((of, in) => lines(LineAt(of.id, in, key))),
          problemOf(record, column, s"$column is not the key of a line of this fund and year")
        )
    val from = line(FromColumn)
    val to = line(ToColumn).filterOrElse(
      key => !from.contains(key),
      problemOf(record, ToColumn, "the money is moved to the line that it is from")
    )
    val amount = amountOf(record, fund.toOption.map(_.currency))
    (date, fund, year, from, to, amount) match
      case (Right(day), Right(of), Right(in), Right(one), Right(other), Right(sum)) =>
        Right(Move(day, of.id, in, one, other, sum, cell(record, ReasonColumn)))
      case _ => Left(Vector(date, fund, year, from, to, amount).flatMap(_.left.toOption))

  private def amountOf(
      record: Record,
      currency: Option[String]
  ): Either[ReadError, BigDecimal] =
    amount(cell(record, AmountColumn), currency).toOption
      .filter(_.signum > 0)
      .toRight(
        problemOf(
          record,
          AmountColumn,
          "amount is a sum above 0 in the fund's currency, with two digits at most after its " +
            "point, as in 1234.50"
        )
      )
