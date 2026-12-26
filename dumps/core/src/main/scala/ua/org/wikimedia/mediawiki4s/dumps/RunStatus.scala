package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.{Files, NoSuchFileException, Path}

import scala.util.control.NonFatal

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.record.Sha1

/** What a run's `dumpstatus.json` says of its tables.
  *
  * @param jobs
  *   every job of the run by name, with the tables it has finished by table name: none for a job
  *   that is not `done`
  * @param siteInfo
  *   the file of the job `namespaces` ([[SiteInfoFile]]), when that job is done and lists it
  */
private[dumps] final case class RunStatus(
    jobs: Map[String, Map[String, TableDump]],
    siteInfo: Option[TableDump]
):

  /** The finished tables of all jobs, by table name. */
  def finished: Map[String, TableDump] = jobs.values.flatten.toMap

  /** Every finished file the library reads: the tables' and the site info's. */
  def files: Vector[TableDump] = finished.values.toVector ++ siteInfo

  /** Whether the run has a job for `table`, finished or not. */
  def publishes(table: DumpTable): Boolean = jobs.contains(table.job)

  /** Whether the job of `table` is done and lists the table's file. */
  def hasFinished(table: DumpTable): Boolean =
    jobs.get(table.job).exists(_.contains(table.tableName))

private[dumps] object RunStatus:

  /** Reads the status of one run. A table's file is one named `{prefix}{table}.sql.gz`, and the
    * site info's `{prefix}siteinfo-namespaces.json.gz` of the job `namespaces`, each found at
    * `address` of its name; other files are ignored. What has another shape fails as
    * [[DumpError.Damaged]], which names `source` and never quotes the text.
    */
  def read(
      bytes: Array[Byte],
      source: String,
      prefix: String,
      address: String => Uri
  ): RunStatus =
    def damaged(what: String): Nothing = throw DumpError.Damaged(s"$source: $what")

    def fields(value: Option[ujson.Value], what: String): collection.Map[String, ujson.Value] =
      value.flatMap(_.objOpt).getOrElse(damaged(s"$what is not an object"))

    def dump(table: String, file: String, entry: ujson.Value): TableDump =
      if !SiteLayout.isName(file) then damaged("the name of a file is not one name")
      val described = fields(Some(entry), s"the entry of $file")
      val size = described
        .get("size")
        .flatMap(_.numOpt)
        .filter(number => number >= 0 && number.isWhole && number < LongBound)
        .getOrElse(damaged(s"no size of $file"))
      val sha1 = described
        .get("sha1")
        .flatMap(_.strOpt)
        .filter(Sha1.fromHex(_).isDefined)
        .getOrElse(damaged(s"no sha1 of $file"))
      TableDump(table, address(file), size.toLong, sha1)

    /** The files of a job that is done, by name; none for another job. */
    def doneFiles(name: String, job: ujson.Value): collection.Map[String, ujson.Value] =
      val described = fields(Some(job), s"the job $name")
      val status = described
        .get("status")
        .flatMap(_.strOpt)
        .getOrElse(damaged(s"the job $name has no status"))
      if status != Done then Map.empty
      else
        described
          .get("files")
          .fold(collection.Map.empty[String, ujson.Value]) { files =>
            fields(Some(files), s"the files of the job $name")
          }

    def tables(name: String, job: ujson.Value): Map[String, TableDump] =
      doneFiles(name, job).flatMap { (file, entry) =>
        tableOf(file, prefix).map(table => table -> dump(table, file, entry))
      }.toMap

    val json =
      try ujson.read(bytes)
      catch case NonFatal(_) => damaged("not JSON")
    val jobs = fields(fields(Some(json), "the status").get("jobs"), "jobs")
    val siteInfoFile = siteInfoName(prefix)
    val siteInfo = jobs.get(SiteInfoJob).flatMap { job =>
      doneFiles(SiteInfoJob, job)
        .get(siteInfoFile)
        .map(dump(SiteInfoFile.Name, siteInfoFile, _))
    }
    RunStatus(jobs.map((name, job) => name -> tables(name, job)).toMap, siteInfo)

  /** The status in the folder of `run` ([[SiteLayout.run]]) under `root`; `None` when it is not
    * there. One that does not read is [[DumpError.Damaged]], naming the file; one that may not be
    * read fails as the `IOException` that names it, so that it is not taken for a missing one.
    */
  def kept(root: Path, run: Vector[String]): Option[RunStatus] =
    val file = SiteLayout.in(root, run :+ SiteLayout.StatusName)
    val bytes =
      try
        val found = Files.readAttributes(file, classOf[BasicFileAttributes])
        Option.when(found.isRegularFile)(Files.readAllBytes(file))
      catch case _: NoSuchFileException => None
    bytes.map { found =>
      read(found, file.toString, SiteLayout.filePrefix(run), name => Uri.relative(Seq(name)))
    }

  /** The name of the site info's file of the run whose files start with `prefix`. */
  def siteInfoName(prefix: String): String = s"$prefix${SiteInfoFile.Name}${SiteInfoFile.Suffix}"

  /** The job that writes the site info. */
  private val SiteInfoJob = "namespaces"

  /** The status of a job whose files are complete. */
  private val Done = "done"

  /** 2^63, the first whole number past a `Long`. */
  private val LongBound = Long.MaxValue.toDouble

  /** The table whose file is named `file` in a run whose files start with `prefix`; `None` for
    * another file.
    */
  def tableOf(file: String, prefix: String): Option[String] =
    Option.when(file.startsWith(prefix) && file.endsWith(SiteLayout.TableSuffix))(
      file.stripPrefix(prefix).stripSuffix(SiteLayout.TableSuffix)
    )
