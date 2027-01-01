package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.lang.Long as JLong
import java.nio.ByteBuffer
import java.nio.file.Path

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}
import ua.org.wikimedia.mediawiki4s.dumps.{BulkOutput, DumpError, FolderFiles}

/** Blocks of sorted numbers in a file: how many each has, how long it is packed, and the frame of
  * zstd, which has a checksum. Reads them one after another from the place `from`; a block that is
  * not as it was written is [[DumpError.Damaged]]. One thread uses it.
  *
  * @param most
  *   how many numbers a block has at most, each of at most `longest` bytes
  */
private[wikidata] final class SizedFrames(
    file: Path,
    open: RandomAccessFile,
    from: Long,
    most: Int,
    longest: Int
):

  import SizedFrames.*

  private var place = from // scalafix:ok DisableSyntax.var

  /** The place after the last block that was read. */
  def end: Long = place

  /** What `read` makes of the next block, which it is given unpacked, with how many numbers there
    * are; all of it must be read. An interrupt ends it.
    */
  def next[A](read: (ByteBuffer, Int) => A): A =
    if Thread.interrupted() then throw InterruptedException()
    try FolderFiles.naming(file)(nextBlock(read))
    catch case _: NotWhole => throw damaged()

  /** The failure of the block that comes next. */
  def damaged(): DumpError =
    DumpError.Damaged(
      s"$file: the block at the byte $place is not as it was written: make it again"
    )

  private def nextBlock[A](read: (ByteBuffer, Int) => A): A =
    val head = ByteBuffer.wrap(bytes(HeadLength))
    val size = head.getInt
    val length = head.getInt
    require(size > 0 && size <= most && length > 0 && length <= MostGrowth * most * longest)
    val text = BlockFrame.unpacked(bytes(length))
    require(text.isDefined)
    val unpacked = ByteBuffer.wrap(text.get)
    val made = read(unpacked, size)
    require(!unpacked.hasRemaining)
    place += HeadLength + length
    made

  private def bytes(length: Int): Array[Byte] =
    require(open.getFilePointer + length <= open.length)
    val read = new Array[Byte](length)
    open.readFully(read)
    read

  open.seek(from)

private[wikidata] object SizedFrames:

  /** Two numbers before each frame. */
  private val HeadLength = 2 * Integer.BYTES

  /** More than a frame grows by numbers that do not pack at all. */
  private val MostGrowth = 2L

  /** Writes a block of `size` numbers, which stand in `text` up to its position, and tells how many
    * bytes that took.
    */
  def write(out: BulkOutput, text: ByteBuffer, size: Int, level: Int): Int =
    val bytes = new Array[Byte](text.flip().remaining)
    text.get(bytes): Unit
    val frame = BlockFrame.packed(bytes, level)
    out.int(size)
    out.int(frame.length)
    out.bytes(frame)
    HeadLength + frame.length

/** Numbers that are not below 0 and mostly small, seven bits a byte, the lowest first. */
private[wikidata] object SevenBits:

  /** The most bytes of a number that an `Int` holds, and of any. */
  val LongestInt: Int = 5
  val Longest: Int = 10

  @tailrec
  def put(text: ByteBuffer, left: Long): Unit =
    if (left & ~LowBits) == 0 then text.put(left.toByte): Unit
    else
      text.put((left & LowBits | MoreFollow).toByte)
      put(text, left >>> Count)

  /** The next number; one that is below 0 or too long is a [[NotWhole]]. */
  def get(text: ByteBuffer): Long =
    @tailrec
    def go(before: Long, shift: Int): Long =
      require(text.hasRemaining && shift < JLong.SIZE)
      val byte = text.get()
      val value = before | (byte & LowBits) << shift
      if byte >= 0 then value else go(value, shift + Count)
    val number = go(0, 0)
    require(number >= 0)
    number

  private val Count = 7
  private val LowBits = (1L << Count) - 1
  private val MoreFollow = 1L << Count
