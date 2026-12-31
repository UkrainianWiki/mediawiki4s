package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.charset.{CharacterCodingException, Charset}
import java.nio.file.Path
import java.time.LocalDate

import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{
  CellRef,
  Sheet,
  SheetCell,
  Workbook,
  WorkbookError
}

/** A cell of a table: its `text` on one line, and the `date` or the `number` that a workbook has it
  * as, beside which it may show `marks`, of money. One that `isUnclear` is a formula without a
  * value, and one that `isCovered` is merged with a cell above, whose value it has.
  */
private[budget] final class ExpenseCell(
    val text: String,
    val date: Option[LocalDate],
    val number: Option[BigDecimal],
    val marks: Vector[String],
    val isUnclear: Boolean,
    val isCovered: Boolean
):

  def isEmpty: Boolean = text.isEmpty && !isUnclear

  /** Whether it is empty or says that there is nothing. */
  def isBlank: Boolean = !isUnclear && PublishedText.isBlank(text)

  /** Whether it has something that is not of the row above. */
  def isOwn: Boolean = !isEmpty && !isCovered

  def covered: ExpenseCell = ExpenseCell(text, date, number, marks, isUnclear, isCovered = true)

  /** As it is shown to a person. */
  def shown: String = date.fold(PublishedText.shortLine(text))(_.toString)

private[budget] object ExpenseCell:

  val Empty: ExpenseCell = ofText("")

  def ofText(text: String): ExpenseCell =
    ExpenseCell(
      PublishedText.line(text),
      None,
      None,
      Vector.empty,
      isUnclear = false,
      isCovered = false
    )

/** A row with something in it; `at` is its number as a spreadsheet program shows it. */
private[budget] final class ExpenseLine(val at: Int, val cells: Map[Int, ExpenseCell]):

  def cell(column: Int): ExpenseCell = cells.getOrElse(column, ExpenseCell.Empty)

private[budget] object ExpenseLine:

  def of(at: Int, cells: Vector[String]): ExpenseLine =
    ExpenseLine(
      at,
      cells.zipWithIndex
        .map((text, column) => column -> ExpenseCell.ofText(text))
        .filterNot((_, cell) => cell.isEmpty)
        .toMap
    )

/** All cells of a table, of a `.csv` file parted by its `separator`. They may name people, so that
  * nothing here can be printed: these are no case classes.
  */
private[budget] final class ExpenseGrid(
    val lines: Vector[ExpenseLine],
    val separator: Option[Separator],
    val notes: Vector[ExpenseNote]
):

  /** The columns that have something. */
  val columns: Vector[Int] =
    lines.foldLeft(Set.empty[Int])((before, line) => before ++ line.cells.keySet).toVector.sorted

