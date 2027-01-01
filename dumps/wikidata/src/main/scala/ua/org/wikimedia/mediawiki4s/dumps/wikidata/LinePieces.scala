package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.util.NoSuchElementException

import ua.org.wikimedia.mediawiki4s.dumps.{DumpError, TextParts}

/** The text of a dump in pieces of whole lines, in its order, that can be read apart. The bracket
  * that opens the dump is not in them; the one that ends it is.
  *
  * It ends where the file does, also where that was cut short, as [[endsEarly]] then tells: a line
  * whose end did not come is left out. Whatever else is wrong with the file fails, for good. One
  * thread uses it.
  */
private[wikidata] final class LinePieces(parts: TextParts, name: String)
    extends Iterator[Array[Byte]],
      AutoCloseable:

  import LinePieces.*

  // The state of a stream.
  // scalafix:off DisableSyntax.var

  /** The text after the last cut, in the parts in which it came, and their length together. */
  private var held = Vector.empty[Array[Byte]]
  private var heldLength = 0L
  private var atTop = true
  private var over = false
  private var ready = Option.empty[Array[Byte]]
  // scalafix:on DisableSyntax.var

  /** Whether the packed file ended before its end. */
  def endsEarly: Boolean = parts.endsEarly

  def hasNext: Boolean =
    while ready.isEmpty && !over do
      LinePieces.nextOf(parts) match
        case Some(part) => take(part)
        case None       => end()
    ready.isDefined

  def next(): Array[Byte] =
    if !hasNext then throw NoSuchElementException(s"$name: no more lines")
    val piece = ready.get
    ready = None
    piece

  def close(): Unit = parts.close()

  private def take(part: Array[Byte]): Unit =
    val cut = part.lastIndexOf(LineEnd) + 1
    if heldLength + part.length > Longest then throw TextParts.damaged(name, NoLineEnd)
    if cut == 0 then hold(part)
    else
      ready = Some(begun(joined(part, cut)))
      held = Vector.empty
      heldLength = 0
      hold(part.drop(cut))

  private def hold(part: Array[Byte]): Unit =
    if part.nonEmpty then
      held = held :+ part
      heldLength += part.length

  /** What is held and the first `length` bytes of `part`. */
  private def joined(part: Array[Byte], length: Int): Array[Byte] =
    val whole = new Array[Byte](heldLength.toInt + length)
    val end = held.foldLeft(0) { (at, piece) =>
      System.arraycopy(piece, 0, whole, at, piece.length)
      at + piece.length
    }
    System.arraycopy(part, 0, whole, end, length)
    whole

  /** The first piece without the opening bracket, any other as it is. */
  private def begun(piece: Array[Byte]): Array[Byte] =
    if !atTop then piece
    else if !piece.startsWith(Opening) then throw TextParts.damaged(name, NoDump)
    else
      atTop = false
      piece.drop(Opening.length)

  /** The closing bracket may have no line end. */
  private def end(): Unit =
    over = true
    if atTop && !endsEarly then throw TextParts.damaged(name, NoDump)
    ready = Some(joined(Array.emptyByteArray, 0)).filter(_.sameElements(Closing))

private[wikidata] object LinePieces:

  val LineEnd: Byte = '\n'

  /** The last line of a dump. */
  val Closing: Array[Byte] = Array(']')

  val Opening: Array[Byte] = Array('[', LineEnd)

  /** The next part of a dump's text, `None` after the last one, also where the file was cut. */
  def nextOf(parts: TextParts): Option[Array[Byte]] =
    try parts.next()
    catch case _: DumpError.Damaged if parts.endsEarly => None

  /** Far more than an entity has: the largest are of some megabytes. */
  val Longest: Long = 256L << 20

  val NoLineEnd: String =
    "over 256 MB without a line end: it seems to be no dump of entities"
  val NoDump: String = "not a dump of Wikidata's entities"
