package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.InputStream
import java.util.{Arrays, NoSuchElementException}

import scala.annotation.tailrec

import com.github.luben.zstd.{Zstd, ZstdException}
import ua.org.wikimedia.mediawiki4s.dumps.TextParts

/** The frames of the file `in`, packed as they are, one after another: those of a dump in blocks,
  * each of which tells how much text it has. Any other frame, and one that is cut short, is
  * `DumpError.Damaged`. One thread uses it.
  */
private[wikidata] final class DumpFrames(in: InputStream, name: String)
    extends Iterator[Array[Byte]],
      AutoCloseable:

  import DumpFrames.*

  // The state of a stream: what is held stands from `start` to `end`.
  // scalafix:off DisableSyntax.var
  private var held = Array.emptyByteArray
  private var start = 0
  private var end = 0
  // scalafix:on DisableSyntax.var

  def hasNext: Boolean = end > start || fill()

  def next(): Array[Byte] =
    if !hasNext then throw NoSuchElementException(s"$name: no more frames")
    @tailrec
    def head(): Long =
      if end - start < LongestHeader && fill() then head()
      else Zstd.getFrameContentSize(held, start, end - start)
    val text = head()
    if text <= 0 && end - start < LongestHeader then
      throw TextParts.damaged(name, TextParts.CutShort)
    if text <= 0 || text > BlockFrame.MostText then throw TextParts.damaged(name, NotBlocks)
    val most = Zstd.compressBound(text)
    @tailrec
    def length(): Int =
      val found = compressed()
      if found.isDefined then found.get
      else if end - start > most then throw TextParts.damaged(name, Unread)
      else if fill() then length()
      else throw TextParts.damaged(name, TextParts.CutShort)
    val size = length()
    // Only now, since reading on moves what is held
    val until = start + size
    val frame = Arrays.copyOfRange(held, start, until)
    start = until
    frame

  def close(): Unit = in.close()

  /** The length of the frame that is next, `None` when it is not all there or is damaged. */
  private def compressed(): Option[Int] =
    try Some(Zstd.findFrameCompressedSize(held, start, end - start).toInt)
    catch case _: ZstdException => None

  /** Reads on, and tells whether anything came. */
  private def fill(): Boolean =
    val more = TextParts.read(in, TextParts.ChunkSize)
    val length = end - start
    if end + more.length > held.length then
      val room =
        if length + more.length > held.length then new Array[Byte](length + more.length.max(length))
        else held
      System.arraycopy(held, start, room, 0, length)
      held = room
      start = 0
      end = length
    System.arraycopy(more, 0, held, end, more.length)
    end += more.length
    more.nonEmpty

private[wikidata] object DumpFrames:

  /** The most bytes that tell what a frame holds. */
  private val LongestHeader = 18

  private val Unread = "a frame that is damaged"

  val NotBlocks: String =
    "its frames are not blocks of whole lines, as IndexedDump.make packs them: pack it with that"

/** Finds the size that the blocks of a dump were asked to have, by their lengths. One thread uses
  * it.
  */
private[wikidata] final class BlockSize:

  // scalafix:off DisableSyntax.var
  private var above = 0
  private var most = Int.MaxValue
  private var before = Option.empty[Int]
  private var wasAlone = false
  // scalafix:on DisableSyntax.var

  /** Tells the next block: without its last line it was too short, and the one before it was long
    * enough, unless a line that is as long as a block ended it.
    */
  def add(length: Int, lastLine: Int): Unit =
    val isAlone = lastLine == length
    if !isAlone then above = above.max(length - lastLine)
    for last <- before do most = most.min(if isAlone && !wasAlone then last.max(length) else last)
    before = Some(length)
    wasAlone = isAlone

  /** The least power of two that it can be; when it is none, the most that it can be, which is some
    * bytes more than it was.
    */
  def found: Int =
    val power = (Integer.highestOneBit(above) << 1).max(IndexedDump.SmallestBlock)
    power.min(most)
