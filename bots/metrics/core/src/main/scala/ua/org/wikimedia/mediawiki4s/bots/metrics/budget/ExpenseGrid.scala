package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.charset.{CharacterCodingException, Charset}
import java.nio.file.Path
import java.time.LocalDate
import java.util.regex.Pattern

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using

import de.siegmar.fastcsv.reader.{CsvParseException, CsvReader, FieldMismatchStrategy}
import ua.org.wikimedia.mediawiki4s.bots.metrics.InputFile
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*

/** A cell of a table: its `text` on one line, and the `date` or the `number` that a workbook has it
  * as. One that `isUnclear` has no value that can be trusted: a formula without one, or a cell that
  * is merged with those below.
  */
private[budget] final class ExpenseCell(
    val text: String,
    val date: Option[LocalDate],
    val number: Option[BigDecimal],
    val isUnclear: Boolean
):

  def isEmpty: Boolean = text.isEmpty && !isUnclear

  /** As it is shown to a person. */
  def shown: String = date.fold(PublishedText.shortLine(text))(_.toString)

private[budget] object ExpenseCell:

  val Empty: ExpenseCell = ofText("")

  def ofText(text: String): ExpenseCell =
    ExpenseCell(PublishedText.line(text), None, None, isUnclear = false)

/** A row with something in it; `at` is its number as a spreadsheet program shows it. */
private[budget] final class ExpenseLine(val at: Int, val cells: Map[Int, ExpenseCell]):

  def cell(column: Int): ExpenseCell = cells.getOrElse(column, ExpenseCell.Empty)

/** All cells of a table. They may name people, so that nothing here can be printed: these are no
  * case classes.
  */
private[budget] final class ExpenseGrid(
    val lines: Vector[ExpenseLine],
    val notes: Vector[ExpenseNote]
):

  /** The columns that have something. */
  val columns: Vector[Int] =
    lines.foldLeft(Set.empty[Int])((before, line) => before ++ line.cells.keySet).toVector.sorted

