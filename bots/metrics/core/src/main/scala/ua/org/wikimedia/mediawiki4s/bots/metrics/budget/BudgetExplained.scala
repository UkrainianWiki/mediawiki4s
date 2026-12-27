package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Checked, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, ReadError, Record, Tsv}

/** What a person said of a finding of a budget, by its [[BudgetFinding.key]] and its two sums: with
  * another sum it is not explained. The `year` is only for who reads the file, `None` for a fund
  * that is not looked at by year.
  */
final case class BudgetExplained(
    year: Option[Int],
    finding: String,
    sum: BigDecimal,
    other: BigDecimal,
    reason: String
):

  /** Whether it is said of this `finding` as it is now. */
  def isOf(of: BudgetFinding): Boolean =
    finding == of.key && sum == of.sum && other == of.other

  private def isOfSame(as: BudgetExplained): Boolean =
    finding == as.finding && sum == as.sum && other == as.other

/** The TSV file of the explained findings of a budget, `explained.tsv` in its folder. A person may
  * edit it.
  */
object BudgetExplained:

  val FileName: String = "explained.tsv"

  private val YearColumn = "year"
  private val FindingColumn = "finding"
  private val SumColumn = "sum"
  private val OtherColumn = "other"
  private val ReasonColumn = "reason"

  private val FourDigits = "[1-9][0-9]{3}".r

  private def text(name: String)(of: BudgetExplained => String): Column[BudgetExplained] =
    Column.text(name)(row => KeptCell.written(of(row)))

  private val Written = Columns[BudgetExplained](
    Column.optionalInt(YearColumn)(_.year),
    text(FindingColumn)(_.finding),
    Column.decimal(SumColumn)(_.sum),
    Column.decimal(OtherColumn)(_.other),
    text(ReasonColumn)(_.reason)
  )

  /** The columns of the file. */
  val Header: Vector[String] = Written.headers

  def of(finding: BudgetFinding, reason: String): BudgetExplained =
    BudgetExplained(finding.year, finding.key, finding.sum, finding.other, reason)

  /** The file's text; a reason stands on one line. */
  def write(all: Vector[BudgetExplained]): String = Tsv.text(Written, all)

  /** `all` with `one` in place of what was said of the same finding with the same sums; a reason
    * with no text, as one of control characters alone, takes that back.
    */
  def having(all: Vector[BudgetExplained], one: BudgetExplained): Vector[BudgetExplained] =
    val at = all.indexWhere(_.isOfSame(one))
    if KeptCell.line(one.reason).isBlank then all.filterNot(_.isOfSame(one))
    else if at < 0 then all :+ one
    else all.updated(at, one)

  /** The rows of the file's `bytes` in its order, or every problem of it. The problems name the
    * file without its folder, and quote no cell.
    */
  def read(bytes: Array[Byte]): Checked[Vector[BudgetExplained]] =
    InputFile.kept(Path.of(FileName), bytes, Header, Vector.empty).flatMap { kept =>
      val rows = kept.records.map(record => record -> explained(record))
      val read = rows.flatMap((record, row) => row.toOption.map(record -> _))
      val problems = kept.problems ++ rows
        .flatMap((_, row) => row.left.getOrElse(Vector.empty)) ++ saidAgain(read)
      Either.cond(problems.isEmpty, read.map((_, row) => row), problems.sortBy(_.line))
    }

  private def explained(record: Record): Checked[BudgetExplained] =
    val year = InputFile.cell(record, YearColumn) match
      case ""                  => Right(None)
      case text @ FourDigits() => Right(Some(text.toInt))
      case _                   =>
        Left(
          InputFile.problem(
            record,
            YearColumn,
            "year is a year of four digits, as in 2025, or empty"
          )
        )
    val finding = InputFile.filled(record, FindingColumn)
    val sum = amount(record, SumColumn)
    val other = amount(record, OtherColumn)
    val reason = InputFile.filled(record, ReasonColumn)
    (year, finding, sum, other, reason) match
      case (Right(of), Right(key), Right(one), Right(second), Right(why)) =>
        Right(BudgetExplained(of, key, one, second, why))
      case _ => Left(Vector(year, finding, sum, other, reason).flatMap(_.left.toOption))

  private def amount(record: Record, column: String): Either[ReadError, BigDecimal] =
    CellAmount
      .read(InputFile.cell(record, column), None)
      .toRight(InputFile.problem(record, column, s"$column is a sum, as in 1234.50"))

  private def saidAgain(rows: Vector[(Record, BudgetExplained)]): Vector[ReadError] =
    for
      same <- rows
        .groupMap((_, row) => row.copy(year = None, reason = ""))((record, _) => record)
        .values
        .toVector
      later <- same.drop(1)
    yield InputFile.problem(
      later,
      FindingColumn,
      s"line ${same.head.line.toString} explains this finding too"
    )