private[budget] object ExpenseGrid:

  import ExpenseProblem.*

  /** The table of a `file`, of a workbook its `sheet`, of a `.csv` file as `by` tells to part it.
    */
  def read(
      file: Path,
      sheet: Option[String],
      by: ExpenseParting,
      bytes: Path => Array[Byte]
  ): Either[ExpenseProblem, ExpenseGrid] =
    val name = file.getFileName.toString
    for
      format <- ExpenseFormat.of(name).toRight(NotTable(name))
      content <- ExpenseFile.bytes(file, bytes)
      grid <- format match
        case ExpenseFormat.Xlsx => ofWorkbook(name, content, sheet)
        case ExpenseFormat.Csv  =>
          decoded(name, content.bytes).flatMap(ofCsv(name, _, by))
        case ExpenseFormat.Tsv =>
          decoded(name, content.bytes).flatMap(ofTsv(name, _))
      _ <- Either.cond(grid.lines.nonEmpty, (), NoTable(name))
    yield grid

  private final case class Decoded(text: String, notes: Vector[ExpenseNote])

  private val Cyrillic = "windows-1251"

  /** Of a file in two bytes a letter, which is neither of the encodings. */
  private val NoLetter = '\u0000'

  private def decoded(name: String, bytes: Array[Byte]): Either[ExpenseProblem, Decoded] =
    val read =
      try
        Decoded(
          InputFile.unmarked(UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString),
          Vector.empty
        )
      catch
        case _: CharacterCodingException =>
          Decoded(String(bytes, Charset.forName(Cyrillic)), Vector(ExpenseNote.Windows1251))
    Either.cond(!read.text.contains(NoLetter), read, NotText(name))

  private def ofCsv(
      name: String,
      content: Decoded,
      by: ExpenseParting
  ): Either[ExpenseProblem, ExpenseGrid] =
    for
      separator <- by.separator(content.text).toRight(WhichSeparator(name))
      rows <- ExpenseRecords.quoted(content.text, separator.sign).left.map(Quotes(name, _))
      _ <- swallowing(rows, separator.sign).map(at => Quotes(name, at + 1)).toLeft(())
      grid <- of(name, rows, Some(separator), content.notes)
    yield grid

  /** The first row with a cell that holds line breaks and as many separators as a whole row has:
    * two marks that do not belong together have taken the rows between them.
    */
  private def swallowing(rows: Vector[Vector[String]], separator: Char): Option[Int] =
    val width = ExpenseRecords.commonWidth(rows).width
    Option(
      rows.indexWhere(
        _.exists(cell =>
          Break.findFirstIn(cell).isDefined && cell.count(_ == separator) >= width - 1
        )
      )
    ).filter(at => at >= 0 && width > 1)

  private val Break = "[\r\n]".r

  /** A program may write quotation marks as in a `.csv` file, or as they are. A cell with a tab in
    * it is made by two marks that do not belong together: then each line is a row, so that no mark
    * can take the rows after it.
    */
  private def ofTsv(name: String, content: Decoded): Either[ExpenseProblem, ExpenseGrid] =
    val tab = Separator.Tab.sign
    ExpenseRecords
      .quoted(content.text, tab)
      .toOption
      .filterNot(_.exists(_.exists(_.contains(tab)))) match
      case Some(rows) => of(name, rows, None, content.notes)
      case None       =>
        of(
          name,
          ExpenseRecords.plain(content.text.lines.iterator.asScala, tab),
          None,
          content.notes :+ ExpenseNote.MarksAsWritten
        )

  private def of(
      name: String,
      rows: Vector[Vector[String]],
      separator: Option[Separator],
      notes: Vector[ExpenseNote]
  ): Either[ExpenseProblem, ExpenseGrid] =
    val lines = rows.iterator.zipWithIndex
      .map((cells, before) => ExpenseLine.of(before + 1, cells))
      .filter(_.cells.nonEmpty)
      .toVector
    within(name, ExpenseGrid(lines, separator, notes))

  private def within(name: String, grid: ExpenseGrid): Either[ExpenseProblem, ExpenseGrid] =
    // One more for the headings.
    Either.cond(grid.lines.sizeIs <= MostRows + 1, grid, TooManyRows(name))

  private def ofWorkbook(
      name: String,
      content: ExpenseBytes,
      sheet: Option[String]
  ): Either[ExpenseProblem, ExpenseGrid] =
    for
      sheets <- Workbook
        .read(content.bytes)
        .left
        .map(why =>
          if why == WorkbookError.TooBig then BigWorkbook(name)
          else if content.isFresh then Changing(name)
          else NotOpened(name, why)
        )
      one <- chosen(name, sheets, sheet)
      _ <- Either.cond(isLookedAt(one), (), BigWorkbook(name))
      grid <- within(name, ExpenseGrid(linesOf(one), None, Vector.empty))
    yield grid

  private def chosen(
      name: String,
      sheets: Vector[Sheet],
      sheet: Option[String]
  ): Either[ExpenseProblem, Sheet] =
    sheet match
      case Some(wanted) => sheets.find(_.name == wanted).toRight(NoSheet(name, wanted))
      case None         =>
        sheets.filter(_.cells.nonEmpty) match
          case Vector(one) => Right(one)
          case Vector()    => Left(NoTable(name))
          case several     => Left(WhichSheet(name, several.map(_.name)))

  /** Of merged cells, all ranges together. */
  private val MostMerged = 1_000_000L

  private def isLookedAt(sheet: Sheet): Boolean =
    sheet.merged.map(_.size.min(sheet.cells.size)).sum <= MostMerged

  /** What stands under merged cells is not shown, and so left out; the rows below the first of a
    * range have its value, as a person sees it.
    */
  private def linesOf(sheet: Sheet): Vector[ExpenseLine] =
    val shown = sheet.cells -- hidden(sheet)
    val rows = shown.keysIterator.map(_.row).toSet
    val own = shown.toVector.map((at, cell) => at -> ofSheet(cell))
    val covered =
      for
        range <- sheet.merged.filter(_.isTall)
        cell <- shown.get(range.first).toVector
        below = range.first.row + 1 to range.last.row
        row <- if below.size <= rows.size then below.filter(rows) else rows.filter(below.contains)
      yield CellRef(range.first.column, row) -> ofSheet(cell).covered
    (own ++ covered)
      .filterNot((_, cell) => cell.isEmpty)
      .groupMap((at, _) => at.row)((at, cell) => at.column -> cell)
      .map((row, cells) => ExpenseLine(row + 1, cells.toMap))
      .toVector
      .sortBy(_.at)

  private def hidden(sheet: Sheet): Vector[CellRef] =
    sheet.merged.flatMap { range =>
      val inside =
        if range.size <= sheet.cells.size then range.cells
        else sheet.cells.keysIterator.filter(range.contains).toVector
      inside.filterNot(_ == range.first)
    }

  private val Number = """-?[0-9]{1,20}(?:\.[0-9]{1,20})?""".r

  private def ofSheet(cell: SheetCell): ExpenseCell =
    val isNumber = cell.date.isEmpty && !cell.isNumberAsText && Number.matches(cell.value)
    ExpenseCell(
      PublishedText.line(cell.value),
      cell.date,
      Option.when(isNumber)(BigDecimal(cell.value)),
      cell.units,
      isUnclear = cell.value.isBlank && cell.formula.isDefined,
      isCovered = false
    )
