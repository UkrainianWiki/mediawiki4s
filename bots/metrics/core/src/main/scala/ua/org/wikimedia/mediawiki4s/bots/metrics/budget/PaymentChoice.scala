package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.file.Path
import java.time.LocalDate

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFile.{cell, filled, problem as problemOf}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** By what a payment is known again, in whichever table it stands: its day, its amount, a refund
  * and other money received negative, and the number of its document, empty where the table has
  * none of it. Whom it was paid to, and for what, is no part of it. It is made by [[PaymentId.of]].
  */
final case class PaymentId private (
    day: LocalDate,
    amount: BigDecimal,
    currency: String,
    document: String
) extends Unshown

object PaymentId:

  /** A `document` of digits alone has no zeros before them: a spreadsheet takes them away. */
  def of(day: LocalDate, money: Money, document: String): PaymentId =
    val number = InputFile.unquoted(PublishedText.line(document))
    PaymentId(
      day,
      money.amount,
      money.currency,
      if Digits.matches(number) then ZerosBefore.replaceFirstIn(number, "") else number
    )

  private val Digits = "[0-9]+".r
  private val ZerosBefore = "^0+(?=[0-9])".r

/** Which it is `of` the payments of one table that are equal by their [[PaymentId]], in the order
  * of the table, the first 1.
  */
final case class Nth(at: Int, of: Int)

object Nth:

  /** A payment like which there is no other. */
  val Only: Nth = Nth(1, 1)

/** A payment of a table: how it is known again, and which of the equal ones it is. */
final case class NumberedPayment(id: PaymentId, nth: Nth) extends Unshown

/** A part of a payment, or all of it, with the sign of the whole and in its currency. It is on a
  * `line`, or `None` where it was not paid from a grant.
  */
final case class PaymentPart(line: Option[LineAt], amount: BigDecimal) extends Unshown

/** Why a person cannot choose so for a payment. `text` names no line and no sum. */
enum ChoiceProblem(val text: String):

  /** The budget has no such line, or it is the total. */
  case NoLine extends ChoiceProblem("the budget has no such line in this fund and year")

  /** The parts are no division of the payment. */
  case NotWhole
      extends ChoiceProblem(
        "the parts of a payment, each above 0 and all with its sign, have to make its amount"
      )

/** On which line a person put a `payment`: its one part is the whole of it, and several divide it.
  */
final case class PaymentChoice(payment: NumberedPayment, parts: Vector[PaymentPart]) extends Unshown

/** The TSV file of a person's choices for payments, `payments.tsv` in the budget's folder. A person
  * may edit it. It never has whom somebody paid, nor for what, nor an account.
  */
