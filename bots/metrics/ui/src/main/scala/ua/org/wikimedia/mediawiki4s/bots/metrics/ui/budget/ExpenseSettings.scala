package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.budget

import java.nio.file.Path

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement.*
import upickle.default.ReadWriter

/** The [[Columns]] of a table as the page and `project.json` name them: `head` is the row of the
  * headings, [[ColumnsView.NoHead]] where the table has none and `None` where the bot finds them by
  * their words, and `received` the column of the money received where the payments have a column of
  * their own. The words of the others are constants of [[ColumnsView$ ColumnsView]]. Without a
  * `line` a person puts the payments on lines. The last six are the headings of the columns by
  * which a payment is known; what the accounts' columns have is only compared, and in no answer.
  */
final case class ColumnsView(
    head: Option[Int],
    separator: Option[String],
    date: String,
    amount: String,
    line: Option[String],
    currency: Option[String],
    inFund: Option[String],
    fund: Option[String],
    year: Option[String],
    payments: Option[String],
    received: Option[String],
    dates: Option[String],
    trueDates: Option[String],
    decimal: Option[String],
    payee: Option[String],
    purpose: Option[String],
    taxNumber: Option[String],
    document: Option[String],
    ownAccount: Option[String],
    otherAccount: Option[String]
) derives ReadWriter:

  /** The columns, or `None` where one of the words is not known. */
  private[ui] def columns: Option[Columns] =
    import ColumnsView.*
    for
      parted <- known(separator, SeparatorWords)
      paid <- known(payments, PaymentWords(received))
      _ <- Option.when(received.isEmpty || payments.contains(OwnColumn))(())
      order <- known(dates, DateWords)
      right <- known(trueDates, TrueDateWords)
      point <- known(decimal, DecimalWords)
      _ <- Option.when(head.forall(_ >= NoHead))(())
    yield Columns(
      headOf(head),
      parted,
      date,
      amount,
      line,
      currency,
      inFund,
      fund,
      year,
      paid,
      order,
      right,
      point,
      PaymentColumns(payee, purpose, taxNumber, document, ownAccount, otherAccount)
    )

  /** The same with no column chosen, for a person to choose them again. */
  private[ui] def again: ColumnsView = ColumnsView(
    head = head,
    separator = separator,
    date = "",
    amount = "",
    line = None,
    currency = None,
    inFund = None,
    fund = None,
    year = None,
    payments = None,
    received = None,
    dates = None,
    trueDates = None,
    decimal = None,
    payee = None,
    purpose = None,
    taxNumber = None,
    document = None,
    ownAccount = None,
    otherAccount = None
  )

  private[ui] def isAgain: Boolean = this == again

object ColumnsView:

  /** The columns that tables chosen by an earlier version lack. */
  private[ui] val Later: Vector[String] =
    Vector("payee", "purpose", "taxNumber", "document", "ownAccount", "otherAccount")

  /** In the place of the row of the headings. */
  val NoHead: Int = 0

  private val OwnColumn = "own-column"

  private val SeparatorWords = Vector(
    "semicolon" -> Separator.Semicolon,
    "comma" -> Separator.Comma,
    "tab" -> Separator.Tab
  )
  private def PaymentWords(received: Option[String]) = Vector(
    "positive" -> Payments.Positive,
    "negative" -> Payments.Negative,
    OwnColumn -> Payments.OwnColumn(received)
  )
  private val DateWords =
    Vector("day-first" -> DateOrder.DayFirst, "month-first" -> DateOrder.MonthFirst)
  private val TrueDateWords =
    Vector("right" -> TrueDates.Right, "turned" -> TrueDates.Turned)
  private val DecimalWords = Vector("point" -> '.', "comma" -> ',')

  val Separators: Vector[String] = SeparatorWords.map((word, _) => word)
  val PaymentKinds: Vector[String] = PaymentWords(None).map((word, _) => word)
  val DateOrders: Vector[String] = DateWords.map((word, _) => word)
  val TrueDateKinds: Vector[String] = TrueDateWords.map((word, _) => word)
  val Decimals: Vector[String] = DecimalWords.map((word, _) => word)

  /** What a word that may be left out means; `None` for one that is not known. */
  private def known[A](word: Option[String], words: Vector[(String, A)]): Option[Option[A]] =
    word.fold(Some(None))(of => words.collectFirst { case (`of`, meant) => Some(meant) })

  private def wordOf[A](of: A, words: Vector[(String, A)]): Option[String] =
    words.collectFirst { case (word, `of`) => word }

  private[ui] def headOf(head: Option[Int]): Option[HeadRow] =
    head.map(row => if row == NoHead then HeadRow.Nowhere else HeadRow.At(row))

  private[ui] def rowOf(head: Option[HeadRow]): Option[Int] = head.map {
    case HeadRow.At(row) => row
    case HeadRow.Nowhere => NoHead
  }

  private[ui] def separatorOf(word: Option[String]): Option[Option[Separator]] =
    known(word, SeparatorWords)

  private[ui] def wordOf(separator: Separator): Option[String] = wordOf(separator, SeparatorWords)

/** A table of expenses that a person chose: a `file` of the project's folder, in a workbook a
  * `sheet`, which may be left out where it has one alone. `fund` is the id of the fund, and
  * `currency` the table's own, for the rows that tell no other. `replaces` are the
  * [[ExpenseTableAsked.name names]] of the tables in whose place it stands.
  */
final case class ExpenseTableAsked(
    file: String,
    sheet: Option[String],
    fund: Option[String],
    currency: Option[String],
    replaces: Vector[String],
    columns: ColumnsView
) derives ReadWriter:

  /** By which the tables are told apart: the file's name, with the sheet's after a stroke, which no
    * name of a file has.
    */
  private[ui] def name: String = sheet.fold(file)(of => s"$file / $of")

  /** Whether the `other` has the same columns of the same file. */
  private[ui] def isSame(other: ExpenseTableAsked): Boolean =
    file == other.file && sheet == other.sheet && columns == other.columns

  /** The same with its columns to be chosen again. */
  private[ui] def again: ExpenseTableAsked = copy(columns = columns.again)

  /** The sheet that is told of a workbook; a text has none. */
  private def sheetOf: Option[String] = sheet.filterNot(_ => ExpenseTable.isPlainText(file))

object ExpenseTableAsked:

  /** The tables of the settings, also those that an earlier version wrote. It took a payment for
    * the headings where a person said so: what it wrote of that goes no further.
    */
  private[ui] def kept(json: ujson.Value): Vector[ExpenseTableAsked] =
    val whole = ujson.copy(json)
    for
      table <- whole.arr
      columns = table("columns").obj
      key <- ColumnsView.Later
      if !columns.contains(key)
    do columns(key) = ujson.Null
    upickle.default
      .read[Vector[ExpenseTableAsked]](whole)
      .map(of => if of.columns.columns.exists(_.areOfPayment) then of.again else of)

  /** Whether one of the `tables` may be there twice, so that every expense would count twice: the
    * same sheet of a file, or a file without its sheet, which may be any, beside another of it.
    * `place` tells names of one file.
    */
  private[ui] def isTwice(tables: Vector[ExpenseTableAsked])(place: String => Path): Boolean =
    tables
      .groupMap(of => place(of.file))(_.sheetOf)
      .values
      .exists(sheets => sheets.distinct != sheets || sheets.sizeIs > 1 && sheets.contains(None))

/** The tables that `project.json` names, or why it names none that can be used. The `version` is of
  * what it has there, empty for nothing.
  */
private[ui] final case class ExpenseSettings(
    version: String,
    tables: Either[String, Vector[ExpenseTableAsked]]
)
