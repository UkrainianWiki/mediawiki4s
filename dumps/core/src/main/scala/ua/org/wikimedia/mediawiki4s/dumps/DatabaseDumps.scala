package ua.org.wikimedia.mediawiki4s.dumps

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.time.format.DateTimeParseException

import sttp.client4.*
import sttp.model.{StatusCode, Uri}

/** The wikis' database dumps at `root`
  * ([dumps.wikimedia.org](https://dumps.wikimedia.org/backup-index.html), made once a month
  * (https://meta.wikimedia.org/wiki/Data_dumps), each table as `{db}-{date}-{table}.sql.gz`): a
  * wiki's runs, one of them by its date, and the newest that has finished the tables asked for. The
  * rows of its tables are read from the [[DumpRun]]. A file is one request, through `http`. `store`
  * is where the files of the runs' tables are kept, when they are, and with them the status of each
  * run read, so that [[DumpFolder]] opens the run from the store's folder without the site. A
  * status that cannot be written there is not kept, and [[run]] and [[latest]] give the run all the
  * same.
  *
  * A connection that never opens is not a [[DumpError]]: after its attempts `http` throws sttp's
  * `SttpClientException`.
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

  /** The dumps at `root`, a mirror perhaps, the tables and statuses of their runs kept in `store`.
    */
  def this(http: Http, root: Uri, store: DumpStore) = this(http, root, Some(store))

  /** The dumps at [[DatabaseDumps.Root]], the tables and statuses of their runs kept in `store`. */
  def this(http: Http, store: DumpStore) = this(http, DatabaseDumps.Root, Some(store))

  /** The days of the runs in `wiki`'s listing, the newest first; none for a wiki without dumps. */
  def runs(wiki: String): Vector[LocalDate] =
    val address = root.addPath(database(wiki), "")
    listing(http, address).fold(Vector.empty) { bytes =>
      RunFolder
        .findAllMatchIn(String(bytes, UTF_8))
        .flatMap(found => date(found.group(1)))
        .toVector
        .distinct
        .sorted(using Ordering[LocalDate].reverse)
    }

  /** `wiki`'s run of `date`; [[DumpError.NoFile]] when it has no `dumpstatus.json`. */
  def run(wiki: String, date: LocalDate): DumpRun =
    statusOf(wiki, date) match
      case Some(status) => DumpRun(wiki, date, http, store, status)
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
      yield DumpRun(wiki, date, http, store, status)
    finished.nextOption()

  private def requirePublished(
      status: RunStatus,
      wanted: Vector[DumpTable],
      wiki: String,
      date: LocalDate
  ): Unit =
    wanted.find(!status.publishes(_)).foreach { missing =>
      throw DumpError.NoTable(missing.tableName, runName(wiki, date))
    }

  /** The status of the run of `date`, kept in the store when there is one; `None` when it has no
    * `dumpstatus.json`.
    */
  private def statusOf(wiki: String, date: LocalDate): Option[RunStatus] =
    val db = database(wiki)
    val stamp = date.format(BASIC_ISO_DATE)
    val prefix = filePrefix(wiki, date)
    val address = statusAddress(wiki, date)
    listing(http, address).map { bytes =>
      val status = RunStatus.read(bytes, address.toString, prefix, root.addPath(db, stamp, _))
      store.foreach(keep(_, statusName(prefix), bytes))
      status
    }

  /** Keeps the status for [[DumpFolder]]. A folder that cannot be written to (full, read-only) is
    * no reason to fail: the status was read, and reading it never needed the folder.
    */
  private def keep(kept: DumpStore, name: String, bytes: Array[Byte]): Unit =
    try kept.keepStatus(name, bytes)
    catch case _: IOException => ()

  private def statusAddress(wiki: String, date: LocalDate): Uri =
    root.addPath(database(wiki), date.format(BASIC_ISO_DATE), "dumpstatus.json")

object DatabaseDumps:

  /** Where Wikimedia's database dumps are. */
  val Root: Uri = uri"https://dumps.wikimedia.org"

  /** The most a listing or a run's status is read. */
  private val RunBytes = 4 * 1024 * 1024

  /** A dated folder's link in a wiki's listing. */
  private val RunFolder = """href="(\d{8})/"""".r

  /** The languages whose databases are still named after an older code. */
  private val RenamedLanguages = Map("be-tarask" -> "be_x_old")

  /** The wikis under `wikimedia.org` that are no chapter's, whose databases are named as a
    * Wikipedia's. Every other one is taken for a chapter's, so one that is not has to be added. The
    * names are those of https://meta.wikimedia.org/w/api.php?action=sitematrix.
    */
  private val SharedWikis = Set(
    "advisory",
    "commons",
    "donate",
    "foundation",
    "incubator",
    "login",
    "meta",
    "outreach",
    "quality",
    "species",
    "strategy",
    "usability",
    "vote"
  )

  /** Wikimania's wiki and those of its single years, `wikimania2012`. */
  private val Wikimania = "wikimania([0-9]{4})?".r

  /** The database name of `wiki` (`{language}.{project}`), as the dumps name their folders:
    * `ukwiki` for `uk.wikipedia`, `commonswiki` for `commons.wikimedia`, `ukwikisource` for
    * `uk.wikisource`, `wikidatawiki` for `www.wikidata`, `uawikimedia` for a chapter's
    * `ua.wikimedia`, a `-` in the language written `_`, and a renamed language by its old code
    * (`be_x_oldwiki` for `be-tarask.wikipedia`).
    */
  def database(wiki: String): String = wiki match
    // Estonia's chapter: its address has the country's code, its database the language's.
    case "ee.wikimedia"        => "etwikimedia"
    case s"www.$project"       => project + "wiki"
    case s"$language.$project" =>
      val suffix = project match
        case "wikipedia"                                                         => "wiki"
        case "wikimedia" if SharedWikis(language) || Wikimania.matches(language) => "wiki"
        case other                                                               => other
      RenamedLanguages.getOrElse(language, language.replace('-', '_')) + suffix
    case other => other

  /** What the names of the files of a run start with: `{db}-{date}-`. */
  private[dumps] def filePrefix(wiki: String, date: LocalDate): String =
    s"${database(wiki)}-${date.format(BASIC_ISO_DATE)}-"

  /** The name a run's status is kept under, beside its tables' files. */
  private[dumps] def statusName(prefix: String): String = s"${prefix}dumpstatus.json"

  /** How [[DumpError.NoTable]] names a run. */
  private[dumps] def runName(wiki: String, date: LocalDate): String =
    s"${database(wiki)} ${date.format(BASIC_ISO_DATE)}"

  /** The listing or status at `address`, `None` for a 404. One longer than [[RunBytes]] fails,
    * since what is cut off could be the newest run or a file.
    */
  private[dumps] def listing(http: Http, address: Uri): Option[Array[Byte]] =
    val response = http.get(address, Map.empty, RunBytes + 1)
    if response.code == StatusCode.NotFound then None
    else
      succeeded(response, address)
      if response.body.length > RunBytes then
        throw DumpError.Damaged(s"$address: longer than $RunBytes bytes")
      Some(response.body)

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

  /** The day of `stamp` (`20261201`), `None` when it is not one. */
  private[dumps] def date(stamp: String): Option[LocalDate] =
    try Some(LocalDate.parse(stamp, BASIC_ISO_DATE))
    catch case _: DateTimeParseException => None
