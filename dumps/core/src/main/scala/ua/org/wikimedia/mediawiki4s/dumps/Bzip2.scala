package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, IOException}

import scala.annotation.tailrec

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/** The blocks of a bzip2 file, found, cut apart and unpacked one by one. A block starts at any bit
  * with a 48-bit mark and holds everything needed to unpack it, its checksum included, so blocks
  * unpack apart from one another, on any thread, also from the middle of a file.
  *
  * Compressed data may hold the bits of a block's mark at a place that is none: about once in 30
  * TB. The block is then cut in two, neither half passes the checksum, and `Block.joined` puts them
  * together again; no other text is ever read from them.
  */
private[mediawiki4s] object Bzip2:

  private val ByteBits = 8
  private val ByteMask = 0xff
  private val MarkBits = 48
  private val ChecksumBits = 32
  private val MarkMask = 0xffffffffffffL
  private val BlockMark = 0x314159265359L
  private val EndMark = 0x177245385090L

  /** The header of a stream with the largest blocks, which decodes blocks of every size. */
  private val Header = "BZh9".getBytes("US-ASCII")

  /** The whole bytes of a mark; one that starts inside a byte spans one more. */
  private val MarkBytes = MarkBits / ByteBits

  /** A mark at the bit `at`: the start of a block, or of a stream's trailer. */
  final case class Mark(at: Long, isBlock: Boolean)

  /** Whether a byte of that value can be the byte that follows the one in which a mark starts.
    *
    * A mark that starts at the bit `8 * j - s`, with `s` from 1 to 8, holds the whole of the byte
    * `j`, which is then the mark's bits from `s` to `s + 7`. So there are 16 such values, 8 for
    * each mark, and a byte of any other value rules out all 8 places where a mark could start in
    * the byte before it, or at its own first bit (`s = 8`).
    */
  private val SecondByte: Array[Boolean] =
    val values = for
      mark <- Vector(BlockMark, EndMark)
      s <- 1 to ByteBits
    yield ((mark >>> (MarkBits - ByteBits - s)) & ByteMask).toInt
    Array.tabulate(ByteMask + 1)(values.contains)

  /** Every mark that lies whole in `bytes`, in their order. */
  def marks(bytes: Array[Byte]): Vector[Mark] =
    val found = Vector.newBuilder[Mark]
    val end = bytes.length.toLong * ByteBits
    // The last byte that can follow the start of a mark that still ends inside `bytes`.
    val last = bytes.length - MarkBytes + 1
    @tailrec
    def go(j: Int): Unit =
      if j <= last then
        if SecondByte(bytes(j) & ByteMask) then check(j)
        go(j + 1)
    // Compares all 48 bits at each of the 8 places that have the byte `j` as their second.
    def check(j: Int): Unit =
      // The 7 bytes from the one before `j`: a mark at `8 * j - s` is its bits from `s` upwards.
      val window = read(j - 1, j - 1 + MarkBytes, 0)
      @tailrec
      def place(s: Int): Unit =
        if s > 0 then
          val value = (window >>> s) & MarkMask
          val at = j.toLong * ByteBits - s
          if (value == BlockMark || value == EndMark) && at + MarkBits <= end then
            found += Mark(at, value == BlockMark)
          place(s - 1)
      place(ByteBits)
    // The bytes from `i` to `last` after `bits`, in loops that box no number: this is the hot path.
    @tailrec
    def read(i: Int, last: Int, bits: Long): Long =
      if i > last then bits else read(i + 1, last, (bits << ByteBits) | byteAt(bytes, i))
    go(1)
    found.result()

  /** The byte `i`, zero past the end. */
  private def byteAt(bytes: Array[Byte], i: Int): Int =
    if i < bytes.length then bytes(i) & ByteMask else 0

  private def bit(bytes: Array[Byte], at: Long): Long =
    (bytes((at / ByteBits).toInt) >> (ByteBits - 1 - (at % ByteBits).toInt)) & 1L

  /** The data of the block of `bits` bits from the bit `from` of `bytes`, which is its mark; `None`
    * when it does not unpack.
    */
  private def unpack(bytes: Array[Byte], from: Long, bits: Long): Option[Array[Byte]] =
    // A piece cut off at a mark that is none may be too short to hold even a checksum.
    if bits < MarkBits + ChecksumBits then None
    else
      try
        val stream = BZip2CompressorInputStream(ByteArrayInputStream(oneStream(bytes, from, bits)))
        Some(stream.readAllBytes())
      catch case _: IOException => None

  /** A stream that holds the block alone: the header, the block's bits and a trailer. */
  private def oneStream(bytes: Array[Byte], from: Long, bits: Long): Array[Byte] =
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
    out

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
    (0 until count).foreach { i =>
      val pair = (byteAt(bytes, first + i) << ByteBits) | byteAt(bytes, first + i + 1)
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

  /** A block still compressed, copied out of the chunk it was cut from: it holds no more than its
    * own bytes and can be unpacked on any thread. `from` (its mark) and `until` (the mark that
    * follows) are bits of the file as the cutter has read it; `bytes` are those that hold them.
    */
  final case class Block(bytes: Array[Byte], from: Long, until: Long):

    /** The block unpacked; `None` when it does not unpack: it is damaged, or cut at a mark that is
      * none.
      */
    def data: Option[Array[Byte]] = unpack(bytes, from % ByteBits, until - from)

    /** The bits of this block and of `next` as one block, when `next` starts where this one ends.
      */
    def joined(next: Block): Option[Block] =
      Option.when(until == next.from) {
        // A byte that the two share is taken from `next`: it is a byte of the file in both.
        val own = bytes.take((until / ByteBits - from / ByteBits).toInt)
        Block(own ++ next.bytes, from, next.until)
      }

  /** Cuts consecutive chunks of a file into its blocks. `pending` is what no block has used yet,
    * `passed` the number of the file's bytes before it, and `lastIsBlock` tells which kind the last
    * mark seen was.
    */
  final case class Cutter(pending: Array[Byte], passed: Long, lastIsBlock: Option[Boolean]):

    def insideBlock: Boolean = lastIsBlock.contains(true)

    /** Whether the last mark seen was a stream's end: a file that was read to its end is whole. */
    def finished: Boolean = lastIsBlock.contains(false)

    def next(chunk: Array[Byte]): (Cutter, Vector[Block]) =
      val bytes = pending ++ chunk
      val found = marks(bytes)
      val blocks = found.zip(found.drop(1)).collect {
        case (mark, after) if mark.isBlock => cut(bytes, mark.at, after.at)
      }
      val keepFrom = found.lastOption match
        case Some(Mark(at, true))  => (at / ByteBits).toInt
        case Some(Mark(at, false)) => ((at + MarkBits) / ByteBits).toInt
        case None                  => math.max(0, bytes.length - MarkBytes)
      val last = found.lastOption.map(_.isBlock).orElse(lastIsBlock)
      (Cutter(bytes.drop(keepFrom), passed + keepFrom, last), blocks)

    /** The block between the bits `from` and `until` of `bytes`, which start with `pending`. */
    private def cut(bytes: Array[Byte], from: Long, until: Long): Block =
      val own = bytes.slice((from / ByteBits).toInt, ((until + ByteBits - 1) / ByteBits).toInt)
      val before = passed * ByteBits
      Block(own, before + from, before + until)

  object Cutter:
    val start: Cutter = Cutter(Array.emptyByteArray, passed = 0, lastIsBlock = None)
