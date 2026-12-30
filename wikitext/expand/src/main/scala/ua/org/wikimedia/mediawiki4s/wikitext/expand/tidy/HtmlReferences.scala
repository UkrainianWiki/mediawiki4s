package ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences

/** The codes of characters as browsers read them in the text of a page (`Tokenizer::handleCharRefs`
  * of RemexHtml), where [[CharacterReferences]] has the rules of wikitext.
  */
private[tidy] object HtmlReferences:

  /** `text` with `&#65;`, `&#65`, `&#x41;` and `&copy;` as characters. A name is read with its `;`
    * only, though HTML has some that need none: who calls this has no such ones in the text.
    */
  def decoded(text: String): String =
    if !text.contains('&') then text
    else Reference.replaceAllIn(text, found => Regex.quoteReplacement(characterOf(found)))

  private def characterOf(found: Regex.Match): String =
    def number(name: String, radix: Int) = Option(found.group(name)).map(character(_, radix))
    number("decimal", Decimal)
      .orElse(number("hexadecimal", Hexadecimal))
      .getOrElse(CharacterReferences.decoded(found.matched))

  private def character(written: String, radix: Int): String =
    val digits = written.dropWhile(_ == '0')
    val code =
      if digits.isEmpty || digits.length > MostDigits then 0 else Integer.parseInt(digits, radix)
    if code == 0 || !Character.isValidCodePoint(code) || Character.getType(code) == Surrogate then
      Unreadable
    else if code >= FirstOfWindows && code < FirstOfWindows + Windows.length then
      Windows.substring(code - FirstOfWindows, code - FirstOfWindows + 1)
    else Character.toString(code)

  private val Reference =
    ("&(?:#(?:(?<decimal>[0-9]++)|[xX](?<hexadecimal>[0-9A-Fa-f]++));?+|" +
      "[A-Za-z][A-Za-z0-9]*+;)").r

  private val Decimal = 10
  private val Hexadecimal = 16

  /** The last character, 1114111, has seven digits. */
  private val MostDigits = 7
  private val Surrogate: Int = Character.SURROGATE.toInt
  private val Unreadable = "\ufffd"

  /** What the numbers from 128 mean, which are those of Windows; five of them mean nothing there.
    */
  private val FirstOfWindows = 0x80
  private val Windows =
    "\u20ac\u0081\u201a\u0192\u201e\u2026\u2020\u2021\u02c6\u2030\u0160\u2039\u0152\u008d\u017d\u008f" +
      "\u0090\u2018\u2019\u201c\u201d\u2022\u2013\u2014\u02dc\u2122\u0161\u203a\u0153\u009d\u017e\u0178"
