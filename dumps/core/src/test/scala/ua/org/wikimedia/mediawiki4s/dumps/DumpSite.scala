package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, InputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.zip.GZIPOutputStream

import scala.jdk.CollectionConverters.*
import scala.util.Using

import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent

/** A made-up dumps' site with the runs of one wiki, `xx.wikipedia`, for the specs of what reads a
  * run: `runs` has each run's jobs by the day it is named by (`20261201`). Any other address is
  * answered with 404.
  */
final class DumpSite(runs: Map[String, Vector[DumpSite.Job]]):
  import DumpSite.*

  private val sent = ConcurrentLinkedQueue[String]()

  private val texts: Map[String, String] =
    val folders = runs.keys.map(day => s"""<a href="$day/">$day/</a>""").mkString("\n")
    runs.map((day, jobs) => status(day) -> jobs.map(entry(day, _)).mkString(Open, ",", "}}")) +
      (Listing -> folders)

  private val files: Map[String, () => InputStream] =
    for
      (day, jobs) <- runs
      job <- jobs
      body <- job.body
    yield file(day, job.table) -> body

  private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
    .thenRespondF { (request: GenericRequest[?, ?]) =>
      val address = request.uri.toString
      sent.add(address)
      texts
        .get(address)
        .map(text => ResponseStub.adjust(text.getBytes(UTF_8)))
        .orElse(files.get(address).map(body => ResponseStub.adjust(body())))
        .getOrElse(ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound))
    }

  val dumps: DatabaseDumps =
    DatabaseDumps(
      Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()),
      DumpSource.Site(DatabaseDumps.Root, None)
    )

  /** The addresses asked, in order. */
  def requests: Vector[String] = sent.asScala.toVector

object DumpSite:

  /** A run's job of `table`: done with the file `body` gives, or still waiting without one. */
  final case class Job(table: String, body: Option[() => InputStream])

  val Listing: String = "https://dumps.wikimedia.org/xxwiki/"

  private val Open = """{"version": "0.8", "jobs": {"""

  def status(day: String): String = s"$Listing$day/dumpstatus.json"

  def file(day: String, table: String): String = s"$Listing$day/${name(day, table)}"

  /** The job of `table`, done, whose file holds the recorded `CREATE TABLE` of the table and
    * `rows`, the text of its `INSERT`'s values.
    */
  def done(table: String, rows: String): Job = written(table, created(table), rows)

  /** The job of `table`, done, whose file holds `create` as its `CREATE TABLE`, for a schema that
    * is not the recorded one, and `rows`; none when `rows` is empty.
    */
  def written(table: String, create: String, rows: String): Job =
    val values = if rows.isEmpty then "" else s"INSERT INTO `$table` VALUES $rows;\n"
    val file = gzip(s"$create\n$values")
    Job(table, Some(() => ByteArrayInputStream(file)))

  def waiting(table: String): Job = Job(table, None)

  private def name(day: String, table: String): String = s"xxwiki-$day-$table.sql.gz"

  /** A streamed file is not checked against its size and SHA-1, so they are any. */
  private def entry(day: String, job: Job): String =
    val described = job.body.fold(""""status": "waiting"""") { _ =>
      val sum = "ab01" * 10
      s""""status": "done", "files": {"${name(day, job.table)}": {"size": 101, "sha1": "$sum"}}"""
    }
    // The site names a job after its table, without the underscores: `pagepropstable`.
    s""""${job.table.replace("_", "")}table": {$described}"""

  private def created(table: String): String =
    Using.resource(getClass.getResourceAsStream(s"/tables/created/$table.sql")) { in =>
      String(in.readAllBytes(), UTF_8)
    }

  private def gzip(text: String): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(bytes))(_.write(text.getBytes(UTF_8)))
    bytes.toByteArray
