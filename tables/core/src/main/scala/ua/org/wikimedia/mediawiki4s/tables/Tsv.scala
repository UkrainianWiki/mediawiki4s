package ua.org.wikimedia.mediawiki4s.tables

import java.io.Writer

/** Tab-separated values (IANA's `text/tab-separated-values`): a header line, then a line per row,
  * each ending in `\n`. A cell cannot hold a tab or a line break, so a tab, CR or LF in a cell is
  * written as a space.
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
