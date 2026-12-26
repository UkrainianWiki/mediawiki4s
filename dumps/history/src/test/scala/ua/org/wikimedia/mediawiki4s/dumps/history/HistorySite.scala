package ua.org.wikimedia.mediawiki4s.dumps.history

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.YearMonth
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*
import scala.util.Using

import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub, StubBody}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}

/** A made-up site of the edit history files: `answers` by address, each made anew for a request.
  * Any other address is answered with 404.
  */
final class HistorySite(answers: Map[String, () => Response[StubBody]]):

  private val sent = ConcurrentLinkedQueue[String]()

  val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
    .thenRespondF { (request: GenericRequest[?, ?]) =>
      val address = request.uri.toString
      sent.add(address)
      answers.get(address).fold(HistorySite.failing(StatusCode.NotFound))(_())
    }

  val http: Http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())

  /** The files of this site, kept under the folder `kept`. */
  def files(kept: Path): HistoryFiles =
    HistoryFiles(http, DumpSource.Site(DatabaseDumps.Root, Some(kept)))

  /** The addresses asked, in order. */
  def requests: Vector[String] = sent.asScala.toVector

object HistorySite:

  val Root = "https://dumps.wikimedia.org/other/mediawiki_history/"

  val October: HistoryVersion = HistoryVersion(YearMonth.of(2026, 10))
  val November: HistoryVersion = HistoryVersion(YearMonth.of(2026, 11))

  /** The folder of `database` in the version of November. */
  def folder(database: String): String = s"${Root}2026-11/$database/"

  def page(lines: String*): () => Response[StubBody] =
    () =>
      ResponseStub.adjust(
        lines.mkString("<html><pre>", "\r\n", "\r\n</pre></html>").getBytes(UTF_8)
      )

  def failing(code: StatusCode): Response[StubBody] =
    ResponseStub.adjust(Array.emptyByteArray, code)

  /** A listing's line of a file, as the site writes it. */
  def line(name: String, size: Long): String =
    s"""<a href="$name">$name</a>                        02-Dec-2026 23:25           $size"""

  /** The names of the files under `folder`, however deep. */
  def names(folder: Path): Vector[String] =
    Using.resource(Files.walk(folder)) {
      _.iterator.asScala.filter(Files.isRegularFile(_)).map(_.getFileName.toString).toVector
    }

  /** Where the file `name` lies under `root`, the root of the dumps. */
  def place(root: Path, name: PartName): Path =
    placeOf(root, name.version.text, name.database).resolve(name.fileName)

  /** The folder of `database` in `version` under `root`. */
  def placeOf(root: Path, version: String, database: String): Path =
    root.resolve("other").resolve("mediawiki_history").resolve(version).resolve(database)

  /** Puts the file `name` with `bytes` where it lies under `root`. */
  def put(root: Path, name: PartName, bytes: Array[Byte]): Path =
    val file = place(root, name)
    Files.createDirectories(file.getParent): Unit
    Files.write(file, bytes)
