package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.time.LocalDate
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.Unshown
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{Workbook, WorkbookError}

/** What a row tells of something that not every table has. Only [[Is]] may be counted by. */
enum Told[+A]:

  /** Nobody chose a column for it, nor does the row say anything of it. */
  case NotChosen

  /** The cell of the chosen column is empty. */
  case Empty
  case Is(value: A)

  /** Something is there that does not tell it, or that tells two things; `seen` is what stands
    * there, empty for a formula without a value and for a sum that the row above has for both. So
    * is a sum in the fund's currency of which nothing tells whether it was paid or received.
    */
  case Unknown(seen: String)

  def known: Option[A] = this match
    case Is(value) => Some(value)
    case _         => None

/** What a table has in the place of a line: a text, or what a spreadsheet may have made of one that
  * somebody typed.
  */
enum LineCell:
  case Text

  /** A number, of which nothing tells whether `2.1` was typed as `2.10`. */
  case Number

  /** A date, which `1.3` becomes where a day is written so. */
  case Day(of: LocalDate)

/** What a payment's row says of it in the columns that only a person may see who puts the payment
  * on a line: whom it was paid to, for what, and that one's tax number, each empty where nothing
  * tells it.
  */
final case class PaymentWords(payee: String, purpose: String, taxNumber: String) extends Unshown

object PaymentWords:
  val Nothing: PaymentWords = PaymentWords("", "", "")

/** The accounts of a payment: `own` is the affiliate's, and `other` that of whom it was paid to or
  * received from, each empty where nothing tells it for certain. They are only compared, by which a
  * payment is known in two statements, and never told, kept or shown.
  */
final case class PaymentAccounts(own: String, other: String) extends Unshown

object PaymentAccounts:
  val Nothing: PaymentAccounts = PaymentAccounts("", "")

  private val Between = """[\s\p{Z}-]+""".r

  /** With a digit: a name is no account. `2.6E+13` is of many. */
  private val Account = "(?=.*[0-9])[A-Z0-9]{5,34}".r

  /** An account as it is compared, empty for a text that is none, as `000000`. */
  private[budget] def account(text: String): String =
    val bare = Between.replaceAllIn(text, "").toUpperCase(Locale.ROOT)
    if Account.matches(bare) && bare.distinct.sizeIs > 1 then bare else ""

/** An expense as the accounting has it: what was paid is positive, and a refund, or any other money
  * received, negative. A `date` or an `amount` that is `None` is not there or could not be read.
  * `at` is the row's number as a spreadsheet program shows it, `inFund` the amount in the fund's
  * currency, `written` how the table names the budget line, empty where it names none, which stands
  * there `as` a text or something else, and `year` the budget year where a column tells it. The
  * `document` is its number, empty without one, and the `words` are [[PaymentWords.Nothing]] unless
  * they were asked for.
  *
  * The `currency` is [[Told.NotChosen]] only where no column was chosen for it and the amount has
  * no sign of money: then it is the table's own.
  */
final case class ExpenseRow(
    at: Int,
    date: Option[LocalDate],
    amount: Option[BigDecimal],
    currency: Told[String],
    inFund: Told[BigDecimal],
    fund: Told[String],
    written: String,
    as: LineCell,
    year: Told[Int],
    document: String,
    accounts: PaymentAccounts,
    words: PaymentWords
) extends Unshown

/** A row that adds up others and is no expense. `from` is the first of the rows above whose sum it
  * is, `None` where it is known by its word alone and its sum is another.
  */
final case class ExpenseTotal(at: Int, sum: Option[BigDecimal], from: Option[Int])

/** What only a person can tell of a column, with a value of it as an example, which is empty where
  * the values of the column are not to be shown. The answer is one of the [[Columns]].
  */
enum ExpenseQuestion:

  /** Whether `03/04/2026` is in April or in March: `dates`. */
  case DayOrMonth(heading: String, example: String)

  /** Whether the workbook's own dates have day and month changed: `trueDates`. A program that reads
    * the month first makes a date of `03/04/2026`, in March, and leaves `25/04/2026` a text, so
    * that a column with both may have wrong months.
    */
  case TurnedDates(heading: String, date: String, text: String)

  /** Whether `1.234` is more than a thousand or a little over one: `decimal`. */
  case Thousands(heading: String, example: String)

  /** Whether the negative amounts are the payments, as in a bank's statement, or refunds:
    * `payments`. It is asked wherever there is one, whatever the others are.
    */
  case Negative(heading: String, example: String)

  private[budget] def withoutExample: ExpenseQuestion = this match
    case DayOrMonth(heading, _)     => DayOrMonth(heading, "")
    case TurnedDates(heading, _, _) => TurnedDates(heading, "", "")
    case Thousands(heading, _)      => Thousands(heading, "")
    case Negative(heading, _)       => Negative(heading, "")

