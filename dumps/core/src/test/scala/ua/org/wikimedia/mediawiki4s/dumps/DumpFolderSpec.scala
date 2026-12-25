package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.FileTime
import java.nio.file.{Files, NoSuchFileException, Path}
import java.time.{Instant, LocalDate}
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{SiteInfo, sha1, temporary}
import ua.org.wikimedia.mediawiki4s.dumps.tables.{CategoryTable, PageTable}
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageTitle, TitleText}

class DumpFolderSpec extends AnyFlatSpec with Matchers:

  private val Wiki = "xx.wikipedia"
  private val December = LocalDate.of(2026, 12, 1)
  private val November = LocalDate.of(2026, 11, 1)

  private val Pages = "(101,0,'Alpha',0,0,0.5,'20261101000000',NULL,7001,11,NULL,NULL)," +
    "(102,14,'Beta',0,0,0.5,'20261101000000',NULL,7002,12,NULL,NULL)"
  private val Categories = "(201,'Beta',3,1,0)"

  private def packed(table: String, rows: String): Array[Byte] =
    Using.resource(DumpSite.done(table, rows).body.get.apply())(_.readAllBytes())

  private val PageFile = packed("page", Pages)

  private def entry(table: String, bytes: Array[Byte]): String =
    val file = s"""{"xxwiki-20261201-$table.sql.gz": {"size": ${bytes.length},
                  | "sha1": "${sha1(bytes)}"}}""".stripMargin
    s""""${table}table": {"status": "done", "files": $file}"""

  private val SiteInfoName = "xxwiki-20261201-siteinfo-namespaces.json.gz"
  private val Portal = Namespace(100)
  private val Example = TitleText("Приклад")

  private def siteInfoEntry(bytes: Array[Byte]): String =
    s""""namespaces": {"status": "done", "files": {"$SiteInfoName":
       | {"size": ${bytes.length}, "sha1": "${sha1(bytes)}"}}}""".stripMargin

  private def status(entries: String*): Array[Byte] =
    entries.mkString("""{"version": "0.8", "jobs": {""", ",", "}}").getBytes(UTF_8)

  private def put(folder: Path, name: String, bytes: Array[Byte]): Path =
    Files.write(folder.resolve(name), bytes)

  private def describe(folder: Path, entries: String*): Unit =
    put(folder, "xxwiki-20261201-dumpstatus.json", status(entries*)): Unit

  private def ids(run: DumpRun): Vector[Long] =
    val read = Vector.newBuilder[Long]
    run.foreach(PageTable)(PageTable.id)(row => read += row.id.value): Unit
    read.result()

  "A folder" should "give a run's rows without any request" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    val categories = packed("category", Categories)
    put(folder, "xxwiki-20261201-category.sql.gz", categories)
    describe(folder, entry("page", PageFile), entry("category", categories))

    val run = DumpFolder(folder).run(Wiki, December)

    run.wiki shouldBe Wiki
    run.date shouldBe December
    run.described shouldBe true
    run.tables shouldBe Set("page", "category")
    ids(run) shouldBe Vector(101L, 102L)
    val titles = Vector.newBuilder[CategoryName]
    run.foreach(CategoryTable)(CategoryTable.title)(row => titles += row.title)
    titles.result() shouldBe Vector(CategoryName("Beta"))
  }

  "A folder's run" should "read its tables without the site info, and tell the file missing when asked" in
    temporary { folder =>
      put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
      val run = DumpFolder(folder).run(Wiki, December)
      ids(run) shouldBe Vector(101L, 102L)
      val missing = the[DumpError.NoFile] thrownBy run.titleCodec
      missing shouldBe DumpError.NoFile(SiteInfoName)
    }

  it should "give the codec of the site info, named plainly or by its SHA-1" in temporary {
    folder =>
      put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
      put(folder, SiteInfoName, SiteInfo)
      DumpFolder(folder).run(Wiki, December).titleCodec.title(Portal, Example) shouldBe
        Some(PageTitle("Портал:Приклад"))
      Files.delete(folder.resolve(SiteInfoName))
      put(folder, s"xxwiki-20261201-siteinfo-namespaces.${sha1(SiteInfo)}.json.gz", SiteInfo)
      DumpFolder(folder).run(Wiki, December).titleCodec.title(Portal, Example) shouldBe
        Some(PageTitle("Портал:Приклад"))
  }

  it should "check the site info against the status, which must list it" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    put(folder, SiteInfoName, SiteInfo)
    describe(folder, entry("page", PageFile), siteInfoEntry(SiteInfo))
    DumpFolder(folder).run(Wiki, December).titleCodec.title(Portal, Example) shouldBe
      Some(PageTitle("Портал:Приклад"))

    val other = SiteInfo.updated(SiteInfo.length - 1, (SiteInfo.last ^ 1).toByte)
    describe(folder, entry("page", PageFile), siteInfoEntry(other))
    (the[DumpError.Mismatch] thrownBy DumpFolder(folder).run(Wiki, December).titleCodec) shouldBe
      DumpError.Mismatch(SiteInfoName)

    describe(folder, entry("page", PageFile))
    (the[DumpError.NoFile] thrownBy DumpFolder(folder).run(Wiki, December).titleCodec) shouldBe
      DumpError.NoFile(SiteInfoName)
  }

  it should "find both ways of naming a table" in temporary { folder =>
    val categories = packed("category", Categories)
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    put(folder, s"xxwiki-20261201-category.${sha1(categories)}.sql.gz", categories)
    val run = DumpFolder(folder).run(Wiki, December)
    run.tables shouldBe Set("page", "category")
    run.raw("page")(_ => ()) shouldBe 2L
    run.raw("category")(_ => ()) shouldBe 1L
  }

  it should "read the file named by the status's SHA-1, when there are two" in temporary { folder =>
    val other = packed("page", "(103,0,'Gamma',0,0,0.5,'20261101000000',NULL,1,1,NULL,NULL)")
    val named = put(folder, s"xxwiki-20261201-page.${sha1(PageFile)}.sql.gz", PageFile)
    val plain = put(folder, "xxwiki-20261201-page.sql.gz", other)
    Files.setLastModifiedTime(named, FileTime.from(Instant.parse("2026-12-02T00:00:00Z")))
    Files.setLastModifiedTime(plain, FileTime.from(Instant.parse("2026-12-03T00:00:00Z")))
    describe(folder, entry("page", PageFile))
    ids(DumpFolder(folder).run(Wiki, December)) shouldBe Vector(101L, 102L)
  }

  it should "prefer a plainly named file to one named by another SHA-1" in temporary { folder =>
    val other = packed("page", "(103,0,'Gamma',0,0,0.5,'20261101000000',NULL,1,1,NULL,NULL)")
    val named = put(folder, s"xxwiki-20261201-page.${sha1(other)}.sql.gz", other)
    val plain = put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    Files.setLastModifiedTime(plain, FileTime.from(Instant.parse("2026-12-02T00:00:00Z")))
    Files.setLastModifiedTime(named, FileTime.from(Instant.parse("2026-12-03T00:00:00Z")))
    describe(folder, entry("page", PageFile))
    ids(DumpFolder(folder).run(Wiki, December)) shouldBe Vector(101L, 102L)
  }

  it should "read the file changed last, when there are two and no status" in temporary { folder =>
    val other = packed("page", "(103,0,'Gamma',0,0,0.5,'20261101000000',NULL,1,1,NULL,NULL)")
    val named = put(folder, s"xxwiki-20261201-page.${sha1(PageFile)}.sql.gz", PageFile)
    val plain = put(folder, "xxwiki-20261201-page.sql.gz", other)
    val earlier = FileTime.from(Instant.parse("2026-12-02T00:00:00Z"))
    val later = FileTime.from(Instant.parse("2026-12-03T00:00:00Z"))
    Files.setLastModifiedTime(named, earlier)
    Files.setLastModifiedTime(plain, later)
    ids(DumpFolder(folder).run(Wiki, December)) shouldBe Vector(103L)
    Files.setLastModifiedTime(named, later)
    Files.setLastModifiedTime(plain, earlier)
    ids(DumpFolder(folder).run(Wiki, December)) shouldBe Vector(101L, 102L)
  }

  it should "refuse a file that is not the one its status describes" in temporary { folder =>
    val name = "xxwiki-20261201-page.sql.gz"
    val longer = PageFile :+ 0.toByte
    val altered = PageFile.updated(PageFile.length - 1, (PageFile.last + 1).toByte)
    describe(folder, entry("page", PageFile))
    Vector(longer, altered).foreach { bytes =>
      put(folder, name, bytes)
      val run = DumpFolder(folder).run(Wiki, December)
      the[DumpError.Mismatch] thrownBy
        run.raw("page")(_ => fail("a row was given")) shouldBe DumpError.Mismatch(name)
    }
  }

  it should "check the size at every read and the SHA-1 at the first of a run" in temporary {
    folder =>
      val name = "xxwiki-20261201-page.sql.gz"
      // The bytes of a gzip header's time, which change the SHA-1 and not what is unpacked.
      val altered = PageFile.updated(4, (PageFile(4) + 1).toByte)
      put(folder, name, PageFile)
      describe(folder, entry("page", PageFile))
      val run = DumpFolder(folder).run(Wiki, December)
      run.raw("page")(_ => ()) shouldBe 2L
      put(folder, name, altered)
      run.raw("page")(_ => ()) shouldBe 2L
      a[DumpError.Mismatch] should be thrownBy
        DumpFolder(folder).run(Wiki, December).raw("page")(_ => ())
      put(folder, name, PageFile :+ 0.toByte)
      a[DumpError.Mismatch] should be thrownBy run.raw("page")(_ => ())
  }

  it should "read a run without a status and say so" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    val run = DumpFolder(folder).run(Wiki, December)
    run.described shouldBe false
    run.tables shouldBe Set("page")
    ids(run) shouldBe Vector(101L, 102L)
    the[DumpError.NoTable] thrownBy run.raw("category")(_ => ()) shouldBe
      DumpError.NoTable("category", "xxwiki 20261201")
  }

  it should "give only the tables that the status lists as finished" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    put(folder, "xxwiki-20261201-redirect.sql.gz", PageFile)
    describe(folder, entry("page", PageFile), entry("category", PageFile))
    val run = DumpFolder(folder).run(Wiki, December)
    run.tables shouldBe Set("page")
    the[DumpError.NoTable] thrownBy run.raw("redirect")(_ => ()) shouldBe
      DumpError.NoTable(
        "redirect",
        "xxwiki 20261201 (its kept status does not list the table as finished)"
      )
    the[DumpError.NoTable] thrownBy run.raw("image")(_ => ()) shouldBe
      DumpError.NoTable("image", "xxwiki 20261201")
    the[DumpError.NoFile] thrownBy run.raw("category")(_ => ()) shouldBe
      DumpError.NoFile("xxwiki-20261201-category.sql.gz")
  }

  it should "tell a file removed after the run was opened as no file" in temporary { folder =>
    val name = "xxwiki-20261201-page.sql.gz"
    val file = put(folder, name, PageFile)
    val unchecked = DumpFolder(folder).run(Wiki, December)
    describe(folder, entry("page", PageFile))
    val checked = DumpFolder(folder).run(Wiki, December)
    checked.raw("page")(_ => ()) shouldBe 2L
    Files.delete(file)
    Vector(unchecked, checked).foreach { run =>
      the[DumpError.NoFile] thrownBy run.raw("page")(_ => ()) shouldBe DumpError.NoFile(name)
    }
  }

  it should "pass on a missing file of the caller's own function as it is" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    val run = DumpFolder(folder).run(Wiki, December)
    a[NoSuchFileException] should be thrownBy
      run.raw("page")(_ => Files.size(folder.resolve("missing")): Unit)
  }

  it should "tell a status that does not read as damaged, naming the file" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    put(folder, "xxwiki-20261201-dumpstatus.json", "not JSON".getBytes(UTF_8))
    val error = the[DumpError.Damaged] thrownBy DumpFolder(folder).run(Wiki, December)
    error.getMessage should include("xxwiki-20261201-dumpstatus.json")
  }

  it should "list the runs of the wiki asked for only" in temporary { folder =>
    Vector(
      "xxwiki-20261101-page.sql.gz",
      "xxwiki-20261201-page.sql.gz",
      "xxwiki-20261201-category.sql.gz",
      "xxwikisource-20261001-page.sql.gz",
      "xxwiki-20261399-page.sql.gz",
      "xxwiki-20260901-dumpstatus.json",
      "xxwiki-20260801-page.sql.gz.part"
    ).foreach(put(folder, _, PageFile))
    val kept = DumpFolder(folder)
    kept.runs(Wiki) shouldBe Vector(December, November)
    kept.runs("xx.wikisource") shouldBe Vector(LocalDate.of(2026, 10, 1))
    kept.run("xx.wikisource", LocalDate.of(2026, 10, 1)).tables shouldBe Set("page")
  }

  it should "tell a run without any table as no file" in temporary { folder =>
    put(folder, "xxwiki-20261201-dumpstatus.json", status())
    the[DumpError.NoFile] thrownBy DumpFolder(folder).run(Wiki, December) shouldBe
      DumpError.NoFile("xxwiki-20261201-*.sql.gz")
  }

  it should "have no runs when it does not exist" in temporary { root =>
    val missing = DumpFolder(root.resolve("missing"))
    missing.runs(Wiki) shouldBe empty
    a[DumpError.NoFile] should be thrownBy missing.run(Wiki, December)
  }

  "A store" should "keep the status, so that the run opens from its folder" in temporary { folder =>
    // scalafix:off DisableSyntax.var
    var published = status(entry("page", PageFile))
    // scalafix:on DisableSyntax.var
    val sent = ConcurrentLinkedQueue[String]()
    val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        val address = request.uri.toString
        sent.add(address)
        if address.endsWith("dumpstatus.json") then ResponseStub.adjust(published)
        else ResponseStub.adjust(ByteArrayInputStream(PageFile))
      }
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
    val dumps = DatabaseDumps(http, DumpStore(folder))
    ids(dumps.run(Wiki, December)) shouldBe Vector(101L, 102L)
    val asked = sent.asScala.toVector

    val kept = DumpFolder(folder).run(Wiki, December)
    kept.described shouldBe true
    kept.tables shouldBe Set("page")
    ids(kept) shouldBe Vector(101L, 102L)
    sent.asScala.toVector shouldBe asked

    published = status(entry("page", PageFile), entry("category", PageFile))
    dumps.run(Wiki, December): Unit
    Files.readAllBytes(folder.resolve("xxwiki-20261201-dumpstatus.json")) shouldBe published
    Using.resource(Files.list(folder))(_.count()) shouldBe 2L
  }

  it should "not keep a status that does not read" in temporary { folder =>
    val backend: Backend[Identity] =
      BackendStub.synchronous.whenAnyRequest.thenRespond(
        ResponseStub.adjust("not JSON".getBytes(UTF_8))
      )
    val dumps = DatabaseDumps(
      Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()),
      DumpStore(folder)
    )
    a[DumpError.Damaged] should be thrownBy dumps.run(Wiki, December)
    folder.toFile.list() shouldBe empty
  }

  it should "give a run when its status cannot be written" in temporary { root =>
    val notAFolder = put(root, "taken", Array.emptyByteArray)
    val listing = """<a href="20261201/">20261201/</a>"""
    val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        val address = request.uri.toString
        val body =
          if address.endsWith("dumpstatus.json") then status(entry("page", PageFile))
          else listing.getBytes(UTF_8)
        ResponseStub.adjust(body)
      }
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
    val dumps = DatabaseDumps(http, DumpStore(notAFolder))
    dumps.run(Wiki, December).tables shouldBe Set("page")
    dumps.latest(Wiki, Set(PageTable)).map(_.date) shouldBe Some(December)
  }
