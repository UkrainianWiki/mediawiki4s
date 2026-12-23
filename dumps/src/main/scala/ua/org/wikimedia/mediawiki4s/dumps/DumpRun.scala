package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDate

import scala.util.Using

import sttp.model.Uri

/** One dated run of a wiki's database dumps, as its `dumpstatus.json` had it when it was read
  * ([[DatabaseDumps.run]], [[DatabaseDumps.latest]]). Its tables are read from the store of its
  * [[DatabaseDumps]], which downloads a file the first time, or without a store as they stream, one
  * request for each read. A table the run lacks is [[DumpError.NoTable]], before any request.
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
) extends TableReader:

  /** The tables whose files are complete, by table name. */
  def tables: Set[String] = finished.keySet

  /** The file of the finished table `name`; [[DumpError.NoTable]] without one. */
  private[dumps] def table(name: String): TableDump =
    finished.getOrElse(name, throw DumpError.NoTable(name, DatabaseDumps.runName(wiki, date)))

  private[dumps] def source(table: String): String =
    s"${this.table(table).address}: ${TableReader.tableSource(table)}"

  private[dumps] def open[A](table: String)(use: InputStream => A): A =
    val dump = this.table(table)
    store match
      case Some(kept) =>
        Using.resource(Files.newInputStream(kept.file(http, dump))) { in =>
          TableReader.unpacked(in, source(table))(use)
        }
      case None => streamed(dump, source(table))(use)

  /** What fails after the body has started is given back as a value, so that the HTTP client does
    * not take a failure of `use` for one of its own.
    */
  private def streamed[A](dump: TableDump, source: String)(use: InputStream => A): A =
    val response = http.stream(dump.address) { in =>
      try Right(TableReader.unpacked(TableReader.received(in, source), source)(use))
      catch case e: Throwable => Left(e)
    }
    DatabaseDumps.streamed(response, dump.address).fold(throw _, identity)

/** The file of one table of a run: its address, and the size and SHA-1 the site gives for it. */
private[dumps] final case class TableDump(name: String, address: Uri, size: Long, sha1: String)