/** What a person should know of a table that was read. Cells are told by their rows alone. */
enum ExpenseNote:

  /** The file is not UTF-8, and was read as Windows-1251. */
  case Windows1251

  /** The quotation marks of the file do not go together, so that they were read as they stand, a
    * row a line.
    */
  case MarksAsWritten

  /** The column has values in another form than the one by which those that could be read in two
    * ways were read.
    */
  case OtherForms(heading: String)

  /** Cells that have something else than their column should. */
  case NotRead(heading: String, rows: Vector[Int])

  /** Rows whose currency is not known, though something is there. */
  case UnknownCurrency(rows: Vector[Int])

  /** Rows whose cell is merged with one above, which has the sum of them all. */
  case AmountAbove(heading: String, rows: Vector[Int])

  /** Rows that have a sum in the fund's currency alone, of which no other row tells whether it was
    * paid or received.
    */
  case UnknownSign(heading: String, rows: Vector[Int])

  /** The signs or codes of money that stand in the column of the fund's currency. */
  case MarksInFund(heading: String, marks: Vector[String])

  /** Rows that are no part of the table: those above the headings, those with nothing in the chosen
    * columns, and balances and turnovers.
    */
  case Aside(rows: Vector[Int])

  /** Rows of a `.tsv` or `.csv` file that are counted on the line whose number they have, 2.1,
    * while the budget has 2.10 too: if 2.10 was typed in a spreadsheet, it may have become 2.1 when
    * the file was saved. It is told once the lines are known, not of the table alone.
    */
  case MaybeLostZero(heading: String, rows: Vector[Int])

  /** Nothing of a payment stands in the chosen columns: the table has its headings alone, or others
    * should have been chosen.
    */
  case NoPayments

  /** No row of the table is a payment: all that has a sum is read as money received, as it is when
    * a person told the wrong meaning of a minus.
    */
  case OnlyReceived

  /** More rows are read as money received than as payments, as they are in a year's statement when
    * a person told the wrong meaning of a minus. It may be right for an account that mostly
    * receives.
    */
  case MostlyReceived

  /** A column that by its heading has the fund names this many different ones in the rows with
    * money, where rows without any are one more. While no column is chosen as the fund, they all
    * count on the one fund of the table.
    */
  case SeveralFunds(heading: String, funds: Int)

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

  /** The quotation marks of row `at` do not go together: they do not close, do so in the middle of
    * a cell, or hold other rows.
    */
  case Quotes(file: String, at: Int)
      extends ExpenseProblem(s"$file: row ${at.toString}: its quotation marks do not match")

  /** The bound is of all that the workbook holds, not of the rows of its table. */
  case BigWorkbook(file: String)
      extends ExpenseProblem(
        s"$file: the workbook is too big: at most ${ExpenseProblem.MostCells.toString} cells " +
          "and texts of all its sheets are read: save the sheet with the table as .csv"
      )
  case NotOpened(file: String, why: WorkbookError) extends ExpenseProblem(s"$file: ${why.text}")
  case NoSheet(file: String, sheet: String)
      extends ExpenseProblem(s"$file: it has no sheet \"$sheet\"")

  /** The workbook has several, and nobody chose one. */
  case WhichSheet(file: String, sheets: Vector[String])
      extends ExpenseProblem(s"$file: it has several sheets: ${sheets.mkString(", ")}")
  case NoTable(file: String) extends ExpenseProblem(s"$file: it has no table")

  /** Two signs part the rows of a `.csv` file alike: a person has to tell which it is. */
  case WhichSeparator(file: String)
      extends ExpenseProblem(
        s"$file: it is not known what parts its cells: a semicolon, a comma or a tab"
      )

  /** No row was known for the headings, and nobody told which it is. */
  case WhichRow(file: String)
      extends ExpenseProblem(s"$file: it is not known which row has the headings")
  case NoRow(file: String, row: Int)
      extends ExpenseProblem(s"$file: row ${row.toString}, said to have the headings, is empty")

  /** The row that is said to have the headings has a day or a sum: it may be a payment, whose cells
    * tell whom somebody paid, so that none of them is taken for the name of a column.
    */
  case PaymentRow(file: String, row: Int)
      extends ExpenseProblem(
        s"$file: row ${row.toString} has a day or a sum, so it is a payment and no row of " +
          "headings: write 0 when the table has no headings"
      )

  /** Its columns were chosen by such a row, and are not shown. */
  case ColumnsAgain(file: String)
      extends ExpenseProblem(
        s"$file: its columns were named by a payment, not by headings: choose them again"
      )
  case NoHeading(file: String, heading: String)
      extends ExpenseProblem(s"$file: it has no column \"$heading\"")
  case HeadingTwice(file: String, heading: String)
      extends ExpenseProblem(s"$file: it has several columns \"$heading\"")

  /** Nothing is read before a person has told how. */
  case Unanswered(file: String, questions: Vector[ExpenseQuestion])
      extends ExpenseProblem(s"$file: some values can be read in two ways")

  /** The register, which may name the file as a list of accounts, does not read. */
  case NotLookedAt(file: String)
      extends ExpenseProblem(
        s"$file: the file is not opened while the register does not read, since that may name it " +
          "as a list of accounts"
      )

object ExpenseProblem:

  private[budget] val MostMegabytes = 20
  private[budget] val MostRows = 200_000
  private[budget] val MostCells: Long = Workbook.MostThings

/** What a table gives: its `rows`, the `totals` among them and the `notes`. */
final case class ExpensesRead(
    rows: Vector[ExpenseRow],
    totals: Vector[ExpenseTotal],
    notes: Vector[ExpenseNote]
)

/** Where expenses come from, read anew each time. */
trait ExpenseSource:

  /** The rows with what is to be told of them. */
  def read(): Either[ExpenseProblem, ExpensesRead]

  def rows(): Either[ExpenseProblem, Vector[ExpenseRow]] = read().map(_.rows)
