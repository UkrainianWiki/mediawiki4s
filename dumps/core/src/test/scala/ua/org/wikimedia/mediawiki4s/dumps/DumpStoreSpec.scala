package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, IOException, InputStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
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

  private val Run = Vector("xxwiki", "20261201")
  private val StatusName = "dumpstatus.json"
  private val Prefix = "xxwiki-20261201-"

  /** The folder of the run under `root`. */
  private def runIn(root: Path): Path = root.resolve("xxwiki").resolve("20261201")

  /** Puts `bytes` under the table's name in the run's folder of `root`. */
  private def put(root: Path, bytes: Array[Byte]): Path =
    Files.createDirectories(runIn(root))
    Files.write(runIn(root).resolve(Name), bytes)

  /** A status of the run with the job of `page` done, its file being `bytes`. */
  private def statusOf(bytes: Array[Byte]): Array[Byte] =
    s"""{"jobs": {"pagetable": {"status": "done", "files":
       |{"$Name": {"size": ${bytes.length}, "sha1": "${sha1(bytes)}"}}}}}""".stripMargin
      .getBytes(UTF_8)

  private val NoTables = """{"jobs": {"pagetable": {"status": "waiting"}}}""".getBytes(UTF_8)

  private def dumpOf(bytes: Array[Byte]): TableDump =
    Dump.copy(size = bytes.length.toLong, sha1 = sha1(bytes))

  /** Keeps `bytes`, a status, as a run that was read does. */
  private def keep(store: DumpStore, bytes: Array[Byte]): Unit =
    val status = RunStatus.read(bytes, "a status", Prefix, Address.withPath(_))
    store.keepStatus(Run, bytes, status)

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

  extension (store: DumpStore)
    private def file(http: Http, dump: TableDump, run: Vector[String]): Path =
      store.checked(http, dump, run).path

  /** The names in the run's folder of `root`; none when it is not there. */
  private def names(root: Path): Vector[String] =
    if !Files.exists(runIn(root)) then Vector.empty
    else
      Using.resource(Files.list(runIn(root)))(
        _.iterator.asScala.map(_.getFileName.toString).toVector
      )

  "DumpStore" should "download a file once, to the site's own path, into folders it creates" in
    temporary { parent =>
      val root = parent.resolve("mediawiki4s").resolve("dumps")
      val server = whole()
      val store = DumpStore(root)
      keep(store, statusOf(Content))
      val file = store.file(server.http, Dump, Run)
      file shouldBe root.resolve("xxwiki").resolve("20261201").resolve(Name)
      Files.readAllBytes(file) shouldBe Content
      store.file(server.http, Dump, Run) shouldBe file
      server.requests shouldBe Vector(Address.toString)
      names(root) should contain theSameElementsAs Vector(Name, StatusName)
    }

  it should "compare SHA-1s without regard to case" in temporary { root =>
    val upper = Dump.copy(sha1 = Dump.sha1.toUpperCase)
    val store = DumpStore(root)
    Files.readAllBytes(store.file(whole().http, upper, Run)) shouldBe Content
    val server = whole()
    store.file(server.http, Dump, Run)
    keep(store, statusOf(Content))
    store.file(server.http, upper, Run)
    server.requests shouldBe empty
  }

  private val Regenerated = Content.reverse

  it should "remove a table made again before the new status is there, and download it" in
    temporary { root =>
      val store = DumpStore(root)
      keep(store, statusOf(Content))
      store.file(whole().http, Dump, Run)
      keep(store, statusOf(Regenerated))
      names(root) shouldBe Vector(StatusName)
      val server = serving(ByteArrayInputStream(Regenerated))
      val file = store.file(server.http, dumpOf(Regenerated), Run)
      Files.readAllBytes(file) shouldBe Regenerated
      server.requests should have size 1
    }

  it should "leave neither the old file nor the new status when that cannot be written" in
    temporary { root =>
      put(root, Content)
      Files.createDirectories(runIn(root).resolve(StatusName).resolve("inside"))
      an[IOException] should be thrownBy keep(DumpStore(root), statusOf(Regenerated))
      names(root) shouldBe Vector(StatusName)
      Files.isDirectory(runIn(root).resolve(StatusName)) shouldBe true
    }

  it should "leave the old status when the old file cannot be removed" in temporary { root =>
    val store = DumpStore(root)
    keep(store, statusOf(Content))
    Files.createDirectories(runIn(root).resolve(Name).resolve("inside"))
    an[IOException] should be thrownBy keep(store, statusOf(Regenerated))
    Files.readAllBytes(runIn(root).resolve(StatusName)) shouldBe statusOf(Content)
  }

  it should "go on after a stop between removing the old file and writing the new status" in
    temporary { root =>
      val store = DumpStore(root)
      keep(store, statusOf(Content))
      // The old status without its file, and a part of a download, as a killed process leaves them.
      Files.write(runIn(root).resolve(".mediawiki4s-1.part"), Content.take(10))
      keep(store, statusOf(Regenerated))
      val server = serving(ByteArrayInputStream(Regenerated))
      Files.readAllBytes(store.file(server.http, dumpOf(Regenerated), Run)) shouldBe Regenerated
      server.requests should have size 1
    }

  it should "keep a table with the same SHA-1 when the status is replaced" in temporary { root =>
    val store = DumpStore(root)
    keep(store, statusOf(Content))
    store.file(whole().http, Dump, Run)
    keep(store, statusOf(Content) :+ ' '.toByte)
    val server = whole()
    Files.readAllBytes(store.file(server.http, Dump, Run)) shouldBe Content
    server.requests shouldBe empty
  }

  it should "use a file that no status describes when it is the announced one" in temporary {
    root =>
      val server = whole()
      put(root, Content)
      DumpStore(root).file(server.http, Dump, Run) shouldBe runIn(root).resolve(Name)
      server.requests shouldBe empty
  }

  it should "hash a file that no status describes once, before its first status is kept" in
    temporary { root =>
      val file = put(root, Content)
      val store = DumpStore(root)
      keep(store, statusOf(Content))
      // Other bytes of the same size are not noticed: the file is not hashed a second time.
      Files.write(file, Regenerated)
      val server = whole()
      Files.readAllBytes(store.file(server.http, Dump, Run)) shouldBe Regenerated
      server.requests shouldBe empty
    }

  it should "replace a file of the right size and wrong bytes that no status describes" in
    temporary { root =>
      put(root, Regenerated)
      val server = whole()
      Files.readAllBytes(DumpStore(root).file(server.http, Dump, Run)) shouldBe Content
      server.requests should have size 1
    }

  it should "not take such a file for the announced one once the status is kept" in temporary {
    root =>
      put(root, Regenerated)
      val store = DumpStore(root)
      keep(store, statusOf(Content))
      names(root) shouldBe Vector(StatusName)
      val server = whole()
      Files.readAllBytes(store.file(server.http, Dump, Run)) shouldBe Content
      server.requests should have size 1
  }

  it should "not take a table for the new one after a status that did not list it" in temporary {
    root =>
      val store = DumpStore(root)
      keep(store, statusOf(Content))
      store.file(whole().http, Dump, Run)
      keep(store, NoTables)
      names(root) should contain theSameElementsAs Vector(Name, StatusName)
      keep(store, statusOf(Regenerated))
      names(root) shouldBe Vector(StatusName)
  }

  it should "take a kept status that does not read for none" in temporary { root =>
    put(root, Regenerated)
    Files.write(runIn(root).resolve(StatusName), "not JSON".getBytes(UTF_8))
    val store = DumpStore(root)
    Files.readAllBytes(store.file(whole().http, Dump, Run)) shouldBe Content
    keep(store, statusOf(Content))
    Files.readAllBytes(runIn(root).resolve(StatusName)) shouldBe statusOf(Content)
    Files.readAllBytes(runIn(root).resolve(Name)) shouldBe Content
  }

  it should "not keep a download that a newer status overtook" in temporary { root =>
    val store = DumpStore(root)
    keep(store, statusOf(Content))
    val server = Server { () =>
      // Another process reads the site's new status while the old file is still arriving.
      keep(DumpStore(root), statusOf(Regenerated))
      ResponseStub.adjust(ByteArrayInputStream(Content))
    }
    a[DumpError.Mismatch] should be thrownBy store.file(server.http, Dump, Run)
    names(root) shouldBe Vector(StatusName)
  }

  /** A store that does `act` once, when the writing of `name` comes to the step `at`. */
  private def holding(root: Path, at: DumpStore.Step)(act: => Unit): DumpStore =
    val pending = AtomicBoolean(true)
    DumpStore(root, step => if step == at && pending.getAndSet(false) then act)

  private def serves(bytes: Array[Byte]): Http = serving(ByteArrayInputStream(bytes)).http

  it should "remove an old file that another program placed around the writing of the status" in
    temporary { root =>
      keep(DumpStore(root), statusOf(Content))
      val store = holding(root, DumpStore.Step.Written(StatusName)) {
        DumpStore(root).file(serves(Content), Dump, Run): Unit
      }
      keep(store, statusOf(Regenerated))
      names(root) shouldBe Vector(StatusName)
      Files.readAllBytes(runIn(root).resolve(StatusName)) shouldBe statusOf(Regenerated)
    }

  it should "remove an old file that came with an older status, kept while the same one is kept again" in
    temporary { root =>
      keep(DumpStore(root), statusOf(Regenerated))
      val store = holding(root, DumpStore.Step.Written(StatusName)) {
        keep(DumpStore(root), statusOf(Content))
        DumpStore(root).file(serves(Content), Dump, Run): Unit
      }
      keep(store, statusOf(Regenerated))
      names(root) shouldBe Vector(StatusName)
    }

  it should "leave the new file that another program placed after the status" in temporary { root =>
    keep(DumpStore(root), statusOf(Content))
    val store = holding(root, DumpStore.Step.Placed(StatusName)) {
      DumpStore(root).file(serves(Regenerated), dumpOf(Regenerated), Run): Unit
    }
    keep(store, statusOf(Regenerated))
    Files.readAllBytes(runIn(root).resolve(Name)) shouldBe Regenerated
  }

  it should "remove its own download when a newer status came just before the renaming" in
    temporary { root =>
      keep(DumpStore(root), statusOf(Content))
      val store = holding(root, DumpStore.Step.Written(Name)) {
        keep(DumpStore(root), statusOf(Regenerated))
      }
      the[DumpError.Mismatch] thrownBy store.file(serves(Content), Dump, Run) shouldBe
        DumpError.Mismatch(Name)
      names(root) shouldBe Vector(StatusName)
    }

  it should "leave the newer status's file that has taken the place of its download" in
    temporary { root =>
      keep(DumpStore(root), statusOf(Content))
      val store = holding(root, DumpStore.Step.Placed(Name)) {
        keep(DumpStore(root), statusOf(Regenerated))
        DumpStore(root).file(serves(Regenerated), dumpOf(Regenerated), Run): Unit
      }
      a[DumpError.Mismatch] should be thrownBy store.file(serves(Content), Dump, Run)
      Files.readAllBytes(runIn(root).resolve(Name)) shouldBe Regenerated
    }

  it should "end with the status's file or none when a status meets a download" in
    temporary { root =>
      given ExecutionContext = ExecutionContext.global
      (1 to 200).foreach { round =>
        // The older status is kept and its file is arriving when the newer status comes.
        keep(DumpStore(root), statusOf(Content))
        Files.deleteIfExists(runIn(root).resolve(Name))
        val arriving = CyclicBarrier(2)
        val server = Server { () =>
          arriving.await(10, TimeUnit.SECONDS)
          ResponseStub.adjust(ByteArrayInputStream(Content))
        }
        val download = Future(blocking {
          try DumpStore(root).file(server.http, Dump, Run): Unit
          catch case _: DumpError.Mismatch => ()
        })
        val replacing = Future(blocking {
          arriving.await(10, TimeUnit.SECONDS)
          keep(DumpStore(root), statusOf(Regenerated))
        })
        Await.result(Future.sequence(Vector(download, replacing)), 30.seconds)
        withClue(s"round $round: ")(names(root) shouldBe Vector(StatusName))
      }
    }

  it should "tell a kept file that is gone before it is opened as no file" in temporary { root =>
    val file = runIn(root).resolve(Name)
    val store = holding(root, DumpStore.Step.Placed(Name))(Files.delete(file))
    val server = Server { () => ResponseStub.adjust(ByteArrayInputStream(Content)) }
    val status = RunStatus.read(statusOf(Content), "a status", Prefix, Address.withPath(_))
    val run = DumpRun("xx.wikipedia", LocalDate.of(2026, 12, 1), server.http, Some(store), status)
    the[DumpError.NoFile] thrownBy run.raw("page")(_ => ()) shouldBe
      DumpError.NoFile(file.toString)
  }

  private def opened(store: DumpStore, http: Http): Array[Byte] =
    Using.resource(store.open(http, Dump, Run))(_.readAllBytes())

  it should "not open the file made again that took the place of the checked one" in
    temporary { root =>
      keep(DumpStore(root), statusOf(Content))
      DumpStore(root).file(whole().http, Dump, Run)
      val store = holding(root, DumpStore.Step.Checked(Name)) {
        keep(DumpStore(root), statusOf(Regenerated))
        DumpStore(root).file(serves(Regenerated), dumpOf(Regenerated), Run): Unit
      }
      the[DumpError.Mismatch] thrownBy opened(store, serves(Regenerated)) shouldBe
        DumpError.Mismatch(Name)
      Files.readAllBytes(runIn(root).resolve(Name)) shouldBe Regenerated
    }

  it should "open its download only while that is in its place" in temporary { root =>
    val file = runIn(root).resolve(Name)
    val store = holding(root, DumpStore.Step.Checked(Name)) {
      Files.move(Files.write(root.resolve("other"), Regenerated), file, REPLACE_EXISTING): Unit
    }
    val server = whole()
    opened(store, server.http) shouldBe Content
    server.requests should have size 2
  }

  it should "open the same file put in its place again, without a download" in temporary { root =>
    val file = DumpStore(root).file(whole().http, Dump, Run)
    val store = holding(root, DumpStore.Step.Checked(Name)) {
      Files.move(Files.write(root.resolve("other"), Content), file, REPLACE_EXISTING): Unit
    }
    val server = whole()
    opened(store, server.http) shouldBe Content
    server.requests shouldBe empty
  }

  it should "give up on a file that is replaced each time" in temporary { root =>
    val file = DumpStore(root).file(whole().http, Dump, Run)
    val store = DumpStore(
      root,
      {
        case DumpStore.Step.Checked(_) =>
          Files.move(Files.write(root.resolve("other"), Content), file, REPLACE_EXISTING): Unit
        case _ => ()
      }
    )
    the[DumpError.Mismatch] thrownBy opened(store, whole().http) shouldBe DumpError.Mismatch(Name)
  }

  it should "keep a download when the status of its run could not be kept" in temporary { root =>
    val store = DumpStore(root)
    keep(store, statusOf(Content))
    val server = serving(ByteArrayInputStream(Regenerated))
    val file = store.file(server.http, dumpOf(Regenerated), Run)
    Files.readAllBytes(file) shouldBe Regenerated
  }

  it should "refuse a body with another SHA-1 and keep nothing" in temporary { folder =>
    val dump = Dump.copy(sha1 = sha1(Array.emptyByteArray))
    the[DumpError.Mismatch] thrownBy DumpStore(folder).file(whole().http, dump, Run) shouldBe
      DumpError.Mismatch(Name)
    names(folder) shouldBe empty
  }

  it should "refuse a body shorter than announced and keep nothing" in temporary { folder =>
    val dump = Dump.copy(size = Content.length + 1L)
    a[DumpError.Mismatch] should be thrownBy DumpStore(folder).file(whole().http, dump, Run)
    names(folder) shouldBe empty
  }

  it should "stop an endless body at the announced size" in temporary { folder =>
    val endless = new InputStream:
      override def read(): Int = 0
      override def read(into: Array[Byte], from: Int, length: Int): Int = length
    a[DumpError.Mismatch] should be thrownBy
      DumpStore(folder).file(serving(endless).http, Dump, Run)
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
      val error = the[DumpError.Damaged] thrownBy DumpStore(folder).file(server.http, Dump, Run)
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
      val error = the[IOException] thrownBy DumpStore(folder).file(server.http, Dump, Run)
      error.getMessage shouldBe "interrupted"
    finally Thread.interrupted(): Unit
    names(folder) shouldBe empty
  }

  it should "leave a failure to write as it is" in temporary { folder =>
    // A folder with something in it where the file belongs: it cannot be replaced.
    Files.createDirectories(runIn(folder).resolve(Name).resolve("inside"))
    an[IOException] should be thrownBy DumpStore(folder).file(whole().http, Dump, Run)
    names(folder) shouldBe Vector(Name)
  }

  it should "not tell a failure to write while the body arrives as damage" in
    temporary { folder =>
      val server = Server { () =>
        // A folder where the temporary file was, so that it cannot be opened for writing.
        names(folder).map(runIn(folder).resolve(_)).foreach { partial =>
          Files.delete(partial)
          Files.createDirectory(partial)
        }
        ResponseStub.adjust(ByteArrayInputStream(Content))
      }
      an[IOException] should be thrownBy DumpStore(folder).file(server.http, Dump, Run)
      server.requests should have size 1
      names(folder) shouldBe empty
    }

  it should "tell a missing file and a refusal as such, keeping nothing" in temporary { folder =>
    val store = DumpStore(folder)
    the[DumpError.NoFile] thrownBy
      store.file(answering(StatusCode.NotFound).http, Dump, Run) shouldBe
      DumpError.NoFile(Address.toString)
    the[DumpError.Http] thrownBy
      store.file(answering(StatusCode.Forbidden).http, Dump, Run) shouldBe
      DumpError.Http(403, Address.toString)
    names(folder) shouldBe empty
  }

  it should "download again a kept file of another size and replace it" in temporary { folder =>
    put(folder, "old".getBytes(UTF_8))
    val server = whole()
    Files.readAllBytes(DumpStore(folder).file(server.http, Dump, Run)) shouldBe Content
    server.requests should have size 1
    names(folder) shouldBe Vector(Name)
  }

  it should "refuse a name that leads out of the folder" in temporary { folder =>
    val dump = Dump.copy(address = uri"https://example.org".addPath("xxwiki-/../page.sql.gz"))
    val server = whole()
    a[DumpError.Damaged] should be thrownBy DumpStore(folder).file(server.http, dump, Run)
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
    def ask() = Future(blocking(Files.readAllBytes(store.file(server.http, Dump, Run))))
    val read = Await.result(Future.sequence(Vector(ask(), ask())), 30.seconds)
    read.foreach(_ shouldBe Content)
    server.requests should have size 2
    names(folder) shouldBe Vector(Name)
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
      val dumps =
        DatabaseDumps(http, DumpSource.Site(uri"https://example.org/mirror", Some(folder)))
      val run = dumps.run("xx.wikipedia", LocalDate.of(2026, 12, 1))
      run.raw("page")(_ => ()) shouldBe 2L
      run.raw("page")(_ => ()) shouldBe 2L
      val stamped = "https://example.org/mirror/xxwiki/20261201"
      sent.asScala.toVector shouldBe
        Vector(s"$stamped/dumpstatus.json", s"$stamped/$Name")
      names(folder) should contain theSameElementsAs
        Vector(Name, StatusName)
    }

  it should "download a run's site info once, check its SHA-1 and keep it" in temporary { folder =>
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
      (DatabaseDumps(http, DumpSource.Site(uri"https://example.org/mirror", Some(folder))), sent)
    val date = LocalDate.of(2026, 12, 1)
    val portal = PageTitle("Портал:Приклад")

    val (wrong, _) = site("ab01" * 10)
    a[DumpError.Mismatch] should be thrownBy wrong.run("xx.wikipedia", date).titleCodec
    names(folder) shouldBe Vector(StatusName)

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
    names(folder) should contain theSameElementsAs Vector(info, StatusName)
  }

  it should "hand its store on to the runs it reads" in temporary { folder =>
    val status = """{"jobs": {}}""".getBytes(UTF_8)
    val server = Server(() => ResponseStub.adjust(status))
    val date = LocalDate.of(2026, 12, 1)
    val source = DumpSource.Site(DatabaseDumps.Root, Some(folder))
    val kept = DatabaseDumps(server.http, source).run("xx.wikipedia", date).store.get
    names(folder) shouldBe Vector(StatusName)
    kept.file(whole().http, Dump, Run) shouldBe runIn(folder).resolve(Name)
    DatabaseDumps(server.http, source.streaming).run("xx.wikipedia", date).store shouldBe None
  }

  it should "refuse a status with a table whose name leads out of the folder" in temporary { root =>
    val hostile = String(statusOf(Content), UTF_8).replace(Name, "xxwiki-20261201-/../../a.sql.gz")
    val server = Server(() => ResponseStub.adjust(hostile.getBytes(UTF_8)))
    val dumps = DatabaseDumps(server.http, DumpSource.Site(DatabaseDumps.Root, Some(root)))
    val error = the[DumpError.Damaged] thrownBy
      dumps.run("xx.wikipedia", LocalDate.of(2026, 12, 1))
    error.getMessage should include("https://dumps.wikimedia.org/xxwiki/20261201/dumpstatus.json")
    error.getMessage should not include "/../"
    root.toFile.list() shouldBe empty
  }
