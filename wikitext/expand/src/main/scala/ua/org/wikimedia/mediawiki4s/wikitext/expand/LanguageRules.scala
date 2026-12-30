package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

import LanguageRules.{Digits, ReadDigits, Separators}

/** What a language decides about numbers, words and dates in MediaWiki 1.47.
  *
  * @param code
  *   its code, as `uk`
  * @param separators
  *   what a number has before its fraction and between its groups
  * @param read
  *   by which of those a number is read back; none where MediaWiki has no signs of its own for the
  *   language, and writes numbers with those that ICU has
  * @param sizes
  *   how many digits the last group of a number has, and the others; none for a language that never
  *   makes groups
  * @param leastGrouped
  *   how many digits before the fraction a number has at least that is written in groups
  * @param digits
  *   its digits
  * @param groupedDigits
  *   those of a number that is written in groups
  * @param infinite
  *   what stands in groups for a number that is too large for PHP, `1e400`
  * @param readDigits
  *   what each of its digits is when a number is read back, whatever the wiki writes with
  * @param notANumber
  *   its words for what PHP calls `NAN`
  * @param plural
  *   which of its forms a word has after a number
  * @param cases
  *   the rules by which the names of projects and languages change
  * @param time
  *   its names of months and days and its forms of a date
  */
private[wikitext] final case class LanguageRules private[expand] (
    code: String,
    private[expand] val separators: Separators,
    private[expand] val read: Option[Separators],
    private[expand] val sizes: Vector[Int],
    private[expand] val leastGrouped: Int,
    private[expand] val digits: Digits,
    private[expand] val groupedDigits: Digits,
    private[expand] val infinite: String,
    private[expand] val readDigits: ReadDigits,
    private[expand] val notANumber: String,
    private[expand] val plural: PluralRules,
    private[expand] val cases: WordCases,
    private[expand] val time: LanguageRules.TimeWords
):

  /** The same with the digits 0 to 9, for a wiki that has turned the others off. MediaWiki writes
    * such numbers with the signs that it reads, and still reads the language's own digits.
    */
  def withPlainDigits: LanguageRules =
    copy(
      separators = if read.isEmpty then Separators.Plain else separators,
      digits = Digits.Plain,
      groupedDigits = Digits.Plain,
      infinite = LanguageRules.PlainInfinite
    )

private[wikitext] object LanguageRules:

  /** What stands before the fraction of a number, and between its groups. */
  final private[expand] case class Separators(decimal: String, group: String)

  private[expand] object Separators:

    /** Those of a number in a program. */
    val Plain: Separators = Separators(".", ",")

  /** What a number too large for PHP is where the wiki writes 0 to 9. */
  private val PlainInfinite = "INF"

  /** Digits of a language, from 0 to 9. */
  final private[expand] class Digits(own: Vector[String]):

    /** `text` with these in place of 0 to 9. */
    def written(text: String): String =
      if own.isEmpty then text
      else text.flatMap(char => if Digits.isPlain(char) then own(char - '0') else char.toString)

    /** What each of these is when it is read. */
    def toRead: ReadDigits =
      ReadDigits(own.zipWithIndex.map((digit, value) => digit -> value.toString).toMap)

  private[expand] object Digits:

    /** Those that every language reads. */
    val Plain: Digits = Digits(Vector.empty)

    def of(text: String): Digits =
      Digits(text.codePoints.toArray.toVector.map(Character.toString(_)))

    def isPlain(char: Char): Boolean = char >= '0' && char <= '9'

  /** What stands for each sign of `values` when a number is read back. */
  final private[expand] class ReadDigits(values: Map[String, String]):

    def read(text: String): String =
      if !isIn(text) then text
      else
        val out = StringBuilder()
        text.codePoints.forEach: sign =>
          val written = Character.toString(sign)
          out ++= values.getOrElse(written, written)
        out.result()

    /** Whether `text` has a sign that is read as another. */
    def isIn(text: String): Boolean = values.keysIterator.exists(text.contains(_))

  private[expand] object ReadDigits:

    /** Those of a language that reads 0 to 9 as the signs of `text`. */
    def ofPlain(text: String): ReadDigits =
      val signs = text.codePoints.toArray.toVector.map(Character.toString(_))
      ReadDigits(signs.zipWithIndex.map((sign, value) => value.toString -> sign).toMap)

  /** The names of months, after a day too (`monthsOf`), and of days, from Sunday on, as MediaWiki
    * has them where a wiki does not change them, and the formats of `#timef` by their names.
    */
  final private[expand] case class TimeWords(
      months: Vector[String],
      monthsOf: Vector[String],
      shortMonths: Vector[String],
      days: Vector[String],
      shortDays: Vector[String],
      formats: Map[String, String]
  )

  /** The names of the formats of dates, the last two those that values of items are written by. */
  private[expand] val Formats: Vector[String] =
    Vector("time", "date", "both", "pretty", "valueDate", "valueMonth")

  /** Those that were asked for: no more than MediaWiki knows. */
  private val known = ConcurrentHashMap[String, LanguageRules]()

  /** The rules of the language `code`, `None` for one that MediaWiki does not know. */
  def of(code: String): Option[LanguageRules] =
    Option(known.get(code)).orElse:
      RulesTable.of(code).map(row => known.computeIfAbsent(code, _ => read(row)))

  private def read(row: RulesTable.Row): LanguageRules =
    val separators = Separators(row.text("decimal"), row.text("group"))
    val digits = Digits.of(row.text("digits"))
    val isCode = row.text("code").split(',').toSet
    LanguageRules(
      code = row.code,
      separators = separators,
      read = row.texts("read") match
        case Vector(decimal, group) => Some(Separators(decimal, group))
        case _                      => None,
      sizes = row.text("sizes").split(',').toVector.filter(_.nonEmpty).map(_.toInt),
      leastGrouped = row.text("from").toInt,
      digits = digits,
      groupedDigits = row.text("grouped") match
        case ""   => digits
        case text => Digits.of(text),
      infinite = row.text("infinite"),
      readDigits = row.text("back") match
        case ""   => digits.toRead
        case text => ReadDigits.ofPlain(text),
      notANumber = row.text("nan"),
      plural = PluralRules.parse(row.text("plural"), isOfWhole = isCode("plural")),
      cases = WordCases.read(row.texts("cases"), isCode("grammar")),
      time = TimeWords(
        months = row.texts("months"),
        monthsOf = row.texts("monthsOf"),
        shortMonths = row.texts("shortMonths"),
        days = row.texts("days"),
        shortDays = row.texts("shortDays"),
        formats = Formats.map(name => name -> row.text(name)).toMap
      )
    )

  /** The language that `page` is written in, on a wiki in `language`: a text of the interface may
    * be in another, `MediaWiki:Sunday/en`.
    */
  def codeOf(page: Title, language: String): String =
    val name = page.text.value
    Option
      .when(page.ns == Namespace.MediaWiki)(name.substring(name.lastIndexOf('/') + 1))
      .filter(last => last.length < name.length && RulesTable.has(last.toLowerCase(Locale.ROOT)))
      .getOrElse(language)
