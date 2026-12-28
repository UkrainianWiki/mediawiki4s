package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.lang.StringBuilder as Written

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.Escapes

/** The codes of characters in HTML: `&#65;`, `&#x41;`, `&eacute;`. */
private[html] object Codes:

  /** `text` with every code in one form, and with a `&` that begins none as `&amp;`
    * (`Sanitizer::normalizeCharReferences`).
    */
  def normal(text: String): String =
    @tailrec def written(from: Int, out: Written): String =
      val at = text.indexOf('&', from)
      if at < 0 then out.append(text, from, text.length).toString
      else
        out.append(text, from, at)
        code(text, at) match
          case Some(Code(end, form)) =>
            out.append(form)
            written(end, out)
          case None =>
            out.append("&amp;")
            written(at + 1, out)
    if text.indexOf('&') < 0 then text else written(0, Written(text.length))

  /** Where a code ends, and how it is written. */
  final private case class Code(end: Int, form: String)

  private def code(text: String, at: Int): Option[Code] =
    val isNumber = text.startsWith("#", at + 1)
    val isHexadecimal = text.regionMatches(true, at, "&#x", 0, "&#x".length)
    if isHexadecimal then
      number(text, at + "&#x".length, Hexadecimal).map: (end, point) =>
        Code(end, s"&#x${Integer.toHexString(point)};")
    else if isNumber then
      number(text, at + "&#".length, Decimal).map((end, point) => Code(end, s"&#$point;"))
    else
      val end = ends(text, at + 1, isOfName)
      Option.when(end > at + 1 && text.startsWith(";", end)):
        Code(end + 1, named(text.substring(at + 1, end)))

  private def number(text: String, from: Int, radix: Int): Option[(Int, Int)] =
    val end =
      ends(text, from, character => character < Ascii && Character.digit(character, radix) >= 0)
    val digits = text.substring(from, end).dropWhile(_ == '0')
    Option
      .when(digits.nonEmpty && digits.length <= MostDigits && text.startsWith(";", end)):
        (end + 1, Integer.parseInt(digits, radix))
      .filter((_, point) => isValid(point))

  private val Ascii = 0x80
  private val Decimal = 10
  private val Hexadecimal = 16

  /** The last character, 1114111, has seven digits. */
  private val MostDigits = 7

  @tailrec private def ends(text: String, at: Int, isIn: Char => Boolean): Int =
    if at < text.length && isIn(text.charAt(at)) then ends(text, at + 1, isIn) else at

  private def isOfName(character: Char): Boolean =
    character >= Ascii || Character.isLetterOrDigit(character)

  private def isValid(point: Int): Boolean =
    point == '\t' || point == '\n' || (point >= ' ' && point <= '~') ||
      (point >= FirstHigh && point < Character.MIN_SURROGATE) ||
      (point > Character.MAX_SURROGATE && point <= LastOfPlane) ||
      (point >= Character.MIN_SUPPLEMENTARY_CODE_POINT && point <= Character.MAX_CODE_POINT)

  private val FirstHigh = 0xa0
  private val LastOfPlane = 0xfffd

  private def named(name: String): String =
    if Kept(name) then s"&$name;"
    else if MarkNames(name) then "&rlm;"
    else
      Escapes.namedCharacters
        .get(name)
        .fold(s"&amp;$name;")(_.codePoints.toArray.map(point => s"&#$point;").mkString)

  private val Kept = Set("lt", "gt", "amp", "quot")

  /** The names that MediaWiki alone has, for the mark U+200F. */
  private val MarkNames = Set("רלמ", "رلم")
