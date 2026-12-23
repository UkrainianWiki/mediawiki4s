package ua.org.wikimedia.mediawiki4s.pageviews

import java.nio.charset.StandardCharsets.UTF_8
import java.time.format.DateTimeFormatter
import java.time.{LocalDate, YearMonth}

import sttp.client4.*
import sttp.model.{StatusCode, Uri}
import ua.org.wikimedia.mediawiki4s.dumps.Http

/** A row of a [[PageviewsApi.top]] list: a title as it was read, redirects apart. */
final case class TopPage(title: String, views: Long, rank: Int)

/** The page view part of Wikimedia's analytics API. A wiki is named by its language code and its
  * project, `{language}.{project}`.
  * https://doc.wikimedia.org/generated-data-platform/aqs/analytics-api/
  */
final class PageviewsApi(http: Http, root: Uri):
  import PageviewsApi.*

  /** The service at [[PageviewsApi.Root]]. */
  def this(http: Http) = this(http, PageviewsApi.Root)

  /** The month's most viewed pages, at most 1,000, people's views only; `None` when the service has
    * no list for it (the current month, and some past ones).
    */
  def top(wiki: String, month: YearMonth): Option[Vector[TopPage]] =
    top(wiki, month, "all-days")

  /** The day's most viewed pages, at most 1,000. */
  def top(wiki: String, day: LocalDate): Option[Vector[TopPage]] =
    top(wiki, YearMonth.from(day), day.format(TwoDigitDay))

  private def top(wiki: String, month: YearMonth, day: String): Option[Vector[TopPage]] =
    val year = month.getYear.toString
    items(uri"$root/top/$wiki/all-access/$year/${month.format(TwoDigitMonth)}/$day").map(
      _.flatMap(_("articles").arr).map(row =>
        TopPage(spaced(row("article").str), row("views").num.toLong, row("rank").num.toInt)
      )
    )

  /** The views of one title from `from` to `to`, both included; 0 when none is recorded. Views
    * through a redirect count for the redirect's own title.
    */
  def article(wiki: String, title: String, agent: Agent, from: LocalDate, to: LocalDate): Long =
    val name = title.replace(' ', '_')
    val (first, last) = (from.format(Digits), to.format(Digits))
    sum(uri"$root/per-article/$wiki/all-access/${agent.wire}/$name/daily/$first/$last")

  /** The views of the whole wiki from `from` to `to`, both included. */
  def total(wiki: String, agent: Agent, from: LocalDate, to: LocalDate): Long =
    val (first, last) = (from.format(Digits) + FirstHour, to.format(Digits) + FirstHour)
    sum(uri"$root/aggregate/$wiki/all-access/${agent.wire}/daily/$first/$last")

  private def sum(uri: Uri): Long =
    items(uri).fold(0L)(_.map(_("views").num.toLong).sum)

  /** The answer's `items`; `None` for a 404, the service's answer for no data. */
  private def items(uri: Uri): Option[Vector[ujson.Value]] =
    val answer = http.get(uri, Map.empty, LongestAnswer)
    if answer.code == StatusCode.NotFound then None
    else if !answer.code.isSuccess then throw PageviewsError.Http(answer.code.code, uri.toString)
    else Some(ujson.read(String(answer.body, UTF_8))("items").arr.toVector)

object PageviewsApi:
  val Root: Uri = uri"https://wikimedia.org/api/rest_v1/metrics/pageviews"

  private val Digits = DateTimeFormatter.ofPattern("yyyyMMdd")
  private val TwoDigitMonth = DateTimeFormatter.ofPattern("MM")
  private val TwoDigitDay = DateTimeFormatter.ofPattern("dd")
  private val FirstHour = "00"

  /** Far over any answer: eleven years of days are under 1 MB. */
  private val LongestAnswer = 16 * 1024 * 1024

  private def spaced(title: String): String = title.replace('_', ' ')
