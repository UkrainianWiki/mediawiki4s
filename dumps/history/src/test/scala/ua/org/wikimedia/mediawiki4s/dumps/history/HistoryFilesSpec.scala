package ua.org.wikimedia.mediawiki4s.dumps.history

import java.io.{ByteArrayInputStream, IOException, InputStream}
import java.nio.file.attribute.PosixFilePermission.{OWNER_READ, OWNER_WRITE}
import java.nio.file.{Files, Path}
import java.time.YearMonth
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CountDownLatch, FutureTask, TimeUnit}

import scala.concurrent.duration.*
import scala.jdk.CollectionConverters.*

import org.scalatest.concurrent.Eventually.{eventually, timeout}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{ResponseStub, StubBody}
import sttp.model.{Header, StatusCode}
import ua.org.wikimedia.mediawiki4s.dumps.DumpError
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.temporary

class HistoryFilesSpec extends AnyFlatSpec with Matchers:
  import HistorySite.*

  private val Content: Array[Byte] = Array.tabulate(200000)(n => (n * 31 % 251).toByte)
  private val Length = Content.length.toLong

  private val Name = PartName(November, "xxwiki", PartSpan.OfYear(2025))
  private val Part = PartFile(Name, Some(Length))
  private val Address = folder("xxwiki") + Name.fileName

  private def files(site: HistorySite, kept: Path): HistoryFiles =
    HistoryFiles(site.http, HistoryStore(kept))

  /** The names listed in `lines` as the files of `xx.wikipedia`. */
  private def listed(lines: String*): Vector[PartFile] =
    val site = HistorySite(Map(folder("xxwiki") -> page(lines*)))
    files(site, Path.of("unused")).parts(November, "xx.wikipedia")

  private def body(in: => InputStream, length: Option[Long]): () => Response[StubBody] =
    val headers = length.map(size => Header.contentLength(size)).toVector
    () => ResponseStub.adjust(in, StatusCode.Ok, headers)

  private def serving(answer: () => Response[StubBody]): HistorySite =
    HistorySite(Map(Address -> answer))

  private def whole(): HistorySite = serving(body(ByteArrayInputStream(Content), Some(Length)))

  "HistoryFiles.versions" should "be the listed months, the newest first" in {
    val site = HistorySite(
      Map(
        Root -> page(
          """<a href="../">../</a>""",
          """<a href="2026-10/">2026-10/</a>         04-Nov-2026 22:43       -""",
          """<a href="2026-11/">2026-11/</a>         04-Dec-2026 21:10       -""",
          """<a href="/2026-12/">2026-12/</a>        04-Dec-2026 21:10       -""",
          """<a href="readme.html">readme.html</a>   29-Jan-2024 17:47    8290"""
        )
      )
    )
    files(site, Path.of("unused")).versions shouldBe Vector(November, October)
    site.requests shouldBe Vector(Root)
  }

  it should "fail for a site that has no listing" in {
    the[DumpError.NoFile] thrownBy files(
      HistorySite(Map.empty),
      Path.of("unused")
    ).versions shouldBe
      DumpError.NoFile(Root)
  }

  "HistoryFiles.parts" should "be the files of a wiki split by year, in order, with their sizes" in {
    listed(
      """<a href="../">../</a>""",
      line("2026-11.xxwiki.2026.tsv.bz2", 239984935L),
      line("2026-11.xxwiki.2025.tsv.bz2", 5000000000L)
    ) shouldBe Vector(
      PartFile(Name, Some(5000000000L)),
      PartFile(Name.copy(span = PartSpan.OfYear(2026)), Some(239984935L))
    )
  }

  it should "be those of a wiki split by month, and of one in a single file" in {
    listed(line("2026-11.xxwiki.2025-03.tsv.bz2", 101L)) shouldBe
      Vector(PartFile(Name.copy(span = PartSpan.OfMonth(YearMonth.of(2025, 3))), Some(101L)))
    listed(line("2026-11.xxwiki.all-time.tsv.bz2", 102L)) shouldBe
      Vector(PartFile(Name.copy(span = PartSpan.AllTime), Some(102L)))
  }

  it should "have no size where the listing gives none" in {
    listed(
      """<a href="2026-11.xxwiki.2025.tsv.bz2">2026-11.xxwiki.2025.tsv.bz2</a>  02-Dec-2026 23:25  -"""
    ) shouldBe Vector(PartFile(Name, None))
  }

  it should "leave out links out of the folder and files of another wiki, version or kind" in {
    listed(
      line("../2026-11.xxwiki.2025.tsv.bz2", 1L),
      line("/2026-11.xxwiki.2025.tsv.bz2", 1L),
      line("https://example.org/2026-11.xxwiki.2025.tsv.bz2", 1L),
      line("..%2F2026-11.xxwiki.2025.tsv.bz2", 1L),
      line("2026-11.xxwikisource.2025.tsv.bz2", 1L),
      line("2026-10.xxwiki.2025.tsv.bz2", 1L),
      line("2026-11.xxwiki.2025.tsv.bz2.md5", 1L),
      line("2026-11.xxwiki.2025-13.tsv.bz2", 1L),
      line("2026-11.xxwiki.0025.tsv.bz2", 1L)
    ) shouldBe empty
  }

  it should "be none for a wiki without a folder, and an error when the site fails" in {
    val none = HistorySite(Map.empty)
    files(none, Path.of("unused")).parts(November, "xx.wikisource") shouldBe empty
    none.requests shouldBe Vector(folder("xxwikisource"))
    val broken =
      HistorySite(Map(folder("xxwiki") -> (() => failing(StatusCode.InternalServerError))))
    the[DumpError.Http] thrownBy
      files(broken, Path.of("unused")).parts(November, "xx.wikipedia") shouldBe
      DumpError.Http(500, folder("xxwiki"))
  }

  "HistoryFiles.file" should "download a file once, under its name, into a folder it creates" in
    temporary { root =>
      val kept = root.resolve("mediawiki4s").resolve("history")
      val site = whole()
      val part = files(site, kept).file(Part)
      part.name shouldBe Name
      Files.readAllBytes(part.path) shouldBe Content
      names(kept) shouldBe Vector(Name.fileName)
      Files.getPosixFilePermissions(part.path).asScala shouldBe Set(OWNER_READ, OWNER_WRITE)
      files(site, kept).file(Part).path shouldBe part.path
      site.requests shouldBe Vector(Address)
    }

  it should "download a kept file of another size than the listed again, and replace it" in
    temporary { kept =>
      val path = Files.write(kept.resolve(Name.fileName), Content.take(10))
      val site = whole()
      files(site, kept).file(PartFile(Name, None)).path shouldBe path
      Files.size(path) shouldBe 10
      site.requests shouldBe empty
      Files.readAllBytes(files(site, kept).file(Part).path) shouldBe Content
      files(site, kept).file(Part): Unit
      site.requests shouldBe Vector(Address)
      names(kept) shouldBe Vector(Name.fileName)
    }

  it should "leave a kept file of another size as it is when the download fails" in
    temporary { kept =>
      val path = Files.write(kept.resolve(Name.fileName), Content.take(10))
      a[DumpError.NoFile] should be thrownBy files(HistorySite(Map.empty), kept).file(Part)
      Files.readAllBytes(path) shouldBe Content.take(10)
    }

  it should "tell how much of a download has come, and nothing of a file it has" in
    temporary { kept =>
      val site = whole()
      def told(): Vector[Long] =
        val heard = Vector.newBuilder[Long]
        files(site, kept).file(Part, (bytes: Long) => heard += bytes): Unit
        heard.result()
      val first = told()
      first shouldBe first.sorted.distinct
      first.size should be > 1
      first.last shouldBe Length
      told() shouldBe empty
    }

  it should "take a file from another root" in temporary { kept =>
    val address = s"https://example.org/mirror/2026-11/xxwiki/${Name.fileName}"
    val site = HistorySite(Map(address -> body(ByteArrayInputStream(Content), Some(Length))))
    HistoryFiles(site.http, uri"https://example.org/mirror", HistoryStore(kept)).file(Part): Unit
    names(kept) shouldBe Vector(Name.fileName)
  }

  private def refused(answer: () => Response[StubBody], part: PartFile, kept: Path): Unit =
    the[DumpError.Mismatch] thrownBy files(serving(answer), kept).file(part) shouldBe
      DumpError.Mismatch(Name.fileName)
    names(kept) shouldBe empty

  it should "refuse a body of another length than the listing's, and keep nothing" in
    temporary { kept =>
      val answer = body(ByteArrayInputStream(Content), Some(Length))
      refused(answer, PartFile(Name, Some(Length + 1)), kept)
      refused(answer, PartFile(Name, Some(Length - 1)), kept)
    }

  it should "refuse a body of another length than the answer's, and keep nothing" in
    temporary { kept =>
      val answer = body(ByteArrayInputStream(Content), Some(Length + 1))
      refused(answer, Part, kept)
      refused(answer, PartFile(Name, None), kept)
    }

  it should "check a body by the one length there is, and refuse it without any" in
    temporary { kept =>
      val unannounced = body(ByteArrayInputStream(Content), None)
      unchecked(unannounced, kept)
      Files.readAllBytes(files(serving(unannounced), kept).file(Part).path) shouldBe Content
    }

  /** A body that `answer` announces no length for, of a file without a listed size. */
  private def unchecked(answer: () => Response[StubBody], kept: Path): Unit =
    val error = the[DumpError.Damaged] thrownBy
      files(serving(answer), kept).file(PartFile(Name, None))
    error.getMessage should include(s"${Name.fileName}: neither the listing nor the answer")
    names(kept) shouldBe empty

  it should "not check an unpacked body by the length of the packed one" in temporary { kept =>
    val headers = Vector(Header.contentLength(Length / 2), Header.contentEncoding("gzip"))
    val packed = () => ResponseStub.adjust(Content, StatusCode.Ok, headers)
    unchecked(packed, kept)
    refused(packed, PartFile(Name, Some(Length / 2)), kept)
    Files.readAllBytes(files(serving(packed), kept).file(Part).path) shouldBe Content
  }

  it should "take a file without a listed size by the answer's length" in temporary { kept =>
    Files.readAllBytes(files(whole(), kept).file(PartFile(Name, None)).path) shouldBe Content
  }

  private def cutShort(): InputStream =
    val half = Content.length / 2
    new ByteArrayInputStream(Content):
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        if pos >= half then throw IOException("connection reset")
        else super.read(into, from, length.min(half - pos))

  it should "keep nothing of a body cut short, and download it whole the next time" in
    temporary { kept =>
      val asked = AtomicInteger()
      val site = serving { () =>
        val in = if asked.getAndIncrement() == 0 then cutShort() else ByteArrayInputStream(Content)
        body(in, Some(Length))()
      }
      val error = the[DumpError.Damaged] thrownBy files(site, kept).file(Part)
      error.getMessage should include(Address)
      names(kept) shouldBe empty
      Files.readAllBytes(files(site, kept).file(Part).path) shouldBe Content
      site.requests shouldBe Vector(Address, Address)
    }

  it should "tell a file the site lacks" in temporary { kept =>
    the[DumpError.NoFile] thrownBy files(HistorySite(Map.empty), kept).file(Part) shouldBe
      DumpError.NoFile(Address)
    names(kept) shouldBe empty
  }

  it should "ask the site nothing for a name that is not a file's of the site" in
    temporary { kept =>
      val site = whole()
      val outside = PartFile(Name.copy(database = "/../../xxwiki"), Some(Length))
      a[DumpError.NoFile] should be thrownBy files(site, kept).file(outside)
      site.requests shouldBe empty
    }

  /** The content as a body whose download has started, and is held until `release` opens. */
  private final class Held extends ByteArrayInputStream(Content):
    val started: CountDownLatch = CountDownLatch(1)
    val release: CountDownLatch = CountDownLatch(1)
    override def read(into: Array[Byte], from: Int, length: Int): Int =
      started.countDown()
      release.await(10, TimeUnit.SECONDS): Unit
      super.read(into, from, length)

  /** What the site was asked when `second` was called in the middle of a download. */
  private def besideDownload(kept: Path)(second: HistoryFiles => Unit): Vector[String] =
    val held = Held()
    val site =
      HistorySite(Map(Address -> body(held, Some(Length)), Root -> page("""<a href="2026-11/">""")))
    val shared = files(site, kept)
    // A task keeps what its thread threw, for `get` to throw it here.
    val download = FutureTask[Unit](() => shared.file(Part): Unit)
    val beside = FutureTask[Unit](() => second(shared))
    val downloading = Thread(download)
    val other = Thread(beside)
    downloading.start()
    held.started.await(10, TimeUnit.SECONDS) shouldBe true
    other.start()
    // The other waits for its turn, or it has reached the site beside the download.
    eventually(timeout(10.seconds)) {
      (other.getState == Thread.State.WAITING || site.requests.length > 1) shouldBe true
    }
    site.requests shouldBe Vector(Address)
    held.release.countDown()
    Vector(download, beside).foreach(_.get(10, TimeUnit.SECONDS))
    names(kept) shouldBe Vector(Name.fileName)
    site.requests

  it should "keep the site to itself until the download has ended" in temporary { kept =>
    besideDownload(kept)(_.versions: Unit) shouldBe Vector(Address, Root)
  }

  it should "download a file once for two threads that ask for it" in temporary { kept =>
    besideDownload(kept)(_.file(Part): Unit) shouldBe Vector(Address)
  }
