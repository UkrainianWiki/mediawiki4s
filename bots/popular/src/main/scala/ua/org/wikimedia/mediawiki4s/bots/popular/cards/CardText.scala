package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.nio.charset.StandardCharsets.UTF_8
import java.text.NumberFormat
import java.time.format.{DateTimeFormatter, FormatStyle}
import java.time.{LocalDate, MonthDay}
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.popular.Labels

/** The words of a card: its title, its period, its footer, and the views as the wiki's language
  * writes numbers.
  */
final case class CardText(title: String, period: String, footer: String, locale: Locale):

  /** `765011` as `765 011` in Ukrainian (a no-break space), `765,011` in English. */
  def views(n: Long): String = NumberFormat.getIntegerInstance(locale).format(n)

object CardText:
  private val TitleKey = "card.title."
  private val FooterKey = "card.footer"
  private val EnglishTitle = "Most read articles of {wiki}"
  private val EnglishFooter =
    "Readers' views from {from} to {to}, redirects included, bots and crawlers left out. " +
      "Source: Wikimedia page view dumps (dumps.wikimedia.org)."
  private val NewYear = MonthDay.of(1, 1)
  private val NewYearsEve = MonthDay.of(12, 31)

  /** The texts of `wiki` (`{language}.{project}`) over the period, from `texts` (the keys
    * `card.title.{project}` and `card.footer`), English for what they lack.
    */
  def apply(wiki: String, from: LocalDate, to: LocalDate, texts: Map[String, String]): CardText =
    val language = wiki.takeWhile(_ != '.')
    val project = wiki.drop(language.length + 1)
    val ownTexts = texts.contains(FooterKey)
    val locale = if ownTexts then Locale.forLanguageTag(language) else Locale.ENGLISH
    val days =
      if ownTexts then DateTimeFormatter.ofPattern("d MMMM yyyy", locale)
      else DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
    val first = days.format(from)
    val last = days.format(to)
    val wholeYear =
      from.getYear == to.getYear && MonthDay.from(from) == NewYear &&
        MonthDay.from(to) == NewYearsEve
    CardText(
      title = texts.getOrElse(TitleKey + project, EnglishTitle.replace("{wiki}", wiki)),
      period = if wholeYear then from.getYear.toString else s"$first — $last",
      footer = texts
        .getOrElse(FooterKey, EnglishFooter)
        .replace("{from}", first)
        .replace("{to}", last),
      locale = locale
    )

  /** The texts kept for the wiki's language in the bot's resources (`labels/{language}.tsv`). */
  def forWiki(wiki: String, from: LocalDate, to: LocalDate): CardText =
    val language = wiki.takeWhile(_ != '.')
    val texts = Option(classOf[Labels].getResourceAsStream(s"labels/$language.tsv"))
      .fold(Map.empty) { in =>
        try Labels.read(String(in.readAllBytes, UTF_8).linesIterator.toVector)
        finally in.close()
      }
    CardText(wiki, from, to, texts)
