package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.math.{BigDecimal, RoundingMode}

import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.title.Title

import LanguageRules.{Digits, Separators}

/** Numbers as MediaWiki writes and reads them in a language (`Language::formatNum`).
  *
  * @param ownNotANumber
  *   the wiki's words for what PHP calls `NAN`, when the site gives them
  * @param notANumber
  *   those, or else the usual ones, which tells of a problem
  */
private[expand] final class Numbers(
    rules: LanguageRules,
    ownNotANumber: Option[String],
    notANumber: => String
):

  /** `text` with its numbers written in groups. */
  def written(text: String): String =
    if rules.sizes.isEmpty then ungrouped(text) else eachNumber(text)(grouped)

  /** `text` with its numbers as they are, but for the sign and the digits. */
  def ungrouped(text: String): String = eachNumber(text)(rules.digits.written)

  /** Whether `text` has a digit that this language reads. */
  def hasDigit(text: String): Boolean =
    text.exists(Digits.isPlain) || rules.digits.isIn(text)

  /** What `written` was before it was written so. */
  def read(written: String): String =
    if written == Numbers.Infinite then "INF"
    else
      val signed = written.replace(Numbers.Minus, "-")
      if signed == s"-${Numbers.Infinite}" then "-INF"
      else if isNotANumber(written) then "NAN"
      else unseparated(signed)

  /** Whether `text` is the wiki's words for no number. When they are not known, a text with a digit
    * is taken for a number, so that not every number tells of a problem.
    */
  private def isNotANumber(text: String): Boolean = ownNotANumber match
    case Some(own) => text == own
    case None      =>
      text.nonEmpty && !hasDigit(text) && text == notANumber

  private def unseparated(text: String): String =
    val Separators(decimal, group) = rules.read.getOrElse(Separators.Plain)
    val signs = Vector(decimal -> ".", group -> "", "," -> "").filter((sign, _) => sign.nonEmpty)
    rules.digits
      .read(text)
      .codePoints
      .toArray
      .iterator
      .map(Character.toString(_))
      .map(sign => signs.collectFirst { case (`sign`, plain) => plain }.getOrElse(sign))
      .mkString

  /** `text` with `write` made on it when it is a number, else on each number in it. */
  private def eachNumber(text: String)(write: String => String): String =
    def signed(number: String) = write(number).replace("-", Numbers.Minus)
    text match
      case ""                             => ""
      case "NAN"                          => notANumber
      case "INF"                          => Numbers.Infinite
      case "-INF"                         => s"${Numbers.Minus}${Numbers.Infinite}"
      case _ if PhpNumber.isNumeric(text) => signed(text)
      case _                              =>
        Numbers.InText.replaceAllIn(
          text,
          number =>
            Regex.quoteReplacement(if number.matched.isEmpty then "" else signed(number.matched))
        )

  private def grouped(number: String): String =
    val digits = number.stripPrefix("-").iterator.takeWhile(Digits.isPlain)
    val isShort = digits.take(rules.leastGrouped).size < rules.leastGrouped
    if isShort || number == "-0" then
      rules.digits
        .written(number)
        .replace(".", rules.read.fold(Separators.Plain.decimal)(_.decimal))
    else rules.groupedDigits.written(formatted(number))

  /** `number` as ICU's formatter writes it, with as many digits as it has, or, when it is not
    * plain, as `1e5`, with up to three after the point.
    */
  private def formatted(number: String): String =
    val value = number.trim.toDouble
    val sign = if value < 0 || 1 / value < 0 then "-" else ""
    if value.isInfinite then sign + Numbers.Infinite
    else
      val decimal = BigDecimal(value.toString).abs
      number match
        case Numbers.Plain(whole, fraction) =>
          val places = (fraction.length - 1).max(0)
          val least = if whole.length > Numbers.MostPadded then 1 else whole.length
          // Zeros are added to the text: a page may ask for a million of them.
          val known = places.min(decimal.scale.max(0))
          val rounded = decimal.setScale(known, RoundingMode.HALF_EVEN)
          val point = if fraction.isEmpty then "" else rules.separators.decimal
          sign + joined(rounded, least, point) + "0" * (places - known)
        case _ =>
          val rounded = decimal.setScale(Numbers.MostPlaces, RoundingMode.HALF_EVEN)
          val short = rounded.stripTrailingZeros
          val isWhole = short.scale <= 0
          sign + joined(
            if isWhole then short.setScale(0) else short,
            1,
            if isWhole then "" else rules.separators.decimal
          )

  /** `number` in groups, with `least` digits before the `point` at least. */
  private def joined(number: BigDecimal, least: Int, point: String): String =
    val text = number.toPlainString
    val (whole, fraction) = text.span(_ != '.')
    val digits = whole.dropWhile(_ == '0')
    val padded = "0" * (least - digits.length) + digits
    val (before, last) = padded.splitAt(padded.length - rules.sizes.head)
    val size = rules.sizes.last
    val first = before.length % size
    val groups = before.take(first) +: before.drop(first).grouped(size).toVector :+ last
    groups.filter(_.nonEmpty).mkString(rules.separators.group) + point + fraction.drop(1)

private[wikitext] object Numbers:

  /** `number` in the language of `page`; as it is when the rules of that are not here. */
  def onPage(page: Title, site: ExpansionSite, number: Int): String =
    site
      .rulesOf(LanguageRules.codeOf(page, site.general.lang))
      .fold(number.toString)(Numbers(_, None, "").written(number.toString))

  private val Minus = "\u2212"
  private val Infinite = "∞"

  /** The digits after the point of a number that is not plain. */
  private val MostPlaces = 3

  /** The digits before the point up to which a number keeps the zeros that it begins with. */
  private val MostPadded = 999

  /** A line may end after the number, as before a tag. */
  private val Plain = """-?([0-9]*)((?:\.[0-9]*)?)\n?""".r

  private val InText =
    """(?:-(?=[0-9.]))?(?:[0-9]+|(?=\.[0-9]))(?:\.[0-9]*)?(?:[Ee][-+]?[0-9]+)?""".r

  val ById: Map[String, PlainCall => Result] = Map("formatnum" -> formatted)

  private def formatted(call: PlainCall): Result =
    val numbers = call.run.numbers
    val written = Places.flatMap(option(call, _))
    val change: String => String =
      if written.contains("rawsuffix") then numbers.read
      else
        val write =
          if written.contains("nocommafysuffix") then numbers.ungrouped else numbers.written
        if written.contains("lossless") then number => lossless(number, numbers, write) else write
    Result.Text(Marks.around(call.first)(change))

  /** `number` written, unless it could not be read back. */
  private def lossless(number: String, numbers: Numbers, write: String => String): String =
    val written = write(number)
    if numbers.read(written) == number then written else number

  /** Where an option may stand among the arguments. */
  private val Places = Vector(1, 2)

  private val Options = Vector("rawsuffix", "nocommafysuffix", "lossless")

  private def option(call: PlainCall, n: Int): Option[String] =
    Options.find(call.run.site.syntax.isWord(_, call(n)))
