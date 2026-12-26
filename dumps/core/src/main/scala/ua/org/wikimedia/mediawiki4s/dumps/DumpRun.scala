package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{InputStream, OutputStream}
import java.nio.file.{Files, NoSuchFileException, Path}
import java.security.{DigestInputStream, MessageDigest}
import java.time.LocalDate
import java.util.HexFormat

import scala.util.Using

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** One dated run of a wiki's database dumps: as its `dumpstatus.json` had it when it was read
  * ([[DatabaseDumps.run]], [[DatabaseDumps.latest]]), or, from a folder ([[DumpSource.Folder]],
  * [[DumpFolder]]), as the files there give it, with nothing asked of the site. A table of a run of
  * the site is read from the store of its [[DatabaseDumps]], which downloads a file the first time,
  * or without a store as it streams, one request for each read. A table the run lacks is
  * [[DumpError.NoTable]], before any request.
  *
  * @param wiki
  *   the wiki as it was asked for (`{language}.{project}`)
  * @param date
  *   the day the run is named by
  */
final class DumpRun private[dumps] (
    val wiki: String,
    val date: LocalDate,
    files: RunFiles
) extends TableReader:

  /** A run of the site, with the tables its status lists as `finished` and its site info. */
  private[dumps] def this(
      wiki: String,
      date: LocalDate,
      http: Http,
      store: Option[DumpStore],
      status: RunStatus
  ) = this(
    wiki,
    date,
    SiteFiles(
      DatabaseDumps.runName(wiki, date),
      SiteLayout.run(DatabaseDumps.database(wiki), date),
      http,
      store,
      status.finished,
      status.siteInfo
    )
  )

  /** The tables that can be opened, by table name: of the site those whose files are complete, of a
    * folder those whose files are in it (and, with a status, are listed there as finished).
    */
  def tables: Set[String] = files.tables

  /** Whether the run has its status, which gives the size and SHA-1 of each file; a run of the site
    * always has. `false` for a folder without the run's status: nothing of its files is checked.
    */
  def described: Boolean = files.described

  /** The run's own titles: the namespaces and aliases of its `namespaces` job's file
    * (`{db}-{date}-siteinfo-namespaces.json.gz`), with which the titles of its tables are written
    * as the wiki wrote them when the run was made ([[TitleCodec.title]]). It is read when first
    * asked for, once: a run whose job is not done, or a folder without the file, is
    * [[DumpError.NoFile]] then and never before, so the tables of such a run are read all the same;
    * a file that does not read is [[DumpError.Damaged]], naming it. [[DatabaseDumps.latest]] picks
    * a run by its tables and does not wait for this job.
    */
  lazy val titleCodec: TitleCodec =
    val source = files.siteInfoPlace
    files.siteInfo(source)(SiteInfoFile.read(_, source))

  private[dumps] def store: Option[DumpStore] = files.store

  private[dumps] def source(table: String): String =
    s"${files.place(table)}: ${TableReader.tableSource(table)}"

  private[dumps] def open[A](table: String)(use: InputStream => A): A =
    files.open(table, source(table))(use)

/** Where the tables of a run are opened from: the site ([[SiteFiles]]) or a folder
  * ([[FolderFiles]]).
  */
private[dumps] trait RunFiles:

  /** The tables that can be opened. */
  def tables: Set[String]

  /** Whether there is a status. */
  def described: Boolean

  /** Where downloaded files are kept, when they are. */
  def store: Option[DumpStore]

  /** The address or name of the file of `table`, for a failure to name; a table that cannot be
    * opened fails as [[DumpError.NoTable]] or [[DumpError.NoFile]].
    */
  def place(table: String): String

  /** Gives `use` the unpacked SQL of `table`, whose breaking off is told of `source`. */
  def open[A](table: String, source: String)(use: InputStream => A): A

  /** The address or name of the site info's file, for a failure to name. */
  def siteInfoPlace: String

  /** Gives `use` the unpacked site info ([[SiteInfoFile]]), whose breaking off is told of `source`;
    * [[DumpError.NoFile]] when the run has none.
    */
  def siteInfo[A](source: String)(use: InputStream => A): A

/** The files of a run at the site, in its folder `parts`: downloaded into `store`, or without one
  * read as they stream.
  */
private[dumps] final class SiteFiles(
    run: String,
    parts: Vector[String],
    http: Http,
    val store: Option[DumpStore],
    finished: Map[String, TableDump],
    siteInfoDump: Option[TableDump]
) extends RunFiles:

  def tables: Set[String] = finished.keySet

  def described: Boolean = true

  def place(table: String): String = dumpOf(table).address.toString

  def open[A](table: String, source: String)(use: InputStream => A): A =
    read(dumpOf(table), source)(use)

  def siteInfoPlace: String =
    siteInfoDump.fold(siteInfoName)(_.address.toString)

  def siteInfo[A](source: String)(use: InputStream => A): A =
    read(siteInfoDump.getOrElse(throw DumpError.NoFile(siteInfoName)), source)(use)

  private def siteInfoName: String = RunStatus.siteInfoName(SiteLayout.filePrefix(parts))

  private def read[A](dump: TableDump, source: String)(use: InputStream => A): A =
    store match
      case Some(kept) =>
        val file = kept.file(http, dump, parts)
        Using.resource(opened(file))(TableReader.unpacked(_, source)(use))
      case None => streamed(dump, source)(use)

  /** The kept `file`; [[DumpError.NoFile]] when another process has removed it by now. */
  private def opened(file: Path): InputStream =
    try Files.newInputStream(file)
    catch case _: NoSuchFileException => throw DumpError.NoFile(file.toString)

  private def dumpOf(table: String): TableDump =
    finished.getOrElse(table, throw DumpError.NoTable(table, run))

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
private[dumps] final case class TableDump(name: String, address: Uri, size: Long, sha1: String):

  /** Whether `other`, a SHA-1 in hex of either case, is the one the site gives. */
  def hasSha1(other: String): Boolean = sha1.equalsIgnoreCase(other)

  /** Whether the site gives `other` the same SHA-1. */
  def hasSha1Of(other: TableDump): Boolean = hasSha1(other.sha1)

private[dumps] object TableDump:

  /** The SHA-1 of `file`, all of which is read. */
  def sha1(file: Path): String =
    val digest = MessageDigest.getInstance("SHA-1")
    Using.resource(DigestInputStream(Files.newInputStream(file), digest)) { in =>
      in.transferTo(OutputStream.nullOutputStream()): Unit
    }
    HexFormat.of().formatHex(digest.digest())
