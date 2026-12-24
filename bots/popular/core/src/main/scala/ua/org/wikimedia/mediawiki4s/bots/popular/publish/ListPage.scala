package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.Labels

/** The wiki page the list is published on: the list stands between two HTML comments, and what a
  * person writes around them is theirs, kept as it is.
  */
object ListPage:

  /** The comment before the list. */
  val Open: String = "<!-- mediawiki4s-popular -->"

  /** The comment after the list. */
  val Close: String = "<!-- /mediawiki4s-popular -->"

  private val SummaryKey = "publish.summary"
  private val EnglishSummary = "Most read articles, {from} to {to} (mediawiki4s popular bot)"

  /** The text of a new page: the list, which ends with a newline, between the markers. */
  def created(list: String): String = s"$Open\n$list$Close\n"

  /** The page's text with what is between its markers replaced by the list, every character outside
    * them as it was; `Left` with the reason unless the page holds each marker once, [[Open]] first.
    */
  def replaced(current: String, list: String): Either[String, String] =
    val open = current.indexOf(Open)
    val close = current.indexOf(Close)
    val once = open == current.lastIndexOf(Open) && close == current.lastIndexOf(Close)
    Either.cond(
      once && open >= 0 && close > open,
      s"${current.take(open + Open.length)}\n$list${current.drop(close)}",
      s"the page must hold $Open and then $Close, each once: the list goes between them"
    )

  /** The edit summary, in the wiki's language where the bot has it. */
  def summary(wiki: String, from: LocalDate, to: LocalDate): String =
    Labels
      .texts(wiki)
      .getOrElse(SummaryKey, EnglishSummary)
      .replace("{from}", from.toString)
      .replace("{to}", to.toString)
