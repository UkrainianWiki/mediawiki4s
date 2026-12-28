package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

import scala.io.Source
import scala.util.Using
import scala.util.matching.Regex

/** Characters that a text writes as codes. */
private[wikitext] object Escapes:

  /** Stands for a code that is no character. */
  val Unreadable: Char = '\ufffd'

  private val PercentCode = "%([0-9A-Fa-f]{2})".r
  private val Decimal = 10
  private val Hexadecimal = 16

  /** `%D0%B0` as `а`. The codes are bytes, so the text is taken apart into its bytes. */
  def percentDecoded(target: String): String =
    if !target.contains('%') then target
    else
      val bytes = String(target.getBytes(UTF_8), ISO_8859_1)
      val decoded = PercentCode.replaceAllIn(
        bytes,
        code => Regex.quoteReplacement(Integer.parseInt(code.group(1), Hexadecimal).toChar.toString)
      )
      String(decoded.getBytes(ISO_8859_1), UTF_8)

  private val Reference =
    ("&(?:#(?<decimal>[0-9]++)|#[xX](?<hexadecimal>[0-9A-Fa-f]++)|" +
      "(?<name>[A-Za-z0-9\\x{80}-\\x{10ffff}]++));").r

  /** `&#58;`, `&#x3A;` and `&colon;` as `:`. What no character is called stays as it is written. */
  def referencesDecoded(name: String): String =
    if !name.contains('&') then name
    else Reference.replaceAllIn(name, reference => Regex.quoteReplacement(characterOf(reference)))

  private def characterOf(reference: Regex.Match): String =
    def group(name: String) = Option(reference.group(name))
    group("decimal")
      .map(character(_, Decimal))
      .orElse(group("hexadecimal").map(character(_, Hexadecimal)))
      .orElse(group("name").flatMap(Names.get))
      .getOrElse(reference.matched)

  /** The character of a number, or the one that stands for what cannot be read. */
  private def character(digits: String, radix: Int): String =
    val number = digits.dropWhile(_ == '0')
    val code =
      if number.isEmpty || number.length > MostDigits then 0 else Integer.parseInt(number, radix)
    if isCharacter(code) then Character.toString(code) else Unreadable.toString

  /** The last character, 1114111, has seven digits. */
  private val MostDigits = 7

  /** Whether a code may name the character `code` (`Sanitizer::validateCodepoint`). */
  def isCharacter(code: Int): Boolean =
    Character.isValidCodePoint(code) && Character.getType(code) != Character.SURROGATE &&
      code != '\ufffe' && code != '\uffff' &&
      (!Character.isISOControl(code) || code == '\t' || code == '\n')

  /** The characters that HTML has names for, by them: the table of MediaWiki 1.47
    * (`HTMLData::NAMED_ENTITY_TRANSLATION`), each character by its number.
    */
  private lazy val Names: Map[String, String] =
    Using.resource(getClass.getResourceAsStream("named-characters.tsv")): in =>
      Source
        .fromInputStream(in, UTF_8.name)
        .getLines()
        .map: line =>
          val at = line.indexOf('\t')
          val codes = line.substring(at + 1).split(' ').map(Integer.parseInt(_, Hexadecimal))
          line.substring(0, at) -> codes.map(Character.toString).mkString
        .toMap ++ MarkNames

  /** The characters that have a name, by it. */
  def namedCharacters: Map[String, String] = Names

  /** The names that MediaWiki alone has, for the mark U+200F. */
  private val MarkNames = Vector("רלמ", "رلم").map(_ -> "\u200f")
