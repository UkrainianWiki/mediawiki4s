package ua.org.wikimedia.mediawiki4s.wikitext.lua

import CharacterSet.*

/** Characters that a pattern of `mw.ustring` takes at one place. */
private[lua] sealed abstract class CharacterSet:
  def has(code: Int): Boolean

private[lua] object CharacterSet:

  object All extends CharacterSet:
    def has(code: Int): Boolean = true

  object None extends CharacterSet:
    def has(code: Int): Boolean = false

  final class Single(val only: Int) extends CharacterSet:
    def has(code: Int): Boolean = code == only

  /** Those that `holds` tells. For ASCII it is asked once. `category` is given for a class that is
    * one.
    */
  final class Several(holds: Int => Boolean, val category: Option[Category])
      extends CharacterSet:
    private val low = bits(0)
    private val high = bits(Bits)

    private def bits(from: Int): Long =
      (0 until Bits).foldLeft(0L)((all, bit) => if holds(from + bit) then all | 1L << bit else all)

    def has(code: Int): Boolean =
      if code < Bits then (low >>> code & 1) != 0
      else if code < Bits + Bits then (high >>> (code - Bits) & 1) != 0
      else holds(code)

  /** A category of Unicode's, by the letter of its class, or with `isOthers` all that is not in it.
    * `isGeneral` tells one that is made of several.
    */
  final case class Category(letter: Char, isOthers: Boolean):
    def isGeneral: Boolean = letter == 'a' || letter == 'p'

  object Category:
    private[CharacterSet] def named(letter: Char, isOthers: Boolean): Option[Category] =
      Option.when("acdlpu".contains(letter))(Category(letter, isOthers))

    def of(set: CharacterSet): Option[Category] = set match
      case several: Several => several.category
      case _                => Option.empty

  private val Bits = 64

  /** Those of any of `parts`, or with `isNot` all others. */
  def of(parts: Vector[Int => Boolean], isNot: Boolean): CharacterSet =
    if parts.isEmpty then if isNot then All else None
    else Several(code => parts.exists(_(code)) != isNot, Option.empty)

  /** The class of `%a`, `%d` and so on; `None` for a letter without one. */
  def named(letter: Int): Option[CharacterSet] = Classes.get(letter)

  // The classes of characters of Unicode

  private def mask(types: Byte*): Int = types.map(1 << _).sum

  private def isOf(mask: Int)(code: Int): Boolean = (1 << Character.getType(code) & mask) != 0

  private val Letters = mask(
    Character.UPPERCASE_LETTER,
    Character.LOWERCASE_LETTER,
    Character.TITLECASE_LETTER,
    Character.MODIFIER_LETTER,
    Character.OTHER_LETTER
  )
  private val Digits = mask(Character.DECIMAL_DIGIT_NUMBER)
  private val Marks = mask(
    Character.CONNECTOR_PUNCTUATION,
    Character.DASH_PUNCTUATION,
    Character.START_PUNCTUATION,
    Character.END_PUNCTUATION,
    Character.INITIAL_QUOTE_PUNCTUATION,
    Character.FINAL_QUOTE_PUNCTUATION,
    Character.OTHER_PUNCTUATION
  )
  private val Blanks =
    mask(Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR)

  /** What PCRE takes for a blank besides. */
  private def isBlank(code: Int): Boolean =
    code >= '\t' && code <= '\r' || code == '\u0085' || code == '\u180e' || isOf(Blanks)(code)

  private def isHexadecimal(code: Int): Boolean =
    val narrow = if code >= '\uff10' && code <= '\uff46' then code - '\uff10' + '0' else code
    narrow >= '0' && narrow <= '9' || narrow >= 'A' && narrow <= 'F' ||
    narrow >= 'a' && narrow <= 'f'

  /** The class of a small letter; the capital one has all others. */
  private val Classes: Map[Int, CharacterSet] =
    Vector[(Char, Int => Boolean)](
      'a' -> isOf(Letters),
      'c' -> isOf(mask(Character.CONTROL)),
      'd' -> isOf(Digits),
      'l' -> isOf(mask(Character.LOWERCASE_LETTER)),
      'p' -> isOf(Marks),
      's' -> isBlank,
      'u' -> isOf(mask(Character.UPPERCASE_LETTER)),
      'w' -> isOf(Letters | Digits),
      'x' -> isHexadecimal,
      'z' -> (_ == 0)
    ).flatMap: (letter, holds) =>
      Vector(
        letter.toInt -> Several(holds, Category.named(letter, isOthers = false)),
        letter.toUpper.toInt ->
          Several(code => !holds(code), Category.named(letter, isOthers = true))
      )
    .toMap
