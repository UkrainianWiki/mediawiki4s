package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.collection.mutable

/** How rows are written to stdout, through [[Io.out]] only. */
private[mediawiki4s] object Formats:

  /** The most columns a table or CSV has. */
  val MaxColumns: Int = 20

  /** What ends a cell cut to fit. */
  val Cut: String = "…"

  /** Between two columns of a table. */
  val Gap: String = "  "

  /** The column a row that is not an object is shown in. */
  val ValueColumn: String = "value"

  /** How many rows a table reads before it sets its column widths; the rest are cut to them. */
  val SampleRows: Int = 100

  private val RuleChar = '-'
  private val Comma = ","
  private val Quote = "\""
  private val NeedsQuotes = Set(',', '"', '\r', '\n')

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
      case Output.Jsonl => JsonLines(io)
      case Output.Json  => JsonArray(io)
      case Output.Table => Table(io)
      case Output.Csv   => Csv(io)

  /** Told on stderr, once, by a table or CSV whose first row has no field to make a column of. */
  val NoColumns: String = "no columns: the first row has no fields; -o jsonl shows the rows"

  /** A sink is used by one thread, the run's. */
  private abstract class Counting(io: Io) extends Sink:
    private var count = 0 // scalafix:ok DisableSyntax.var
    final def emit(row: ujson.Value): Unit = write(row)
    final def finish(): Int =
      close()
      count
    protected def write(row: ujson.Value): Unit
    protected def close(): Unit

    /** Counts a row whose line was just given to stdout, unless stdout has failed: its line, or an
      * earlier one, was lost. A row a table or CSV shows no column of counts as written.
      */
    protected final def wrote(): Unit = if !io.outFailed then count += 1

  /** One compact row per line; nothing for no rows. */
  private final class JsonLines(io: Io) extends Counting(io):
    protected def write(row: ujson.Value): Unit =
      io.out(ujson.write(row))
      wrote()
    protected def close(): Unit = ()

  /** One array, a row per line: each row is held until the next shows whether it takes a comma;
    * `[]` for no rows.
    */
  private final class JsonArray(io: Io) extends Counting(io):
    private val held = mutable.ArrayBuffer.empty[String]
    protected def write(row: ujson.Value): Unit =
      if held.isEmpty then io.out("[")
      else
        io.out(held.remove(0) + Comma)
        wrote()
      held += ujson.write(row)
    protected def close(): Unit =
      if held.isEmpty then io.out("[]")
      else
        io.out(held.remove(0))
        wrote()
        io.out("]")

  /** The columns of the first row and its cells, the same for a table and CSV. */
  private final class Columns(first: ujson.Value):
    val names: Vector[String] = first.objOpt match
      case None         => Vector(ValueColumn)
      case Some(fields) =>
        val scalar = fields.collect { case (key, value) if isScalar(value) => key }.toVector
        (if scalar.nonEmpty then scalar else fields.keys.toVector).take(MaxColumns)

    /** The row's cell of each column; a row that is not an object, under an object, in the first.
      */
    def cells(row: ujson.Value): Vector[String] = (first.objOpt, row.objOpt) match
      case (Some(_), Some(fields)) => names.map(name => fields.get(name).fold("")(text))
      case (Some(_), None)         => text(row) +: Vector.fill(names.size - 1)("")
      case (None, _)               => Vector(text(row))

  private def isScalar(value: ujson.Value): Boolean = value match
    case _: ujson.Obj | _: ujson.Arr => false
    case _                           => true

  /** A cell's text: a string as it is, `null` empty, anything else as compact JSON. */
  private def text(value: ujson.Value): String = value match
    case ujson.Str(s) => s
    case ujson.Null   => ""
    case other        => ujson.write(other)

  /** Columns of the first [[SampleRows]] rows' widths, fitted to `io.width`: a header, a rule of
    * `-`, then a line per row, each cell cut to its column (marked by [[Cut]]); nothing for no
    * rows.
    */
  private final class Table(io: Io) extends Counting(io):
    private val sample = mutable.ArrayBuffer.empty[ujson.Value]
    // Written once, when the sample is laid out: the columns and their widths.
    private val layout = mutable.ArrayBuffer.empty[(Columns, Vector[Int])]

    protected def write(row: ujson.Value): Unit =
      layout.headOption match
        case Some((columns, widths)) =>
          line(widths, columns.cells(row))
          wrote()
        case None =>
          sample += row
          if sample.size >= SampleRows then flush()

    protected def close(): Unit = if layout.isEmpty && sample.nonEmpty then flush()

    private def flush(): Unit =
      val columns = Columns(sample.head)
      val cells = sample.toVector.map(columns.cells)
      val natural = columns.names.indices.toVector.map { at =>
        (columns.names +: cells).map(row => length(single(row(at)))).max
      }
      val widths = fitted(natural, io.width - Gap.length * (natural.size - 1))
      layout += ((columns, widths))
      if columns.names.isEmpty then io.err(NoColumns)
      else
        line(widths, columns.names)
        io.out(widths.map(RuleChar.toString * _).mkString(Gap))
      cells.foreach { row =>
        line(widths, row)
        wrote()
      }
      sample.clear()

    private def line(widths: Vector[Int], cells: Vector[String]): Unit =
      if widths.nonEmpty then
        io.out(
          widths
            .zip(cells)
            .map((width, cell) => pad(cut(single(cell), width), width))
            .mkString(Gap)
            .stripTrailing
        )

  /** The same columns as a table, every value whole, quoted as RFC 4180 asks; nothing for no rows.
    */
  private final class Csv(io: Io) extends Counting(io):
    // Written once, at the first row: its columns.
    private val columns = mutable.ArrayBuffer.empty[Columns]

    protected def write(row: ujson.Value): Unit =
      val shape = columns.headOption.getOrElse {
        val first = Columns(row)
        columns += first
        if first.names.isEmpty then io.err(NoColumns)
        else io.out(first.names.map(quoted).mkString(Comma))
        first
      }
      if shape.names.nonEmpty then io.out(shape.cells(row).map(quoted).mkString(Comma))
      wrote()

    protected def close(): Unit = ()

  private def quoted(cell: String): String =
    if cell.exists(NeedsQuotes) then Quote + cell.replace(Quote, Quote + Quote) + Quote else cell

  /** Widths that fit `room`: a column narrower than its share keeps its width, the others share
    * what is left; at least 1 each.
    */
  private[mwx] def fitted(natural: Vector[Int], room: Int): Vector[Int] =
    if natural.sum <= room then natural
    else
      val narrowFirst = natural.indices.sortBy(natural).zipWithIndex
      val shared = narrowFirst.foldLeft(Fit(room, Map.empty)) { case (fit, (column, rank)) =>
        val width = math.min(natural(column), math.max(1, fit.left / (natural.size - rank)))
        Fit(fit.left - width, fit.widths.updated(column, width))
      }
      natural.indices.toVector.map(shared.widths)

  /** The room left and the widths given so far. */
  private final case class Fit(left: Int, widths: Map[Int, Int])

  /** `text` cut to `width` code points, its last one [[Cut]] when anything was cut. */
  private[mwx] def cut(text: String, width: Int): String =
    if length(text) <= width then text
    else text.substring(0, text.offsetByCodePoints(0, math.max(0, width - 1))) + Cut

  private def pad(text: String, width: Int): String = text + " " * (width - length(text)).max(0)

  private def length(text: String): Int = text.codePointCount(0, text.length)

  /** A cell on one line: line breaks and tabs as spaces. */
  private def single(cell: String): String = cell.map(c => if c.isControl then ' ' else c)
