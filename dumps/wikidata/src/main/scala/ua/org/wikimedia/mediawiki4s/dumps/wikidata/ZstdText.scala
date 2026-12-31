package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.io.InputStream
import java.nio.ByteBuffer
import java.util.{HexFormat, NoSuchElementException}

import scala.annotation.tailrec

import com.github.luben.zstd.{Zstd, ZstdDecompressCtx, ZstdException}
import ua.org.wikimedia.mediawiki4s.dumps.*

/** The text of a file packed with zstd, https://www.rfc-editor.org/rfc/rfc8878: one frame or many
  * after one another. Small frames that tell how much they hold are unpacked beside one another;
  * any other, such as the only one of a large file, on the caller's thread, which gives its text
  * part by part.
  */
private[wikidata] object ZstdText:

  /** How many first bytes the frames may have that are passed over. */
  private val SkippedKinds = 16

  /** By a frame of text, or by one that holds something else and is passed over, as `pzstd` writes
    * before each other.
    */
  val packings: Vector[Packing] =
    ("28b52ffd" +: (0 until SkippedKinds).map(kind => s"5${kind.toHexString}2a4d18").toVector)
      .map(start => Packing(HexFormat.of.parseHex(start), OfFile(_, _, _)))

  /** How many frames, or parts of one, are held for each thread. */
  private val HeldPerThread = 2L

  private final class OfFile(in: InputStream, name: String, threads: ReadThreads) extends TextParts:

    private val frames = Frames(in, name)
    private val unpacked = WorkInOrder(frames, threads, HeldPerThread * threads.count)
    private var early = false // scalafix:ok DisableSyntax.var

    override def endsEarly: Boolean = early

    def next(): Option[Array[Byte]] =
      val part = unpacked.next()
      if part.isEmpty && frames.isCut then
        early = true
        throw TextParts.damaged(name, TextParts.CutShort)
      part

    def close(): Unit =
      unpacked.clear()
      frames.close()

  /** The largest frame, unpacked, that is held whole. */
  private val LargestHeld = 1 << 24

  /** What is unpacked at a time of a larger one. */
  private val PartSize = 1 << 21

  /** The most bytes that tell what a frame holds. */
  private val LongestHeader = 18

  /** A frame may name up to 2 GiB of its text to look back at; without this 128 MiB are the most.
    */
  private val LargestWindow = 31

  /** The work that gives the text of each part of the file `in`, in its order. One thread uses it.
    */
  private final class Frames(in: InputStream, name: String)
      extends Iterator[() => Array[Byte]],
        AutoCloseable:

    private val unpacker = ZstdDecompressCtx().setLongMax(LargestWindow)

    /** Room for the largest frame that is held, however badly it packs. */
    private val packed =
      ByteBuffer.allocateDirect(Zstd.compressBound(LargestHeld).toInt + TextParts.ChunkSize)
    packed.limit(0): Unit
    private val text = ByteBuffer.allocateDirect(PartSize)

    // The state of a stream.
    // scalafix:off DisableSyntax.var
    private var ready = Option.empty[() => Array[Byte]]
    private var inFrame = false
    private var fileEnded = false
    private var cut = false
    // scalafix:on DisableSyntax.var

    /** Whether the file has ended in the middle of a frame. */
    def isCut: Boolean = cut

    @tailrec
    def hasNext: Boolean =
      if ready.isDefined then true
      else if cut || (!inFrame && atEnd()) then false
      else
        ready = if inFrame then nextPart() else nextFrame()
        hasNext

    def next(): () => Array[Byte] =
      if !hasNext then throw NoSuchElementException(s"$name: no more frames")
      val work = ready.get
      ready = None
      work

    def close(): Unit = unpacker.close()

    private def atEnd(): Boolean = !packed.hasRemaining && !fill()

    /** Reads on, and tells whether anything came. */
    private def fill(): Boolean =
      if !fileEnded then
        val more = TextParts.read(in, TextParts.ChunkSize)
        fileEnded = more.isEmpty
        packed.compact().put(more).flip(): Unit
        more.nonEmpty
      else false

    /** The whole frame that comes next, if it is one to be held; else its parts come next. */
    @tailrec
    private def nextFrame(): Option[() => Array[Byte]] =
      if packed.remaining < LongestHeader && fill() then nextFrame()
      else
        val size =
          Zstd.getDirectByteBufferFrameContentSize(packed, packed.position, packed.remaining)
        val frame = if size > 0 && size <= LargestHeld then wholeFrame() else None
        inFrame = frame.isEmpty
        frame.map(bytes => () => unpacked(bytes, size.toInt))

    /** `None` when no end of it can be found: it is cut, or damaged, as its parts will tell. */
    @tailrec
    private def wholeFrame(): Option[Array[Byte]] =
      val length =
        Zstd.findDirectByteBufferFrameCompressedSize(packed, packed.position, packed.remaining)
      if !Zstd.isError(length) then
        val bytes = new Array[Byte](length.toInt)
        packed.get(bytes)
        Some(bytes)
      else if packed.remaining <= packed.capacity - TextParts.ChunkSize && fill() then wholeFrame()
      else None

    private def unpacked(bytes: Array[Byte], size: Int): Array[Byte] =
      try Zstd.decompress(bytes, size)
      catch case _: ZstdException => throw damaged()

    /** The next text of the frame that is read, `None` when there is no more of it. */
    @tailrec
    private def nextPart(): Option[() => Array[Byte]] =
      val ended =
        try unpacker.decompressDirectByteBufferStream(text, packed)
        catch case _: ZstdException => throw damaged()
      if ended then
        inFrame = false
        taken()
      else if !text.hasRemaining then taken()
      else if packed.hasRemaining || fill() then nextPart()
      else
        cut = true
        taken()

    /** What is unpacked so far. */
    private def taken(): Option[() => Array[Byte]] =
      val bytes = new Array[Byte](text.flip().remaining)
      text.get(bytes).clear(): Unit
      Option.when(bytes.nonEmpty)(() => bytes)

    private def damaged(): DumpError = TextParts.damaged(name, TextParts.CutShort)
