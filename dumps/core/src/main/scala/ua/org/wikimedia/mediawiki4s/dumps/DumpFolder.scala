package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{FilterInputStream, IOException, InputStream, UncheckedIOException}
import java.nio.channels.ClosedByInterruptException
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.{FileSystemException, Files, NoSuchFileException, NotDirectoryException, Path}
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.stream.Stream

import scala.jdk.CollectionConverters.*
import scala.util.Using

/** The runs whose files are under `root`, the folder that a [[DumpSource.Site]] keeps files in, a
  * copy of the dumps' site or one filled by hand, opened without the site: nothing is asked of the
  * network and nothing is written. The files lie as at the site: a run of a wiki is the folder
  * `{db}/{yyyyMMdd}`, a table in it `{db}-{yyyyMMdd}-{table}.sql.gz`, the site info
  * ([[DumpRun.titleCodec]]) `{db}-{yyyyMMdd}-siteinfo-namespaces.json.gz` and the run's status,
  * when it is there, `dumpstatus.json`.
  *
  * With the status, a run has only the tables it lists as finished, and each file is checked
  * against it before its first row ([[DumpError.Mismatch]]): the size at every read and, only with
  * `verify`, the SHA-1 at the first read of the table by the [[DumpRun]], which reads the whole
  * file once more. A listed table whose file is not in the folder is [[DumpError.NoFile]] when it
  * is read. Without the status nothing is checked ([[DumpRun.described]] is `false`). The site info
  * goes by the same rules. Which tables a run has is settled when it is opened; one removed after
  * that is [[DumpError.NoFile]] when it is read.
  *
  * A [[DumpSource.Site]] replaces the status it keeps by the site's newer one as soon as it has
  * read it, before any new file is downloaded, and removes the files that the site has made again.
  * Such a table is [[DumpError.NoFile]] here, or [[DumpError.NoTable]] while its job is running
  * again, until it is read online once.
  */
final class DumpFolder private[dumps] (root: Path, verify: Boolean, checked: Path => Unit):

  /** The runs under `root`, the SHA-1s of their files compared when `verify` says so. */
  def this(root: Path, verify: Boolean) = this(root, verify, _ => ())

  /** The runs under `root`, the SHA-1s of their files not compared. */
  def this(root: Path) = this(root, false)

  /** The days of the runs of `wiki` (`{language}.{project}`) that have a file of a table, the
    * newest first; none when `root` has no folder of the wiki. A `root` that is not there or is no
    * folder is [[DumpError.NoFile]], naming it, here and in [[run]].
    */
  def runs(wiki: String): Vector[LocalDate] =
    dated(wiki).filter(date => tableFiles(parts(wiki, date)).nonEmpty)

  /** The days that `wiki` has a run's folder for, whatever is in it, the newest first. */
  private[dumps] def dated(wiki: String): Vector[LocalDate] =
    val ofWiki = SiteLayout.in(root, Vector(DatabaseDumps.database(wiki)))
    DumpFolder.runFolders(listed(ofWiki)).keys.toVector.sorted(using Ordering[LocalDate].reverse)

  /** The status of `wiki`'s run of `date`, `None` when there is none. */
  private[dumps] def status(wiki: String, date: LocalDate): Option[RunStatus] =
    val status = RunStatus.kept(root, parts(wiki, date))
    if status.isEmpty then requireRoot()
    status

  /** `wiki`'s run of `date`; [[DumpError.NoFile]] when the folder has no file of a table of it. */
  def run(wiki: String, date: LocalDate): DumpRun =
    val run = parts(wiki, date)
    val found = tableFiles(run)
    if found.isEmpty then
      val files = s"${SiteLayout.filePrefix(run)}*${SiteLayout.TableSuffix}"
      throw DumpError.NoFile(s"${SiteLayout.in(root, run)}/$files")
    of(wiki, date, status(wiki, date), found)

  /** `wiki`'s run of `date`, whose `status` was read, also when no file of a table is there yet. */
  private[dumps] def opened(wiki: String, date: LocalDate, status: RunStatus): DumpRun =
    of(wiki, date, Some(status), tableFiles(parts(wiki, date)))

  /** How [[DumpError.NoTable]] names `wiki`'s run of `date`. */
  private[dumps] def name(wiki: String, date: LocalDate): String =
    s"${DatabaseDumps.runName(wiki, date)} in $root"

  private def of(
      wiki: String,
      date: LocalDate,
      status: Option[RunStatus],
      found: Map[String, Path]
  ): DumpRun =
    val run = parts(wiki, date)
    val folder = SiteLayout.in(root, run)
    val prefix = SiteLayout.filePrefix(run)
    DumpRun(
      wiki,
      date,
      FolderFiles(name(wiki, date), folder, prefix, status, found, verify, checked)
    )

  private def parts(wiki: String, date: LocalDate): Vector[String] =
    SiteLayout.run(DatabaseDumps.database(wiki), date)

  /** The files of the tables in the folder of `run`, by table name. */
  private def tableFiles(run: Vector[String]): Map[String, Path] =
    val prefix = SiteLayout.filePrefix(run)
    val files =
      for
        file <- listed(SiteLayout.in(root, run))
        table <- RunStatus.tableOf(file.getFileName.toString, prefix)
        if !table.contains('.') && FolderFiles.isFile(file)
      yield table -> file
    files.toMap

  /** What stands in `folder`; nothing when it is not there or is no folder, while `root` is one.
    * One that may not be read fails as the `IOException` that names it, so that it is not taken for
    * an empty one.
    */
  private def listed(folder: Path): Vector[Path] =
    FolderFiles.listed(folder).getOrElse {
      requireRoot()
      Vector.empty
    }

  /** Fails as [[DumpError.NoFile]] of `root` when that is no folder: one mistyped, or a mount that
    * has gone, is not a copy of the site without dumps.
    */
  private def requireRoot(): Unit =
    if !FolderFiles.isFolder(root) then throw DumpError.NoFile(root.toString)

