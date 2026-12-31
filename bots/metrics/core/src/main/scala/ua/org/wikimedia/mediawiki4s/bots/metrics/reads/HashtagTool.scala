package ua.org.wikimedia.mediawiki4s.bots.metrics.reads

import java.io.{InputStream, StringReader}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDate, ZoneOffset}

import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{AccountName, Hashtag, Period}
import ua.org.wikimedia.mediawiki4s.bots.{SafeError, Site}
import ua.org.wikimedia.mediawiki4s.dumps.Http
import ua.org.wikimedia.mediawiki4s.tables.csv.Csv
import ua.org.wikimedia.mediawiki4s.tables.{Field, ReadOptions, Record}

/** The hashtag tool cannot be reached or answers with an error, also when it was asked again.
  * `code` is the HTTP status, or the kind of failure where there was no answer.
  */
final class HashtagToolNotAnswering(val code: String, cause: Option[Throwable])
    extends RuntimeException(s"the hashtag tool does not answer: $code", cause.orNull)
    with SafeError.Coded

/** The hashtag tool's answer is not the CSV it writes. */
final class HashtagToolAnswerNotRead(why: String)
    extends RuntimeException(s"the hashtag tool's answer cannot be read: $why")

/** The hashtag tool (<https://hashtags.wmcloud.org/>), which keeps the edits whose summary has a
  * hashtag. It misses those made while it was down, so it tells only whose edits to read, and how
  * many of them it has. It is sent the tag, the wiki and the days, nothing else.
  */
final class HashtagTool(http: Http):
  import HashtagTool.*

  /** What the tool has for `tag` on `wiki` in the days of `period`, the day before and the day
    * after; it throws when that cannot be read, so that a tool that is down is never a tag without
    * edits. Its list of users is read and not that of edits, which it refuses beyond 3,000.
    */
  def read(wiki: String, tag: Hashtag, period: Period): ToolRead =
    val host = Site.wikimediaWiki(wiki).endpoint.host.getOrElse("")
    // The tool goes by days of UTC, so it is asked for one more at each end.
    val from = dayOf(period.from).minusDays(1).toString
    val to = dayOf(period.until.minusNanos(1)).plusDays(1).toString
    val address = uri"$Root?query=${tag.word}&project=$host&startdate=$from&enddate=$to"
    val answer =
      try http.stream(address)(users)
      catch
        case e: SttpClientException if !Http.interrupted(e) =>
          throw HashtagToolNotAnswering(SafeError.describe(e), Some(e))
    answer.body.fold(
      _ => throw HashtagToolNotAnswering(answer.code.code.toString, None),
      identity
    )

private[metrics] object HashtagTool:

  private val Root = uri"https://hashtags.wmcloud.org/users_csv/"
  private val AnswerName = "answer"

  private val UserColumn = "User"
  private val EditsColumn = "Edits"
  private val Columns = Vector(UserColumn, EditsColumn).map(Field.optionalText(_).requireColumn)

  /** A name may start with `#`, so nothing is a comment. */
  private val Options = ReadOptions(None, true)

  private def dayOf(at: Instant): LocalDate = LocalDate.ofInstant(at, ZoneOffset.UTC)

  /** The users of the answer with their edits. What the tool cannot list, it answers with a
    * redirect to its page, which the client follows: that page lacks the columns, so it is refused.
    */
  private def users(in: InputStream): ToolRead =
    val text = String(in.readAllBytes(), UTF_8)
    // An answer without users still has the header, which `Csv` does not ask of an empty file.
    if text.isBlank then throw HashtagToolAnswerNotRead("it is empty")
    val rows = Csv
      .records(StringReader(text), AnswerName, Columns, Options)(_.map(user).toVector)
      .fold(error => throw HashtagToolAnswerNotRead(error.text), identity)
    ToolRead(rows.groupMapReduce((name, _) => name)((_, edits) => edits)(_ + _))

  private def user(record: Record): (String, Int) =
    def read[A](column: String)(as: String => Option[A]): A = record.cells
      .get(column)
      .flatMap(cell => as(cell.trim))
      .getOrElse(throw HashtagToolAnswerNotRead(s"${record.where}: $column cannot be read"))
    val name = read(UserColumn)(AccountName.normal)
    name -> read(EditsColumn)(_.toIntOption.filter(_ >= 0))
