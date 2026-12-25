package ua.org.wikimedia.mediawiki4s.dumps

import java.io.InputStream
import java.nio.file.{Files, NoSuchFileException, NotDirectoryException, Path}
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** The runs whose files are under the folder `root`, that of a [[DumpStore]], a copy of the dumps'
  * site or one filled by hand, opened without the site: nothing is asked of the network and nothing
  * is written. The files lie as at the site: a run of a wiki is the folder `{db}/{yyyyMMdd}`, a
  * table in it `{db}-{yyyyMMdd}-{table}.sql.gz`, the site info ([[DumpRun.titleCodec]])
  * `{db}-{yyyyMMdd}-siteinfo-namespaces.json.gz` and the run's status, when it is there,
  * `dumpstatus.json`.
  *
  * With the status, a run has only the tables it lists as finished, and each file is checked
  * against it before its first row ([[DumpError.Mismatch]]): the size at every read and, only with
  * `verify`, the SHA-1 at the first read of the table by the [[DumpRun]], which reads the whole
  * file once more. A listed table whose file is not in the folder is [[DumpError.NoFile]] when it
  * is read. Without the status nothing is checked ([[DumpRun.described]] is `false`). The site info
  * goes by the same rules. Which files a run has is settled when it is opened; one removed after
  * that is [[DumpError.NoFile]] when it is read.
  *
  * A [[DumpStore]] replaces the status it keeps by the site's newer one as soon as it has read it,
  * before any new file is downloaded, and removes the files that the site has made again. Such a
  * table is [[DumpError.NoFile]] here, or [[DumpError.NoTable]] while its job is running again,
  * until it is read online once.
  */
final class DumpFolder(root: Path, verify: Boolean):

  /** The runs under `root`, the SHA-1s of their files not compared. */
  def this(root: Path) = this(root, false)

  /** The days of the runs of `wiki` (`{language}.{project}`) that have a file of a table, the
    * newest first; none when the folder does not exist.
    */
  def runs(wiki: String): Vector[LocalDate] =
    val database = DatabaseDumps.database(wiki)
    listed(SiteLayout.in(root, Vector(database)))
      .flatMap(folder => DatabaseDumps.date(folder.getFileName.toString))
      .filter(date => tableFiles(SiteLayout.run(database, date)).nonEmpty)
      .sorted(using Ordering[LocalDate].reverse)

  /** `wiki`'s run of `date`; [[DumpError.NoFile]] when the folder has no file of a table of it. */
  def run(wiki: String, date: LocalDate): DumpRun =
    val parts = SiteLayout.run(DatabaseDumps.database(wiki), date)
    val folder = SiteLayout.in(root, parts)
    val prefix = SiteLayout.filePrefix(parts)
    val found = tableFiles(parts)
    if found.isEmpty then throw DumpError.NoFile(s"$folder/$prefix*${SiteLayout.TableSuffix}")
    val status = RunStatus.kept(root, parts)
    DumpRun(
      wiki,
      date,
      FolderFiles(DatabaseDumps.runName(wiki, date), folder, prefix, status, found, verify)
    )

  /** The files of the tables in the folder of `run`, by table name. */
  private def tableFiles(run: Vector[String]): Map[String, Path] =
    val prefix = SiteLayout.filePrefix(run)
    val files =
      for
        file <- listed(SiteLayout.in(root, run))
        table <- RunStatus.tableOf(file.getFileName.toString, prefix)
        if !table.contains('.') && Files.isRegularFile(file)
      yield table -> file
    files.toMap

  /** What stands in `folder`; nothing when it is not there or is no folder. One that may not be
    * read fails as the `IOException` that names it, so that it is not taken for an empty one.
    */
  private def listed(folder: Path): Vector[Path] =
    try Using.resource(Files.list(folder))(_.iterator.asScala.toVector)
    catch case _: (NoSuchFileException | NotDirectoryException) => Vector.empty

/** The files of one run in its `folder`: those `found`, by table, and what its `status` lists as
  * finished. With `verify` their SHA-1s are compared too.
  */
private[dumps] final class FolderFiles(
    run: String,
    folder: Path,
    prefix: String,
    status: Option[RunStatus],
    found: Map[String, Path],
    verify: Boolean
) extends RunFiles:

  private val finished: Map[String, TableDump] = status.fold(Map.empty)(_.finished)

  val tables: Set[String] = status.fold(found.keySet)(_ => found.keySet.intersect(finished.keySet))

  /** The files found to have the announced SHA-1, by the names of their [[TableDump]]s. */
  private val verified = ConcurrentHashMap.newKeySet[String]()

  def described: Boolean = status.isDefined

  def store: Option[DumpStore] = None

  def place(table: String): String = fileOf(table).getFileName.toString

  def open[A](table: String, source: String)(use: InputStream => A): A =
    val file = fileOf(table)
    Using.resource(opened(file, finished.get(table)))(TableReader.unpacked(_, source)(use))

  private val siteInfoFile: Path = folder.resolve(RunStatus.siteInfoName(prefix))

  /** Whether the site info can be read: its file is there and the status, when there is one, lists
    * it.
    */
  private val hasSiteInfo: Boolean =
    status.forall(_.siteInfo.isDefined) && Files.isRegularFile(siteInfoFile)

  def siteInfoPlace: String = siteInfoFile.getFileName.toString

  def siteInfo[A](source: String)(use: InputStream => A): A =
    if !hasSiteInfo then throw DumpError.NoFile(siteInfoFile.toString)
    val dump = status.flatMap(_.siteInfo)
    Using.resource(opened(siteInfoFile, dump))(TableReader.unpacked(_, source)(use))

  /** `file`, checked against `dump`, its entry in the status. One removed since the run was opened
    * is [[DumpError.NoFile]].
    */
  private def opened(file: Path, dump: Option[TableDump]): InputStream =
    try
      dump.foreach(check(file, _))
      Files.newInputStream(file)
    catch case _: NoSuchFileException => throw DumpError.NoFile(file.toString)

  private def fileOf(table: String): Path =
    if tables.contains(table) then found(table)
    else if finished.contains(table) then
      throw DumpError.NoFile(s"$folder/$prefix$table${SiteLayout.TableSuffix}")
    else throw DumpError.NoTable(table, named(table))

  /** The run as a [[DumpError.NoTable]] of `table` names it: saying so when the table's file is in
    * the folder and the status keeps it closed.
    */
  private def named(table: String): String =
    if found.contains(table) then s"$run (its kept status does not list the table as finished)"
    else run

  private def check(file: Path, dump: TableDump): Unit =
    def mismatch: DumpError = DumpError.Mismatch(file.getFileName.toString)
    if Files.size(file) != dump.size then throw mismatch
    if verify && !verified.contains(dump.name) then
      if !dump.hasSha1(TableDump.sha1(file)) then throw mismatch
      verified.add(dump.name): Unit
