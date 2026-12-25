package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, IOException, InputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.{ConcurrentLinkedQueue, CyclicBarrier, TimeUnit}
import java.util.zip.GZIPOutputStream

import scala.concurrent.duration.*
import scala.concurrent.{Await, ExecutionContext, Future, blocking}
import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub, StubBody}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{SiteInfo, sha1, temporary}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}

class DumpStoreSpec extends AnyFlatSpec with Matchers:

  private val Name = "xxwiki-20261201-page.sql.gz"
  private val Address = uri"https://dumps.wikimedia.org/xxwiki/20261201/xxwiki-20261201-page.sql.gz"
  private val Content: Array[Byte] = Array.tabulate(300000)(n => (n * 31 % 251).toByte)

  private val Dump = TableDump("page", Address, Content.length.toLong, sha1(Content))

  private def keptName(bytes: Array[Byte]): String = s"xxwiki-20261201-page.${sha1(bytes)}.sql.gz"

  private val Kept = keptName(Content)

  private final class Server(answer: () => Response[StubBody]):
    val sent = ConcurrentLinkedQueue[String]()
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        sent.add(request.uri.toString)
        answer()
      }
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
    def requests: Vector[String] = sent.asScala.toVector

  private def serving(body: => InputStream): Server = Server(() => ResponseStub.adjust(body))

  private def whole(): Server = serving(ByteArrayInputStream(Content))

  private def answering(code: StatusCode): Server =
    Server(() => ResponseStub.adjust(Array.emptyByteArray, code))

  private def names(folder: Path): Vector[String] =
    Using.resource(Files.list(folder))(_.iterator.asScala.map(_.getFileName.toString).toVector)

  "DumpStore" should "download a file once, under its name and SHA-1, into a folder it creates" in
    temporary { root =>
      val folder = root.resolve("mediawiki4s").resolve("dumps")
      val server = whole()
      val store = DumpStore(folder)
      val file = store.file(server.http, Dump)
      file shouldBe folder.resolve(Kept)
      Files.readAllBytes(file) shouldBe Content
      store.file(server.http, Dump) shouldBe file
      server.requests shouldBe Vector(Address.toString)
      names(folder) shouldBe Vector(Kept)
    }

  it should "compare SHA-1s without regard to case" in temporary { folder =>
    val dump = Dump.copy(sha1 = Dump.sha1.toUpperCase)
    val store = DumpStore(folder)
    Files.readAllBytes(store.file(whole().http, dump)) shouldBe Content
    val server = whole()
    store.file(server.http, Dump) shouldBe folder.resolve(Kept)
    store.file(server.http, dump) shouldBe folder.resolve(Kept)
    server.requests shouldBe empty
  }

  it should "keep two files of one name and size apart by their SHA-1s" in temporary { folder =>
    val regenerated = Content.reverse
    val other = Dump.copy(sha1 = sha1(regenerated))
    val store = DumpStore(folder)
    val first = store.file(whole().http, Dump)
    val second = store.file(serving(ByteArrayInputStream(regenerated)).http, other)
    Files.readAllBytes(first) shouldBe Content
    Files.readAllBytes(second) shouldBe regenerated
    names(folder) should contain theSameElementsAs Vector(Kept, keptName(regenerated))
  }

  it should "refuse a body with another SHA-1 and keep nothing" in temporary { folder =>
    val dump = Dump.copy(sha1 = sha1(Array.emptyByteArray))
    the[DumpError.Mismatch] thrownBy DumpStore(folder).file(whole().http, dump) shouldBe
      DumpError.Mismatch(Name)
    names(folder) shouldBe empty
  }

  it should "refuse a body shorter than announced and keep nothing" in temporary { folder =>
    val dump = Dump.copy(size = Content.length + 1L)
    a[DumpError.Mismatch] should be thrownBy DumpStore(folder).file(whole().http, dump)
    names(folder) shouldBe empty
  }

  it should "stop an endless body at the announced size" in temporary { folder =>
    val endless = new InputStream:
      override def read(): Int = 0
      override def read(into: Array[Byte], from: Int, length: Int): Int = length
    a[DumpError.Mismatch] should be thrownBy
      DumpStore(folder).file(serving(endless).http, Dump)
    names(folder) shouldBe empty
  }

  private def failingHalfWay(fail: () => Nothing): InputStream =
    val half = Content.length / 2
    new ByteArrayInputStream(Content):
      override def read(into: Array[Byte], from: Int, length: Int): Int =
        if pos >= half then fail()
        else super.read(into, from, length.min(half - pos))

  it should "tell a body that breaks off as damaged, keep nothing and not ask again" in
    temporary { folder =>
      val server = serving(failingHalfWay(() => throw IOException("connection reset")))
      val error = the[DumpError.Damaged] thrownBy DumpStore(folder).file(server.http, Dump)
      error.getMessage should include(Address.toString)
      names(folder) shouldBe empty
      server.requests should have size 1
    }

  it should "not tell an interrupt as damage" in temporary { folder =>
    val server = serving(failingHalfWay { () =>
      Thread.currentThread.interrupt()
      throw IOException("interrupted")
    })
    try
      val error = the[IOException] thrownBy DumpStore(folder).file(server.http, Dump)
      error.getMessage shouldBe "interrupted"
    finally Thread.interrupted(): Unit
    names(folder) shouldBe empty
  }

  it should "leave a failure to write as it is" in temporary { folder =>
    // A folder with something in it where the file belongs: it cannot be replaced.
    Files.createDirectories(folder.resolve(Kept).resolve("inside"))
    an[IOException] should be thrownBy DumpStore(folder).file(whole().http, Dump)
    names(folder) shouldBe Vector(Kept)
  }

  it should "not tell a failure to write while the body arrives as damage" in
    temporary { folder =>
      val server = Server { () =>
        // A folder where the temporary file was, so that it cannot be opened for writing.
        names(folder).map(folder.resolve(_)).foreach { partial =>
          Files.delete(partial)
          Files.createDirectory(partial)
        }
        ResponseStub.adjust(ByteArrayInputStream(Content))
      }
      an[IOException] should be thrownBy DumpStore(folder).file(server.http, Dump)
      server.requests should have size 1
      names(folder) shouldBe empty
    }

  it should "tell a missing file and a refusal as such, keeping nothing" in temporary { folder =>
    val store = DumpStore(folder)
    the[DumpError.NoFile] thrownBy
      store.file(answering(StatusCode.NotFound).http, Dump) shouldBe
      DumpError.NoFile(Address.toString)
    the[DumpError.Http] thrownBy
      store.file(answering(StatusCode.Forbidden).http, Dump) shouldBe
      DumpError.Http(403, Address.toString)
    names(folder) shouldBe empty
  }

  it should "download again a kept file of another size and replace it" in temporary { folder =>
    Files.write(folder.resolve(Kept), "old".getBytes(UTF_8))
    val server = whole()
    Files.readAllBytes(DumpStore(folder).file(server.http, Dump)) shouldBe Content
    server.requests should have size 1
    names(folder) shouldBe Vector(Kept)
  }

  it should "refuse a name that leads out of the folder" in temporary { folder =>
    val dump = Dump.copy(address = uri"https://example.org".addPath("xxwiki-/../page.sql.gz"))
    val server = whole()
    a[DumpError.Damaged] should be thrownBy DumpStore(folder).file(server.http, dump)
    server.requests shouldBe empty
  }

  it should "give a file whole to two threads that ask for it at once" in temporary { folder =>
    val bothAsked = CyclicBarrier(2)
    val server = Server { () =>
      bothAsked.await(10, TimeUnit.SECONDS)
      ResponseStub.adjust(ByteArrayInputStream(Content))
    }
    val store = DumpStore(folder)
    given ExecutionContext = ExecutionContext.global
    def ask() = Future(blocking(Files.readAllBytes(store.file(server.http, Dump))))
    val read = Await.result(Future.sequence(Vector(ask(), ask())), 30.seconds)
    read.foreach(_ shouldBe Content)
    server.requests should have size 2
    names(folder) shouldBe Vector(Kept)
  }

  "DumpStore.defaultFolder" should "be under XDG_CACHE_HOME, else under ~/.cache" in {
    DumpStore.defaultFolder(Map("XDG_CACHE_HOME" -> "cache")) shouldBe
      Path.of("cache", "mediawiki4s", "dumps")
    val home = Path.of(sys.props("user.home"), ".cache", "mediawiki4s", "dumps")
    DumpStore.defaultFolder(Map.empty) shouldBe home
    DumpStore.defaultFolder(Map("XDG_CACHE_HOME" -> "")) shouldBe home
  }

  private def gzipped(text: String): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    Using.resource(GZIPOutputStream(bytes))(_.write(text.getBytes(UTF_8)))
    bytes.toByteArray

  "DatabaseDumps" should "read a mirror's run through a store, downloading a file once" in
    temporary { folder =>
      val table = gzipped(
        "CREATE TABLE `page` (\n  `page_id` int(8) NOT NULL\n);\n" +
          "INSERT INTO `page` VALUES (101),(102);\n"
      )
      val status =
        s"""{"jobs": {"pagetable": {"status": "done", "files":
           |{"$Name": {"size": ${table.length}, "sha1": "${sha1(table)}"}}}}}""".stripMargin
      val sent = ConcurrentLinkedQueue[String]()
      val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
        .thenRespondF { (request: GenericRequest[?, ?]) =>
          val address = request.uri.toString
          sent.add(address)
          if address.endsWith("dumpstatus.json") then ResponseStub.adjust(status.getBytes(UTF_8))
          else ResponseStub.adjust(ByteArrayInputStream(table))
        }
      val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
      val dumps = DatabaseDumps(http, uri"https://example.org/mirror", DumpStore(folder))
      val run = dumps.run("xx.wikipedia", LocalDate.of(2026, 12, 1))
      run.raw("page")(_ => ()) shouldBe 2L
      run.raw("page")(_ => ()) shouldBe 2L
      val stamped = "https://example.org/mirror/xxwiki/20261201"
      sent.asScala.toVector shouldBe
        Vector(s"$stamped/dumpstatus.json", s"$stamped/$Name")
      names(folder) should contain theSameElementsAs
        Vector(keptName(table), "xxwiki-20261201-dumpstatus.json")
    }

  it should "download a run's site info once, check its SHA-1 and keep it under it" in temporary {
    folder =>
      val info = "xxwiki-20261201-siteinfo-namespaces.json.gz"
      def status(sum: String) =
        s"""{"jobs": {"namespaces": {"status": "done", "files":
           |{"$info": {"size": ${SiteInfo.length}, "sha1": "$sum"}}}}}""".stripMargin
      def site(sum: String): (DatabaseDumps, ConcurrentLinkedQueue[String]) =
        val sent = ConcurrentLinkedQueue[String]()
        val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
          .thenRespondF { (request: GenericRequest[?, ?]) =>
            val address = request.uri.toString
            sent.add(address)
            if address.endsWith("dumpstatus.json") then
              ResponseStub.adjust(status(sum).getBytes(UTF_8))
            else ResponseStub.adjust(ByteArrayInputStream(SiteInfo))
          }
        val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
        (DatabaseDumps(http, uri"https://example.org/mirror", DumpStore(folder)), sent)
      val date = LocalDate.of(2026, 12, 1)
      val portal = PageTitle("Портал:Приклад")

      val (wrong, _) = site("ab01" * 10)
      a[DumpError.Mismatch] should be thrownBy wrong.run("xx.wikipedia", date).titleCodec
      names(folder) shouldBe Vector("xxwiki-20261201-dumpstatus.json")

      val (dumps, sent) = site(sha1(SiteInfo))
      dumps
        .run("xx.wikipedia", date)
        .titleCodec
        .title(Namespace(100), TitleText("Приклад")) shouldBe
        Some(portal)
      dumps
        .run("xx.wikipedia", date)
        .titleCodec
        .title(Namespace(100), TitleText("Приклад")) shouldBe
        Some(portal)
      val stamped = "https://example.org/mirror/xxwiki/20261201"
      sent.asScala.toVector shouldBe
        Vector(s"$stamped/dumpstatus.json", s"$stamped/$info", s"$stamped/dumpstatus.json")
      names(folder) should contain theSameElementsAs Vector(
        s"xxwiki-20261201-siteinfo-namespaces.${sha1(SiteInfo)}.json.gz",
        "xxwiki-20261201-dumpstatus.json"
      )
  }

  it should "hand its store on to the runs it reads" in temporary { folder =>
    val status = """{"jobs": {}}""".getBytes(UTF_8)
    val server = Server(() => ResponseStub.adjust(status))
    val store = DumpStore(folder)
    val date = LocalDate.of(2026, 12, 1)
    DatabaseDumps(server.http, store).run("xx.wikipedia", date).store shouldBe Some(store)
    DatabaseDumps(server.http).run("xx.wikipedia", date).store shouldBe None
  }
