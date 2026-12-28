package ua.org.wikimedia.mediawiki4s.wikitext.expand

import ua.org.wikimedia.mediawiki4s.title.{Namespace, Title}

import LanguageRules.{Whole, WordRule}

/** What a language decides about numbers, words and dates in MediaWiki 1.47.
  *
  * @param code
  *   its code, as `uk`
  * @param decimal
  *   what stands before the fraction of a number
  * @param group
  *   what stands between the thousands
  * @param leastGrouped
  *   how many digits before the fraction a number has at least that is written in groups
  * @param plural
  *   which of its forms, from 0, a word has after a whole number
  * @param fractionForm
  *   which it has after any other number
  * @param cases
  *   the rules by which the names of projects and languages change, by the name of the case
  * @param time
  *   its names of months and days and its forms of a date
  */
private[wikitext] final case class LanguageRules(
    code: String,
    decimal: String,
    group: String,
    leastGrouped: Int,
    plural: Long => Int,
    fractionForm: Int,
    cases: Map[String, Vector[WordRule]],
    time: LanguageRules.TimeWords
):

  /** Which form a word has after `number`, as PHP writes it. */
  def pluralForm(number: String): Int = number match
    case Whole(digits) => plural(digits.toLong)
    case _             => fractionForm

  /** `word` in the case `name`, by the first of its rules that is for such a word. */
  def inCase(word: String, name: String): String =
    val rules = cases.getOrElse(name, Vector.empty)
    rules.iterator.flatMap(_.changed(word)).nextOption().getOrElse(word)

private[wikitext] object LanguageRules:

  /** A word that ends with `ending` has `to` there, and `before` at its beginning. With `isPart`
    * the ending has to have something before it. Of a text with several lines the last is the word.
    */
  final case class WordRule(ending: String, to: String, before: String, isPart: Boolean):

    def changed(text: String): Option[String] =
      val end = if text.endsWith("\n") then text.length - 1 else text.length
      val start = text.lastIndexOf('\n', end - 1) + 1
      val line = text.substring(start, end)
      val least = ending.length + (if isPart then 1 else 0)
      Option.when(line.endsWith(ending) && line.length >= least):
        s"${text.substring(0, start)}$before${line.dropRight(ending.length)}$to${text.substring(end)}"

  /** The names of months, after a day too (`monthsOf`), and of days, from Sunday on, as MediaWiki
    * has them where a wiki does not change them, and the formats of `#timef` by their names.
    */
  final case class TimeWords(
      months: Vector[String],
      monthsOf: Vector[String],
      shortMonths: Vector[String],
      days: Vector[String],
      shortDays: Vector[String],
      formats: Map[String, String]
  )

  private def names(text: String): Vector[String] = text.split("\\s+").toVector

  /** The formats for a date that is written as `date`. */
  private def formats(date: String): Map[String, String] =
    Map("time" -> "H:i", "date" -> date, "both" -> s"H:i, $date", "pretty" -> "j F")

  private val UkrainianTimes = TimeWords(
    months = names(
      "січень лютий березень квітень травень червень липень серпень вересень жовтень листопад грудень"
    ),
    monthsOf = names(
      "січня лютого березня квітня травня червня липня серпня вересня жовтня листопада грудня"
    ),
    shortMonths = names("січ лют бер кві трав чер лип сер вер жов лис груд"),
    days = names("неділя понеділок вівторок середа четвер п'ятниця субота"),
    shortDays = names("Нд Пн Вт Ср Чт Пт Сб"),
    formats = formats("j xg Y")
  )

  /** The letters of a short name in English. */
  private val ShortName = 3

  private val EnglishTimes =
    val months = DateWords.Months.map(_.capitalize)
    val days = DateWords.Days.map(_.capitalize)
    TimeWords(
      months = months,
      monthsOf = months,
      shortMonths = months.map(_.take(ShortName)),
      days = days,
      shortDays = days.map(_.take(ShortName)),
      formats = formats("j F Y")
    )

  private val Whole = "-?([0-9]+)".r

  /** One for the words that go on before `ending`. */
  private def after(ending: String, to: String) = WordRule(ending, to, "", isPart = true)

  /** One for `word`, alone or at the end of another. */
  private def word(word: String, to: String) = WordRule(word, to, "", isPart = false)

  /** One for all other words, which get `text` before them. */
  private def before(text: String) = WordRule("", "", text, isPart = true)

  private val Tens = 10
  private val Hundreds = 100
  private val TwoToFour = 2L to 4L

  // The forms of a word in Ukrainian, in the order in which they are given.
  private val One = 0
  private val Few = 1
  private val Many = 2
  private val Other = 3

  private def pluralInUkrainian(number: Long): Int =
    val last = number % Tens
    val isTeen = number % Hundreds / Tens == 1
    if last == 1 && !isTeen then One
    else if TwoToFour.contains(last) && !isTeen then Few
    else Many

  /** `languages/data/grammarTransformations/uk.json`. */
  private val UkrainianCases = Map(
    "genitive" -> Vector(
      after("ія", "ії"),
      after("ти", "т"),
      after("ди", "дів"),
      after("ник", "ника")
    ),
    "accusative" -> Vector(after("ія", "ію")),
    "locative" -> Vector(before("у ")),
    "languagegen" -> Vector(after("ка", "кої"), word("іврит", "івриту"), word("їдиш", "їдишу")),
    "languageadverb" -> Vector(
      after("ка", "кою"),
      word("іврит", "івритом"),
      word("їдиш", "їдишом"),
      before("мовою ")
    )
  )

  private val Ukrainian = LanguageRules(
    code = "uk",
    decimal = ",",
    group = "\u00a0",
    leastGrouped = 5,
    plural = pluralInUkrainian,
    fractionForm = Other,
    cases = UkrainianCases,
    time = UkrainianTimes
  )

  private val English = LanguageRules(
    code = "en",
    decimal = ".",
    group = ",",
    // Every number goes through the formatter, short ones too.
    leastGrouped = 0,
    plural = number => if number == 1 then 0 else 1,
    fractionForm = 1,
    cases = Map.empty,
    time = EnglishTimes
  )

  private val ByCode: Map[String, LanguageRules] =
    Vector(Ukrainian, English).map(rules => rules.code -> rules).toMap

  /** The rules of the language `code`, `None` for one that is not here. */
  def of(code: String): Option[LanguageRules] = ByCode.get(code)

  /** The language that `page` is written in, on a wiki in `language`: a text of the interface may
    * be in another, `MediaWiki:Sunday/en`.
    */
  def codeOf(page: Title, language: String): String =
    val name = page.text.value
    Option
      .when(page.ns == Namespace.MediaWiki)(name.substring(name.lastIndexOf('/') + 1))
      .filter(last => last.length < name.length && LanguageCode.matches(last))
      .getOrElse(language)

  private val LanguageCode = "(?i)[a-z]{2,}(?:-[a-z0-9]+)*".r
