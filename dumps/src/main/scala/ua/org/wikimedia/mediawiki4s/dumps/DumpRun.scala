package ua.org.wikimedia.mediawiki4s.dumps

import java.time.LocalDate

import sttp.model.Uri

/** One dated run of a wiki's database dumps, as its `dumpstatus.json` had it when it was read
  * ([[DatabaseDumps.run]], [[DatabaseDumps.latest]]).
  *
  * @param wiki
  *   the wiki as it was asked for (`{language}.{project}`)
  * @param date
  *   the day the run is named by
  */
final class DumpRun private[dumps] (
    val wiki: String,
    val date: LocalDate,
    private[dumps] val http: Http,
    private[dumps] val store: Option[DumpStore],
    finished: Map[String, TableDump]
):

  /** The tables whose files are complete, by table name. */
  def tables: Set[String] = finished.keySet

  /** The file of the finished table `name`; [[DumpError.NoTable]] without one. */
  private[dumps] def table(name: String): TableDump =
    finished.getOrElse(name, throw DumpError.NoTable(name, DatabaseDumps.runName(wiki, date)))

/** The file of one table of a run: its address, and the size and SHA-1 the site gives for it. */
private[dumps] final case class TableDump(name: String, address: Uri, size: Long, sha1: String)
