package ua.org.wikimedia.mediawiki4s.tables.json

import java.io.Writer

import ua.org.wikimedia.mediawiki4s.tables.{Columns, RowSink, TableFormat}

/** JSON lines: one compact object (or value) a line; nothing for no rows. */
object JsonLines extends TableFormat:

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    Lines(out, onRow, (row: R) => JsonCell.row(columns, row))

  /** JSON values written as they are, one a line. */
  def values(out: Writer, onRow: () => Unit): RowSink[ujson.Value] =
    Lines(out, onRow, (value: ujson.Value) => ujson.write(value))

  private final class Lines[R](out: Writer, onRow: () => Unit, json: R => String)
      extends RowSink[R]:
    def emit(row: R): Unit =
      out.write(json(row) + "\n")
      onRow()
    def finish(): Unit = out.flush()
