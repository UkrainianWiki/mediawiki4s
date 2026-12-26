package ua.org.wikimedia.mediawiki4s.dumps

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import sttp.model.Uri

/** The runs of a [[DumpSource]], as [[DatabaseDumps]] asks for them: of the site ([[SiteRuns]]) or
  * of a folder ([[FolderRuns]]).
  */
private[dumps] trait SourceRuns:

  /** The days of `wiki`'s runs that can be opened, the newest first. */
  def runs(wiki: String): Vector[LocalDate]

  /** The days that `wiki` has a run's folder for, whatever is in it, the newest first. */
  def dated(wiki: String): Vector[LocalDate]

  /** The status of the run of `date`; `None` when it has none. */
  def status(wiki: String, date: LocalDate): Option[RunStatus]

  /** The run of `date`, whose `status` was read. */
  def opened(wiki: String, date: LocalDate, status: RunStatus): DumpRun

  /** The run of `date`; [[DumpError.NoFile]] when there is none. */
  def run(wiki: String, date: LocalDate): DumpRun

  /** How [[DumpError.NoTable]] names the run of `date`. */
  def name(wiki: String, date: LocalDate): String

/** The runs of the site at `root`, whose files and statuses are kept in `store`, when there is one.
  */
private[dumps] final class SiteRuns(http: Http, root: Uri, store: Option[DumpStore])
    extends SourceRuns:
  import SiteRuns.*

  def runs(wiki: String): Vector[LocalDate] = dated(wiki)

  def dated(wiki: String): Vector[LocalDate] =
    val address = SiteLayout.at(root, Vector(DatabaseDumps.database(wiki))).addPath("")
    DatabaseDumps.listing(http, address).fold(Vector.empty) { bytes =>
      RunFolder
        .findAllMatchIn(String(bytes, UTF_8))
        .flatMap(found => DatabaseDumps.date(found.group(1)))
        .toVector
        .distinct
        .sorted(using Ordering[LocalDate].reverse)
    }

  /** The status, kept in the store when there is one. */
  def status(wiki: String, date: LocalDate): Option[RunStatus] =
    val run = SiteLayout.run(DatabaseDumps.database(wiki), date)
    val prefix = SiteLayout.filePrefix(run)
    val address = statusAddress(wiki, date)
    DatabaseDumps.listing(http, address).map { bytes =>
      val status =
        RunStatus.read(bytes, address.toString, prefix, name => SiteLayout.at(root, run :+ name))
      store.foreach(keep(_, run, bytes, status))
      status
    }

  def opened(wiki: String, date: LocalDate, status: RunStatus): DumpRun =
    DumpRun(wiki, date, http, store, status)

  def run(wiki: String, date: LocalDate): DumpRun =
    status(wiki, date) match
      case Some(found) => opened(wiki, date, found)
      case None        => throw DumpError.NoFile(statusAddress(wiki, date).toString)

  def name(wiki: String, date: LocalDate): String = DatabaseDumps.runName(wiki, date)

  /** Keeps the status for [[DumpFolder]]. A folder that cannot be written to (full, read-only) is
    * no reason to fail: the status was read, and reading it never needed the folder.
    */
  private def keep(
      kept: DumpStore,
      run: Vector[String],
      bytes: Array[Byte],
      status: RunStatus
  ): Unit =
    try kept.keepStatus(run, bytes, status)
    catch case _: IOException => ()

  private def statusAddress(wiki: String, date: LocalDate): Uri =
    SiteLayout.at(root, SiteLayout.status(DatabaseDumps.database(wiki), date))

private[dumps] object SiteRuns:

  /** A dated folder's link in a wiki's listing. */
  private val RunFolder = """href="(\d{8})/"""".r

/** The runs in `folder`. */
private[dumps] final class FolderRuns(folder: DumpFolder) extends SourceRuns:

  def runs(wiki: String): Vector[LocalDate] = folder.runs(wiki)

  def dated(wiki: String): Vector[LocalDate] = folder.dated(wiki)

  def status(wiki: String, date: LocalDate): Option[RunStatus] = folder.status(wiki, date)

  def opened(wiki: String, date: LocalDate, status: RunStatus): DumpRun =
    folder.opened(wiki, date, status)

  def run(wiki: String, date: LocalDate): DumpRun = folder.run(wiki, date)

  def name(wiki: String, date: LocalDate): String = folder.name(wiki, date)
