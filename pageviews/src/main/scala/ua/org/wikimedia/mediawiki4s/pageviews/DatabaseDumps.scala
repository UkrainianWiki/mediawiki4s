package ua.org.wikimedia.mediawiki4s.pageviews

import java.io.{ByteArrayInputStream, IOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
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

  /** Gives `use` every row of `table` in `wiki`'s run of `run` ([[SqlDump.rows]]), read from that
    * run's dated file (so a newer run cannot replace it while it is read), and gives their count.
    */
  def rows(wiki: String, run: LocalDate, table: String)(use: Vector[Option[String]] => Unit): Int =
    val db = database(wiki)
    val stamp = run.format(BASIC_ISO_DATE)
    val address = root.addPath(db, stamp, s"$db-$stamp-$table.sql.gz")
    val response = http.get(address, Map.empty, MaxBytes + 1)
    if response.code == StatusCode.NotFound then throw PageviewsError.NoFile(address.toString)
    succeeded(response, address)
    if response.body.length > MaxBytes then
      throw PageviewsError.Damaged(s"$address is over ${MaxBytes.toString} bytes")
    try
      val in = GZIPInputStream(ByteArrayInputStream(response.body))
      try SqlDump.rows(in, table)(use)
      finally in.close()
    catch
      case e: IOException => throw PageviewsError.Damaged(s"$address: ${e.getClass.getSimpleName}")

object DatabaseDumps:

  /** Where Wikimedia's database dumps are. */
  val Root: Uri = uri"https://dumps.wikimedia.org"

  /** The most a feed is read. */
  private val FeedBytes = 64 * 1024

  /** The most a table's file is read (English Wikipedia's redirect table is under 200 MB). */
  private val MaxBytes = 1 << 30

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
    if !response.code.isSuccess then throw PageviewsError.Http(response.code.code, address.toString)

  private def runOf(feed: String, db: String): Option[LocalDate] =
    s"/${Pattern.quote(db)}/(\\d{8})</link>".r
      .findFirstMatchIn(feed)
      .map(found => LocalDate.parse(found.group(1), BASIC_ISO_DATE))
