package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.InputStream
import java.nio.charset.StandardCharsets.US_ASCII
import java.util.NoSuchElementException

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.*

/** The XML of a content file, packed with bzip2 or not (its first bytes tell), in pieces that can
  * be read apart, in the order of the file: the first ends after `</siteinfo>` and its line end,
  * each other one after a `</page>` and its line end, with one page or several, and the last holds
  * `</mediawiki>` alone. `<` is escaped inside a text, so those bytes are nowhere else.
  *
  * A file that is cut short or corrupt, or no such export, is [[DumpError.Damaged]] with the file's
  * name, after the pieces that are whole before the damage; so the last piece comes only from a
  * file read whole. Of a packed file that is cut, the pages that end in its last block are lost
  * too, also when the cut is right after it: only the mark that follows a block tells its end. A
  * page of over 64 MB is damage too: it would be read whole before anything could tell that it has
  * older revisions. A failure to read the file stays what it is, and an interrupt of the caller's
  * thread is an `InterruptedException`. Any failure is final: `next` gives it again.
  *
  * `next` reads the file on the caller's thread, and other threads unpack it. It holds at most
  * [[UnpackedText.HeldPerThread]] unpacked blocks for each of them, the one last given included,
  * and what has come of a page longer than a block, at most 64 MB and a block. One thread at a time
  * may use it.
  */
private[pages] final class PagePieces private (
    parts: TextParts,
    name: String,
    own: Option[ReadThreads]
) extends Iterator[Array[Byte]],
      AutoCloseable:

  import PagePieces.*

  /** @param in
    *   the file, closed with this
    * @param name
    *   how a failure names the file
    * @param threads
    *   those that unpack, which the caller closes. They may be given other work too, none of which
    *   may wait for a piece
    */
  def this(in: InputStream, name: String, threads: ReadThreads) =
    this(TextParts.ofFile(in, name, threads), name, None)

  /** With threads of its own, closed with this. */
  private def this(parts: ReadThreads => TextParts, name: String, own: ReadThreads) =
    this(parts(own), name, Some(own))

  /** With `threads` threads of its own; fewer than one are an `IllegalArgumentException`. */
  def this(in: InputStream, name: String, threads: Int) =
    this(TextParts.ofFile(in, name, _), name, ReadThreads(threads, Pages.ThreadName))

  // The state of a stream.
  // scalafix:off DisableSyntax.var

  /** The text after the last cut, in the parts it came in, their length together, and their last
    * bytes, in which an end may begin.
    */
  private var held = Vector.empty[Array[Byte]]
  private var heldLength = 0
  private var seam = Array.emptyByteArray

  /** What followed the first piece in its part. */
  private var rest = Option.empty[Array[Byte]]
  private var atTop = true
  private var over = false
  private var failure = Option.empty[Throwable]
  // scalafix:on DisableSyntax.var

  /** Whether the last piece has not been given yet: `next` then gives a piece or fails. */
  def hasNext: Boolean = !over

  def next(): Array[Byte] =
    if over then throw NoSuchElementException(s"$name: no more pieces")
    failure.foreach(throw _)
    try piece()
    catch
      case e: Throwable =>
        val told = withCause(e)
        failure = Some(told)
        throw told

  /** Damage with the failure that ended the file, when one did. */
  private def withCause(error: Throwable): Throwable =
    (error, parts.brokenOff) match
      case (DumpError.Damaged(what), Some(cause)) =>
        DumpError.Damaged(s"$what, the connection broke off with $cause")
      case _ => error

  /** Closes the file, having ended the threads of its own and waited for the blocks they are at.
    * Unless the last piece was given, `next` fails from now on. Closing it again does nothing.
    */
  def close(): Unit =
    failure = failure.orElse(Some(IllegalStateException(s"$name: closed before its end")))
    held = Vector.empty
    rest = None
    try own.foreach(_.close())
    finally parts.close()

  @tailrec
  private def piece(): Array[Byte] =
    nextPart() match
      case None       => lastPiece()
      case Some(part) =>
        val cut = if atTop then firstCut(part, TopEnd) else lastCut(part)
        if cut == NoCut then
          hold(part)
          piece()
        else cutAt(part, cut)

  /** Looks for an interrupt first: when all is read and unpacked, nothing else would see it. */
  private def nextPart(): Option[Array[Byte]] =
    if Thread.interrupted() then throw InterruptedException()
    val waiting = rest
    rest = None
    waiting.orElse(parts.next())

  private def cutAt(part: Array[Byte], cut: Int): Array[Byte] =
    if !atTop && isTooLong(part, cut) then throw damaged(NoPageEnd)
    val whole = joined(part, cut)
    held = Vector.empty
    heldLength = 0
    seam = Array.emptyByteArray
    val after = part.drop(cut)
    if atTop then
      if !ExportStarts.exists(whole.startsWith(_)) then throw damaged(NoExport)
      atTop = false
      rest = Some(after)
    else hold(after)
    whole

  /** Whether the page of which the start is held is over the limit: it ends at `cut` or before. */
  private def isTooLong(part: Array[Byte], cut: Int): Boolean =
    heldLength + cut > LongestPage && heldLength + firstCut(part, PageEnd) > LongestPage

  private def hold(part: Array[Byte]): Unit =
    if part.nonEmpty then
      held = held :+ part
      heldLength += part.length
      seam = (seam ++ part.takeRight(SeamLength)).takeRight(SeamLength)
      if atTop && heldLength > LongestTop then throw damaged(NoExport)
      if heldLength > LongestPage then throw damaged(NoPageEnd)

  /** What is held and the first `length` bytes of `part`. */
  private def joined(part: Array[Byte], length: Int): Array[Byte] =
    val whole = new Array[Byte](heldLength + length)
    val end = held.foldLeft(0) { (at, piece) =>
      System.arraycopy(piece, 0, whole, at, piece.length)
      at + piece.length
    }
    System.arraycopy(part, 0, whole, end, length)
    whole

  /** The end of the file, where nothing may be left but the end of the XML. */
  private def lastPiece(): Array[Byte] =
    if atTop then throw damaged(NoExport)
    if heldLength > LongestEnd then throw damaged(TextParts.CutShort)
    val left = joined(Array.emptyByteArray, 0)
    if String(left, US_ASCII).strip != ExportEnd then throw damaged(TextParts.CutShort)
    over = true
    left

  /** Where the first `end` ends, counted in `part`; it may have begun in what is held. */
  private def firstCut(part: Array[Byte], end: Array[Byte]): Int =
    val acrossTwo = cutAcross(part, end)
    if acrossTwo != NoCut then acrossTwo
    else afterEnd(part, first(part, end, 0), end)

  /** Where the last `</page>` ends, counted in `part`; it may have begun in what is held. */
  private def lastCut(part: Array[Byte]): Int =
    val inside = afterEnd(part, last(part, PageEnd, part.length - PageEnd.length - 1), PageEnd)
    if inside != NoCut then inside else cutAcross(part, PageEnd)

  /** Where an `end` that began in what is held ends in `part`. */
  private def cutAcross(part: Array[Byte], end: Array[Byte]): Int =
    val before = seam.takeRight(end.length)
    val around = before ++ part.take(end.length + 1)
    val cut = afterEnd(around, first(around, end, 0), end)
    if cut == NoCut then NoCut else cut - before.length

  private def damaged(what: String): DumpError = TextParts.damaged(name, what)

