package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.nio.file.Path
import java.time.LocalDate

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile.{
  cell,
  filled,
  problem as problemOf
}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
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

/** Where a person put a payment, or a part of it. */
enum PutOn extends Unshown:
  case Line(at: LineAt)

  /** It was not paid from a grant. */
  case NoGrant

  /** Where the table has it: the person gave a category alone, or put only the other parts. */
  case AsWritten

/** A part of a payment, or all of it, with the sign of the whole and in its currency, and what it
  * was for where a person said it.
  */
final case class PaymentPart(on: PutOn, category: Option[CategoryKey], amount: BigDecimal)
    extends Unshown:

  /** The line that a person chose. */
  def line: Option[LineAt] = on match
    case PutOn.Line(at)                  => Some(at)
    case PutOn.NoGrant | PutOn.AsWritten => None

/** Why a person cannot choose so for a payment. `text` names no line and no sum. */
enum ChoiceProblem(val text: String):

  /** The budget has no such line, or it is the total. */
  case NoLine extends ChoiceProblem("the budget has no such line in this fund and year")

  /** The parts are no division of the payment. */
  case NotWhole
      extends ChoiceProblem(
        "the parts of a payment, each above 0 and all with its sign, have to make its amount"
      )

  /** A part has more digits after the point than its payment, or than cents have. */
  case TooFine
      extends ChoiceProblem(
        "a part of a payment has no more digits after its point than the payment, or two"
      )

  /** The list has no such category. */
  case NoCategory extends ChoiceProblem("the list has no such category")

  /** Neither a line nor a category. */
  case Nothing
      extends ChoiceProblem(
        "a payment needs a line, a category, or that it was not paid from a grant"
      )

/** On which line a person put a `payment`, and of which category: its one part is the whole of it,
  * and several divide it.
  */
final case class PaymentChoice(payment: NumberedPayment, parts: Vector[PaymentPart])
    extends Unshown:

  def lines: Vector[LineAt] = parts.flatMap(_.line)

  /** Each once. */
  def categories: Vector[CategoryKey] = parts.flatMap(_.category).distinct

/** The TSV file of a person's choices for payments, `payments.tsv` in the budget's folder. A person
  * may edit it. It never has whom somebody paid, nor for what, nor an account.
  *
  * A row has a line (`fund`, `year` and `key`), or `yes` under `no_grant`, or neither: then the
  * payment stays on the line that its table names, and only its `category` was chosen.
  */
