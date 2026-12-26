package ua.org.wikimedia.mediawiki4s.dumps

import java.time.LocalDate
import java.time.format.DateTimeFormatter.BASIC_ISO_DATE
import java.time.format.DateTimeParseException

import sttp.client4.*
import sttp.model.{StatusCode, Uri}

/** The wikis' database dumps of `source`: the site's
  * ([dumps.wikimedia.org](https://dumps.wikimedia.org/backup-index.html), made once a month
  * (https://meta.wikimedia.org/wiki/Data_dumps), each table as `{db}-{date}-{table}.sql.gz`) or
  * those in a folder of the same layout. It finds a wiki's runs, one of them by its date, and the
  * newest that has finished the tables asked for. The rows of its tables are read from the
  * [[DumpRun]].
  *
  * Of a [[DumpSource.Site]] a file is one request, through `http`. When the source keeps files, the
  * status of each run read is kept with them ([[DumpStore]]), so that the run can be opened from
  * that folder without the site. A status that cannot be written there is not kept, and [[run]] and
  * [[latest]] give the run all the same. A connection that never opens is not a [[DumpError]]:
  * after its attempts `http` throws sttp's `SttpClientException`. Each streamed read or download is
  * one connection, and nothing here caps them: dumps.wikimedia.org allows three per address at
  * once, which it may enforce by blocking (https://dumps.wikimedia.org/), so a caller who reads
  * several tables at once keeps to that.
  *
  * Of a [[DumpSource.Folder]] nothing is asked of the network (`http` is not used) and nothing is
  * written. What is not there is told by a [[DumpError]] that names the folder, and what may not be
  * read by the `IOException` that names it. A folder that is itself not there, mistyped or a mount
  * that has gone, is [[DumpError.NoFile]] in [[runs]], [[run]] and [[latest]], never taken for one
  * without dumps. (An unmounted one that leaves its empty folder behind cannot be told from it.)
  */
final class DatabaseDumps(http: Http, source: DumpSource):

  private val sourceRuns: SourceRuns = source match
    case DumpSource.Site(root, keptIn)   => SiteRuns(http, root, keptIn.map(DumpStore(_)))
    case DumpSource.Folder(root, verify) => FolderRuns(DumpFolder(root, verify))

  /** The days of the runs of `wiki` (`{language}.{project}`), the newest first; none for a wiki
    * without dumps. At the site they are those of the wiki's listing, in a folder those that have a
    * file of a table, and none when it has no folder of the wiki.
    */
  def runs(wiki: String): Vector[LocalDate] = sourceRuns.runs(wiki)

  /** `wiki`'s run of `date`. At the site it is [[DumpError.NoFile]] when it has no
    * `dumpstatus.json`; in a folder it is so when it has no file of a table, and a run without a
    * status is given with what lies there ([[DumpRun.described]] is `false`).
    */
  def run(wiki: String, date: LocalDate): DumpRun = sourceRuns.run(wiki, date)

  /** The newest run of `wiki` that has finished every one of `tables`; `None` for a wiki without a
    * run, or without a finished one. A run that still has one of them to finish, or has no status
    * yet, is passed over. A run that does not list one of them at all fails as
    * [[DumpError.NoTable]], so that an older run is never given in its place unnoticed; [[run]]
    * reads such a run by its date. With no `tables` it is the newest run that has a status, even
    * one that has finished nothing. A table the library has no object for is found through [[runs]]
    * and the `tables` of [[run]].
    *
    * In a folder the same is told by the statuses that lie there. A run whose folder is removed
    * meanwhile is passed over, as one the site no longer has. One that may not be read, or whose
    * status is damaged, fails as it does at the site, again so that no older run is given
    * unnoticed. A table that the status lists as finished and whose file is not in the folder is
    * [[DumpError.NoFile]] when it is read.
    */
  def latest(wiki: String, tables: Set[DumpTable]): Option[DumpRun] =
    val wanted = tables.toVector.sortBy(_.tableName)
    val finished =
      for
        date <- sourceRuns.dated(wiki).iterator
        status <- sourceRuns.status(wiki, date)
        _ = requirePublished(status, wanted, sourceRuns.name(wiki, date))
        if wanted.forall(status.hasFinished)
      yield sourceRuns.opened(wiki, date, status)
    finished.nextOption()

  private def requirePublished(status: RunStatus, wanted: Vector[DumpTable], run: String): Unit =
    wanted.find(!status.publishes(_)).foreach { missing =>
      throw DumpError.NoTable(missing.tableName, run)
    }

object DatabaseDumps:

  /** Where Wikimedia's database dumps are. */
  val Root: Uri = uri"https://dumps.wikimedia.org"

  /** The most a listing or a run's status is read. */
  private val RunBytes = 4 * 1024 * 1024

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

  /** How [[DumpError.NoTable]] names a run of the site. */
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
