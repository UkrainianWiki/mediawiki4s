package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

import java.nio.charset.StandardCharsets

import scala.util.Using

/** How a language writes the numbers of footnotes.
  *
  * @param digits
  *   its own digits from 0 to 9, `None` for those of English
  * @param decimal
  *   what stands before the fraction of a number
  */
final private[html] case class Numerals(digits: Option[String], decimal: String):

  /** `number`, a text of the digits 0 to 9, in the digits of the language. */
  def written(number: String): String =
    digits.fold(number)(own => number.map(digit => own.charAt(digit.asDigit)))

private[html] object Numerals:

  private val English = Numerals(None, ".")

  private val File = "numbers.tsv"

  /** Those of the languages that do not write numbers as English does, by their codes: a table that
    * `scripts/wikitext-truth.sh save-numbers` writes.
    */
  private val byCode: Map[String, Numerals] =
    val text = Using.resource(getClass.getResourceAsStream(File)): in =>
      String(in.readAllBytes, StandardCharsets.UTF_8)
    text.linesIterator
      .drop(1)
      .map(_.split('\t'))
      .map:
        case Array(code, digits, decimal) =>
          code -> Numerals(Option(digits).filter(_.nonEmpty), decimal)
        case _ => throw IllegalStateException(s"$File does not read")
      .toMap

  /** Those of the language `code`, in the digits of English unless `ownDigits`. */
  def of(code: String, ownDigits: Boolean): Numerals =
    val own = byCode.getOrElse(code, English)
    if ownDigits then own else own.copy(digits = None)
