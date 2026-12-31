package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path
import java.time.{LocalDate, YearMonth}

import scala.util.Try

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.Unshown
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile.problem
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** An `amount` of a `currency`, which is a code such as `USD`. */
final case class Money(amount: BigDecimal, currency: String) extends Unshown

/** Rows added up: their number, their `sums` by currency, and how many of them are in no sum, since
  * their amount or its currency is not known.
  */
final case class Tally(rows: Int, sums: Map[String, BigDecimal], unsummed: Int) extends Unshown:

  /** Both together. */
  def +(other: Tally): Tally = Tally(
    rows + other.rows,
    (sums.toVector ++ other.sums).groupMapReduce((currency, _) => currency)((_, sum) => sum)(_ + _),
    unsummed + other.unsummed
  )

  /** The most money of one currency, whatever that is worth: by it the greater comes first. */
  def most: BigDecimal = sums.values.map(_.abs).maxOption.getOrElse(BigDecimal(0))

object Tally:

  val Nothing: Tally = Tally(0, Map.empty, 0)

  /** Of rows with this money each, `None` where it is not known. */
  def of(rows: Vector[Option[Money]]): Tally =
    val known = rows.flatten
    Tally(
      rows.size,
      known.groupMapReduce(_.currency)(_.amount)(_ + _),
      rows.size - known.size
    )

/** What a rate is of: a month, or a whole year. */
enum RatePeriod:
  case Month(of: YearMonth)
  case Year(of: Int)

  /** As the file has it: `2026-03`, or `2026`. */
  def written: String = this match
    case Month(of) => of.toString
    case Year(of)  => of.toString

object RatePeriod:

  /** The period that a cell has. */
  private[budget] def read(text: String): Option[RatePeriod] = text match
    case InputFile.FourDigits(year) => Some(Year(year.toInt))
    case _                          => Try(YearMonth.parse(text)).toOption.map(Month(_))

/** How much `local` money is one of a `currency`: 12.5, where 1250 of the local money are 100. */
final case class LocalRate(currency: String, local: String, period: RatePeriod, rate: BigDecimal)

/** The project's rates, at most one for two currencies and a period, and each more than nothing. */
final case class Rates(all: Vector[LocalRate]):

  private lazy val byPeriod: Map[(String, String, RatePeriod), BigDecimal] =
    all.map(of => (of.currency, of.local, of.period) -> of.rate).toMap

  /** An `amount` of a `currency` in that of a `fund`, on this `day`: by the rate of its month, else
    * by that of its year, and never by way of a third currency. It is not rounded but to 34 digits.
    * `None` without a rate.
    */
  def convert(
      amount: BigDecimal,
      currency: String,
      fund: String,
      day: LocalDate
  ): Option[BigDecimal] =
    def by(period: RatePeriod): Option[BigDecimal] =
      byPeriod
        .get((fund, currency, period))
        .map(amount / _)
        .orElse(byPeriod.get((currency, fund, period)).map(amount * _))
    if currency == fund then Some(amount)
    else by(RatePeriod.Month(YearMonth.from(day))).orElse(by(RatePeriod.Year(day.getYear)))

/** The TSV file of the rates, `rates.tsv` in the budget's folder. A person may edit it. */
object Rates:

  val FileName: String = "rates.tsv"

  val Empty: Rates = Rates(Vector.empty)

  private val LocalColumn = "local"
  private val PeriodColumn = "period"
  private val RateColumn = "rate"

  private val Written = Columns[LocalRate](
    KeptBudget.text(KeptBudget.CurrencyColumn)(_.currency),
    KeptBudget.text(LocalColumn)(_.local),
    KeptBudget.text(PeriodColumn)(_.period.written),
    Column.decimal(RateColumn)(_.rate)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  /** The file's text. */
  def write(rates: Rates): String = Tsv.text(Written, rates.all)

  /** A rate as a person types it, each part a text. */
  final case class Typed(currency: String, local: String, period: String, rate: String):
    private[Rates] def isBlank: Boolean =
      Vector(currency, local, period, rate).forall(_.isBlank)

  private val OfTyped = Columns[Typed](
    KeptBudget.text(KeptBudget.CurrencyColumn)(_.currency),
    KeptBudget.text(LocalColumn)(_.local),
    KeptBudget.text(PeriodColumn)(_.period),
    KeptBudget.text(RateColumn)(_.rate)
  )

  /** The rates that a person `typed`, or every problem of them by the rules of the file: its line
    * is the rate's place, the first 1.
    */
  def typed(typed: Vector[Typed]): Checked[Rates] =
    // The file's reader passes over a row of blanks, which would be a rate lost without a word.
    val empty = typed.zipWithIndex.collect {
      case (of, at) if of.isBlank =>
        ReadError(FileName, Some(at + 1L), None, "a rate is empty")
    }
    if empty.nonEmpty then Left(empty)
    else
      read(Tsv.text(OfTyped, typed).getBytes(UTF_8)).left
        .map(_.map(problem => problem.copy(line = problem.line.map(_ - 1))))

  /** The rates of the file's `bytes`, or every problem of it, which quotes no cell. */
  def read(bytes: Array[Byte]): Checked[Rates] =
    InputFile
      .kept(Path.of(FileName), bytes, Header, Vector.empty)
      .flatMap(KeptBudget.checked(_, rate, givenAgain))
      .map(Rates(_))

  private def rate(record: Record): Checked[LocalRate] =
    val currency = code(record, KeptBudget.CurrencyColumn)
    val local = code(record, LocalColumn).filterOrElse(
      of => !currency.contains(of),
      problem(record, LocalColumn, "local is the same currency")
    )
    val period = RatePeriod
      .read(InputFile.cell(record, PeriodColumn))
      .toRight(
        problem(record, PeriodColumn, "period is a month or a year, as in 2026-03 or 2026")
      )
    val rate = CellAmount
      .read(InputFile.cell(record, RateColumn), None)
      .filter(_.signum > 0)
      .toRight(
        problem(
          record,
          RateColumn,
          "rate is a number above 0, as in 12.5; one with three digits after a comma could be " +
            "read in two ways"
        )
      )
    (currency, local, period, rate) match
      case (Right(of), Right(in), Right(when), Right(much)) =>
        Right(LocalRate(of, in, when, much))
      case _ => Left(Vector(currency, local, period, rate).flatMap(_.left.toOption))

  private def code(record: Record, column: String): Either[ReadError, String] =
    InputFile
      .filled(record, column)
      .filterOrElse(
        Fund.Currency.matches,
        problem(record, column, s"$column is a code of three capital letters, as in USD")
      )

  /** The rows that give the rate of two currencies in a period again, the other way round too. */
  private def givenAgain(kept: InputFile.Kept): Vector[ReadError] =
    val rates = kept.records.flatMap(record => rate(record).toOption.map(record -> _))
    for
      same <- rates.groupBy((_, of) => (Set(of.currency, of.local), of.period)).values.toVector
      records = same.map((record, _) => record)
      later <- records.drop(1)
    yield problem(
      later,
      PeriodColumn,
      s"line ${records.head.line.toString} has a rate of these currencies and period too"
    )
