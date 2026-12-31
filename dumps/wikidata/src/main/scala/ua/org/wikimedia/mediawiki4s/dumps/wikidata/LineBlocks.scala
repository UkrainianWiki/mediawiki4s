package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.util.{Arrays, NoSuchElementException}

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.TextParts

/** The text of a dump in blocks of whole lines, which are the text to the byte when they are put
  * together: neither its brackets nor what is left of a line that was cut are missing. The blocks
  * do not depend on how the text comes in parts.
  *
  * A block ends with the line that brings it to `blockSize` bytes. A line that is as long as that
  * itself is a block alone. Only the last one may be shorter, and only its last line may have no
  * end. A text that does not begin as a dump does fails. One thread uses it.
  */
private[wikidata] final class LineBlocks(parts: TextParts, blockSize: Int, name: String)
    extends Iterator[Array[Byte]],
      AutoCloseable:

  import LineBlocks.*

  // The state of a stream: what is held stands from `start` to `end`.
  // scalafix:off DisableSyntax.var
  private var held = new Array[Byte](blockSize)
  private var start = 0
  private var end = 0

  /** How far no end of the line that ends the block was found, from `start` on. */
  private var searched = 0
  private var atTop = true
  private var over = false
  // scalafix:on DisableSyntax.var

  /** Whether the packed file ended before its end. */
  def endsEarly: Boolean = parts.endsEarly

  def close(): Unit = parts.close()

  @tailrec
  def hasNext: Boolean =
    if over then end > start || (atTop && noDump())
    else if cut().isDefined then true
    else
      LinePieces.nextOf(parts).fold { over = true }(hold)
      hasNext

  def next(): Array[Byte] =
    if !hasNext then throw NoSuchElementException(s"$name: no more blocks")
    val until = cut().getOrElse(end)
    val block = Arrays.copyOfRange(held, start, until)
    if atTop && !begins(block) then noDump(): Unit
    atTop = false
    start = until
    searched = 0
    block

  /** Whether `block`, the first, is of a dump, or all that is there of a cut one. */
  private def begins(block: Array[Byte]): Boolean =
    block.startsWith(LinePieces.Opening) || (endsEarly && LinePieces.Opening.startsWith(block))

  /** A dump has its opening at least, unless it was cut. */
  private def noDump(): Boolean =
    if endsEarly && end == start then false
    else throw TextParts.damaged(name, LinePieces.NoDump)

  /** Where the next block ends, `None` when what is held does not tell. */
  private def cut(): Option[Int] =
    val filled = start + blockSize - 1
    if filled >= end then None
    else
      val lineEnd = Lines.endOf(held, filled.max(start + searched), end)
      if lineEnd == end && !over then
        searched = end - start
        if end - start > Longest + blockSize then
          throw TextParts.damaged(name, LinePieces.NoLineEnd)
        None
      else
        val lineStart = startOfLine(filled)
        val after = (lineEnd + 1).min(end)
        Some(if lineStart > start && after - lineStart >= blockSize then lineStart else after)

  /** Where the line begins in which `at` is, not before `start`. */
  private def startOfLine(at: Int): Int =
    @tailrec
    def go(from: Int): Int =
      if from == start || held(from - 1) == LinePieces.LineEnd then from else go(from - 1)
    go(at)

  private def hold(part: Array[Byte]): Unit =
    if end + part.length > held.length then
      val length = end - start
      val room = if length + part.length > held.length then
        new Array[Byte](length + part.length.max(length))
      else held
      System.arraycopy(held, start, room, 0, length)
      held = room
      start = 0
      end = length
    System.arraycopy(part, 0, held, end, part.length)
    end += part.length

private object LineBlocks:

  /** Far more than an entity has. */
  private val Longest = LinePieces.Longest.toInt