private[mediawiki4s] object DumpFolder:

  /** Those of `entries`, what stands in the folder of a wiki's runs, that are the folder of a run,
    * by its day; the others are never looked into.
    */
  def runFolders(entries: Vector[Path]): Map[LocalDate, Path] =
    val folders =
      for
        folder <- entries
        date <- DatabaseDumps.date(folder.getFileName.toString)
        if FolderFiles.isFolder(folder)
      yield date -> folder
    folders.toMap

/** The files of one run in its `folder`: those `found`, by table, and what its `status` lists as
  * finished. With `verify` their SHA-1s are compared too. `checked` is told of each file between
  * its check and its opening, so that a spec can hold it there.
  */
private[dumps] final class FolderFiles(
    run: String,
    folder: Path,
    prefix: String,
    status: Option[RunStatus],
    found: Map[String, Path],
    verify: Boolean,
    checked: Path => Unit
) extends RunFiles:

  private val finished: Map[String, TableDump] = status.fold(Map.empty)(_.finished)

  val tables: Set[String] = status.fold(found.keySet)(_ => found.keySet.intersect(finished.keySet))

  /** The files found to have the announced SHA-1, by the names of their [[TableDump]]s. */
  private val verified = ConcurrentHashMap.newKeySet[String]()

  def described: Boolean = status.isDefined

  def store: Option[DumpStore] = None

  def place(table: String): String = fileOf(table).toString

  def open[A](table: String, source: String)(use: InputStream => A): A =
    val file = fileOf(table)
    Using.resource(opened(file, finished.get(table)))(TableReader.unpacked(_, source)(use))

  private val siteInfoFile: Path = folder.resolve(RunStatus.siteInfoName(prefix))

  /** Whether the site info can be read: its file is there and the status, when there is one, lists
    * it. It is looked at when asked for, so that it never keeps the tables from being read.
    */
  private def hasSiteInfo: Boolean =
    status.forall(_.siteInfo.isDefined) && FolderFiles.isFile(siteInfoFile)

  def siteInfoPlace: String = siteInfoFile.toString

  def siteInfo[A](source: String)(use: InputStream => A): A =
    if !hasSiteInfo then throw DumpError.NoFile(siteInfoFile.toString)
    val dump = status.flatMap(_.siteInfo)
    Using.resource(opened(siteInfoFile, dump))(TableReader.unpacked(_, source)(use))

  /** `file`, checked against `dump`, its entry in the status, and then opened, the very same file
    * ([[CheckedFile.open]]). One removed since the run was opened is [[DumpError.NoFile]].
    */
  private def opened(file: Path, dump: Option[TableDump]): InputStream =
    try dump.fold(FolderFiles.open(file))(openChecked(file, _))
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

  private def openChecked(file: Path, dump: TableDump): InputStream =
    val opened = CheckedFile.open(file.toString, () => checked(file)) {
      val state = CheckedFile.stateOf(file).getOrElse(throw NoSuchFileException(file.toString))
      check(file, dump)
      CheckedFile(file, state)
    }
    if verify then verified.add(dump.name): Unit
    opened

  private def check(file: Path, dump: TableDump): Unit =
    def mismatch: DumpError = DumpError.Mismatch(file.toString)
    if Files.size(file) != dump.size then throw mismatch
    if verify && !verified.contains(dump.name) && !dump.hasSha1(TableDump.sha1(file)) then
      throw mismatch

