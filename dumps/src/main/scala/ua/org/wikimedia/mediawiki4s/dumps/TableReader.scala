package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{EOFException, IOException, InputStream, PushbackInputStream}
import java.nio.file.{Files, Path}
import java.util.zip.{GZIPInputStream, ZipException}

import scala.annotation.tailrec
import scala.util.Using

/** Where the tables of a dump are read from: a run ([[DumpRun]]), or a file or a stream
  * ([[TableFile]]). It is not for callers to implement.
  *
  * A dump that is cut short or does not read fails with [[DumpError.Damaged]] after the rows before
  * the damage were given. What the caller's own function throws reaches the caller as it is, and
  * ends the reading.
  */
trait TableReader:

  /** Opens the unpacked SQL of `table` and closes it after `use`. A source that breaks off or does
    * not unpack fails the read of the stream with [[DumpError.Damaged]]; what `use` throws is
    * passed on as it is.
    */
  private[dumps] def open[A](table: String)(use: InputStream => A): A

  /** How a [[DumpError.Damaged]] names the SQL of `table`. */
  private[dumps] def source(table: String): String

  /** Gives `use` every row of `table`, whether or not the library knows the table, in the order of
    * the dump, and gives their count once the whole table was read. The row is one object used
    * again for each: what is kept of it must be taken out during `use`.
    */
  final def raw(table: String)(use: RawRow => Unit): Long =
    open(table) { in =>
      val scanner = SqlScanner(in, table, source(table))
      val row = RawRow(table, scanner.columns, scanner)

      @tailrec
      def rows(count: Long): Long =
        if !scanner.next() then count
        else
          use(row)
          rows(count + 1)

      rows(0L)
    }

private[dumps] object TableReader:

  /** The bytes unpacked at a time. */
  private val BufferSize = 1 << 16

  /** How a failure names a table whose file is not known. */
  def tableSource(table: String): String = s"$table table"

  /** The body of an answer, whose breaking off is [[DumpError.Damaged]]; an interrupt stays what it
    * is.
    */
  def received(in: InputStream, source: String): InputStream =
    Checked(in, source, !Http.interrupted(_))

  /** Gives `use` what the gzip file `in` holds, all its members, and closes it. */
  def unpacked[A](in: InputStream, source: String)(use: InputStream => A): A =
    Using.resource(opened(GZIPInputStream(Ahead(in), BufferSize), source))(use)

  /** The stream that `open` gives, a gzip text in it (or read to open it) that is cut short or
    * corrupt being [[DumpError.Damaged]]; its other failures stay what they are.
    */
  def opened(open: => InputStream, source: String): InputStream =
    Checked(checked(source, isBrokenGzip)(open), source, isBrokenGzip)

  private def isBrokenGzip(error: IOException): Boolean = error match
    case _: EOFException | _: ZipException => true
    case _                                 => false

  private def checked[A](source: String, damage: IOException => Boolean)(read: => A): A =
    try read
    catch
      case e: IOException if damage(e) =>
        throw DumpError.Damaged(s"$source: cut short or corrupt (${e.getClass.getSimpleName})")

  /** Tells the failures of `in` that are `damage` as [[DumpError.Damaged]] where they happen, so
    * that they are never confused with those of the code that uses the stream.
    */
  private final class Checked(in: InputStream, source: String, damage: IOException => Boolean)
      extends InputStream:
    override def read(): Int = checked(source, damage)(in.read())
    override def read(into: Array[Byte], from: Int, length: Int): Int =
      checked(source, damage)(in.read(into, from, length))
    override def close(): Unit = in.close()

  /** Says that bytes are available whenever more follow, waiting for them. The `GZIPInputStream` of
    * older Java releases takes none available after a gzip member for the end of the file, and
    * would silently drop the members that have not arrived yet.
    */
  private final class Ahead(source: InputStream) extends PushbackInputStream(source):
    override def available(): Int =
      val next = read()
      if next < 0 then 0
      else
        unread(next)
        1

/** The tables in a file or a stream of the caller's, as `mysqldump` writes them. */
object TableFile:

  /** The first two bytes of a gzip file. */
  private val GzipMark = Vector(0x1f.toByte, 0x8b.toByte)

  /** The tables in the file at `path`, packed with gzip or not, whatever its name: its first two
    * bytes tell. A file that cannot be opened or read fails as the `IOException` it is.
    */
  def apply(path: Path): TableReader = new TableReader:
    private[dumps] def source(table: String): String =
      s"${path.getFileName}: ${TableReader.tableSource(table)}"

    private[dumps] def open[A](table: String)(use: InputStream => A): A =
      Using.resource(PushbackInputStream(Files.newInputStream(path), GzipMark.size)) { in =>
        val first = in.readNBytes(GzipMark.size)
        in.unread(first)
        if first.sameElements(GzipMark) then TableReader.unpacked(in, source(table))(use)
        else use(in)
      }

  /** The tables in the text that `open` gives, already unpacked. Every read opens it anew and
    * closes it.
    */
  def apply(open: () => InputStream): TableReader =
    val stream = open
    new TableReader:
      private[dumps] def source(table: String): String = TableReader.tableSource(table)

      private[dumps] def open[A](table: String)(use: InputStream => A): A =
        Using.resource(TableReader.opened(stream(), source(table)))(use)

/** The current row of a table read by [[TableReader.raw]], its values by the names of the columns.
  * It is valid only while the function it was given to runs: the same object then holds the next
  * row. What [[text]] and [[bytes]] give is a copy, which may be kept.
  */
final class RawRow private[dumps] (table: String, val columns: Vector[String], row: RowView):

  private val places = columns.zipWithIndex.toMap

  /** The value of `column` as text, a number as its digits; `None` for `NULL`. Bytes that are not
    * UTF-8 become replacement characters. [[DumpError.NoColumn]] when the table has no such column.
    */
  def text(column: String): Option[String] = value(column)(row.text)

  /** The value of `column` as its bytes; `None` for `NULL`. [[DumpError.NoColumn]] when the table
    * has no such column.
    */
  def bytes(column: String): Option[Array[Byte]] = value(column)(row.bytes)

  private def value[A](column: String)(read: Int => A): Option[A] =
    val place = places.getOrElse(column, throw DumpError.NoColumn(table, column))
    Option.when(!row.isNull(place))(read(place))