private[pages] object PagePieces:

  /** The pieces of a packed file whose blocks are given, unpacked by `unpack`, which gives `None`
    * for a block that does not unpack.
    */
  def ofBlocks(
      blocks: Iterator[Bzip2.Block],
      name: String,
      threads: Int,
      unpack: Bzip2.Block => Option[Array[Byte]]
  ): PagePieces =
    new PagePieces(
      UnpackedText(blocks, name, _, unpack, () => false),
      name,
      ReadThreads(threads, Pages.ThreadName)
    )

  private val NoCut = -1

  private val TopEnd = "</siteinfo>".getBytes(US_ASCII)
  private val PageEnd = "</page>".getBytes(US_ASCII)
  private val ExportEnd = "</mediawiki>"

  /** What an export begins with. */
  private val ExportStarts = Vector("<mediawiki", "<?xml").map(_.getBytes(US_ASCII))

  private val SeamLength = TopEnd.length.max(PageEnd.length)

  /** Far more than stands before `</siteinfo>`: what is longer without one is no export, and is not
    * to be kept.
    */
  private val LongestTop = 1 << 24

  /** The end of the XML, with the blanks that may stand around it. */
  private val LongestEnd = 64

  /** Far more than the XML of a page with one revision has: MediaWiki's texts are of 2 MB at most
    * unless a wiki says otherwise. What is longer is a page with its older revisions, or a file
    * that has no page, and is not to be kept.
    */
  private val LongestPage = 64 << 20

  private val NoPageEnd = "over 64 MB without an end of a page: " +
    "the file seems to hold older revisions too, or no pages at all"
  private val NoExport = "not an export of pages, or cut short before the first of them"

  /** Where the `end` found at `at` ends, its line end included. */
  private def afterEnd(bytes: Array[Byte], at: Int, end: Array[Byte]): Int =
    if at == NoCut then NoCut
    else
      val after = at + end.length
      if bytes(after) == '\n' then after + 1 else after

  /** The first place from `from` on with `end` and a byte after it, which tells whether that is its
    * line end.
    */
  @tailrec
  private def first(bytes: Array[Byte], end: Array[Byte], from: Int): Int =
    if from + end.length >= bytes.length then NoCut
    else if matches(bytes, end, from) then from
    else first(bytes, end, from + 1)

  /** The last such place that is not after `from`. */
  @tailrec
  private def last(bytes: Array[Byte], end: Array[Byte], from: Int): Int =
    if from < 0 then NoCut
    else if matches(bytes, end, from) then from
    else last(bytes, end, from - 1)

  private def matches(bytes: Array[Byte], end: Array[Byte], at: Int): Boolean =
    @tailrec
    def same(i: Int): Boolean = i == end.length || (bytes(at + i) == end(i) && same(i + 1))
    same(0)
