package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{InputStream, OutputStream}
import java.nio.file.{Files, NoSuchFileException, Path}
import java.security.{DigestInputStream, MessageDigest}
import java.time.LocalDate
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

import scala.jdk.CollectionConverters.*
import scala.util.Using
import scala.util.matching.Regex

import sttp.model.Uri

/** The runs whose files are in `folder`, that of a [[DumpStore]] or one filled by hand, opened
  * without the site: nothing is asked of the network and nothing is written. A folder holds any
  * number of wikis and runs. A table of a run is a file `{db}-{date}-{table}.sql.gz` or
  * `{db}-{date}-{table}.{sha1}.sql.gz`, its site info ([[DumpRun.titleCodec]])
  * `{db}-{date}-siteinfo-namespaces.json.gz` or `{db}-{date}-siteinfo-namespaces.{sha1}.json.gz`,
  * found, chosen and checked by the same rules as a table's file (with a status, only when the
  * status lists it), and the run's status, when it is there, `{db}-{date}-dumpstatus.json`.
  *
  * With the status, a run has only the tables it lists as finished, and each file is checked
  * against it before its first row: the size at every read, the SHA-1 at the first read of the
  * table by the [[DumpRun]] ([[DumpError.Mismatch]]). A listed table whose file is not in the
  * folder is [[DumpError.NoFile]] when it is read. Of two files of a table the one named by the
  * status's SHA-1 is read. Without the status nothing is checked ([[DumpRun.described]] is
  * `false`), and of two files of a table the one changed last is read. Which files a run has is
  * settled when it is opened; one removed after that is [[DumpError.NoFile]] when it is read.
  *
  * A [[DumpStore]] replaces the status it keeps by the site's newer one as soon as it has read it,
  * before any new file is downloaded. So a table made again at the site, or a job running there
  * again, closes the older file to the folder ([[DumpError.Mismatch]], or [[DumpError.NoTable]])
  * until the table is read online once, or the status is deleted. Two sites' roots that share a
  * folder overwrite each other's status.
  */
final class DumpFolder(folder: Path):

  /** The days of the runs of `wiki` (`{language}.{project}`) that have a file of a table, the
    * newest first; none when the folder does not exist.
    */
  def runs(wiki: String): Vector[LocalDate] =
    tableFiles(wiki).map(_.date).distinct.sorted(using Ordering[LocalDate].reverse)

  /** `wiki`'s run of `date`; [[DumpError.NoFile]] when the folder has no file of a table of it. */
  def run(wiki: String, date: LocalDate): DumpRun =
    val prefix = DatabaseDumps.filePrefix(wiki, date)
    val found = tableFiles(wiki).filter(_.date == date)
    if found.isEmpty then throw DumpError.NoFile(s"$prefix*.sql.gz")
    val siteInfo = siteInfoFiles(wiki).filter(_.date == date)
    DumpRun(
      wiki,
      date,
      FolderFiles(DatabaseDumps.runName(wiki, date), prefix, status(prefix), found, siteInfo)
    )

  private def status(prefix: String): Option[RunStatus] =
    val name = DatabaseDumps.statusName(prefix)
    val file = folder.resolve(name)
    Option.when(Files.isRegularFile(file)) {
      RunStatus.read(Files.readAllBytes(file), name, prefix, part => Uri.relative(Seq(part)))
    }

  private def tableFiles(wiki: String): Vector[FolderTable] =
    val database = Pattern.quote(DatabaseDumps.database(wiki))
    files(raw"$database-(\d{8})-([^.]+)(?:\.([0-9a-fA-F]{40}))?\.sql\.gz".r)

  private def siteInfoFiles(wiki: String): Vector[FolderTable] =
    val database = Pattern.quote(DatabaseDumps.database(wiki))
    val stem = Pattern.quote(SiteInfoFile.Name)
    val suffix = Pattern.quote(SiteInfoFile.Suffix)
    files(raw"$database-(\d{8})-($stem)(?:\.([0-9a-fA-F]{40}))?$suffix".r)

  /** The files of the folder whose names `name` matches: a date, a table and maybe a SHA-1. */
  private def files(name: Regex): Vector[FolderTable] =
    if !Files.isDirectory(folder) then Vector.empty
    else
      Using.resource(Files.list(folder))(_.iterator.asScala.toVector).flatMap { path =>
        path.getFileName.toString match
          case name(stamp, table, sha1) if Files.isRegularFile(path) =>
            DatabaseDumps.date(stamp).map(FolderTable(_, table, Option(sha1), path))
          case _ => None
      }

