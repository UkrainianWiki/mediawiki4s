package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.LinkedHashMap

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*

/** Reads the attributes of a tag (`Sanitizer::decodeTagAttributes`). */
private[wikitext] object TagAttributes:

  /** Those that `text` writes, their names in small letters and the value of each as `valueOf`
    * gives it for its place in `text`. The last value of a name counts, in the place of the first;
    * what is no name of an attribute is left out.
    */
  def read(text: String)(valueOf: (Int, Int) => String): Vector[(String, String)] =
    val found = LinkedHashMap[String, String]()

    @tailrec def from(at: Int): Unit =
      if at < text.length then
        if isBetween(text.charAt(at)) then from(at + 1)
        else
          val nameEnd = until(text, at + 1, char => isBetween(char) || char == '=')
          val (value, end) = valueAfter(text, nameEnd)
          val name = lowered(text.substring(at, nameEnd))
          if isName(name) then found.put(name, valueOf(value.start, value.end)): Unit
          from(end)

    from(0)
    found.asScala.toVector

  /** The place of the value after a name that ends at `nameEnd`, and where what follows begins. */
  private def valueAfter(text: String, nameEnd: Int): (Span, Int) =
    val equals = until(text, nameEnd, !isSpace(_))
    if !text.startsWith("=", equals) then (Span(nameEnd, nameEnd), nameEnd)
    else
      val start = until(text, equals + 1, !isSpace(_))
      text.lift(start) match
        case Some(quote @ ('"' | '\'')) =>
          val end = until(text, start + 1, _ == quote)
          (Span(start + 1, end), (end + 1).min(text.length))
        case _ =>
          val end = until(text, start, char => isSpace(char) || char == '>')
          (Span(start, end), end)

  /** What `written` says: without blanks at its ends, and its codes decoded. */
  def valueOf(written: String): String =
    CharacterReferences.decoded(Blanks.trimmed(withSingleBlanks(written)))

  /** `text` with one blank for each run of them. */
  def withSingleBlanks(text: String): String = Spaces.replaceAllIn(text, " ")

  @tailrec private def until(text: String, at: Int, isEnd: Char => Boolean): Int =
    if at >= text.length || isEnd(text.charAt(at)) then at else until(text, at + 1, isEnd)

  private def isSpace(char: Char): Boolean = "\t\n\f\r ".indexOf(char) >= 0

  /** What stands between attributes and is in no name. */
  private def isBetween(char: Char): Boolean = isSpace(char) || char == '/' || char == '>'

  /** Whether `text` may be the name of an attribute. */
  def isName(text: String): Boolean = Name.matches(text)

  private val Name = """[:_\p{L}\p{N}][:_.\-\p{L}\p{N}]*+""".r
  private val Spaces = "[\t\r\n ]++".r

  /** `text` with its Latin letters small, and no others. */
  def lowered(text: String): String =
    if text.exists(isCapital) then text.map(char => if isCapital(char) then char.toLower else char)
    else text

  private def isCapital(char: Char): Boolean = char >= 'A' && char <= 'Z'
