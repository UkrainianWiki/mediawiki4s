package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{IOException, InputStream, PushbackInputStream}
import java.nio.charset.StandardCharsets.US_ASCII
import java.util.concurrent.{CompletableFuture, ExecutionException, Executors, Future}
import java.util.{Arrays, NoSuchElementException}

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.dumps.{Bzip2, DumpError, Http}

/** The text of a file in its order, in arrays of any length that belong to whoever takes them. */
private[pages] trait TextParts extends AutoCloseable:

  /** The next part; `None` when the file has ended, whole. */
  def next(): Option[Array[Byte]]

private[pages] object TextParts:

  /** How a packed file is damaged: which of the two it is cannot be told. */
  val CutShort: String = "cut short or corrupt"

  def damaged(name: String, what: String): DumpError = DumpError.Damaged(s"$name: $what")

  /** The text of the file `in`, unpacked on `threads` threads when it is packed with bzip2. Nothing
    * is read before the first part is asked for.
    */
  def ofFile(in: InputStream, name: String, threads: Int): TextParts =
    if threads < 1 then
      throw IllegalArgumentException(s"$threads threads: at least one has to unpack")
    OfFile(PushbackInputStream(in, PackedStart.length), name, threads)

  /** What a file packed with bzip2 begins with, before the size of its blocks, a digit. */
  private val PackedStart = "BZh".getBytes(US_ASCII)

  private final class OfFile(in: PushbackInputStream, name: String, threads: Int) extends TextParts:
    // scalafix:off DisableSyntax.var
    private var opened = Option.empty[TextParts]
    // scalafix:on DisableSyntax.var

    def next(): Option[Array[Byte]] = opened.getOrElse(open()).next()

    def close(): Unit =
      try opened.foreach(_.close())
      finally in.close()

    /** Looks at the first bytes. */
    private def open(): TextParts =
      val start = read(in, PackedStart.length)
      in.unread(start)
      val parts =
        if start.sameElements(PackedStart) then UnpackedText(FileBlocks(in, name), name, threads)
        else PlainText(in)
      opened = Some(parts)
      parts

  /** The bytes read at a time. */
  private val ChunkSize = 1 << 20

  /** Up to `size` bytes, fewer only at the end of the file. An interrupt ends it. */
  private def read(in: InputStream, size: Int): Array[Byte] =
    if Thread.interrupted() then throw InterruptedException()
    val bytes = new Array[Byte](size)
    val length =
      try in.readNBytes(bytes, 0, size)
      catch
        case e: IOException if Http.interrupted(e) =>
          Thread.interrupted(): Unit
          throw InterruptedException(e.getMessage)
    if length == size then bytes else Arrays.copyOf(bytes, length)

  private final class PlainText(in: InputStream) extends TextParts:
    def next(): Option[Array[Byte]] = Some(read(in, ChunkSize)).filter(_.nonEmpty)
    def close(): Unit = ()

  /** The blocks of the packed file `in`, still packed. That the file is cut short is told after its
    * last whole block, by either method.
    */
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
      else if ended then
        if !cutter.finished then throw damaged(name, CutShort)
        false
      else
        readOn()
        hasNext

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

  /** Far more than a packed block can have, which holds at most 900 kB of text. */
  private val LongestBlock = 1 << 23

/** The text of `blocks`, unpacked by `unpack` on `threads` threads and given in their order. The
  * blocks themselves are taken on the caller's thread, and a failure to take one is told after the
  * blocks before it.
  */
private[pages] final class UnpackedText(
    blocks: Iterator[Bzip2.Block],
    name: String,
    threads: Int,
    unpack: Bzip2.Block => Option[Array[Byte]]
) extends TextParts:

  import UnpackedText.*

  def this(blocks: Iterator[Bzip2.Block], name: String, threads: Int) =
    this(blocks, name, threads, _.data)

  private val pool = Executors.newFixedThreadPool(
    threads,
    Thread.ofPlatform().daemon().name("dump-pages-", 0L).factory()
  )

  /** The blocks begun and not given yet, one fewer than may be held: the caller has the last. */
  private val begun = mutable.Queue.empty[Future[Unpacked]]
  private val most = HeldPerThread.toLong * threads - 1

  // scalafix:off DisableSyntax.var
  private var allBegun = false
  // scalafix:on DisableSyntax.var

  def next(): Option[Array[Byte]] =
    nextUnpacked().map {
      case Right(text) => text
      case Left(block) => repaired(block, MostJoined)
    }

  def close(): Unit =
    pool.shutdownNow(): Unit
    pool.close()
    begun.clear()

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

  private def nextUnpacked(): Option[Unpacked] =
    readAhead()
    Option.when(begun.nonEmpty) {
      try begun.dequeue().get
      catch case e: ExecutionException => throw e.getCause
    }

  @tailrec
  private def readAhead(): Unit =
    if !allBegun && begun.size < most then
      if Thread.interrupted() then throw InterruptedException()
      begin()
      readAhead()

  /** Gives the next block to the threads. A failure to take it stands in its place; an interrupt
    * does not wait for the blocks before it.
    */
  private def begin(): Unit =
    try
      if blocks.hasNext then
        val block = blocks.next()
        begun += pool.submit(() => unpack(block).toRight(block))
      else allBegun = true
    catch
      case NonFatal(e) if !Http.interrupted(e) =>
        allBegun = true
        begun += CompletableFuture.failedFuture(e)

private[pages] object UnpackedText:

  /** How many unpacked blocks are held for each thread. */
  val HeldPerThread: Int = 3

  /** How often a block that does not unpack is joined with the next one. */
  private val MostJoined = 3

  /** A block's text, or the block itself when it does not unpack. */
  private type Unpacked = Either[Bzip2.Block, Array[Byte]]
