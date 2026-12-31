package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.{OutputStream, RandomAccessFile}
import java.nio.file.Path

import scala.collection.mutable.ArrayBuilder
import scala.util.Using

import com.github.luben.zstd.{Zstd, ZstdCompressCtx, ZstdException}
import ua.org.wikimedia.mediawiki4s.dumps.DumpError

/** A block of text as a frame of zstd, which any program for it unpacks. */
private[wikidata] object BlockFrame:

  /** Of the levels that pack a dump in less than an hour on a common computer the one that packs it
    * best.
    */
  val UsualLevel: Int = 9

  /** The frame has the length of the text and a checksum. */
  def packed(text: Array[Byte], level: Int = UsualLevel): Array[Byte] =
    Using.resource(ZstdCompressCtx()):
      _.setLevel(level).setChecksum(true).setContentSize(true).compress(text)

  /** `None` when it is damaged. */
  def unpacked(frame: Array[Byte]): Option[Array[Byte]] =
    val size = Zstd.getFrameContentSize(frame)
    // What a damaged frame says of its length takes no memory
    if size < 0 || size > MostText || size > frame.length * MostPacked then None
    else
      try Some(Zstd.decompress(frame, size.toInt)).filter(_.length == size)
      catch case _: ZstdException => None

  /** The largest block with the longest line. */
  val MostText: Long = 1L << 29

  /** Text of one letter packs about 1 to 32,000; 128 KiB of it take 3 bytes and more. */
  private val MostPacked = 1L << 16

/** Writes the blocks of a dump one after another, and remembers where each begins. */
private[wikidata] final class BlockWriter(out: OutputStream):

  private val starts = ArrayBuilder.ofLong()
  private var end = 0L // scalafix:ok DisableSyntax.var

  /** Adds a block that is [[BlockFrame.packed]], and gives its number. */
  def add(frame: Array[Byte]): Int =
    out.write(frame)
    starts += end
    end += frame.length
    starts.length - 1

  /** How many blocks are written. */
  def count: Int = starts.length

  /** How many bytes are written. */
  def length: Long = end

  /** Where each block begins, and where the last one ends. */
  def bounds: Array[Long] = starts.result() :+ end

/** The blocks of the packed dump `file`, which many threads may read at once.
  *
  * @param bounds
  *   where the block of each number begins; that after the last one is where the file ends
  */
private[wikidata] final class DumpBlocks(
    file: Path,
    bounds: Int => Long,
    opened: () => RandomAccessFile
) extends AutoCloseable:

  def this(file: Path, bounds: Int => Long) =
    this(file, bounds, () => RandomAccessFile(file.toFile, "r"))

  private val files = SharedFile(file, opened)

  /** The text of the block with this number. */
  def read(block: Int): Array[Byte] =
    val start = bounds(block)
    val length = bounds(block + 1) - start
    val frame = files.use: open =>
      if start < 0 || length <= 0 || length > Int.MaxValue || start + length > open.length then
        throw damaged()
      val bytes = new Array[Byte](length.toInt)
      open.seek(start)
      open.readFully(bytes)
      bytes
    BlockFrame.unpacked(frame).getOrElse(throw damaged())

  def close(): Unit = files.close()

  private def damaged(): DumpError =
    DumpError.Damaged(
      s"$file: a block of it does not unpack, or its index is damaged: make that again"
    )
