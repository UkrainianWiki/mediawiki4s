package ua.org.wikimedia.mediawiki4s.tables.csv

import java.io.{PushbackReader, Reader, Writer}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.Using

import de.siegmar.fastcsv.reader.*
import de.siegmar.fastcsv.writer.{CsvWriter, LineDelimiter}
import ua.org.wikimedia.mediawiki4s.tables.*

/** What ends a CSV line: CRLF, as RFC 4180 writes it, or LF for a terminal. */
enum LineEnd:
  case Crlf, Lf

/** Comma-separated values (RFC 4180) through FastCSV: a header record, then a record per row, a
  * field quoted only where it must be. A field that starts with `#` is not quoted (the comment
  * character is U+0000, as wlxjury has it). With `neutraliseFormulas` a text cell that a
  * spreadsheet would read as a formula gets a leading `'` ([[Formulas]]), and so does such a
  * header; a number never does.
  */
final case class Csv(options: Csv.Options) extends TableFormat:

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    // Unbuffered: a record is in `out` when `onRow` runs; the caller buffers `out`.
    val writer = CsvWriter
      .builder()
      .fieldSeparator(Csv.Separator)
      .quoteCharacter(Csv.QuoteChar)
      .commentCharacter(Csv.NoComment)
      .lineDelimiter(options.lineEnd match
        case LineEnd.Crlf => LineDelimiter.CRLF
        case LineEnd.Lf   => LineDelimiter.LF)
      .bufferSize(0)
      .build(out)
    val _ = writer.writeRecord(
      columns.headers.map(header =>
        if options.neutraliseFormulas then Formulas.neutralised(header) else header
      )*
    )
    new RowSink[R]:
      def emit(row: R): Unit =
        val _ = writer.writeRecord(columns.columns.map(column => field(column.cell(row)))*)
        onRow()
      def finish(): Unit = out.flush()

  private def field(cell: Cell): String =
    val text = Plain.text(cell)
    if options.neutraliseFormulas && !Csv.isNumber(cell) then Formulas.neutralised(text) else text

object Csv:

  /** How a CSV is written.
    *
    * @param lineEnd
    *   what ends a line
    * @param neutraliseFormulas
    *   whether text cells are kept from being read as formulas
    */
  final case class Options(lineEnd: LineEnd, neutraliseFormulas: Boolean)

  object Options:

    /** A file: CRLF, cells as they are. */
    val Files: Options = Options(LineEnd.Crlf, false)

    /** An export for spreadsheets: CRLF, formulas neutralised. */
    val Spreadsheets: Options = Options(LineEnd.Crlf, true)

  private val Separator = ','
  private val QuoteChar = '"'
  private val NoComment = '\u0000'
  private val LineInMessage = "line (\\d+)".r

  private def isNumber(cell: Cell): Boolean = cell match
    case Cell.Whole(_) | Cell.Decimal(_)  => true
    case Cell.PageLink(_, _, Some(label)) => isNumber(label)
    case _                                => false

  /** What `use` makes of a CSV's records, or why it cannot be read, naming `file`: the first record
    * left after comments (and, as `options` say, lines of unquoted blanks and commas only) is the
    * header, a byte-order mark at the start dropped and its names trimmed, checked against `fields`
    * before any record; extra and missing cells are allowed. The reader is closed after `use`. A
    * file that is not valid CSV (an unclosed quote) fails with the line FastCSV names.
    */
  def records[A](in: Reader, file: String, fields: Seq[Field[?]], options: ReadOptions)(
      use: Iterator[Record] => A
  ): Either[ReadError, A] =
    val builder = CsvReader
      .builder()
      .fieldSeparator(Separator)
      .quoteCharacter(QuoteChar)
      .commentStrategy(if options.comment.isDefined then CommentStrategy.SKIP
      else CommentStrategy.NONE)
      .skipEmptyLines(options.skipBlank)
      .extraFieldStrategy(FieldMismatchStrategy.IGNORE)
      .missingFieldStrategy(FieldMismatchStrategy.IGNORE)
      .allowUnclosedQuote(false)
    options.comment.foreach(c => builder.commentCharacter(c))
    // The lines of the records with a quoted field, so a quoted blank is not taken for a blank line.
    val quoted = mutable.Set.empty[Long]
    val marking = new FieldModifier:
      override def modify(line: Long, index: Int, isQuoted: Boolean, field: String): String =
        if isQuoted then quoted += line
        field
    val handler = CsvRecordHandler.builder().fieldModifier(marking).build()
    def blank(row: CsvRecord): Boolean =
      val wasQuoted = quoted.remove(row.getStartingLineNumber)
      options.skipBlank && !wasQuoted && row.getFields.asScala.forall(_.isBlank)
    try
      Using.resource(builder.build(handler, withoutMark(in))) { reader =>
        val rows = reader.iterator().asScala.filterNot(blank)
        if !rows.hasNext then Right(use(Iterator.empty))
        else
          val header = rows.next().getFields.asScala.toVector.map(_.trim)
          Headers
            .check(header, fields, file)
            .map(_ =>
              use(
                rows.map(row =>
                  Record.of(file, row.getStartingLineNumber, header, row.getFields.asScala.toVector)
                )
              )
            )
      }
    catch
      case error: CsvParseException =>
        Left(ReadError(file, lineOf(error), None, s"not CSV: ${error.getMessage}"))

  /** `in` without the byte-order mark it may start with. */
  private def withoutMark(in: Reader): Reader =
    val pushback = PushbackReader(in)
    val first = pushback.read()
    if first >= 0 && first.toChar.toString != Headers.ByteOrderMark then pushback.unread(first)
    pushback

  /** The line FastCSV names in its message, or in its cause's. */
  private def lineOf(error: Throwable): Option[Long] =
    Iterator
      .iterate(Option(error))(_.flatMap(e => Option(e.getCause)))
      .takeWhile(_.isDefined)
      .flatten
      .flatMap(e => Option(e.getMessage))
      .flatMap(message => LineInMessage.findFirstMatchIn(message).map(_.group(1).toLong))
      .nextOption()
