package ua.org.wikimedia.mediawiki4s.dumps

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.time.format.DateTimeParseException
import java.util.regex.Pattern
import java.util.zip.GZIPInputStream

import sttp.client4.*
import sttp.model.{StatusCode, Uri}

/** The tables of the wikis' database dumps at `root`
  * ([dumps.wikimedia.org](https://dumps.wikimedia.org/backup-index.html), made twice a month, each
  * table as `{db}-{date}-{table}.sql.gz`): the newest run that has a table, and its rows. A file is
  * one request, through `http`.
  */
final class DatabaseDumps(http: Http, root: Uri):
  import DatabaseDumps.*

  /** The dumps at [[DatabaseDumps.Root]]. */
  def this(http: Http) = this(http, DatabaseDumps.Root)

  /** The day of the newest run whose `table` is done, as the table's feed names it; `None` for a
    * wiki without one.
    */
  def latestRun(wiki: String, table: String): Option[LocalDate] =
    val db = database(wiki)
    val address = root.addPath(db, "latest", s"$db-latest-$table.sql.gz-rss.xml")
    val response = http.get(address, Map.empty, FeedBytes)
    if response.code == StatusCode.NotFound then None
    else
      succeeded(response, address)
      runOf(String(response.body, UTF_8), db)

  /** Gives `use` every row of `table` in `wiki`'s run of `run` ([[SqlDump.rows]]) as the file
    * arrives, read from that run's dated file (so a newer run cannot replace it while it is read),
    * and gives their count. A file that breaks off fails with [[DumpError.Damaged]] after the rows
    * before the break were given; it is not read again.
    */
  def rows(wiki: String, run: LocalDate, table: String)(use: Vector[Option[String]] => Unit): Int =
    val db = database(wiki)
    val stamp = run.format(BASIC_ISO_DATE)
    val address = root.addPath(db, stamp, s"$db-$stamp-$table.sql.gz")
    val response =
      try
        http.stream(address) { in =>
          val unzipped = GZIPInputStream(in, BufferSize)
          try SqlDump.rows(unzipped, table)(use)
          finally unzipped.close()
        }
      catch
        case e: IOException => throw DumpError.Damaged(s"$address: ${e.getClass.getSimpleName}")
        case e: SttpClientException if !Http.interrupted(e) =>
          throw DumpError.Damaged(s"$address: cut short (${e.getClass.getSimpleName})")
    if response.code == StatusCode.NotFound then throw DumpError.NoFile(address.toString)
    succeeded(response, address)
    response.body match
      case Right(count) => count
      case Left(_)      => throw DumpError.Http(response.code.code, address.toString)

object DatabaseDumps:

  /** Where Wikimedia's database dumps are. */
  val Root: Uri = uri"https://dumps.wikimedia.org"

  /** The most a feed is read. */
  private val FeedBytes = 64 * 1024

  /** The bytes read from the network at a time. */
  private val BufferSize = 1 << 16

  /** The database name of `wiki` (`{language}.{project}`), as the dumps name their folders:
    * `ukwiki` for `uk.wikipedia`, `commonswiki` for `commons.wikimedia`, `ukwikisource` for
    * `uk.wikisource`, a `-` in the language written `_`.
    */
  def database(wiki: String): String = wiki match
    case s"$language.$project" =>
      val suffix = project match
        case "wikipedia" | "wikimedia" => "wiki"
        case other                     => other
      language.replace('-', '_') + suffix
    case other => other

  private def succeeded(response: Response[?], address: Uri): Unit =
    if !response.code.isSuccess then throw DumpError.Http(response.code.code, address.toString)

  private def runOf(feed: String, db: String): Option[LocalDate] =
    s"/${Pattern.quote(db)}/(\\d{8})</link>".r
      .findFirstMatchIn(feed)
      .map { found =>
        try LocalDate.parse(found.group(1), BASIC_ISO_DATE)
        catch
          case _: DateTimeParseException =>
            throw DumpError.Damaged(s"the feed of $db names a run that is not a date")
      }
