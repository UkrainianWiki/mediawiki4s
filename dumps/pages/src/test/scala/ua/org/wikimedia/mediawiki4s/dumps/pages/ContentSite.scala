package ua.org.wikimedia.mediawiki4s.dumps.pages

import java.io.{ByteArrayInputStream, InputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.{ConcurrentHashMap, ConcurrentLinkedQueue}

import scala.jdk.CollectionConverters.*
import scala.util.Using

import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.StatusCode
import sttp.shared.Identity

import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.{DatabaseDumps, DumpSource, Http}

/** A made-up site of content files, which a spec may change between requests; any address it does
  * not have is answered with 404.
  */
final class ContentSite:
  import ContentSite.*

  private val bodies = ConcurrentHashMap[String, () => InputStream]()
  private val refused = ConcurrentHashMap.newKeySet[String]()
  private val sent = ConcurrentLinkedQueue[String]()

  private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
    .thenRespondF { (request: GenericRequest[?, ?]) =>
      val address = request.uri.toString
      sent.add(address)
      Option(bodies.get(address)) match
        case Some(body)                        => ResponseStub.adjust(body())
        case None if refused.contains(address) =>
          ResponseStub.adjust(Array.emptyByteArray, StatusCode.Forbidden)
        case None => ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound)
    }

  val http: Http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())

  /** The addresses asked, in order. */
  def requests: Vector[String] = sent.asScala.toVector

  def answer(address: String, body: () => InputStream): Unit = bodies.put(address, body): Unit

  def answer(address: String, body: Array[Byte]): Unit =
    answer(address, () => ByteArrayInputStream(body))

  /** Answers `address` with 403 from now on. */
  def refuse(address: String): Unit =
    bodies.remove(address): Unit
    refused.add(address): Unit

  /** The wiki's folder, with the folders of these days. */
  def list(days: String*): Unit =
    answer(Wiki, page(("../" +: days.map(_ + "/")).map(day => s"""<a href="$day">$day</a>  -""")))

  /** A finished run of `day` with `files`, listed in their order. */
  def publish(day: String, files: Made*): Unit =
    answer(sums(day), sumsOf(files*))
    answer(folder(day), listing(files*))
    files.foreach(file => answer(folder(day) + file.name, file.bytes))

  /** The site's files, streamed. */
  def streamed: PageDumps = PageDumps(http, DumpSource.Site(DatabaseDumps.Root, None))

  /** The site's files, kept under `root`. */
  def keptIn(root: Path): PageDumps =
    PageDumps(http, DumpSource.Site(DatabaseDumps.Root, Some(root)))

object ContentSite:

  final case class Made(name: String, bytes: Array[Byte])

  val Wiki = "https://dumps.wikimedia.org/other/mediawiki_content_current/xxwiki/"

  def folder(day: String): String = s"$Wiki$day/xml/bzip2/"
  def sums(day: String): String = folder(day) + "SHA256SUMS"

  def sha256(bytes: Array[Byte]): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

  def sumsOf(files: Made*): Array[Byte] =
    files.map(file => s"${sha256(file.bytes)}  ${file.name}\n").mkString.getBytes(UTF_8)

  def listing(files: Made*): Array[Byte] =
    page(files.map { file =>
      s"""<a href="${file.name}">${file.name.take(
          20
        )}..&gt;</a> 08-Dec-2026 03:05   ${file.bytes.length}"""
    })

  private def page(lines: Seq[String]): Array[Byte] =
    lines.mkString("<html><pre>", "\r\n", "\r\n</pre></html>").getBytes(UTF_8)

  /** Where the run of `day` lies under `root`. */
  def placeOf(root: Path, day: String): Path =
    root.resolve(s"other/mediawiki_content_current/xxwiki/$day/xml/bzip2")

  /** Puts a file where the run of `day` lies under `root`. */
  def put(root: Path, day: String, name: String, bytes: Array[Byte]): Path =
    Files.createDirectories(placeOf(root, day)): Unit
    Files.write(placeOf(root, day).resolve(name), bytes)

  /** The names of all files under `root`. */
  def names(root: Path): Set[String] =
    Using.resource(Files.walk(root)) {
      _.iterator.asScala.filter(Files.isRegularFile(_)).map(_.getFileName.toString).toSet
    }
