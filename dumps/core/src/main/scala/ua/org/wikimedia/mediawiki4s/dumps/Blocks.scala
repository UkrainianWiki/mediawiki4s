package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.lang.Math.min
import java.util.Arrays
import java.util.concurrent.{CompletableFuture, ExecutionException, Executors, Future}

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.control.NonFatal

/** Cuts the text after the opening of a table's first `INSERT` into blocks of about `size` bytes
  * that can be read apart. A block ends after a line that a semicolon ends, so with a whole
  * statement, since `mysqldump` writes a line break inside a value as `\n`; it is longer than
  * `size` when no such line ends within it. The last block is what follows, maybe nothing. After a
  * failed read there are no more blocks.
  *
  * A text that has such a line inside a value or a comment is cut there. The block before the cut
  * then does not read, so such a dump fails and gives no result; the block after it may still be
  * read, rows that are not the table's included.
  *
  * @param source
  *   how a failure names the text
  */
private[dumps] final class Blocks(in: InputStream, size: Int, source: String):

  import Blocks.*

  // The state of a stream.
  // scalafix:off DisableSyntax.var

  /** The next block's bytes, those already read. */
  private var buffer = new Array[Byte](size)
  private var length = 0
  private var first = true
  private var open = true
  // scalafix:on DisableSyntax.var

  def hasNext: Boolean = open

  /** The next block, while [[hasNext]]. */
  def next(): Block =
    open = false
    val startsInRows = first
    first = false
    val end = readToCut()
    if end == NoCut then Block(buffer, length, startsInRows)
    else
      val rest = length - end
      val following = new Array[Byte](size.max(rest))
      System.arraycopy(buffer, end, following, 0, rest)
      val block = Block(buffer, end, startsInRows)
      buffer = following
      length = rest
      open = true
      block

  /** Fills the buffer and gives where the block in it ends, making it larger while there is no such
    * place; `NoCut` when the text ended.
    */
  @tailrec
  private def readToCut(): Int =
    val from = length
    length += in.readNBytes(buffer, length, buffer.length - length)
    if length < buffer.length then NoCut
    else
      val end = lastCut(buffer, from, length)
      if end != NoCut then end
      else
        if length == LargestArray then
          throw DumpError.Damaged(s"$source: a statement is too long to read")
        buffer = Arrays.copyOf(buffer, min(length.toLong + length, LargestArray).toInt)
        readToCut()

private[dumps] object Blocks:

  /** The bytes of a block. */
  val Size: Int = 1 << 22

  /** A part of a dump's text: the first `length` of `bytes`, which belong to whoever takes it. It
    * ends between statements, unless the dump is damaged.
    *
    * @param startsInRows
    *   whether a row of the table must come first, as in the first block; else a statement
    */
  final case class Block(bytes: Array[Byte], length: Int, startsInRows: Boolean)

  /** Folds every block with `work` on `threads` threads, and joins the results on the caller's
    * thread in the order of the blocks. At most [[HeldPerThread]] blocks for each thread are held
    * at once, beside the buffer of the next one, and a block is larger than [[Size]] when a
    * statement is.
    *
    * A failure of `work`, of `join` or of reading a block is thrown as it is, the first in the
    * order of the blocks. However this ends, `work` runs no more: its threads are interrupted and
    * waited for.
    */
  def fold[A](blocks: Blocks, threads: Int)(work: Block => A)(join: (A, A) => A): A =
    val pool = Executors.newFixedThreadPool(
      threads,
      Thread.ofPlatform().daemon().name("dump-fold-", 0L).factory()
    )
    try
      Results(blocks, HeldPerThread * threads, block => pool.submit(() => work(block)))
        .reduceLeft(join)
    finally
      pool.shutdownNow()
      pool.close()

  /** The results of the blocks in their order, each block given to `submit` as soon as fewer than
    * `most` are held.
    */
  private final class Results[A](blocks: Blocks, most: Long, submit: Block => Future[A])
      extends Iterator[A]:
    private val held = mutable.Queue.empty[Future[A]]

    def hasNext: Boolean = held.nonEmpty || blocks.hasNext

    def next(): A =
      readAhead()
      try held.dequeue().get
      catch case e: ExecutionException => throw e.getCause

    /** Reads blocks until enough are held, or the next result is there to be joined. */
    @tailrec
    private def readAhead(): Unit =
      if blocks.hasNext && held.size < most && !held.headOption.exists(_.isDone) then
        if Thread.interrupted() then throw InterruptedException()
        held += submitted()
        readAhead()

    /** The next block's result. A failure to read the block takes its place, so that those of the
      * blocks before it come first; an interrupt does not wait for them.
      */
    private def submitted(): Future[A] =
      try submit(blocks.next())
      catch case NonFatal(e) if !Http.interrupted(e) => CompletableFuture.failedFuture(e)

  private val HeldPerThread = 2L

  private val NoCut = -1

  private val LargestArray = Int.MaxValue - 8

  /** The end of the last line that a semicolon ends, its `\n` among the bytes from `from` until
    * `until`.
    */
  @tailrec
  private def lastCut(bytes: Array[Byte], from: Int, until: Int): Int =
    if until <= from then NoCut
    else if bytes(until - 1) == '\n' && endsStatement(bytes, until - 1) then until
    else lastCut(bytes, from, until - 1)

  /** Whether a semicolon stands before the line break at `at`, which is `\n` or `\r\n`. */
  private def endsStatement(bytes: Array[Byte], at: Int): Boolean =
    val end = if at > 0 && bytes(at - 1) == '\r' then at - 1 else at
    end > 0 && bytes(end - 1) == ';'
