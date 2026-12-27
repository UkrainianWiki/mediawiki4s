package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.file.{Files, Path}

/** What comes first in a date such as `03/04/2026`. */
enum DateOrder:
  case DayFirst, MonthFirst

/** The columns that a person chose, each by its name among the [[ExpenseTable.headings]]. `dates`
  * and `decimal`, a point or a comma, settle only what can be read in two ways.
  */
final case class Columns(
    date: String,
    amount: String,
    line: String,
    currency: Option[String],
    inFund: Option[String],
    fund: Option[String],
    year: Option[String],
    dates: Option[DateOrder],
    decimal: Option[Char]
)

/** What a column of a table of expenses can be. */
enum ExpenseColumn:
  case Date, Amount, Line, Currency, InFund, Fund, Year

/** A column to choose from. `name` is its heading, with its place among those of the same heading
  * (`Sum (2)`), or its letter where it has none. The `examples`, three at most, are only of a
  * column that looks like dates, amounts, currencies or years, or is proposed as the line or the
  * fund: of any other nothing but the heading is given, since it may name people.
  */
final case class ExpenseHeading(
    name: String,
    proposal: Option[ExpenseColumn],
    examples: Vector[String],
    asked: Vector[ExpenseQuestion]
)

/** Tables of expenses that some accounting program saved as `.tsv`, `.csv` or `.xlsx`. */
object ExpenseTable:

  /** Whether a file may be offered as a table: not one that an office program keeps beside an open
    * one.
    */
  def isOffered(file: Path): Boolean = ExpenseFormat.of(file.getFileName.toString).isDefined

  /** The columns of the table in a `file`, of a workbook in its `sheet`, which may be left out
    * where it has one alone. Nothing is chosen by a proposal.
    */
  def headings(
      file: Path,
      sheet: Option[String]
  ): Either[ExpenseProblem, Vector[ExpenseHeading]] =
    ExpenseGrid.read(file, sheet, Files.readAllBytes).map(ExpenseProposals.of)

  /** The expenses of a table by the `columns` chosen; what others hold is never given. */
  def source(file: Path, sheet: Option[String], columns: Columns): ExpenseSource =
    source(file, sheet, columns, Files.readAllBytes)

  /** The same with another way to read the file's `bytes`. */
  private[budget] def source(
      file: Path,
      sheet: Option[String],
      columns: Columns,
      bytes: Path => Array[Byte]
  ): ExpenseSource = () =>
    ExpenseGrid
      .read(file, sheet, bytes)
      .flatMap(ExpenseRows.read(file.getFileName.toString, _, columns))