/** A file of a table in a folder, with the SHA-1 its name holds, when it holds one. */
private[dumps] final case class FolderTable(
    date: LocalDate,
    table: String,
    sha1: Option[String],
    path: Path
):
  def name: String = path.getFileName.toString

/** The files of one run in a folder: `found` and `siteInfoFound`, and what its `status` lists as
  * finished.
  */
private[dumps] final class FolderFiles(
    run: String,
    prefix: String,
    runStatus: Option[RunStatus],
    found: Vector[FolderTable],
    siteInfoFound: Vector[FolderTable]
) extends RunFiles:

  private val status: Option[Map[String, TableDump]] = runStatus.map(_.finished)

  private val chosen: Map[String, FolderTable] =
    val byTable = found.groupBy(_.table)
    status match
      case None            => byTable.map((table, files) => table -> changedLast(files))
      case Some(described) =>
        described.flatMap { (table, dump) =>
          byTable.get(table).map(files => table -> announced(files, dump))
        }

  /** The tables whose file was found to have the announced SHA-1. */
  private val verified = ConcurrentHashMap.newKeySet[String]()

  def tables: Set[String] = chosen.keySet

  def described: Boolean = status.isDefined

  private def finished: Map[String, TableDump] = status.getOrElse(Map.empty)

  def store: Option[DumpStore] = None

  def place(table: String): String = fileOf(table).name

  def open[A](table: String, source: String)(use: InputStream => A): A =
    val file = fileOf(table)
    Using.resource(opened(file, finished.get(table)))(TableReader.unpacked(_, source)(use))

  /** The site info's file: with a status the one it lists, chosen as a table's file is. */
  private val chosenSiteInfo: Option[FolderTable] =
    Option.when(siteInfoFound.nonEmpty)(runStatus).flatMap {
      case None         => Some(changedLast(siteInfoFound))
      case Some(listed) => listed.siteInfo.map(announced(siteInfoFound, _))
    }

  private def siteInfoName: String = RunStatus.siteInfoName(prefix)

  def siteInfoPlace: String = chosenSiteInfo.fold(siteInfoName)(_.name)

  def siteInfo[A](source: String)(use: InputStream => A): A =
    val file = chosenSiteInfo.getOrElse(throw DumpError.NoFile(siteInfoName))
    val dump = runStatus.flatMap(_.siteInfo)
    Using.resource(opened(file, dump))(TableReader.unpacked(_, source)(use))

  /** `file`, checked against `dump`, its entry in the status. One removed since the run was opened
    * is [[DumpError.NoFile]].
    */
  private def opened(file: FolderTable, dump: Option[TableDump]): InputStream =
    try
      dump.foreach(check(file, _))
      Files.newInputStream(file.path)
    catch case _: NoSuchFileException => throw DumpError.NoFile(file.name)

  private def fileOf(table: String): FolderTable =
    chosen.getOrElse(
      table,
      if finished.contains(table) then throw DumpError.NoFile(s"$prefix$table.sql.gz")
      else throw DumpError.NoTable(table, named(table))
    )

  /** The run as a [[DumpError.NoTable]] of `table` names it: saying so when the table's file is in
    * the folder and the status keeps it closed.
    */
  private def named(table: String): String =
    if found.exists(_.table == table) then
      s"$run (its kept status does not list the table as finished)"
    else run

  /** The file named by the announced SHA-1, else the one named without any, else another, which the
    * check then refuses.
    */
  private def announced(files: Vector[FolderTable], dump: TableDump): FolderTable =
    files
      .find(_.sha1.exists(_.equalsIgnoreCase(dump.sha1)))
      .orElse(files.find(_.sha1.isEmpty))
      .getOrElse(changedLast(files))

  private def changedLast(files: Vector[FolderTable]): FolderTable =
    files.maxBy(file => (Files.getLastModifiedTime(file.path).toInstant, file.name))

  private def check(file: FolderTable, dump: TableDump): Unit =
    if Files.size(file.path) != dump.size then throw DumpError.Mismatch(file.name)
    if !verified.contains(dump.name) then
      if !sha1(file.path).equalsIgnoreCase(dump.sha1) then throw DumpError.Mismatch(file.name)
      verified.add(dump.name): Unit

  private def sha1(path: Path): String =
    val digest = MessageDigest.getInstance("SHA-1")
    Using.resource(DigestInputStream(Files.newInputStream(path), digest)) { in =>
      in.transferTo(OutputStream.nullOutputStream()): Unit
    }
    HexFormat.of().formatHex(digest.digest())
