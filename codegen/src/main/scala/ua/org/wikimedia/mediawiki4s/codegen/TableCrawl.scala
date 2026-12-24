package ua.org.wikimedia.mediawiki4s.codegen

import java.io.{IOException, InputStream}
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, Path}
import java.util.zip.GZIPInputStream

import scala.annotation.tailrec
import scala.util.control.NonFatal
import scala.util.matching.Regex

import sttp.client4.*
import sttp.model.{StatusCode, Uri}

/** What a run of [[TableCrawl.record]] holds in the end.
  *
  * @param schemas
  *   the schema files
  * @param tables
  *   the published tables, those kept from an earlier run included
  * @param changed
  *   whether a file was written or removed
  */
final case class TablesRecorded(schemas: Int, tables: Int, changed: Boolean)

/** Records what the published dump tables look like, in `snapshots/tables/`: the schema files that
  * `sources.tsv` lists (MediaWiki's and its extensions', each at one commit), unedited, as
  * `schemas/{file}.json`; the tables the wikis publish, in `published.tsv`; and each one's
  * `CREATE TABLE`, without rows, as `created/{table}.sql`.
  */
object TableCrawl:

  /** The wikis whose dumps together have every table known; a table is recorded from the first that
    * has it.
    */
  val Wikis: Vector[String] = Vector("ukwiki", "wikidatawiki", "commonswiki")

  private val SourcesFile = "sources.tsv"
  private[codegen] val PublishedFile = "published.tsv"

  private val RawFiles = uri"https://raw.githubusercontent.com"
  private val DumpsSite = uri"https://dumps.wikimedia.org"

  /** A line of `sources.tsv`: the recorded copy's name, and the file it is a copy of. The licence
    * is checked when the line is read and not used after.
    */
  private final case class Source(file: String, repository: String, commit: String, path: String):
    def address: Uri = RawFiles.addPath(repository.split('/') ++ (commit +: path.split('/')))

  private object Source:
    val Fields: Int = 5

  /** A line of `published.tsv`: a table, and the run its `CREATE TABLE` is from.
    *
    * @param job
    *   what the run's status calls the job that writes the table
    * @param kept
    *   whether the newest runs lack the table, which is then kept from an earlier one
    */
  private[codegen] final case class Published(
      table: String,
      wiki: String,
      run: String,
      job: String,
      kept: Boolean
  ):
    def line: String =
      s"$table\t$wiki\t$run\t$job\t${if kept then Published.Kept else Published.Current}"
    def address: Uri = DumpsSite.addPath(wiki, run, s"${filePrefix(wiki, run)}$table$FileSuffix")

  private[codegen] object Published:
    val Fields: Int = 5

    /** The last field: whether the newest runs have the table. */
    val Current: String = "current"
    val Kept: String = "kept"
    val Head: String =
      "# The tables of the wikis' database dumps, each with the wiki and the run its CREATE " +
        "TABLE in created/ is from and the name of its job in the run's dumpstatus.json: table, " +
        "wiki, run, job, and `current`, or `kept` when the newest runs lack the table.\n" +
        "# Written by `sbt snapshotTables`, which keeps the line of a table no wiki publishes " +
        "any more.\n"

  /** How a run names its table files: this, the table, then [[FileSuffix]]. */
  private def filePrefix(wiki: String, run: String): String = s"$wiki-$run-"
  private val FileSuffix = ".sql.gz"

  // What the lists and the site may hold: these become addresses and file names.
  private val Name = "[A-Za-z0-9_]+".r
  private val Repository = "[A-Za-z0-9_-]+/[A-Za-z0-9_-]+".r
  private val Commit = "[0-9a-f]{40}".r
  private val FilePath = "[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*\\.json".r
  private val Run = "[0-9]{8}".r

  /** A run's folder in a wiki's listing. */
  private val RunFolder = "href=\"([0-9]{8})/\"".r

  /** How the name of a table's job in a run's status ends, and no other job's. */
  private val TableJob = "table"
  private val Job = s"[a-z0-9]+$TableJob".r
  private val Done = "done"

  /** The most of a dump that is unpacked to find its `CREATE TABLE`: 1 MiB. */
  private val MaxUnpackedBytes = 1024 * 1024

  /** The bytes unpacked at a time, so about the most that is read past the statement. */
  private val BlockBytes = 4 * 1024

  /** Asks for the schema files, the newest complete run of each of `wikis` and the start of each
    * table's dump, one request after another, then writes `directory`. A table is taken from the
    * first wiki that publishes it; one that `published.tsv` lists and no wiki publishes any more
    * keeps its line and its file, or, without a file (a line added by hand), is read from the run
    * its line names, and is marked as kept. Files that are no longer listed are removed.
    *
    * A failure of the crawl is a `CrawlError`, before anything is written. A failure of the disk
    * while the files are written may leave some of them new, one of them cut, and `published.tsv`
    * old. Running it again repairs that only for the tables still published: the file of a kept one
    * is taken as it is, even cut. So restore `snapshots/tables` from git first, then run it again,
    * and read the diff before committing it.
    */
  def record(
      directory: Path,
      wikis: Vector[String],
      userAgent: String,
      backend: SyncBackend
  ): TablesRecorded =
    val sources = readSources(directory)
    val listed = readPublished(directory)
    val site = Requests(userAgent, backend)

    val schemas = sources.map(source => source.file -> schema(site, source.address))
    val found = wikis.map(newest(site, _)).foldLeft(Map.empty[String, Published]) {
      (earlier, tables) => tables.map(table => table.table -> table).toMap ++ earlier
    }
    val kept = listed.filterNot(line => found.contains(line.table)).map(_.copy(kept = true))
    val published = (kept ++ found.values).sortBy(_.table)
    val keptTables = kept.map(_.table).toSet
    val created = published.map { line =>
      val file = directory.resolve("created").resolve(s"${line.table}.sql")
      val text =
        if keptTables(line.table) && Files.isRegularFile(file) then Files.readString(file)
        else createTable(site, line)
      line.table -> text
    }

    val changes = Vector(
      Snapshot.replaceFiles(directory.resolve("schemas"), ".json", schemas),
      Snapshot.replaceFiles(directory.resolve("created"), ".sql", created),
      Snapshot.writeIfChanged(
        directory.resolve(PublishedFile),
        listing(published)
      )
    )
    TablesRecorded(schemas.size, published.size, changes.contains(true))

  /** The text of `published.tsv` for these tables. */
  private[codegen] def listing(tables: Vector[Published]): String =
    tables.map(line => s"${line.line}\n").mkString(Published.Head, "", "")

  private def readSources(directory: Path): Vector[Source] =
    if !Files.isRegularFile(directory.resolve(SourcesFile)) then
      throw CrawlError(s"no snapshots/tables/$SourcesFile")
    val sources = readList(directory, SourcesFile, Source.Fields) {
      case Vector(
            file @ Name(),
            repository @ Repository(),
            commit @ Commit(),
            path @ FilePath(),
            licence
          ) if HelpFilter.compatibleLicence(licence) =>
        Source(file, repository, commit, path)
    }(_.file)
    if sources.isEmpty then throw CrawlError(s"$SourcesFile lists no file")
    sources

  /** The lines of `published.tsv` of `directory`, none without the file. */
  private[codegen] def readPublished(directory: Path): Vector[Published] =
    if !Files.isRegularFile(directory.resolve(PublishedFile)) then Vector.empty
    else
      readList(directory, PublishedFile, Published.Fields) {
        case Vector(
              table @ Name(),
              wiki @ Name(),
              run @ Run(),
              job @ Job(),
              state @ (Published.Current | Published.Kept)
            ) =>
          Published(table, wiki, run, job, state == Published.Kept)
      }(_.table)

  /** The entries of a list; a line `read` does not take, or two with one `key`, are refused. */
  private def readList[A](directory: Path, name: String, fields: Int)(
      read: PartialFunction[Vector[String], A]
  )(key: A => String): Vector[A] =
    val entries =
      try TsvFile.entries(Files.readString(directory.resolve(name)), fields)
      catch case e: IllegalArgumentException => throw CrawlError(s"$name: ${e.getMessage}")
    val items = entries.map { entry =>
      read.applyOrElse(
        entry.fields,
        _ => throw CrawlError(s"$name: line ${entry.number}: not a valid entry: ${entry.line}")
      )
    }
    items.groupBy(key).collect { case (same, group) if group.size > 1 => same }.minOption.foreach {
      same => throw CrawlError(s"$name lists $same twice")
    }
    items

  /** The schema file at `address` as it is, once it is known to be an array of tables. */
  private def schema(site: Requests, address: Uri): String =
    val text = site.text(address)
    def isTable(value: ujson.Value): Boolean = value.objOpt.exists { table =>
      table.get("name").exists(_.strOpt.isDefined) && table
        .get("columns")
        .exists(_.arrOpt.isDefined)
    }
    if !json(text).flatMap(_.arrOpt).exists(all => all.nonEmpty && all.forall(isTable)) then
      throw CrawlError(s"$address is not a JSON array of tables")
    text

  private def json(text: String): Option[ujson.Value] =
    try Some(ujson.read(text))
    catch case NonFatal(_) => None

  /** The tables of the newest run of `wiki` that has finished all of its table jobs. */
  private def newest(site: Requests, wiki: String): Vector[Published] =
    val runs = RunFolder
      .findAllMatchIn(site.text(DumpsSite.addPath(wiki, "")))
      .map(_.group(1))
      .toVector
      .distinct
      .sorted(using Ordering[String].reverse)
    runs.iterator
      .map(run => tablesOf(site, wiki, run))
      .find(_.nonEmpty)
      .getOrElse(throw CrawlError(s"$wiki has no complete run"))

  /** The tables of a run; none while it has no status yet or a table's job is not done. */
  private def tablesOf(site: Requests, wiki: String, run: String): Vector[Published] =
    val address = DumpsSite.addPath(wiki, run, "dumpstatus.json")
    def bad(what: String): Nothing = throw CrawlError(s"$address: $what")

    def tableOf(name: String, job: ujson.Value): Published =
      val prefix = filePrefix(wiki, run)
      val files = job.objOpt.flatMap(_.get("files")).flatMap(_.objOpt).toVector.flatMap(_.keys)
      files.collect {
        case file if file.startsWith(prefix) && file.endsWith(FileSuffix) =>
          file.stripPrefix(prefix).stripSuffix(FileSuffix)
      } match
        case Vector(table @ Name()) if Job.matches(name) =>
          Published(table, wiki, run, name, kept = false)
        case _ => bad(s"the job ${Shown(name)} does not name one table's file")

    def isDone(job: ujson.Value): Boolean =
      job.objOpt.flatMap(_.get("status")).flatMap(_.strOpt).contains(Done)

    site.find(address).fold(Vector.empty) { text =>
      val jobs = json(text)
        .flatMap(_.objOpt)
        .flatMap(_.get("jobs"))
        .flatMap(_.objOpt)
        .getOrElse(bad("not a run's status"))
        .toVector
        .filter((name, _) => name.endsWith(TableJob))
      if jobs.forall((_, job) => isDone(job)) then jobs.map(tableOf) else Vector.empty
    }

  /** The `CREATE TABLE` of a table's dump, to its `;`, with a line break after it. */
  private def createTable(site: Requests, table: Published): String =
    val address = table.address
    site.read(address) { in =>
      try statement(GZIPInputStream(in), table.table)
      catch case e: IOException => Left(s"cannot be unpacked (${e.getClass.getSimpleName})")
    } match
      case Right(text)  => s"$text\n"
      case Left(reason) => throw CrawlError(s"$address: $reason")

  /** Reads `in` only until the statement that makes `table` has ended, or says why there is none.
    * Its last line is the first that starts with `)` and ends with `;`: `mysqldump` writes a line
    * break inside a comment as `\n`, so no other line of it starts so.
    */
  private def statement(in: InputStream, table: String): Either[String, String] =
    val whole = s"(?ms)^CREATE TABLE `${Regex.quote(table)}` \\(\n.*?^\\)[^\n]*;(?=\n)".r
    @tailrec
    def search(before: String): Either[String, String] =
      // one character a byte, so that a block may end inside a character of the text
      val block = String(in.readNBytes(BlockBytes), ISO_8859_1)
      val read = before + block
      whole.findFirstIn(read) match
        case Some(found)           => Right(String(found.getBytes(ISO_8859_1), UTF_8))
        case None if block.isEmpty => Left(s"no CREATE TABLE of $table")
        case None if read.length >= MaxUnpackedBytes =>
          Left(s"no CREATE TABLE of $table ends in the first $MaxUnpackedBytes bytes")
        case None => search(read)
    search("")

  /** The GET requests of one run; an answer that is not a success is a `CrawlError`. */
  private final class Requests(userAgent: String, backend: SyncBackend):

    /** The text at `address`. */
    def text(address: Uri): String = read(address)(limited)

    /** The text at `address`, `None` when there is no such file. */
    def find(address: Uri): Option[String] =
      val response = send(address)(limited)
      Option.unless(response.code == StatusCode.NotFound)(success(address, response))

    /** What `use` makes of the body at `address`, which it may leave unread. */
    def read[A](address: Uri)(use: InputStream => A): A = success(address, send(address)(use))

    private def limited(in: InputStream): String =
      Crawler.readLimited(in, CrawlLimits.Default.maxBodyBytes)

    private def success[A](address: Uri, response: Response[Either[Unit, A]]): A =
      response.body.getOrElse(throw CrawlError(s"$address: HTTP ${response.code.code}"))

    private def send[A](address: Uri)(use: InputStream => A): Response[Either[Unit, A]] =
      try
        basicRequest
          .get(address)
          .header("User-Agent", userAgent)
          .followRedirects(false)
          .response(asEither(asInputStreamAlways(_ => ()), asInputStreamAlways(use)))
          .send(backend)
      catch case e: SttpClientException => throw CrawlError(Crawler.unreachable(address, e))