private[budget] object ExpenseGrid:

  import ExpenseProblem.*

  /** The table of a `file`, of a workbook its `sheet`. */
  def read(
      file: Path,
      sheet: Option[String],
      bytes: Path => Array[Byte]
  ): Either[ExpenseProblem, ExpenseGrid] =
    val name = file.getFileName.toString
    for
      format <- ExpenseFormat.of(name).toRight(NotTable(name))
      content <- ExpenseFile.bytes(file, bytes)
      grid <- format match
        case ExpenseFormat.Xlsx => ofWorkbook(name, content, sheet)
        case ExpenseFormat.Csv  =>
          decoded(name, content.bytes).flatMap(ofCsv(name, _))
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

  private val Tab = '\t'
  private val Separators = Vector(';', ',', Tab)

  private def ofCsv(name: String, content: Decoded): Either[ExpenseProblem, ExpenseGrid] =
    records(content.text, separator(content.text)).left
      .map(Quotes(name, _))
      .flatMap(of(name, _, content.notes))

  /** A program may write quotation marks as in a `.csv` file, or as they are: then each line is a
    * row, so that no mark can take the rows after it.
    */
  private def ofTsv(name: String, content: Decoded): Either[ExpenseProblem, ExpenseGrid] =
    val rows =
      records(content.text, Tab).getOrElse(simple(content.text.lines.iterator.asScala, Tab))
    of(name, rows, content.notes)

  private def of(
      name: String,
      rows: Iterable[Vector[String]],
      notes: Vector[ExpenseNote]
  ): Either[ExpenseProblem, ExpenseGrid] =
    val lines = rows.iterator.zipWithIndex
      .map((cells, before) => line(before + 1, cells))
      .filter(_.cells.nonEmpty)
      .toVector
    within(name, lines, notes)

  private def within(
      name: String,
      lines: Vector[ExpenseLine],
      notes: Vector[ExpenseNote]
  ): Either[ExpenseProblem, ExpenseGrid] =
    // One more for the headings.
    Either.cond(lines.sizeIs <= MostRows + 1, ExpenseGrid(lines, notes), TooManyRows(name))

  private def line(at: Int, cells: Vector[String]): ExpenseLine =
    ExpenseLine(
      at,
      cells.zipWithIndex
        .map((text, column) => column -> ExpenseCell.ofText(text))
        .filterNot((_, cell) => cell.isEmpty)
        .toMap
    )

  /** The separator that gives the best row of headings. */
  private def separator(text: String): Char =
    val first =
      text.lines.iterator.asScala.filterNot(_.isBlank).take(ExpenseHead.MostAbove).toVector
    Separators.maxBy { by =>
      val lines = simple(first.iterator, by).map(line(1, _)).filter(_.cells.nonEmpty)
      ExpenseHead.score(lines)
    }

  private def simple(lines: Iterator[String], separator: Char): Vector[Vector[String]] =
    val by = Pattern.quote(separator.toString)
    lines.map(_.split(by, -1).toVector.map(InputFile.unquoted)).toVector

  /** The records of a text, blank ones too, or the number of the first that has quotation marks
    * which do not match.
    */
  private def records(text: String, separator: Char): Either[Int, Vector[Vector[String]]] =
    val read = mutable.ArrayBuffer.empty[Vector[String]]
    val reader = CsvReader
      .builder()
      .fieldSeparator(separator)
      .skipEmptyLines(false)
      .extraFieldStrategy(FieldMismatchStrategy.IGNORE)
      .missingFieldStrategy(FieldMismatchStrategy.IGNORE)
      .allowUnclosedQuote(false)
      .ofCsvRecord(text)
    try
      Using.resource(reader)(_.iterator.asScala.foreach(read += _.getFields.asScala.toVector))
      Right(read.toVector)
    catch case _: CsvParseException => Left(read.size + 1)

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
          if content.isFresh && why != WorkbookError.TooBig then Changing(name)
          else NotOpened(name, why)
        )
      one <- chosen(name, sheets, sheet)
      hidden <- covered(one).toRight(NotOpened(name, WorkbookError.TooBig))
      lines = linesOf(one, hidden)
      grid <- within(name, lines, Vector.empty)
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

  /** The cells that others are shown over; `None` where they are too many to be looked at. */
  private def covered(sheet: Sheet): Option[Set[CellRef]] =
    val cells = sheet.cells.size
    Option.when(sheet.merged.map(_.size.min(cells)).sum <= MostMerged) {
      sheet.merged
        .flatMap(range =>
          val inside =
            if range.size <= cells then range.cells
            else sheet.cells.keysIterator.filter(range.contains).toVector
          inside.filterNot(_ == range.first)
        )
        .toSet
    }

  private def linesOf(sheet: Sheet, hidden: Set[CellRef]): Vector[ExpenseLine] =
    val tall = sheet.merged.filter(_.isTall).map(_.first).toSet
    sheet.cells.iterator
      .filterNot((at, _) => hidden(at))
      .map((at, cell) => at -> ofSheet(cell, tall(at)))
      .filterNot((_, cell) => cell.isEmpty)
      .toVector
      .groupMap((at, _) => at.row)((at, cell) => at.column -> cell)
      .map((row, cells) => ExpenseLine(row + 1, cells.toMap))
      .toVector
      .sortBy(_.at)

  private val Number = """-?[0-9]{1,20}(?:\.[0-9]{1,20})?""".r

  private def ofSheet(cell: SheetCell, isTall: Boolean): ExpenseCell =
    val lacksValue = cell.value.isBlank && cell.formula.isDefined
    val isNumber = cell.date.isEmpty && !cell.isNumberAsText && Number.matches(cell.value)
    ExpenseCell(
      PublishedText.line(cell.value),
      cell.date,
      Option.when(isNumber)(BigDecimal(cell.value)),
      lacksValue || (isTall && !cell.value.isBlank)
    )