/** Looks at files and folders, telling what is not there from what may not be read. */
private[mediawiki4s] object FolderFiles:

  /** What stands in `folder`; `None` when it is not there or is no folder. One that may not be read
    * fails as the `IOException` that names it.
    */
  def listed(folder: Path): Option[Vector[Path]] =
    try Some(entries(Files.list(folder)))
    catch case _: (NoSuchFileException | NotDirectoryException) => None

  /** What `listing` gives; it is closed. One that breaks off fails as the `IOException` it is, not
    * as the `UncheckedIOException` that the stream wraps it in.
    */
  def entries(listing: => Stream[Path]): Vector[Path] =
    try Using.resource(listing)(_.iterator.asScala.toVector)
    catch case e: UncheckedIOException => throw e.getCause

  /** Whether `path` is a file, links followed; `false` when nothing is there. One that may not be
    * looked at fails as the `IOException` that names it.
    */
  def isFile(path: Path): Boolean = attributes(path).exists(_.isRegularFile)

  /** The length of the file at `path`, `None` when there is none, by the same rules. */
  def sizeOf(path: Path): Option[Long] = attributes(path).filter(_.isRegularFile).map(_.size)

  /** Whether `path` is a folder, by the same rules as [[isFile]]. */
  def isFolder(path: Path): Boolean = attributes(path).exists(_.isDirectory)

  /** The first of the folder `root` and the folder of `parts` under it that is not there, or is no
    * folder: a root mistyped, or a mount that has gone, is not a copy of the site without files.
    */
  def missing(root: Path, parts: Vector[String]): Option[Path] =
    Vector(root, SiteLayout.in(root, parts)).find(!isFolder(_))

  /** What the system tells of `path`, links followed, by the same rules as [[isFile]]; `None` when
    * nothing is there.
    */
  def attributes(path: Path): Option[BasicFileAttributes] =
    try Some(Files.readAttributes(path, classOf[BasicFileAttributes]))
    catch
      case _: NoSuchFileException                    => None
      case _: FileSystemException if underFile(path) => None

  /** `file` opened for reading. One that is not there or may not be read fails as the `IOException`
    * that names it, and so does a read that fails later ([[naming]]).
    */
  def open(file: Path): InputStream = Named(Files.newInputStream(file), file)

  /** What `read` gives of `file`, which is open. A failure of such a read has no name of its own,
    * so it is given one: the `FileSystemException` thrown names `file`, with the failure as its
    * cause. An interrupt stays what it is.
    */
  def naming[A](file: Path)(read: => A): A =
    try read
    catch
      case e: ClosedByInterruptException => throw e
      case e: IOException                =>
        val named = FileSystemException(file.toString, Option.empty[String].orNull, e.getMessage)
        named.initCause(e): Unit
        throw named

  private final class Named(opened: InputStream, file: Path) extends FilterInputStream(opened):
    override def read(): Int = naming(file)(super.read())
    override def read(bytes: Array[Byte], from: Int, length: Int): Int =
      naming(file)(super.read(bytes, from, length))

  /** Whether what should be a folder above `path` is a file, so that nothing can be at `path`. The
    * system tells that by no exception of its own.
    */
  private def underFile(path: Path): Boolean =
    Iterator
      .unfold(path)(below => Option(below.getParent).map(above => above -> above))
      .exists(Files.isRegularFile(_))
