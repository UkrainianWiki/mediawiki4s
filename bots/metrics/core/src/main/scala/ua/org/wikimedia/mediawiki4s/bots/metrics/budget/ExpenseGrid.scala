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
  * as. One that `isUnclear` is a formula without a value, and one that `isCovered` is merged with a
  * cell above, whose value it has.
  */
private[budget] final class ExpenseCell(
    val text: String,
    val date: Option[LocalDate],
    val number: Option[BigDecimal],
    val isUnclear: Boolean,
    val isCovered: Boolean
):

  def isEmpty: Boolean = text.isEmpty && !isUnclear

  /** Whether it is empty or says that there is nothing. */
  def isBlank: Boolean = !isUnclear && PublishedText.isBlank(text)

  /** Whether it has something that is not of the row above. */
  def isOwn: Boolean = !isEmpty && !isCovered

  def covered: ExpenseCell = ExpenseCell(text, date, number, isUnclear, isCovered = true)

  /** As it is shown to a person. */
  def shown: String = date.fold(PublishedText.shortLine(text))(_.toString)

private[budget] object ExpenseCell:

  val Empty: ExpenseCell = ofText("")

  def ofText(text: String): ExpenseCell =
    ExpenseCell(PublishedText.line(text), None, None, isUnclear = false, isCovered = false)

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

  /** The table of a `file`, of a workbook its `sheet`. `names` are the columns chosen, by which the
    * separator of a `.csv` file is known better.
    */
  def read(
      file: Path,
      sheet: Option[String],
      names: Vector[String],
      bytes: Path => Array[Byte]
  ): Either[ExpenseProblem, ExpenseGrid] =
    val name = file.getFileName.toString
    for
      format <- ExpenseFormat.of(name).toRight(NotTable(name))
      content <- ExpenseFile.bytes(file, bytes)
      grid <- format match
        case ExpenseFormat.Xlsx => ofWorkbook(name, content, sheet)
        case ExpenseFormat.Csv  =>
          decoded(name, content.bytes).flatMap(ofCsv(name, _, names))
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

  private def ofCsv(
      name: String,
      content: Decoded,
      names: Vector[String]
  ): Either[ExpenseProblem, ExpenseGrid] =
    val by = separator(content.text, names)
    for
      rows <- records(content.text, by).left.map(Quotes(name, _))
      _ <- swallowing(rows, by).map(at => Quotes(name, at + 1)).toLeft(())
      grid <- of(name, rows, content.notes)
    yield grid

  /** The first row with a cell that holds line breaks and as many separators as a whole row has:
    * two marks that do not belong together have taken the rows between them.
    */
  private def swallowing(rows: Vector[Vector[String]], separator: Char): Option[Int] =
    val width = commonWidth(rows).width
    Option(
      rows.indexWhere(
        _.exists(cell =>
          Break.findFirstIn(cell).isDefined && cell.count(_ == separator) >= width - 1
        )
      )
    ).filter(at => at >= 0 && width > 1)

  private val Break = "[\r\n]".r

  /** How many cells most rows have, of those with several, and how many rows these are. */
  private final case class Width(width: Int, rows: Int)

  private def commonWidth(rows: Vector[Vector[String]]): Width =
    rows
      .map(_.size)
      .filter(_ > 1)
      .groupMapReduce(identity)(_ => 1)(_ + _)
      .map((width, rows) => Width(width, rows))
      .maxByOption(of => (of.rows, of.width))
      .getOrElse(Width(1, 0))

  /** A program may write quotation marks as in a `.csv` file, or as they are. A cell with a tab in
    * it is made by two marks that do not belong together: then each line is a row, so that no mark
    * can take the rows after it.
    */
  private def ofTsv(name: String, content: Decoded): Either[ExpenseProblem, ExpenseGrid] =
    records(content.text, Tab).toOption.filterNot(_.exists(_.exists(_.contains(Tab)))) match
      case Some(rows) => of(name, rows, content.notes)
      case None       =>
        of(
          name,
          simple(content.text.lines.iterator.asScala, Tab),
          content.notes :+ ExpenseNote.MarksAsWritten
        )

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

  /** The rows by which a separator is chosen. */
  private val Looked = 200

  /** How well a separator parts a table: how many of the columns chosen it gives, how many times it
    * stands in the rows of one width, so that the commas of amounts do not part it, and how many
    * words for columns stand in one row.
    */
  private final case class Parting(names: Int, even: Int, words: Int)

  private given Ordering[Parting] = Ordering.by(of => (of.names, of.even, of.words))

  private def separator(text: String, names: Vector[String]): Char =
    val first = text.lines.iterator.asScala.filterNot(_.isBlank).take(Looked).toVector
    Separators.maxBy { by =>
      val rows = records(first.mkString("\n"), by).getOrElse(simple(first.iterator, by))
      val even = commonWidth(rows)
      val lines = rows.take(ExpenseHead.MostAbove).map(line(1, _))
      Parting(
        lines.map(ExpenseHead.count(_, names)).maxOption.getOrElse(0),
        even.rows * (even.width - 1),
        lines.map(ExpenseHead.words).maxOption.getOrElse(0)
      )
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
      _ <- Either.cond(isLookedAt(one), (), NotOpened(name, WorkbookError.TooBig))
      grid <- within(name, linesOf(one), Vector.empty)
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
      isUnclear = cell.value.isBlank && cell.formula.isDefined,
      isCovered = false
    )
