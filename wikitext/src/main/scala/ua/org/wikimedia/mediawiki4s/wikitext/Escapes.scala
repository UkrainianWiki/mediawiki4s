package ua.org.wikimedia.mediawiki4s.wikitext

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

import scala.util.matching.Regex

/** Characters that the target of a link writes as codes. */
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
    "&(?:#(?<decimal>[0-9]++)|#[xX](?<hexadecimal>[0-9A-Fa-f]++)|(?<name>[A-Za-z0-9]++));".r

  /** `&#58;`, `&#x3A;` and `&colon;` as `:`. A name that is not in [[Names]] is taken for that of a
    * character that no rule of a title is about, so [[Siblings.Unknown]] stands for it.
    */
  def referencesDecoded(name: String): String =
    if !name.contains('&') then name
    else Reference.replaceAllIn(name, reference => Regex.quoteReplacement(characterOf(reference)))

  private def characterOf(reference: Regex.Match): String =
    def group(name: String) = Option(reference.group(name))
    group("decimal")
      .map(character(_, Decimal))
      .orElse(group("hexadecimal").map(character(_, Hexadecimal)))
      .orElse(group("name").flatMap(Names.get))
      .getOrElse(Siblings.Unknown.toString)

  /** The character of a number, or the one that stands for what cannot be read. */
  private def character(digits: String, radix: Int): String =
    val number = digits.dropWhile(_ == '0')
    val code =
      if number.isEmpty || number.length > MostDigits then 0 else Integer.parseInt(number, radix)
    if isCharacter(code) then Character.toString(code) else Unreadable.toString

  /** The last character, 1114111, has seven digits. */
  private val MostDigits = 7

  private def isCharacter(code: Int): Boolean =
    Character.isValidCodePoint(code) && Character.getType(code) != Character.SURROGATE &&
      (!Character.isISOControl(code) || code == '\t' || code == '\n')

  /** The names of the characters that decide whether a text is a title, and of which namespace. */
  private val Names: Map[String, String] = Map(
    "&" -> "amp AMP",
    ":" -> "colon",
    "#" -> "num",
    "/" -> "sol",
    "." -> "period",
    "%" -> "percnt",
    "_" -> "lowbar UnderBar",
    "<" -> "lt LT",
    ">" -> "gt GT",
    "[" -> "lbrack lsqb",
    "]" -> "rbrack rsqb",
    "{" -> "lbrace lcub",
    "}" -> "rbrace rcub",
    "|" -> "vert verbar VerticalLine",
    "\n" -> "NewLine",
    "\t" -> "Tab",
    "\u200e" -> "lrm",
    "\u200f" -> "rlm",
    "\u00a0" -> ("nbsp NonBreakingSpace ensp emsp emsp13 emsp14 numsp puncsp thinsp ThinSpace " +
      "hairsp VeryThinSpace MediumSpace ThickSpace")
  ).flatMap((character, names) => names.split(' ').toVector.map(_ -> character))
