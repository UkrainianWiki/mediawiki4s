package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.text.NumberFormat
import java.time.format.{DateTimeFormatter, FormatStyle}
import java.time.{LocalDate, MonthDay}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.popular.{Label, Labels}

/** The words of a card: its title, its period, its footer, and the views as the wiki's language
  * writes numbers.
  */
final case class CardText(title: String, period: String, footer: String, locale: Locale):

  /** `765011` as `765 011` in Ukrainian (a no-break space), `765,011` in English. */
  def views(n: Long): String = NumberFormat.getIntegerInstance(locale).format(n)

object CardText:
  /** The project whose cards have a title of their own. */
  private val Wikipedia = "wikipedia"
  private val NewYear = MonthDay.of(1, 1)
  private val NewYearsEve = MonthDay.of(12, 31)

  /** Whether the period is one calendar year, from its first day to its last. */
  private[popular] def wholeYear(from: LocalDate, to: LocalDate): Boolean =
    from.getYear == to.getYear && MonthDay.from(from) == NewYear &&
      MonthDay.from(to) == NewYearsEve

  /** The words of the cards of `wiki` (`{language}.{project}`) over the period. The days and the
    * numbers are written as in the footer's language.
    */
  def apply(wiki: String, from: LocalDate, to: LocalDate, texts: Messages): CardText =
    val project = wiki.dropWhile(_ != '.').drop(1)
    val language = texts.languageOf(Label.CardFooter)
    val locale = Locale.forLanguageTag(language)
    val days =
      if language == Messages.English then
        DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
      else DateTimeFormatter.ofPattern("d MMMM yyyy", locale)
    val first = days.format(from)
    val last = days.format(to)
    CardText(
      title =
        texts(if project == Wikipedia then Label.WikipediaCardTitle else Label.CardTitle, wiki),
      period = if wholeYear(from, to) then from.getYear.toString else s"$first — $last",
      footer = texts(Label.CardFooter, first, last),
      locale = locale
    )

  /** The words in the wiki's language, English for what the bot lacks in it. */
  def forWiki(wiki: String, from: LocalDate, to: LocalDate): CardText =
    CardText(wiki, from, to, Labels.texts(wiki))
