package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.file.Path

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.{NotWhole, require}
import ua.org.wikimedia.mediawiki4s.dumps.{BulkOutput, DumpError, FolderFiles}

/** An item and a value of it, each a number that is not below 0, as one number. So they are sorted
  * by the item and then by the value.
  */
private[wikidata] object ItemPairs:

  def of(item: Int, value: Int): Long = (item.toLong << Integer.SIZE) | value

  def item(pair: Long): Int = (pair >>> Integer.SIZE).toInt

  def value(pair: Long): Int = pair.toInt

/** Writes sorted pairs, each more than the one before, in blocks: how many it has, how long it is
  * packed, and the frame of zstd, which has a checksum. In it stand how much more each item is than
  * the one before, the first than 0, seven bits a byte, and after them the values. One thread uses
  * it.
  */
private[wikidata] final class PairWriter(out: BulkOutput, level: Int):

  import PairBlocks.*

  private val pairs = new Array[Long](Together)

  // scalafix:off DisableSyntax.var
  private var held = 0
  private var written = 0L
  // scalafix:on DisableSyntax.var

  /** How many bytes are written; those that wait are not among them. */
  def length: Long = written

  def add(pair: Long): Unit =
    pairs(held) = pair
    held += 1
    if held == Together then end()

  /** Writes what waits. */
  def end(): Unit =
    if held > 0 then
      val text = ByteBuffer.allocate(held * LongestPair)
      (0 until held).foldLeft(0): (before, at) =>
        val item = ItemPairs.item(pairs(at))
        putDelta(text, item - before)
        item
      : Unit
      for at <- 0 until held do text.putInt(ItemPairs.value(pairs(at)))
      val bytes = new Array[Byte](text.flip().remaining)
      text.get(bytes): Unit
      val frame = BlockFrame.packed(bytes, level)
      out.int(held)
      out.int(frame.length)
      out.bytes(frame)
      written += HeadLength + frame.length
      held = 0

  @tailrec
  private def putDelta(text: ByteBuffer, left: Int): Unit =
    if left <= LowBits then text.put(left.toByte): Unit
    else
      text.put((left & LowBits | MoreFollow).toByte)
      putDelta(text, left >>> BitsInByte)

/** Reads `count` pairs that a [[PairWriter]] wrote at the place `from` of `file`, block by block. A
  * block that is not as it was written is [[DumpError.Damaged]]. One thread uses it.
  */
private[wikidata] final class PairReader(
    file: Path,
    open: RandomAccessFile,
    from: Long,
    count: Long
):

  import PairBlocks.*

  // scalafix:off DisableSyntax.var
  private var place = from
  private var left = count
  private var last = -1L
  // scalafix:on DisableSyntax.var

  /** The place after the last block that was read. */
  def end: Long = place

  /** The next pairs, none at the end. An interrupt ends it. */
  def next(): Array[Long] =
    if Thread.interrupted() then throw InterruptedException()
    if left == 0 then Array.emptyLongArray
    else
      try FolderFiles.naming(file)(nextBlock())
      catch
        case _: NotWhole =>
          throw DumpError.Damaged(
            s"$file: the block at the byte $place is not as it was written: make it again"
          )

  private def nextBlock(): Array[Long] =
    val head = read(HeadLength)
    val size = head.getInt
    val length = head.getInt
    require(size > 0 && size <= Together && size <= left && length > 0 && length <= LongestFrame)
    val text = BlockFrame.unpacked(read(length).array)
    require(text.isDefined)
    val pairs = pairsIn(ByteBuffer.wrap(text.get), size)
    place += HeadLength + length
    left -= size
    pairs

  private def read(length: Int): ByteBuffer =
    require(open.getFilePointer + length <= open.length)
    val bytes = new Array[Byte](length)
    open.readFully(bytes)
    ByteBuffer.wrap(bytes)

  private def pairsIn(text: ByteBuffer, size: Int): Array[Long] =
    val pairs = new Array[Long](size)
    val values = text.capacity - size * Integer.BYTES
    require(values > 0)
    (0 until size).foldLeft(0L): (before, at) =>
      val item = before + delta(text, 0, 0)
      require(item <= Int.MaxValue)
      val value = text.getInt(values + at * Integer.BYTES)
      pairs(at) = ItemPairs.of(item.toInt, value)
      require(value >= 0 && pairs(at) > last)
      last = pairs(at)
      item
    : Unit
    require(text.position == values)
    pairs

  @tailrec
  private def delta(text: ByteBuffer, before: Long, shift: Int): Long =
    require(text.hasRemaining && shift < Integer.SIZE)
    val byte = text.get()
    val value = before | (byte & LowBits).toLong << shift
    if byte >= 0 then value else delta(text, value, shift + BitsInByte)

  open.seek(from)

private object PairBlocks:

  /** How many pairs a block has, but for the last one. */
  val Together: Int = 1 << 16

  /** Two numbers before each frame. */
  val HeadLength: Int = 2 * Integer.BYTES

  /** The most bytes of a pair: five of the item, and the value. */
  val LongestPair: Int = 5 + Integer.BYTES

  /** More than a frame has of pairs that do not pack at all. */
  val LongestFrame: Int = 2 * Together * LongestPair

  val BitsInByte: Int = 7
  val LowBits: Int = (1 << BitsInByte) - 1
  val MoreFollow: Int = 1 << BitsInByte
