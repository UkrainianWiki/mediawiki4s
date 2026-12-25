package ua.org.wikimedia.mediawiki4s.dumps.history

import java.io.{BufferedInputStream, FilterInputStream, IOException, InputStream}
import java.util.Arrays

import scala.annotation.tailrec

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import ua.org.wikimedia.mediawiki4s.dumps.DumpError

/** The rows of `file`, the text of an edit history file packed with bzip2, one at a time: each is
  * the stretch of [[bytes]] from [[start]] to [[end]], without its line end, until the next one.
  * Text that does not unpack, one cut short too, is [[DumpError.Damaged]] and never taken for the
  * end; a failure of `file` itself stays what it is, and an interrupt of the thread is an
  * `InterruptedException`.
  */
private[history] final class PackedRows(file: InputStream, name: PartName):
  import PackedRows.*

  private val source = Source(file)
  private val unpacked =
    intact(BZip2CompressorInputStream(BufferedInputStream(source, BufferSize), true))

  // The state of a cursor.
  // scalafix:off DisableSyntax.var
  private var buffer = new Array[Byte](BufferSize)
  private var filled = 0
  private var from = 0
  private var until = 0
  private var after = 0
  private var count = 0L
  // scalafix:on DisableSyntax.var

  def bytes: Array[Byte] = buffer
  def start: Int = from
  def end: Int = until

  /** The row's number, counted from 1. */
  def number: Long = count

  /** Moves to the next row; `false` when the file has ended, whole. */
  def next(): Boolean =
    from = after
    count += 1
    find(from)

  /** Looks for the row's end from `at` on, where nothing before it was one. */
  @tailrec
  private def find(at: Int): Boolean =
    val found = lineBreak(at)
    if found < filled then
      until = found
      after = found + 1
      true
    else
      val seen = filled - from
      if fill() then find(from + seen)
      else
        until = filled
        after = filled
        filled > from

  @tailrec
  private def lineBreak(at: Int): Int =
    if at >= filled || buffer(at) == '\n' then at else lineBreak(at + 1)

  /** Unpacks more of the text after what the buffer holds of the row, which moves to its start;
    * `false` at the end. An interrupt of the thread ends it.
    */
  private def fill(): Boolean =
    if Thread.interrupted() then throw InterruptedException()
    if from > 0 then
      System.arraycopy(buffer, from, buffer, 0, filled - from)
      filled -= from
      from = 0
    else if filled == buffer.length then
      if filled >= LongestRow then
        throw RowReader.damaged(name, count, s"longer than $LongestRow bytes")
      buffer = Arrays.copyOf(buffer, filled * Growth)
    val read = intact(unpacked.read(buffer, filled, buffer.length - filled))
    if read > 0 then filled += read
    read > 0

  private def intact[A](read: => A): A =
    try read
    catch
      case e: IOException if !source.failure.contains(e) =>
        throw DumpError.Damaged(s"${name.fileName}: cut short or corrupt")

private object PackedRows:

  /** The bytes read, and unpacked, at a time. */
  private val BufferSize = 1 << 16

  private val Growth = 2

  /** Far more than a row can have: a text without line ends is damage, not a row to be kept. */
  private val LongestRow = 1 << 24

  /** A stream that remembers its own failure, to tell it from one of the unpacking. */
  private final class Source(file: InputStream) extends FilterInputStream(file):
    // scalafix:off DisableSyntax.var
    private var failed = Option.empty[IOException]
    // scalafix:on DisableSyntax.var

    def failure: Option[IOException] = failed

    override def read(into: Array[Byte], from: Int, length: Int): Int =
      try super.read(into, from, length)
      catch
        case e: IOException =>
          failed = Some(e)
          throw e
