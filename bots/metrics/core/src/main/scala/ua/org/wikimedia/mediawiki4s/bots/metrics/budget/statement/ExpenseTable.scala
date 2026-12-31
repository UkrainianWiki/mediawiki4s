package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.nio.file.{Files, Path}

/** What comes first in a date such as `03/04/2026`. */
enum DateOrder:
  case DayFirst, MonthFirst

/** What the dates are that a workbook has as dates, not as texts: right, or with day and month
  * changed wherever they could be.
  */
enum TrueDates:
  case Right, Turned

/** Which amounts are payments. */
enum Payments:

  /** The positive ones; the negative are refunds. */
  case Positive

  /** The negative ones, as in a bank's statement; the positive are money received. */
  case Negative

  /** All of the chosen column, whichever sign most of them have; what was `received` may stand in
    * another one.
    */
  case OwnColumn(received: Option[String])

/** Where a table has its headings. */
enum HeadRow:

  /** The row's number, as a spreadsheet program shows it. */
  case At(row: Int)

  /** It has none: its columns are called by their letters. */
  case Nowhere

/** What parts the cells of a `.csv` file. */
enum Separator(val sign: Char):
  case Semicolon extends Separator(';')
  case Comma extends Separator(',')
  case Tab extends Separator('\t')

/** The columns that a person chose, each by its name among the [[ExpenseTable.headings]], and the
  * answers to what was asked. `dates` and `decimal`, a point or a comma, settle only what can be
  * read in two ways. `head` is `None` where the headings are found by their words, and `separator`
  * where the table itself tells it. Without a `line` nothing names the budget lines, as in a bank's
  * statement: a person puts each payment on its line.
  */
final case class Columns(
    head: Option[HeadRow],
    separator: Option[Separator],
    date: String,
    amount: String,
    line: Option[String],
    currency: Option[String],
    inFund: Option[String],
    fund: Option[String],
    year: Option[String],
    payments: Option[Payments],
    dates: Option[DateOrder],
    trueDates: Option[TrueDates],
    decimal: Option[Char],
    described: PaymentColumns
):

  /** The same without the columns whose values a person sees with a payment. */
  def withoutPeople: Columns =
    copy(described = described.copy(payee = None, purpose = None, taxNumber = None))

  /** Whether they were chosen by a row that is a payment and no headings: one of them is a day or a
    * sum, and any may tell whom somebody paid.
    */
  def areOfPayment: Boolean = ExpenseHead.areOfPayment(ExpenseRows.names(this))

  /** Whether a column that tells of people is chosen as another one too, whose values are kept or
    * shown: the payee's, the purpose's, the tax number's or an account's, by this choice or by its
    * heading. The document's is not to have any heading that may tell of people.
    */
  def showsPeople: Boolean =
    val accounts = Vector(described.ownAccount, described.otherAccount).flatten
    val shown = Vector(described.payee, described.purpose, described.taxNumber).flatten
    val ofPeople = (shown ++ accounts).toSet
    val received = payments.collect { case Payments.OwnColumn(of) => of }.flatten
    val others = Vector(date, amount) ++
      Vector(line, currency, inFund, fund, year, received, described.document).flatten
    others.exists(name => ofPeople(name) || ExpenseWords.isOfPeople(name)) ||
    shown.exists(name => accounts.contains(name) || ExpenseWords.isAccount(name)) ||
    accounts.distinct != accounts ||
    described.document.exists(ExpenseWords.isPrivate)

/** The columns by which a person knows a payment, none of which has to be there; `taxNumber` is the
  * payee's, `document` the number of the payment's document, `ownAccount` the affiliate's account
  * and `otherAccount` that of the payee, or of whom money was received from.
  */
final case class PaymentColumns(
    payee: Option[String],
    purpose: Option[String],
    taxNumber: Option[String],
    document: Option[String],
    ownAccount: Option[String],
    otherAccount: Option[String]
)

object PaymentColumns:
  val Nothing: PaymentColumns = PaymentColumns(None, None, None, None, None, None)

