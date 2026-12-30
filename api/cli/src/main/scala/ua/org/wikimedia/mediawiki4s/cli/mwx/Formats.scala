package ua.org.wikimedia.mediawiki4s.cli.mwx

import java.io.Writer

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.tables.csv.{Csv, LineEnd}
import ua.org.wikimedia.mediawiki4s.tables.json.{JsonArray, JsonColumns, JsonLines}
import ua.org.wikimedia.mediawiki4s.tables.{RowSink, TableFormat, TextTable}

/** How rows are written to stdout, through [[Io.out]] only, in the shared tables' formats. */
private[mediawiki4s] object Formats:

  /** `-o` when given, else a table in a terminal and JSON lines otherwise. */
  def chosen(output: Option[Output], io: Io): Output =
    output.getOrElse(if io.terminal then Output.Table else Output.Jsonl)

  /** Writes `rows` in `output` and gives how many reached stdout. */
  def write(output: Output, rows: Iterator[ujson.Value], io: Io): Int =
    val sink = Sink(output, io)
    rows.foreach(sink.emit)
    sink.finish()

  /** Rows written as they come: [[emit]] each, then [[finish]] once, which closes what the format
    * needs closed (the array of `json`, a table shorter than its sample) and gives the count: the
    * rows written to stdout, not those whose line was lost to a failed stdout ([[Io.outFailed]]),
    * nor those a format still held when it failed.
    */
  trait Sink:
    def emit(row: ujson.Value): Unit
    def finish(): Int

  object Sink:

    /** The sink of `output` on `io`. */
    def apply(output: Output, io: Io): Sink = output match
      case Output.Jsonl => Values(io, JsonLines.values)
      case Output.Json  => Values(io, JsonArray.values)
      case Output.Table => Columned(io, TextTable(Some(io.width)), false)
      case Output.Csv   => Columned(io, Csv(Csv.Options(LineEnd.Lf, false)), true)

  /** Told on stderr, once, by a table or CSV whose first row has no field to make a column of. */
  val NoColumns: String = "no columns: the first row has no fields; -o jsonl shows the rows"

  /** Counts a row whose line was just given to stdout, unless stdout has failed: its line, or an
    * earlier one, was lost. Used by one thread, the run's.
    */
  private final class Count(io: Io):
    private var count = 0 // scalafix:ok DisableSyntax.var
    val wrote: () => Unit = () => if !io.outFailed then count += 1
    def total: Int = count

  /** JSON values as they are. */
  private final class Values(
      io: Io,
      open: (Writer, () => Unit) => RowSink[ujson.Value]
  ) extends Sink:
    private val lines = IoLines(io, false)
    private val count = Count(io)
    private val values = open(lines, count.wrote)
    def emit(row: ujson.Value): Unit = values.emit(row)
    def finish(): Int =
      values.finish()
      lines.close()
      count.total

  /** A table or CSV of the first row's columns, opened at that row; a row it shows no column of
    * counts as written. `quoted` keeps a line break inside a quoted CSV field in its line.
    */
  private final class Columned(io: Io, format: TableFormat, quoted: Boolean) extends Sink:
    private val lines = IoLines(io, quoted)
    private val count = Count(io)
    // Set once, at the first row: its columns' sink, or none when it has no columns.
    private val opened = mutable.ArrayBuffer.empty[Option[RowSink[ujson.Value]]]

    def emit(row: ujson.Value): Unit =
      val sink = opened.headOption.getOrElse {
        val columns = JsonColumns.fromFirst(row)
        val first = Option.when(!columns.isEmpty)(format.sink(columns, lines, count.wrote))
        if first.isEmpty then io.err(NoColumns)
        opened += first
        first
      }
      sink.fold(count.wrote())(_.emit(row))

    def finish(): Int =
      opened.headOption.flatten.foreach(_.finish())
      lines.close()
      count.total
