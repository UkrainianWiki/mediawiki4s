package ua.org.wikimedia.mediawiki4s.tables

import java.io.Writer

/** Tab-separated values (IANA's `text/tab-separated-values`): a header line, then a line per row,
  * each ending in `\n`. A cell cannot hold a tab or a line break, so a tab, CR or LF in a cell is
  * written as a space. Read back by header with [[records]].
  */
object Tsv extends TableFormat:

  private val Tab = "\t"
  private val LineEnd = "\n"
  private val Breaks = "[\t\r\n]".r

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    line(out, columns.headers)
    new RowSink[R]:
      def emit(row: R): Unit =
        line(out, columns.columns.map(column => Plain.text(column.cell(row))))
        onRow()
      def finish(): Unit = out.flush()

  private def line(out: Writer, cells: Vector[String]): Unit =
    out.write(cells.map(Breaks.replaceAllIn(_, " ")).mkString(Tab) + LineEnd)

  /** The records of a file's lines, or why its header cannot be read, naming `file`. A byte-order
    * mark at the start and a CR at a line's end are dropped; blank lines and comment lines are
    * skipped as `options` say; the first line left is the header, its names trimmed, checked
    * against `fields` before any record (a file without one has no records); a record's line is the
    * file's, from 1.
    */
  def records(
      lines: Iterator[String],
      file: String,
      fields: Seq[Field[?]],
      options: ReadOptions
  ): Either[ReadError, Iterator[Record]] =
    val kept = lines.zipWithIndex
      .map((text, index) => Line(index + 1L, cleaned(text, index == 0)))
      .filterNot(line => skipped(line.text, options))
    if !kept.hasNext then Right(Iterator.empty)
    else
      val header = split(kept.next().text).map(_.trim)
      Headers
        .check(header, fields, file)
        .map(_ => kept.map(line => Record.of(file, line.number, header, split(line.text))))

  private final case class Line(number: Long, text: String)

  private def cleaned(text: String, first: Boolean): String =
    (if first then text.stripPrefix(Headers.ByteOrderMark) else text).stripSuffix("\r")

  private def skipped(text: String, options: ReadOptions): Boolean =
    (options.skipBlank && text.isBlank) || options.comment.exists(c => text.startsWith(c.toString))

  private def split(text: String): Vector[String] = text.split(Tab, -1).toVector
