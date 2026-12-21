package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.{ByteArrayInputStream, IOException}

import scala.annotation.tailrec

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** Decodes single blocks from the middle of a bzip2 file. A block starts at any bit with a 48-bit
  * mark and holds everything needed to decode it, its checksum included. The chance that compressed
  * data holds a mark by accident is about one in a million for a wiki's part of a monthly file; the
  * checksum then fails, so it is never read as data.
  */
private[pageviews] object Bzip2:

  private val ByteBits = 8
  private val ByteMask = 0xff
  private val MarkBits = 48
  private val ChecksumBits = 32
  private val MarkMask = 0xffffffffffffL
  private val BlockMark = 0x314159265359L
  private val EndMark = 0x177245385090L

  /** The header of a stream with the largest blocks, which decodes blocks of every size. */
  private val Header = "BZh9".getBytes("US-ASCII")

  /** The bytes of a mark that may lie across the end of a chunk. */
  private val MarkBytes = MarkBits / ByteBits

  /** A mark at the bit `at`: the start of a block, or of a stream's trailer. */
  final case class Mark(at: Long, isBlock: Boolean)

  def marks(bytes: Array[Byte]): Vector[Mark] =
    val found = Vector.newBuilder[Mark]
    val end = bytes.length.toLong * ByteBits
    @tailrec
    def go(at: Long, last: Long): Unit =
      if at < end then
        val window = ((last << 1) | bit(bytes, at)) & MarkMask
        if (window == BlockMark || window == EndMark) && at >= MarkBits - 1 then
          found += Mark(at - MarkBits + 1, window == BlockMark)
        go(at + 1, window)
    go(0, 0)
    found.result()

  private def bit(bytes: Array[Byte], at: Long): Long =
    (bytes((at / ByteBits).toInt) >> (ByteBits - 1 - (at % ByteBits).toInt)) & 1L

  /** The data of the block between the bits `from` (its mark) and `until` (the next mark). */
  def decode(bytes: Array[Byte], from: Long, until: Long): Array[Byte] =
    val bits = until - from
    val start = Header.length.toLong * ByteBits
    val total = start + bits + MarkBits + ChecksumBits
    val out = new Array[Byte](((total + ByteBits - 1) / ByteBits).toInt)
    Header.copyToArray(out): Unit
    copyBits(bytes, from, bits, out, Header.length)
    putBits(out, start + bits, EndMark, MarkBits)
    // The trailer's checksum of a stream of one block is the block's own, which follows its mark.
    putBits(
      out,
      start + bits + MarkBits,
      readBits(bytes, from + MarkBits, ChecksumBits),
      ChecksumBits
    )
    try BZip2CompressorInputStream(ByteArrayInputStream(out)).readAllBytes()
    catch
      case e: IOException =>
        throw PageviewsError.Damaged(s"a block does not decode (${e.getMessage})")

  /** `bits` bits from the bit `from` to the byte `to` of `out`, the rest of the last byte zero. */
  private def copyBits(
      bytes: Array[Byte],
      from: Long,
      bits: Long,
      out: Array[Byte],
      to: Int
  ): Unit =
    val first = (from / ByteBits).toInt
    val shift = (from % ByteBits).toInt
    val count = ((bits + ByteBits - 1) / ByteBits).toInt
    def byteAt(i: Int) = if i < bytes.length then bytes(i) & ByteMask else 0
    (0 until count).foreach { i =>
      val pair = (byteAt(first + i) << ByteBits) | byteAt(first + i + 1)
      out(to + i) = (pair >> (ByteBits - shift)).toByte
    }
    val spare = (count.toLong * ByteBits - bits).toInt
    if count > 0 then out(to + count - 1) = (out(to + count - 1) & (ByteMask << spare)).toByte

  private def readBits(bytes: Array[Byte], from: Long, count: Int): Long =
    (0 until count).foldLeft(0L)((value, i) => (value << 1) | bit(bytes, from + i))

  /** Sets the bits of `value`; the bits it writes must be zero. */
  private def putBits(out: Array[Byte], at: Long, value: Long, count: Int): Unit =
    (0 until count).foreach { i =>
      if ((value >> (count - 1 - i)) & 1L) == 1L then
        val index = ((at + i) / ByteBits).toInt
        out(index) = (out(index) | (1 << (ByteBits - 1 - ((at + i) % ByteBits).toInt))).toByte
    }

  /** A block still compressed: its bits within `bytes`. */
  final case class Block(bytes: Array[Byte], from: Long, until: Long):
    def data: Array[Byte] = decode(bytes, from, until)

  /** Cuts consecutive chunks of a file into its blocks. `pending` is what no block has used yet. */
  final case class Cutter(pending: Array[Byte], insideBlock: Boolean):

    def next(chunk: Array[Byte]): (Cutter, Vector[Block]) =
      val bytes = pending ++ chunk
      val found = marks(bytes)
      val blocks = found.zip(found.drop(1)).collect {
        case (mark, after) if mark.isBlock => Block(bytes, mark.at, after.at)
      }
      val keepFrom = found.lastOption match
        case Some(Mark(at, true))  => (at / ByteBits).toInt
        case Some(Mark(at, false)) => ((at + MarkBits) / ByteBits).toInt
        case None                  => math.max(0, bytes.length - MarkBytes)
      (Cutter(bytes.drop(keepFrom), found.lastOption.exists(_.isBlock)), blocks)

  object Cutter:
    val start: Cutter = Cutter(Array.emptyByteArray, insideBlock = false)
