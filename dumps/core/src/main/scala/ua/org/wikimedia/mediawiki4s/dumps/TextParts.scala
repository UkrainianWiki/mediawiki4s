package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{InputStream, PushbackInputStream}
import java.nio.charset.StandardCharsets.US_ASCII
import java.util.{Arrays, NoSuchElementException}

import scala.annotation.tailrec
import scala.collection.mutable

/** The text of a file in its order, in arrays of any length that belong to whoever takes them. */
private[dumps] trait TextParts extends AutoCloseable:

  /** The next part; `None` when the file has ended, whole. */
  def next(): Option[Array[Byte]]

  /** Whether [[next]] failed because the packed file ends too early, all that is whole in it given,
    * and not because something in it does not unpack.
    */
  def endsEarly: Boolean = false

  /** The failure that ended the file before its end, by its class; `None` when none is known. */
  def brokenOff: Option[String] = None

/** Another way than bzip2 to pack a file, of a module that brings the library for it.
  *
  * @param start
  *   what such a file begins with
  * @param open
  *   its text, unpacked on the threads, from the file and its name. The threads and the file stay
  *   the caller's; all else is closed with the text.
  */
private[dumps] final case class Packing(
    start: Array[Byte],
    open: (InputStream, String, ReadThreads) => TextParts
)

/** A file that ends where it could not be read further, so that what came before is not lost. */
private[dumps] trait BrokenOff:

  /** The failure that ended it, by its class; `None` when it has ended by itself, or not yet. */
  def brokenOff: Option[String]

private[dumps] object TextParts:

  /** How a packed file is damaged: which of the two it is cannot be told. */
  val CutShort: String = "cut short or corrupt"

  def damaged(name: String, what: String): DumpError = DumpError.Damaged(s"$name: $what")

  /** The text of the file `in`, unpacked on `threads` when it is packed with bzip2 or in one of the
    * other ways in `packings`. Nothing is read before the first part is asked for. The file is
    * closed with it, the threads are not.
    */
  def ofFile(
      in: InputStream,
      name: String,
      threads: ReadThreads,
      packings: Vector[Packing] = Vector.empty
  ): TextParts =
    val all = packings :+ Packing(PackedStart, ofBzip2)
    OfFile(
      PushbackInputStream(in, all.map(_.start.length).max),
      name,
      threads,
      all,
      () =>
        in match
          case broken: BrokenOff => broken.brokenOff
          case _                 => None
    )

  /** What a file packed with bzip2 begins with, before the size of its blocks, a digit. */
  private val PackedStart = "BZh".getBytes(US_ASCII)

  private final class OfFile(
      in: PushbackInputStream,
      name: String,
      threads: ReadThreads,
      packings: Vector[Packing],
      failure: () => Option[String]
  ) extends TextParts:
    // scalafix:off DisableSyntax.var
    private var opened = Option.empty[TextParts]
    // scalafix:on DisableSyntax.var

    def next(): Option[Array[Byte]] = opened.getOrElse(open()).next()

    override def endsEarly: Boolean = opened.exists(_.endsEarly)

    override def brokenOff: Option[String] = failure()

    def close(): Unit =
      try opened.foreach(_.close())
      finally in.close()

    /** Looks at the first bytes. */
    private def open(): TextParts =
      val start = read(in, packings.map(_.start.length).max)
      in.unread(start)
      val parts = packings
        .find(packing => start.startsWith(packing.start))
        .fold(PlainText(in))(_.open(in, name, threads))
      opened = Some(parts)
      parts

  private def ofBzip2(in: InputStream, name: String, threads: ReadThreads): TextParts =
    val blocks = FileBlocks(in, name)
    UnpackedText(blocks, name, threads, _.data, () => blocks.isCut)

  /** The bytes read at a time. */
  val ChunkSize: Int = 1 << 20

  /** Up to `size` bytes, fewer only at the end of the file. An interrupt ends it. */
  def read(in: InputStream, size: Int): Array[Byte] =
    if Thread.interrupted() then throw InterruptedException()
    val bytes = new Array[Byte](size)
    val length = Interruptible(in.readNBytes(bytes, 0, size))
    if length == size then bytes else Arrays.copyOf(bytes, length)

  private final class PlainText(in: InputStream) extends TextParts:
    def next(): Option[Array[Byte]] = Some(read(in, ChunkSize)).filter(_.nonEmpty)
    def close(): Unit = ()

  /** The blocks of the packed file `in` that are whole, still packed. */
  private final class FileBlocks(in: InputStream, name: String) extends Iterator[Bzip2.Block]:
    // The state of a stream.
    // scalafix:off DisableSyntax.var
    private var cutter = Bzip2.Cutter.start
    private var ended = false
    // scalafix:on DisableSyntax.var
    private val ready = mutable.Queue.empty[Bzip2.Block]

    @tailrec
    def hasNext: Boolean =
      if ready.nonEmpty then true
      else if ended then false
      else
        readOn()
        hasNext

    /** Whether the file has ended before its end. */
    def isCut: Boolean = ended && !cutter.finished

    def next(): Bzip2.Block =
      if !hasNext then throw NoSuchElementException(s"$name: no more blocks")
      ready.dequeue()

    private def readOn(): Unit =
      val chunk = read(in, ChunkSize)
      if chunk.isEmpty then
        ended = true
        ready ++= cutter.end
      else
        val (after, blocks) = cutter.next(chunk)
        // Without this a file filled up with zeros would be kept whole, and searched again and again.
        if after.pending.length > LongestBlock then throw damaged(name, CutShort)
        cutter = after
        ready ++= blocks

  /** Far more than a packed block can have, which holds about 900 kB of text, more when it repeats
    * itself.
    */
  private val LongestBlock = 1 << 23

