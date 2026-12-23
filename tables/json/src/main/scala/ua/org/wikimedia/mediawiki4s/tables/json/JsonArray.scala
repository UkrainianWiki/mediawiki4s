package ua.org.wikimedia.mediawiki4s.tables.json

import java.io.Writer

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.tables.{Columns, RowSink, TableFormat}

/** One JSON array, a row a line: each row is held until the next shows whether it takes a comma;
  * `[]` for no rows.
  */
object JsonArray extends TableFormat:

  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R] =
    Elements(out, onRow, (row: R) => JsonCell.row(columns, row))

  /** JSON values written as they are, in one array. */
  def values(out: Writer, onRow: () => Unit): RowSink[ujson.Value] =
    Elements(out, onRow, (value: ujson.Value) => ujson.write(value))

  private val Comma = ","
  private val LineEnd = "\n"

  private final class Elements[R](out: Writer, onRow: () => Unit, json: R => String)
      extends RowSink[R]:
    private val held = mutable.ArrayBuffer.empty[String]

    def emit(row: R): Unit =
      if held.isEmpty then out.write("[" + LineEnd)
      else
        out.write(held.remove(0) + Comma + LineEnd)
        onRow()
      held += json(row)

    def finish(): Unit =
      if held.isEmpty then out.write("[]" + LineEnd)
      else
        out.write(held.remove(0) + LineEnd)
        onRow()
        out.write("]" + LineEnd)
      out.flush()
