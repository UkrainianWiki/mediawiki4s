package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.WorkbookError

/** An expense as the accounting has it; a refund's amount is negative. What is `None` is not there
  * or could not be read. `at` is the row's number as a spreadsheet program shows it, `inFund` the
  * amount in the fund's currency, `written` how the table names the budget line, empty where it
  * names none, and `year` the budget year where a column tells it.
  */
final case class ExpenseRow(
    at: Int,
    date: Option[LocalDate],
    amount: Option[BigDecimal],
    currency: Option[String],
    inFund: Option[BigDecimal],
    fund: Option[String],
    written: String,
    year: Option[Int]
)

/** A row that adds up others and is no expense. `isSumOfAbove` is whether it is the sum of the rows
  * above it, all or those since the total before; one that is not was known by its word alone.
  */
final case class ExpenseTotal(at: Int, sum: Option[BigDecimal], isSumOfAbove: Boolean)

/** What only a person can tell of a column, with a value of it as an example. */
enum ExpenseQuestion:

  /** Whether `03/04/2026` is in April or in March. */
  case DayOrMonth(heading: String, example: String)

  /** Whether `1.234` is more than a thousand or a little over one. */
  case Thousands(heading: String, example: String)

  /** Whether amounts that are all negative are expenses, as in a list of payments, or refunds. They
    * are given as they stand.
    */
  case AllNegative(heading: String, example: String)

/** What a person should know of a table that was read. */
enum ExpenseNote:

  /** The file is not UTF-8, and was read as Windows-1251. */
  case Windows1251

  /** The column has values in another form than the one by which those that could be read in two
    * ways were read.
    */
  case OtherForms(heading: String)

  /** Cells that have something else than their column should. */
  case NotRead(heading: String, rows: Vector[Int])

/** Why a table of expenses gives no rows. `text` names the file and the headings, never a cell. */
enum ExpenseProblem(val text: String):
  case NoFile(file: String) extends ExpenseProblem(s"$file: the file cannot be read")

  /** Another program is writing it. */
  case Changing(file: String)
      extends ExpenseProblem(s"$file: the file is being changed: try again in a moment")
  case NotTable(file: String)
      extends ExpenseProblem(s"$file: a table of expenses is a .tsv, .csv or .xlsx file")
  case TooBig(file: String)
      extends ExpenseProblem(
        s"$file: the file is too big: at most ${ExpenseProblem.MostMegabytes.toString} MB are read"
      )
  case TooManyRows(file: String)
      extends ExpenseProblem(
        s"$file: the table is too long: at most ${ExpenseProblem.MostRows.toString} rows are read"
      )
  case NotText(file: String)
      extends ExpenseProblem(s"$file: the file is no text: save it as UTF-8, or as .xlsx")

  /** The quotation marks of row `at` do not close, or do so in the middle of a cell. */
  case Quotes(file: String, at: Int)
      extends ExpenseProblem(s"$file: row ${at.toString}: its quotation marks do not match")
  case NotOpened(file: String, why: WorkbookError) extends ExpenseProblem(s"$file: ${why.text}")
  case NoSheet(file: String, sheet: String)
      extends ExpenseProblem(s"$file: it has no sheet \"$sheet\"")

  /** The workbook has several, and nobody chose one. */
  case WhichSheet(file: String, sheets: Vector[String])
      extends ExpenseProblem(s"$file: it has several sheets: ${sheets.mkString(", ")}")
  case NoTable(file: String) extends ExpenseProblem(s"$file: it has no table")
  case NoHeading(file: String, heading: String)
      extends ExpenseProblem(s"$file: it has no column \"$heading\"")
  case HeadingTwice(file: String, heading: String)
      extends ExpenseProblem(s"$file: it has several columns \"$heading\"")

  /** Nothing is read before a person has told how. */
  case Unanswered(file: String, questions: Vector[ExpenseQuestion])
      extends ExpenseProblem(s"$file: some values can be read in two ways")

object ExpenseProblem:

  private[budget] val MostMegabytes = 20
  private[budget] val MostRows = 200_000

/** What a table gives: its `rows`, the `totals` among them, what is `asked` though the rows were
  * read, and the `notes`.
  */
final case class ExpensesRead(
    rows: Vector[ExpenseRow],
    totals: Vector[ExpenseTotal],
    asked: Vector[ExpenseQuestion],
    notes: Vector[ExpenseNote]
)

/** Where expenses come from, read anew each time. */
trait ExpenseSource:

  /** The rows with what is to be told of them. */
  def read(): Either[ExpenseProblem, ExpensesRead]

  def rows(): Either[ExpenseProblem, Vector[ExpenseRow]] = read().map(_.rows)
