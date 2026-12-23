package ua.org.wikimedia.mediawiki4s.tables

import java.io.{StringWriter, Writer}

/** Rows written as they come: [[emit]] each, then [[finish]] once. A sink is used by one thread. */
trait RowSink[-R]:

  /** Writes the row, or holds it while the format needs to (a text table's sample). */
  def emit(row: R): Unit

  /** Writes what the format still holds and its end, and flushes the writer without closing it. */
  def finish(): Unit

/** A way of writing a table. */
trait TableFormat:

  /** A sink writing to `out`; `onRow` runs once per row, right after that row's text was written to
    * `out`.
    */
  def sink[R](columns: Columns[R], out: Writer, onRow: () => Unit): RowSink[R]

  /** Writes every row to `out` and gives how many were written. */
  final def write[R](columns: Columns[R], rows: IterableOnce[R], out: Writer): Int =
    val counter = Counter()
    val rowSink = sink(columns, out, counter.add)
    rows.iterator.foreach(rowSink.emit)
    rowSink.finish()
    counter.count

  /** The table's text. */
  final def text[R](columns: Columns[R], rows: IterableOnce[R]): String =
    val out = StringWriter()
    val _ = write(columns, rows, out)
    out.toString

/** Counts the rows of one write, on one thread. */
private final class Counter:
  private var counted = 0 // scalafix:ok DisableSyntax.var
  val add: () => Unit = () => counted += 1
  def count: Int = counted
