package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.io.{InputStream, StringReader}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.format.{DateTimeFormatter, DateTimeParseException}
import java.time.{Instant, LocalDate, LocalDateTime, ZoneOffset}

import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.tables.csv.Csv
import ua.org.wikimedia.mediawiki4s.tables.{Field, ReadOptions, Record}

/** The hashtag tool answered with an error, also when it was asked again. */
final class HashtagToolNotAnswering(code: Int)
    extends RuntimeException(s"the hashtag tool answered with ${code.toString}")

/** The hashtag tool's answer is not the CSV it writes. */
final class HashtagToolAnswerNotRead(why: String)
    extends RuntimeException(s"the hashtag tool's answer cannot be read: $why")

/** The hashtag tool (<https://hashtags.wmcloud.org/>), which keeps the edits whose summary has a
  * hashtag. It misses those made while it was down, so only the names of its accounts are used. It
  * is sent the tag, the wiki and the days, nothing else.
  */
final class HashtagTool(http: Http):
  import HashtagTool.*

  /** What the tool has for `tag` on `wiki` in `period`; it throws when that cannot be read, so that
    * a tool that is down is never a tag without edits.
    */
  def read(wiki: String, tag: Hashtag, period: Period): ToolRead =
    val host = Site.wikimediaWiki(wiki).endpoint.host.getOrElse("")
    // The tool goes by days of UTC, so it is asked for one more at each end.
    val from = dayOf(period.from).minusDays(1).toString
    val to = dayOf(period.until.minusNanos(1)).plusDays(1).toString
    val address = uri"$Root?query=${tag.word}&project=$host&startdate=$from&enddate=$to"
    val answer = http.stream(address)(edits(_, host, period))
    if !answer.code.isSuccess then throw HashtagToolNotAnswering(answer.code.code)
    answer.body.fold(_ => throw HashtagToolNotAnswering(answer.code.code), identity)

private object HashtagTool:

  private val Root = uri"https://hashtags.wmcloud.org/csv/"
  private val AnswerName = "answer"

  private val DomainColumn = "Domain"
  private val TimestampColumn = "Timestamp"
  private val UsernameColumn = "Username"
  private val Columns = Vector(DomainColumn, TimestampColumn, UsernameColumn)
    .map(Field.optionalText(_).requireColumn)

  /** A summary may start with `#`, so nothing is a comment. */
  private val Options = ReadOptions(None, true)

  private val Timestamp = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")

  private final case class Row(domain: String, at: Instant, by: String)

  private def dayOf(at: Instant): LocalDate = LocalDate.ofInstant(at, ZoneOffset.UTC)

  /** The accounts and the number of the edits of `host` inside `period`. */
  private def edits(in: InputStream, host: String, period: Period): ToolRead =
    val text = String(in.readAllBytes(), UTF_8)
    // An answer without edits still has the header, which `Csv` does not ask of an empty file.
    if text.isBlank then throw HashtagToolAnswerNotRead("it is empty")
    val rows = Csv
      .records(StringReader(text), AnswerName, Columns, Options)(_.map(row).toVector)
      .fold(error => throw HashtagToolAnswerNotRead(error.text), identity)
    val own = rows.filter(row => row.domain == host && period.contains(row.at))
    ToolRead(own.map(_.by).distinct, own.size)

  private def row(record: Record): Row =
    def cell(column: String) = record.cells
      .get(column)
      .map(_.trim)
      .filter(_.nonEmpty)
      .getOrElse(throw HashtagToolAnswerNotRead(s"${record.where}: no $column"))
    val at =
      try LocalDateTime.parse(cell(TimestampColumn), Timestamp).toInstant(ZoneOffset.UTC)
      catch
        case _: DateTimeParseException =>
          throw HashtagToolAnswerNotRead(s"${record.where}: $TimestampColumn is not a time")
    Row(cell(DomainColumn), at, cell(UsernameColumn))