object PaymentChoice:

  val FileName: String = "payments.tsv"

  private val DayColumn = "day"
  private val AmountColumn = "amount"
  private val DocumentColumn = "document"
  private val NthColumn = "nth"
  private val NoGrantColumn = "no_grant"
  private val CategoryColumn = "category"
  private val PartColumn = "part"

  private val Yes = "yes"

  /** A row of the file: one part, whose amount is `None` for the whole payment. */
  private final case class Row(
      payment: NumberedPayment,
      on: PutOn,
      category: Option[CategoryKey],
      part: Option[BigDecimal]
  ) extends Unshown:
    def line: Option[LineAt] = PaymentPart(on, category, payment.id.amount).line

  private val Written = Columns[Row](
    KeptBudget.text(DayColumn)(_.payment.id.day.toString),
    Column.decimal(AmountColumn)(_.payment.id.amount),
    KeptBudget.text(KeptBudget.CurrencyColumn)(_.payment.id.currency),
    KeptBudget.text(DocumentColumn)(_.payment.id.document),
    KeptBudget.text(NthColumn)(row => written(row.payment.nth)),
    KeptBudget.text(KeptBudget.FundColumn)(_.line.fold("")(_.fund)),
    Column.optionalInt(KeptBudget.YearColumn)(_.line.flatMap(_.year)),
    KeptBudget.text(KeptBudget.KeyColumn)(_.line.fold("")(_.key.value)),
    KeptBudget.text(NoGrantColumn)(row => if row.on == PutOn.NoGrant then Yes else ""),
    KeptBudget.text(CategoryColumn)(_.category.fold("")(_.value)),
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
            part.on,
            part.category,
            Option.when(choice.parts.sizeIs > 1)(part.amount)
          )
        )
      )
    )

  /** Why a `choice` that a person gives cannot be made in the `budget`, with these `categories`.
    * The lines and categories of the choices that the payment `had` may stay, though they are gone,
    * and so may their amounts.
    */
  def problem(
      choice: PaymentChoice,
      budget: Budget,
      categories: Vector[Category],
      had: Vector[PaymentChoice]
  ): Option[ChoiceProblem] =
    val lines = budget.linesAt ++ had.flatMap(_.lines)
    val keys = categories.map(_.key) ++ had.flatMap(_.categories)
    if !choice.lines.forall(lines) then Some(ChoiceProblem.NoLine)
    else if !choice.categories.forall(keys.contains) then Some(ChoiceProblem.NoCategory)
    else
      unfit(choice).orElse(
        Option.when(isTooFine(choice, had.flatMap(_.parts).map(_.amount)))(ChoiceProblem.TooFine)
      )

  /** Why the parts of a `choice` are none. */
  private def unfit(choice: PaymentChoice): Option[ChoiceProblem] =
    if !isWhole(choice.payment.id.amount, choice.parts) then Some(ChoiceProblem.NotWhole)
    else
      Option.when(choice.parts.forall(part => part.on == PutOn.AsWritten && part.category.isEmpty))(
        ChoiceProblem.Nothing
      )

  private val Cents = 2

  private def isTooFine(choice: PaymentChoice, had: Vector[BigDecimal]): Boolean =
    def digits(amount: BigDecimal) = amount.bigDecimal.stripTrailingZeros.scale
    val most = digits(choice.payment.id.amount).max(Cents)
    choice.parts.sizeIs > 1 &&
    choice.parts.map(_.amount).exists(amount => digits(amount) > most && !had.contains(amount))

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
    * line is not in the `budget` is none: [[ChoicesTold.gone]] tells it. Nor is a category that the
    * list lacks.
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
      rows.map(row => PaymentPart(row.on, row.category, row.part.getOrElse(payment.id.amount)))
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
    val on = onOf(record, funds, budget)
    val category = categoryOf(record)
    val part =
      if cell(record, PartColumn).isEmpty then Right(None)
      else amountOf(record, PartColumn).map(Some(_))
    (day, amount, currency, nth, on, category, part) match
      case (Right(at), Right(sum), Right(code), Right(which), Right(put), Right(of), Right(own)) =>
        val id = PaymentId.of(at, Money(sum, code), cell(record, DocumentColumn))
        Right(Row(NumberedPayment(id, which), put, of, own))
      case _ =>
        Left(
          Vector(day, amount, currency, nth, category, part).flatMap(_.left.toOption) ++
            on.left.getOrElse(Vector.empty)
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

  private def categoryOf(record: Record): Either[ReadError, Option[CategoryKey]] =
    Some(cell(record, CategoryColumn))
      .filter(_.nonEmpty)
      .fold(Right(None))(text =>
        CategoryKey
          .read(text)
          .map(Some(_))
          .toRight(
            problemOf(
              record,
              CategoryColumn,
              s"category is a key of ${Category.FileName}, or empty"
            )
          )
      )

  /** A payment that is not from a grant has neither a fund nor a line. */
  private def onOf(record: Record, funds: Map[String, Fund], budget: Budget): Checked[PutOn] =
    val hasLine = Vector(KeptBudget.FundColumn, KeptBudget.YearColumn, KeptBudget.KeyColumn)
      .exists(cell(record, _).nonEmpty)
    def refused(why: String) = Left(Vector(problemOf(record, NoGrantColumn, why)))
    cell(record, NoGrantColumn) match
      case "" if hasLine  => lineOf(record, funds, budget).map(PutOn.Line(_))
      case ""             => Right(PutOn.AsWritten)
      case Yes if hasLine => refused("a payment that is not from a grant has no line")
      case Yes            => Right(PutOn.NoGrant)
      case _              => refused("no_grant is yes, or empty")

  private def lineOf(
      record: Record,
      funds: Map[String, Fund],
      budget: Budget
  ): Checked[LineAt] =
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
      case (Right(of), Right(in), Right(line)) => Right(LineAt(of.id, in, line))
      case _ => Left(Vector(fund, year, key).flatMap(_.left.toOption))

  /** The rows of a payment that is chosen twice, whose parts do not make its amount, or that say
    * nothing, which is looked at once every row reads.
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
      else if rows.size < kept.records.size then None
      else unfit(choiceOf(parts)).map(why => problemOf(last, PartColumn, why.text))
    }
