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
  * table as `{db}-{date}-{table}.sql.gz`): a wiki's runs and the tables each has finished, the
  * newest run that has a table, and its rows. A file is one request, through `http`. `store` is
  * where the files of the runs' tables are kept, when they are.
  *
  * A connection that never opens is not a [[DumpError]]: after its attempts `http` throws sttp's
  * `SttpClientException` (only [[rows]] reports it as [[DumpError.Damaged]]).
  *
  * Each streamed read or download is one connection, and nothing here caps them:
  * dumps.wikimedia.org allows three per address at once, which it may enforce by blocking
  * (https://dumps.wikimedia.org/), so a caller who reads several tables at once keeps to that.
  */
final class DatabaseDumps private[dumps] (http: Http, root: Uri, store: Option[DumpStore]):
  import DatabaseDumps.*

  /** The dumps at `root`, keeping no files. */
  def this(http: Http, root: Uri) = this(http, root, None)

  /** The dumps at [[DatabaseDumps.Root]], keeping no files. */
  def this(http: Http) = this(http, DatabaseDumps.Root)

  /** The dumps at `root`, a mirror perhaps, the tables of their runs kept in `store`. */
  def this(http: Http, root: Uri, store: DumpStore) = this(http, root, Some(store))

  /** The dumps at [[DatabaseDumps.Root]], the tables of their runs kept in `store`. */
  def this(http: Http, store: DumpStore) = this(http, DatabaseDumps.Root, Some(store))

  /** The days of the runs in `wiki`'s listing, the newest first; none for a wiki without dumps. */
  def runs(wiki: String): Vector[LocalDate] =
    val address = root.addPath(database(wiki), "")
    body(address).fold(Vector.empty) { listing =>
      RunFolder
        .findAllMatchIn(String(listing, UTF_8))
        .flatMap(found => date(found.group(1)))
        .toVector
        .distinct
        .sorted(using Ordering[LocalDate].reverse)
    }

  /** `wiki`'s run of `date`; [[DumpError.NoFile]] when it has no `dumpstatus.json`. */
  def run(wiki: String, date: LocalDate): DumpRun =
    statusOf(wiki, date) match
      case Some(status) => DumpRun(wiki, date, http, store, status.finished)
      case None         => throw DumpError.NoFile(statusAddress(wiki, date).toString)

  /** The newest run of `wiki` that has finished every one of `tables`; `None` for a wiki without a
    * run, or without a finished one. A run that still has one of them to finish, or has no status
    * yet, is passed over. A run that does not list one of them at all fails as
    * [[DumpError.NoTable]], so that an older run is never given in its place unnoticed; [[run]]
    * reads such a run by its date. With no `tables` it is the newest run that has a status, even
    * one that has finished nothing. A table the library has no object for is found through [[runs]]
    * and the `tables` of [[run]].
    */
  def latest(wiki: String, tables: Set[DumpTable]): Option[DumpRun] =
    val wanted = tables.toVector.sortBy(_.tableName)
    val finished =
      for
        date <- runs(wiki).iterator
        status <- statusOf(wiki, date)
        _ = requirePublished(status, wanted, wiki, date)
        if wanted.forall(status.hasFinished)
      yield DumpRun(wiki, date, http, store, status.finished)
    finished.nextOption()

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
    streamed(response, address)

  private def requirePublished(
      status: RunStatus,
      wanted: Vector[DumpTable],
      wiki: String,
      date: LocalDate
  ): Unit =
    wanted.find(!status.publishes(_)).foreach { missing =>
      throw DumpError.NoTable(missing.tableName, runName(wiki, date))
    }

  /** The status of the run of `date`; `None` when it has no `dumpstatus.json`. */
  private def statusOf(wiki: String, date: LocalDate): Option[RunStatus] =
    val db = database(wiki)
    val stamp = date.format(BASIC_ISO_DATE)
    val address = statusAddress(wiki, date)
    body(address).map { bytes =>
      RunStatus.read(bytes, address.toString, s"$db-$stamp-", root.addPath(db, stamp, _))
    }

  private def statusAddress(wiki: String, date: LocalDate): Uri =
    root.addPath(database(wiki), date.format(BASIC_ISO_DATE), "dumpstatus.json")

  /** The listing or status at `address`, `None` for a 404. One longer than [[RunBytes]] fails,
    * since what is cut off could be the newest run or a table.
    */
  private def body(address: Uri): Option[Array[Byte]] =
    val response = http.get(address, Map.empty, RunBytes + 1)
    if response.code == StatusCode.NotFound then None
    else
      succeeded(response, address)
      if response.body.length > RunBytes then
        throw DumpError.Damaged(s"$address: longer than $RunBytes bytes")
      Some(response.body)

object DatabaseDumps:

  /** Where Wikimedia's database dumps are. */
  val Root: Uri = uri"https://dumps.wikimedia.org"

  /** The most a feed is read. */
  private val FeedBytes = 64 * 1024

  /** The most a listing or a run's status is read. */
  private val RunBytes = 4 * 1024 * 1024

  /** A dated folder's link in a wiki's listing. */
  private val RunFolder = """href="(\d{8})/"""".r

  /** The languages whose databases are still named after an older code. */
  private val RenamedLanguages = Map("be-tarask" -> "be_x_old")

  /** The bytes read from the network at a time. */
  private val BufferSize = 1 << 16

  /** The database name of `wiki` (`{language}.{project}`), as the dumps name their folders:
    * `ukwiki` for `uk.wikipedia`, `commonswiki` for `commons.wikimedia`, `ukwikisource` for
    * `uk.wikisource`, a `-` in the language written `_`, and a renamed language by its old code
    * (`be_x_oldwiki` for `be-tarask.wikipedia`).
    */
  def database(wiki: String): String = wiki match
    case s"$language.$project" =>
      val suffix = project match
        case "wikipedia" | "wikimedia" => "wiki"
        case other                     => other
      RenamedLanguages.getOrElse(language, language.replace('-', '_')) + suffix
    case other => other

  /** How [[DumpError.NoTable]] names a run. */
  private[dumps] def runName(wiki: String, date: LocalDate): String =
    s"${database(wiki)} ${date.format(BASIC_ISO_DATE)}"

  /** What was made of the streamed body of the file at `address`; [[DumpError.NoFile]] for a 404,
    * [[DumpError.Http]] for any other answer without one.
    */
  private[dumps] def streamed[A](response: Response[Either[String, A]], address: Uri): A =
    if response.code == StatusCode.NotFound then throw DumpError.NoFile(address.toString)
    succeeded(response, address)
    response.body match
      case Right(made) => made
      case Left(_)     => throw DumpError.Http(response.code.code, address.toString)

  private def succeeded(response: Response[?], address: Uri): Unit =
    if !response.code.isSuccess then throw DumpError.Http(response.code.code, address.toString)

  private def date(stamp: String): Option[LocalDate] =
    try Some(LocalDate.parse(stamp, BASIC_ISO_DATE))
    catch case _: DateTimeParseException => None

  private def runOf(feed: String, db: String): Option[LocalDate] =
    s"/${Pattern.quote(db)}/(\\d{8})</link>".r
      .findFirstMatchIn(feed)
      .map { found =>
        try LocalDate.parse(found.group(1), BASIC_ISO_DATE)
        catch
          case _: DateTimeParseException =>
            throw DumpError.Damaged(s"the feed of $db names a run that is not a date")
      }
