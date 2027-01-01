package ua.org.wikimedia.mediawiki4s.wikitext.expand.filter

import java.util.LinkedHashMap

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Tag, TagPlace}
import ua.org.wikimedia.mediawiki4s.wikitext.{Blanks, CharacterReferences}

/** An attribute of a tag, its value without codes. */
final private[wikitext] case class Attribute(name: String, value: String)

/** Reads the attributes of a tag (`Sanitizer::decodeTagAttributes`). */
private[wikitext] object Attributes:

  /** Those of `tag`: what is written in it counts before what `#tag` gives. */
  def of(tag: Tag): Vector[Attribute] =
    val written = read(tag.attributeText)
    val names = written.map(_.name).toSet
    written ++ tag.attributes.map(Attribute(_, _)).filterNot(one => names(one.name))

  /** The value that `tag`, which stands at `place`, has for `name`, to be read as wikitext: the
    * tags in it are marks, so that none is read twice.
    */
  def wikitext(tag: Tag, place: TagPlace, name: String): Option[String] =
    of(tag.copy(attributes = place.attributes)).find(_.name == name).map(_.value)

  /** The attributes that `text` writes, their names in small letters. The last value of a name
    * counts, in the place of the first; what is no name of an attribute is left out.
    */
  def read(text: String): Vector[Attribute] =
    val found = LinkedHashMap[String, String]()

    @tailrec def from(at: Int): Unit =
      if at < text.length then
        if isBetween(text.charAt(at)) then from(at + 1)
        else
          val nameEnd = until(text, at + 1, char => isBetween(char) || char == '=')
          val (value, end) = valueAfter(text, nameEnd)
          val name = lowered(text.substring(at, nameEnd))
          if isName(name) then
            found.put(
              name,
              CharacterReferences.decoded(Blanks.trimmed(Spaces.replaceAllIn(value, " ")))
            ): Unit
          from(end)

    from(0)
    found.asScala.iterator.map(Attribute(_, _)).toVector

  /** The value after a name that ends at `nameEnd`, as it is written, and where it ends. */
  private def valueAfter(text: String, nameEnd: Int): (String, Int) =
    val equals = until(text, nameEnd, !isSpace(_))
    if !text.startsWith("=", equals) then ("", nameEnd)
    else
      val start = until(text, equals + 1, !isSpace(_))
      text.lift(start) match
        case Some(quote @ ('"' | '\'')) =>
          val end = until(text, start + 1, _ == quote)
          (text.substring(start + 1, end), (end + 1).min(text.length))
        case _ =>
          val end = until(text, start, char => isSpace(char) || char == '>')
          (text.substring(start, end), end)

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
