package ua.org.wikimedia.mediawiki4s.wikitext.suites

import java.io.{ByteArrayOutputStream, IOException}
import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPOutputStream

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.apache.commons.compress.archivers.tar.{TarArchiveEntry, TarArchiveOutputStream}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import SuiteFiles.Suite

class SuiteFilesSpec extends AnyFlatSpec with Matchers:

  private val files = Map("a.txt" -> "one", "b/c.txt" -> "two")

  private val suite = Suite.gitHub(
    name = "example",
    repository = "example/parser",
    commit = "0123abcd",
    folder = "tests/cases",
    sha256 = SuiteFiles.hash(bytes(files))
  )

  private val whole = archive(
    files.map((path, text) => s"parser-0123abcd/tests/cases/$path" -> text) +
      ("parser-0123abcd/README" -> "not a test")
  )

  private def bytes(files: Map[String, String]): Map[String, Array[Byte]] =
    files.map((path, text) => path -> text.getBytes(UTF_8))

  private def texts(files: Map[String, Array[Byte]]): Map[String, String] =
    files.map((path, bytes) => path -> String(bytes, UTF_8))

  private def archive(files: Map[String, String]): Array[Byte] =
    val out = ByteArrayOutputStream()
    Using.resource(TarArchiveOutputStream(GZIPOutputStream(out))): tar =>
      files.foreach: (path, text) =>
        val content = text.getBytes(UTF_8)
        val entry = TarArchiveEntry(path)
        entry.setSize(content.length)
        tar.putArchiveEntry(entry)
        tar.write(content)
        tar.closeArchiveEntry()
    out.toByteArray

  /** A site that gives `answer` and counts how often it is asked. */
  private final class Site(answer: => Array[Byte]):
    val asked = AtomicInteger(0)
    def fetch(uri: URI): Array[Byte] =
      uri.toString shouldBe "https://codeload.github.com/example/parser/tar.gz/0123abcd"
      asked.incrementAndGet()
      answer

  private def withCache[A](test: Path => A): A =
    val cache = Files.createTempDirectory("mediawiki4s-suites")
    try test(cache)
    finally
      Using.resource(Files.walk(cache))(
        _.iterator().asScala.toVector.reverse.foreach(Files.delete)
      )

  private def names(folder: Path): Vector[String] =
    Using.resource(Files.list(folder))(_.iterator().asScala.map(_.getFileName.toString).toVector)

  behavior of "SuiteFiles"

  it should "download the test files alone, once, and leave nothing else in the cache" in withCache:
    cache =>
      val site = Site(whole)
      texts(SuiteFiles.load(suite, cache, site.fetch)) shouldBe files
      texts(SuiteFiles.load(suite, cache, site.fetch)) shouldBe files
      site.asked.get shouldBe 1
      names(cache) shouldBe Vector("example-0123abcd")
      Files.readString(cache.resolve("example-0123abcd/b/c.txt")) shouldBe "two"

  it should "download once more what is damaged in the cache" in withCache: cache =>
    val site = Site(whole)
    SuiteFiles.load(suite, cache, site.fetch)
    Files.writeString(cache.resolve("example-0123abcd/a.txt"), "other")
    texts(SuiteFiles.load(suite, cache, site.fetch)) shouldBe files
    texts(SuiteFiles.load(suite, cache, site.fetch)) shouldBe files
    site.asked.get shouldBe 2
    names(cache) shouldBe Vector("example-0123abcd")

  it should "refuse files other than the pinned ones, and keep none of them" in withCache: cache =>
    val site = Site(archive(Map("parser-0123abcd/tests/cases/a.txt" -> "other")))
    val failure =
      the[IllegalStateException] thrownBy SuiteFiles.load(suite, cache, site.fetch)
    failure.getMessage should include("not the files that are pinned")
    site.asked.get shouldBe 1
    names(cache) shouldBe empty

  it should "refuse a path that leaves the folder" in withCache: cache =>
    val site = Site(archive(Map("parser-0123abcd/tests/cases/../../../a.txt" -> "one")))
    val failure =
      the[IllegalStateException] thrownBy SuiteFiles.load(suite, cache, site.fetch)
    failure.getMessage should include("leaves its folder")
    names(cache) shouldBe empty

  it should "say what to do when the download fails" in withCache: cache =>
    val site = Site(throw IOException("no route"))
    val failure =
      the[IllegalStateException] thrownBy SuiteFiles.load(suite, cache, site.fetch)
    failure.getMessage should (include("no route") and include(
      "run the tests again with a network"
    ))

  it should "keep the files where the environment says" in {
    SuiteFiles.cacheFolder(Map("XDG_CACHE_HOME" -> "/x")) shouldBe Path.of("/x/mediawiki4s/suites")
    SuiteFiles.cacheFolder(Map.empty) shouldBe
      Path.of(sys.props("user.home"), ".cache/mediawiki4s/suites")
  }

  it should "send the library's own User-Agent, which names the project page only" in {
    val config = "api/core/src/main/scala/ua/org/wikimedia/mediawiki4s/WikiConfig.scala"
    Files.readString(Path.of(config)) should include(s"UserAgent(\"${SuiteFiles.UserAgent}\")")
  }