/** The text of `blocks`, unpacked by `unpack` on `threads`, which its owner closes, and given in
  * their order. The blocks themselves are taken on the caller's thread, and a failure to take one
  * is told after the blocks before it.
  *
  * @param isCut
  *   whether the file has ended before its end, asked after its last block
  */
private[dumps] final class UnpackedText(
    blocks: Iterator[Bzip2.Block],
    name: String,
    threads: ReadThreads,
    unpack: Bzip2.Block => Option[Array[Byte]],
    isCut: () => Boolean
) extends TextParts:

  import UnpackedText.*

  // scalafix:off DisableSyntax.var
  private var early = false
  // scalafix:on DisableSyntax.var

  override def endsEarly: Boolean = early

  /** One fewer than may be held: the caller has the last. */
  private val unpacked = WorkInOrder(
    blocks.map(block => () => unpack(block).toRight(block)),
    threads,
    HeldPerThread.toLong * threads.count - 1
  )

  def next(): Option[Array[Byte]] =
    nextUnpacked().map {
      case Right(text) => text
      case Left(block) => repaired(block, MostJoined)
    }

  private def nextUnpacked(): Option[Either[Bzip2.Block, Array[Byte]]] =
    val next = unpacked.next()
    if next.isEmpty && isCut() then
      early = true
      throw TextParts.damaged(name, TextParts.CutShort)
    next

  def close(): Unit = unpacked.clear()

  /** The text of a block that does not unpack: a mark by accident may have parted it, and then it
    * goes on in the next ones, none of which unpacks alone either. The block's checksum tells when
    * it is whole again.
    */
  @tailrec
  private def repaired(block: Bzip2.Block, tries: Int): Array[Byte] =
    val longer =
      if tries == 0 then None
      else nextUnpacked().flatMap(_.left.toOption).flatMap(block.joined)
    longer match
      case None        => throw TextParts.damaged(name, TextParts.CutShort)
      case Some(whole) =>
        unpack(whole) match
          case Some(text) => text
          case None       => repaired(whole, tries - 1)

private[dumps] object UnpackedText:

  /** How many unpacked blocks are held for each thread. */
  val HeldPerThread: Int = 3

  /** How often a block that does not unpack is joined with the next one. */
  private val MostJoined = 3