/** What a column of a table of expenses can be; `Received` is what came in where the payments have
  * a column of their own. The last six are the [[PaymentColumns]], proposed by their headings alone
  * and never shown.
  */
enum ExpenseColumn:
  case Date, Amount, Received, Line, Currency, InFund, Fund, Year, Payee, Purpose, TaxNumber,
    Document, OwnAccount, OtherAccount

/** A column to choose from. `name` is its heading, with its place among those of the same heading
  * (`Sum (2)`), or its letter where it has none. The `examples`, three at most, are only of a
  * column that looks like dates, amounts, currencies or years, or is proposed as the line or the
  * fund, and of one that has nothing but numbers of at most seven digits before the point. Of any
  * other nothing but the heading is given, since it may name people, and of one whose heading says
  * that it does never.
  */
final case class ExpenseHeading(
    name: String,
    proposal: Option[ExpenseColumn],
    examples: Vector[String],
    asked: Vector[ExpenseQuestion]
)

/** The columns of a table. Without a `head` no row was known for the headings: the columns are
  * called by their letters, and a person has to tell which row it is. `separator` is the one by
  * which a `.csv` file was parted, `None` for any other. The `notes` have the
  * [[ExpenseNote.SeveralFunds]] of a column that is proposed as the fund too, since a person may
  * leave it out.
  */
final case class ExpenseHeadings(
    head: Option[HeadRow],
    separator: Option[Separator],
    columns: Vector[ExpenseHeading],
    notes: Vector[ExpenseNote]
)

/** Tables of expenses that some accounting program, or a bank, saved as `.tsv`, `.csv` or `.xlsx`,
  * of at most 20 MB and 200,000 rows. A workbook may hold 500,000 cells and texts, of all its
  * sheets together, which is fewer rows where a table has more than two columns: a longer one has
  * to be saved as `.csv`.
  */
object ExpenseTable:

  /** Whether a file may be offered as a table: not one that an office program keeps beside an open
    * one.
    */
  def isOffered(file: Path): Boolean = ExpenseFormat.of(file.getFileName.toString).isDefined

  /** Whether a file is a table of an older program, which is not read: it has to be saved as
    * `.xlsx` or `.csv` first.
    */
  def isToSaveAgain(file: Path): Boolean =
    ExpenseFormat.isOlder(file.getFileName.toString)

  /** Whether a file of this `name` has nothing but texts, so that a number that a spreadsheet
    * changed looks as if somebody had typed it so.
    */
  def isPlainText(name: String): Boolean =
    ExpenseFormat.of(name).exists(_ != ExpenseFormat.Xlsx)

  /** The columns of the table in a `file`, of a workbook in its `sheet`, which may be left out
    * where it has one alone. `head` is where a person says that the headings are, and `separator`
    * what a person says that parts the cells. Nothing is chosen by a proposal.
    */
  def headings(
      file: Path,
      sheet: Option[String],
      head: Option[HeadRow],
      separator: Option[Separator]
  ): Either[ExpenseProblem, ExpenseHeadings] =
    ExpenseGrid
      .read(file, sheet, ExpenseParting(separator, head, Vector.empty), Files.readAllBytes)
      .flatMap(ExpenseProposals.of(file.getFileName.toString, _, head))

  /** Why the table does not have each of the `columns` by its name, or why nobody can tell. */
  def lacks(file: Path, sheet: Option[String], columns: Columns): Option[ExpenseProblem] =
    ExpenseGrid
      .read(file, sheet, partingOf(columns), Files.readAllBytes)
      .flatMap(ExpenseRows.found(file.getFileName.toString, _, columns))
      .left
      .toOption

  /** The expenses of a table by the `columns` chosen; what others hold is never given. The words of
    * the payments are read only by the [[PaymentColumns]] that are there.
    */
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
      .read(file, sheet, partingOf(columns), bytes)
      .flatMap(ExpenseRows.read(file.getFileName.toString, _, columns))

  private def partingOf(columns: Columns): ExpenseParting =
    ExpenseParting(columns.separator, columns.head, ExpenseRows.names(columns))
