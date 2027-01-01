package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.US_ASCII
import java.util.Arrays

import scala.annotation.tailrec

/** Goes over the bytes of a value of JSON once and in their order, and makes nothing of what is
  * passed over. What is not written as a dump writes it, without spaces, is a [[DamagedLine]],
  * where it is looked at; inside of what is passed over only the brackets and the texts are.
  *
  * @param from
  *   where the value begins in `text`, `until` where at the latest it has to end
  */
private[wikidata] final class JsonWalk(text: Array[Byte], from: Int, until: Int):

  import JsonWalk.*

  // Where it is, and where the last text is that was read.
  // scalafix:off DisableSyntax.var
  private var at = from
  private var wordFrom = from
  private var wordUntil = from
  // scalafix:on DisableSyntax.var

  /** Goes over an object, and gives `use` each field: [[word]] and [[isWord]] tell its name then,
    * and `use` has to go over its value. PHP writes an empty object as a list, which is none too.
    */
  def fields(use: () => Unit): Unit =
    if take('[') then expect(']')
    else
      expect('{')
      inside('}'): () =>
        readWord()
        expect(':')
        use()

  /** Goes over a list, and lets `use` go over each value in it. */
  def elements(use: () => Unit): Unit =
    expect('[')
    inside(']')(use)

  private def inside(end: Byte)(use: () => Unit): Unit =
    @tailrec
    def go(): Unit =
      use()
      if take(',') then go()
    if !take(end) then
      go()
      expect(end)

  /** Goes over a text, which is then the [[word]]. */
  def readWord(): Unit =
    expect('"')
    wordFrom = at
    at = endOfText(at)
    wordUntil = at - 1

  /** Whether the last text that was read is `word`. */
  def isWord(word: Array[Byte]): Boolean =
    Arrays.equals(text, wordFrom, wordUntil, word, 0, word.length)

  /** The last text that was read, which has only ASCII. */
  def word: String = String(text, wordFrom, wordUntil - wordFrom, US_ASCII)

  /** The number of the entity whose id was read as the last text, `None` when it does not begin
    * with `kind`.
    */
  def numberAfter(kind: Byte): Option[Int] =
    Option.when(wordFrom < wordUntil && text(wordFrom) == kind)(numberIn(wordFrom + 1, wordUntil))

  /** Goes over the number of an entity. */
  def readNumber(): Int =
    val start = at
    skipPlain()
    numberIn(start, at)

  /** Goes over any value, and gives its number when it is an integer that a `Long` holds. */
  def integer(): Option[Long] =
    val start = at
    skip()
    // A text that is a number is none
    if text(start) == '"' then None
    else String(text, start, at - start, US_ASCII).toLongOption

  /** The value that is next, to be gone over later; it is passed over now. */
  def later(): JsonWalk =
    val value = JsonWalk(text, at, until)
    skip()
    value

  def isText: Boolean = peek() == '"'

  def isObject: Boolean = peek() == '{'

  /** Goes over any value. */
  def skip(): Unit = peek() match
    case '"'       => at = endOfText(at + 1)
    case '{' | '[' => at = endOfNested(at)
    case _         => skipPlain()

  /** Goes over what is no text, object or list. */
  private def skipPlain(): Unit =
    val start = at
    while !Ends.contains(peek()) do at += 1
    if at == start then throw noJson()

  /** The place after the object or list that begins at `start`. */
  private def endOfNested(start: Int): Int =
    // Most of a dump is passed over here, so the place is no field
    @tailrec
    def go(place: Int, depth: Int): Int =
      if place >= until then throw noJson()
      else
        text(place) match
          case '"'       => go(endOfText(place + 1), depth)
          case '{' | '[' => go(place + 1, depth + 1)
          case '}' | ']' => if depth == 1 then place + 1 else go(place + 1, depth - 1)
          case _         => go(place + 1, depth)
    go(start, 0)

  /** The place after the quote that ends the text in which `start` is. */
  private def endOfText(start: Int): Int =
    @tailrec
    def go(place: Int): Int =
      if place >= until then throw noJson()
      else
        text(place) match
          case '"'  => place + 1
          case '\\' => go(place + EscapeLength)
          case _    => go(place + 1)
    go(start)

  /** The number of an entity in decimal digits, from 1 to the highest `Int`. */
  private def numberIn(start: Int, end: Int): Int =
    @tailrec
    def go(place: Int, number: Long): Int =
      if number > Int.MaxValue then throw noJson()
      else if place == end then number.toInt
      else
        val digit = text(place) - '0'
        if digit < 0 || digit >= Decimal then throw noJson()
        go(place + 1, number * Decimal + digit)
    if start == end || text(start) == '0' then throw noJson()
    go(start, 0)

  private def take(byte: Byte): Boolean =
    val isThere = peek() == byte
    if isThere then at += 1
    isThere

  private def expect(byte: Byte): Unit = if !take(byte) then throw noJson()

  private def peek(): Byte = if at < until then text(at) else throw noJson()

private[wikidata] object JsonWalk:

  /** The failure of a line that is not written as a dump writes it; it tells nothing of it. */
  def noJson(): DamagedLine = DamagedLine(ItemDump.NoJson)

  private val Ends = ",}]"
  private val EscapeLength = 2
  private val Decimal = 10