object PaymentChoice:

  val FileName: String = "payments.tsv"

  private val DayColumn = "day"
  private val AmountColumn = "amount"
  private val DocumentColumn = "document"
  private val NthColumn = "nth"
  private val PartColumn = "part"

  /** A row of the file: one part, whose amount is `None` for the whole payment. */
  private final case class Row(
      payment: NumberedPayment,
      line: Option[LineAt],
      part: Option[BigDecimal]
  ) extends Unshown

  private val Written = Columns[Row](
    KeptBudget.text(DayColumn)(_.payment.id.day.toString),
    Column.decimal(AmountColumn)(_.payment.id.amount),
    KeptBudget.text(KeptBudget.CurrencyColumn)(_.payment.id.currency),
    KeptBudget.text(DocumentColumn)(_.payment.id.document),
    KeptBudget.text(NthColumn)(row => written(row.payment.nth)),
    KeptBudget.text(KeptBudget.FundColumn)(_.line.fold("")(_.fund)),
    Column.optionalInt(KeptBudget.YearColumn)(_.line.flatMap(_.year)),
    KeptBudget.text(KeptBudget.KeyColumn)(_.line.fold("")(_.key.value)),
    Column.optionalDecimal(PartColumn)(_.part)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** `2 of 3`, which no spreadsheet makes a date of. */
  private val OneOf: Regex = "([1-9][0-9]{0,5}) of ([1-9][0-9]{0,5})".r

  private def written(nth: Nth): String =
    if nth == Nth.Only then "" else s"${nth.at.toString} of ${nth.of.toString}"

  /** The file's text. */
  def write(choices: Vector[PaymentChoice]): String =
    Tsv.text(
      Written,
      choices.flatMap(choice =>
        choice.parts.map(part =>
          Row(
            choice.payment,
            part.line,
            Option.when(choice.parts.sizeIs > 1)(part.amount)
          )
        )
      )
    )

  /** Why a `choice` that a person gives cannot be made in the `budget`. */
  def problem(choice: PaymentChoice, budget: Budget): Option[ChoiceProblem] =
    problem(choice, budget.linesAt)

  private[budget] def problem(choice: PaymentChoice, lines: Set[LineAt]): Option[ChoiceProblem] =
    if !choice.parts.flatMap(_.line).forall(lines) then Some(ChoiceProblem.NoLine)
    else Option.when(!isWhole(choice.payment.id.amount, choice.parts))(ChoiceProblem.NotWhole)

  /** Whether the `parts` are the whole `amount`, none of them more than it. */
  private def isWhole(amount: BigDecimal, parts: Vector[PaymentPart]): Boolean =
    parts.map(_.amount).sum == amount && parts.nonEmpty &&
      (parts.sizeIs == 1 || parts.forall(_.amount.signum * amount.signum > 0))

  /** `all` with the `chosen` ones, each in place of that of the same payment, and without the
    * choices for the payments that are `takenBack`.
    */
  def having(
      all: Vector[PaymentChoice],
      chosen: Vector[PaymentChoice],
      takenBack: Set[NumberedPayment]
  ): Vector[PaymentChoice] =
    val byPayment = chosen.map(one => one.payment -> one).toMap
    val before = all.map(_.payment).toSet
    all.filterNot(one => takenBack(one.payment)).map(one => byPayment.getOrElse(one.payment, one))
      ++ chosen.filterNot(one => before(one.payment))

  /** The choices of the file's `bytes`, or every problem of it, which quotes no cell. One whose
    * line is not in the `budget` is none: [[ChoicesTold.gone]] tells it.
    */
  def read(bytes: Array[Byte], budget: Budget): Checked[Vector[PaymentChoice]] =
    val funds = budget.funds.map(fund => fund.id -> fund).toMap
    InputFile
      .kept(Path.of(FileName), bytes, Header, Vector.empty)
      .flatMap(KeptBudget.checked(_, row(_, funds, budget), divided(_, funds, budget)))
      .map(byPayment(_).map(choiceOf))

  /** Those of one payment together, in the order of the file. */
  private def byPayment(rows: Vector[Row]): Vector[Vector[Row]] =
    val same = rows.groupBy(_.payment)
    rows.map(_.payment).distinct.map(same)

  private def choiceOf(rows: Vector[Row]): PaymentChoice =
    val payment = rows.head.payment
    PaymentChoice(
      payment,
      rows.map(row => PaymentPart(row.line, row.part.getOrElse(payment.id.amount)))
    )

  private def row(record: Record, funds: Map[String, Fund], budget: Budget): Checked[Row] =
    val day = KeptBudget.date(record, DayColumn)
    val amount = amountOf(record, AmountColumn)
    val currency = filled(record, KeptBudget.CurrencyColumn).filterOrElse(
      Fund.Currency.matches,
      problemOf(
        record,
        KeptBudget.CurrencyColumn,
        "currency is a code of three capital letters, as in USD"
      )
    )
    val nth = nthOf(record)
    val line = lineOf(record, funds, budget)
    val part =
      if cell(record, PartColumn).isEmpty then Right(None)
      else amountOf(record, PartColumn).map(Some(_))
    (day, amount, currency, nth, line, part) match
      case (Right(on), Right(sum), Right(code), Right(which), Right(at), Right(of)) =>
        val id = PaymentId.of(on, Money(sum, code), cell(record, DocumentColumn))
        Right(Row(NumberedPayment(id, which), at, of))
      case _ =>
        Left(
          Vector(day, amount, currency, nth, part).flatMap(_.left.toOption) ++
            line.left.getOrElse(Vector.empty)
        )

  private def amountOf(record: Record, column: String): Either[ReadError, BigDecimal] =
    CellAmount
      .read(cell(record, column), None)
      .toRight(
        problemOf(
          record,
          column,
          s"$column is a number, as in 1234.50 or -80; one with three digits after a comma could " +
            "be read in two ways"
        )
      )

  private def nthOf(record: Record): Either[ReadError, Nth] =
    val refused =
      problemOf(record, NthColumn, "nth is empty, or which of equal payments it is, as in 2 of 3")
    cell(record, NthColumn) match
      case ""            => Right(Nth.Only)
      case OneOf(at, of) =>
        Right(Nth(at.toInt, of.toInt)).filterOrElse(nth => nth.at <= nth.of, refused)
      case _ => Left(refused)

  /** `None` for a payment that is not from a grant, which has neither a fund nor a line. */
  private def lineOf(
      record: Record,
      funds: Map[String, Fund],
      budget: Budget
  ): Checked[Option[LineAt]] =
    val isOfNone = Vector(KeptBudget.FundColumn, KeptBudget.YearColumn, KeptBudget.KeyColumn)
      .forall(cell(record, _).isEmpty)
    if isOfNone then Right(None)
    else
      val fund = funds
        .get(cell(record, KeptBudget.FundColumn))
        .fold(KeptBudget.fundOf(record, budget))(Right(_))
      val year = KeptBudget.yearOf(record, fund.toOption)
      val key = filled(record, KeptBudget.KeyColumn)
        .flatMap(KeptBudget.keyOf(record, KeptBudget.KeyColumn, _))
        .filterOrElse(
          _ != LineKey.Total,
          problemOf(record, KeptBudget.KeyColumn, "no payment is of the total")
        )
      (fund, year, key) match
        case (Right(of), Right(in), Right(line)) => Right(Some(LineAt(of.id, in, line)))
        case _ => Left(Vector(fund, year, key).flatMap(_.left.toOption))

  /** The rows of a payment that is chosen twice, or whose parts do not make its amount, which is
    * looked at once every row reads.
    */
  private def divided(
      kept: InputFile.Kept,
      funds: Map[String, Fund],
      budget: Budget
  ): Vector[ReadError] =
    val rows = kept.records.flatMap(record =>
      row(record, funds, budget).toOption.map(read => (read.payment, record, read))
    )
    rows.groupBy((payment, _, _) => payment).values.toVector.flatMap { same =>
      val (_, first, _) = same.head
      val (_, last, _) = same.last
      val parts = same.map((_, _, read) => read)
      if parts.sizeIs > 1 && parts.exists(_.part.isEmpty) then
        Some(
          problemOf(
            last,
            PartColumn,
            s"line ${first.line.toString} has this payment too: each row of a divided one needs " +
              "its part"
          )
        )
      else if rows.size < kept.records.size || isWhole(
          parts.head.payment.id.amount,
          choiceOf(parts).parts
        )
      then None
      else Some(problemOf(last, PartColumn, ChoiceProblem.NotWhole.text))
    }
