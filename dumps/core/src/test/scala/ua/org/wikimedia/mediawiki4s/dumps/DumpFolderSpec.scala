package ua.org.wikimedia.mediawiki4s.dumps

import java.io.{ByteArrayInputStream, IOException, UncheckedIOException}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.{FileTime, PosixFilePermissions}
import java.nio.file.{AccessDeniedException, FileSystemException, Files, NoSuchFileException, Path}
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.stream.Stream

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

  private val RunFile = "([^-]+)-([^-]+)-.*".r

  /** Where the site has the file `name` of a run, under `root`. */
  private def place(root: Path, name: String): Path = name match
    case RunFile(database, stamp) => root.resolve(database).resolve(stamp).resolve(name)

  private def write(file: Path, bytes: Array[Byte]): Path =
    Files.createDirectories(file.getParent)
    Files.write(file, bytes)

  /** Writes the file `name` of a run to its place in the site's layout under `root`. */
  private def put(root: Path, name: String, bytes: Array[Byte]): Path =
    write(place(root, name), bytes)

  private def statusFile(root: Path): Path =
    root.resolve("xxwiki").resolve("20261201").resolve("dumpstatus.json")

  private def describe(root: Path, entries: String*): Unit =
    write(statusFile(root), status(entries*)): Unit

  /** Every file and folder under `root`, with the time of its last change. */
  private def listing(root: Path): Vector[(Path, FileTime)] =
    Using.resource(Files.walk(root)) {
      _.iterator.asScala.map(path => path -> Files.getLastModifiedTime(path)).toVector
    }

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
      missing shouldBe DumpError.NoFile(place(folder, SiteInfoName).toString)
    }

  it should "give the codec of the site info" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    put(folder, SiteInfoName, SiteInfo)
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
    (the[DumpError.Mismatch] thrownBy
      DumpFolder(folder, true).run(Wiki, December).titleCodec) shouldBe
      DumpError.Mismatch(place(folder, SiteInfoName).toString)

    describe(folder, entry("page", PageFile))
    (the[DumpError.NoFile] thrownBy DumpFolder(folder).run(Wiki, December).titleCodec) shouldBe
      DumpError.NoFile(place(folder, SiteInfoName).toString)
  }

  private val PageName = "xxwiki-20261201-page.sql.gz"

  /** The table's file with another time in its gzip header, which changes the SHA-1 and neither the
    * size nor what is unpacked.
    */
  private val Altered = PageFile.updated(4, (PageFile(4) + 1).toByte)

  it should "refuse a file of another size, also when it does not verify" in temporary { folder =>
    describe(folder, entry("page", PageFile))
    put(folder, PageName, PageFile :+ 0.toByte)
    Vector(DumpFolder(folder), DumpFolder(folder, true)).foreach { opened =>
      the[DumpError.Mismatch] thrownBy
        opened.run(Wiki, December).raw("page")(_ => fail("a row was given")) shouldBe
        DumpError.Mismatch(place(folder, PageName).toString)
    }
  }

  it should "compare SHA-1s only when it verifies" in temporary { folder =>
    describe(folder, entry("page", PageFile))
    put(folder, PageName, Altered)
    ids(DumpFolder(folder).run(Wiki, December)) shouldBe Vector(101L, 102L)
    ids(DumpFolder(folder, false).run(Wiki, December)) shouldBe Vector(101L, 102L)
    the[DumpError.Mismatch] thrownBy
      DumpFolder(folder, true)
        .run(Wiki, December)
        .raw("page")(_ => fail("a row was given")) shouldBe
      DumpError.Mismatch(place(folder, PageName).toString)
  }

  it should "check the size at every read and the SHA-1 at the first of a run" in temporary {
    folder =>
      put(folder, PageName, PageFile)
      describe(folder, entry("page", PageFile))
      val run = DumpFolder(folder, true).run(Wiki, December)
      run.raw("page")(_ => ()) shouldBe 2L
      put(folder, PageName, Altered)
      run.raw("page")(_ => ()) shouldBe 2L
      put(folder, PageName, PageFile :+ 0.toByte)
      a[DumpError.Mismatch] should be thrownBy run.raw("page")(_ => ())
  }

  /** The folder of the runs, where `bytes` take the place of the page table's file each time that
    * it was checked.
    */
  private def replacing(root: Path, verify: Boolean, bytes: Array[Byte]): DumpFolder =
    DumpFolder(
      root,
      verify,
      file => Files.move(write(root.resolve("other"), bytes), file, REPLACE_EXISTING): Unit
    )

  it should "not give the rows of a file that took the place of the checked one" in temporary {
    folder =>
      describe(folder, entry("page", PageFile))
      val larger = PageFile :+ 0.toByte
      Vector(true -> Altered, true -> larger, false -> larger).foreach { (verify, other) =>
        put(folder, PageName, PageFile)
        val run = replacing(folder, verify, other).run(Wiki, December)
        the[DumpError.Mismatch] thrownBy run.raw("page")(_ => fail("a row was given")) shouldBe
          DumpError.Mismatch(place(folder, PageName).toString)
      }
  }

  it should "name the place of a damaged file" in temporary { folder =>
    put(folder, PageName, "no gzip".getBytes)
    put(folder, SiteInfoName, "no gzip".getBytes)
    val run = DumpFolder(folder).run(Wiki, December)
    Vector(PageName -> (() => ids(run)), SiteInfoName -> (() => run.titleCodec)).foreach {
      (name, read) =>
        (the[DumpError.Damaged] thrownBy read()).getMessage should
          startWith(s"damaged dump: ${place(folder, name)}: ")
    }
  }

  it should "not see files of the older flat names" in temporary { folder =>
    val named = s"xxwiki-20261201-page.${sha1(PageFile)}.sql.gz"
    write(folder.resolve(PageName), PageFile)
    write(folder.resolve(named), PageFile)
    DumpFolder(folder).runs(Wiki) shouldBe empty
    a[DumpError.NoFile] should be thrownBy DumpFolder(folder).run(Wiki, December)
    put(folder, named, PageFile)
    DumpFolder(folder).runs(Wiki) shouldBe empty
  }

  it should "write nothing" in temporary { folder =>
    put(folder, PageName, PageFile)
    put(folder, SiteInfoName, SiteInfo)
    describe(folder, entry("page", PageFile), siteInfoEntry(SiteInfo))
    val before = listing(folder)
    val opened = DumpFolder(folder, true)
    opened.runs(Wiki) shouldBe Vector(December)
    ids(opened.run(Wiki, December)) shouldBe Vector(101L, 102L)
    opened.run(Wiki, December).titleCodec
    a[DumpError.NoFile] should be thrownBy opened.run(Wiki, November)
    listing(folder) shouldBe before
  }

  it should "read a run without a status and say so" in temporary { folder =>
    put(folder, "xxwiki-20261201-page.sql.gz", PageFile)
    val run = DumpFolder(folder).run(Wiki, December)
    run.described shouldBe false
    run.tables shouldBe Set("page")
    ids(run) shouldBe Vector(101L, 102L)
    the[DumpError.NoTable] thrownBy run.raw("category")(_ => ()) shouldBe
      DumpError.NoTable("category", s"xxwiki 20261201 in $folder")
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
        s"xxwiki 20261201 in $folder (its kept status does not list the table as finished)"
      )
    the[DumpError.NoTable] thrownBy run.raw("image")(_ => ()) shouldBe
      DumpError.NoTable("image", s"xxwiki 20261201 in $folder")
    the[DumpError.NoFile] thrownBy run.raw("category")(_ => ()) shouldBe
      DumpError.NoFile(place(folder, "xxwiki-20261201-category.sql.gz").toString)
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
      the[DumpError.NoFile] thrownBy run.raw("page")(_ => ()) shouldBe
        DumpError.NoFile(file.toString)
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
    write(statusFile(folder), "not JSON".getBytes(UTF_8))
    val error = the[DumpError.Damaged] thrownBy DumpFolder(folder).run(Wiki, December)
    error.getMessage should include(statusFile(folder).toString)
  }

  it should "list the runs of the wiki asked for only" in temporary { folder =>
    Vector(
      "xxwiki-20261101-page.sql.gz",
      "xxwiki-20261201-page.sql.gz",
      "xxwiki-20261201-category.sql.gz",
      "xxwikisource-20261001-page.sql.gz",
      "xxwiki-20261399-page.sql.gz",
      "xxwiki-20260801-page.sql.gz.part"
    ).foreach(put(folder, _, PageFile))
    // A run with its status alone, and the site's link to its newest run.
    write(folder.resolve("xxwiki").resolve("20260901").resolve("dumpstatus.json"), status())
    val newest = folder.resolve("xxwiki").resolve("20261201")
    Files.createSymbolicLink(folder.resolve("xxwiki").resolve("latest"), newest)
    val kept = DumpFolder(folder)
    kept.runs(Wiki) shouldBe Vector(December, November)
    kept.runs("xx.wikisource") shouldBe Vector(LocalDate.of(2026, 10, 1))
    kept.run("xx.wikisource", LocalDate.of(2026, 10, 1)).tables shouldBe Set("page")
  }

  it should "tell a run without any table as no file" in temporary { folder =>
    describe(folder)
    the[DumpError.NoFile] thrownBy DumpFolder(folder).run(Wiki, December) shouldBe
      DumpError.NoFile(s"${statusFile(folder).getParent}/xxwiki-20261201-*.sql.gz")
  }

  it should "be told when it does not exist or is no folder" in temporary { root =>
    val file = write(root.resolve("file"), Array.emptyByteArray)
    Vector(root.resolve("missing"), file, file.resolve("under")).foreach { path =>
      val told = DumpError.NoFile(path.toString)
      (the[DumpError.NoFile] thrownBy DumpFolder(path).runs(Wiki)) shouldBe told
      (the[DumpError.NoFile] thrownBy DumpFolder(path).run(Wiki, December)) shouldBe told
    }
    DumpFolder(root).runs(Wiki) shouldBe empty
  }

  it should "not leave out a run that may be listed and not entered" in temporary { folder =>
    put(folder, PageName, PageFile)
    val run = place(folder, PageName).getParent
    Files.setPosixFilePermissions(run, PosixFilePermissions.fromString("r--------"))
    try
      assume(!Files.isExecutable(run), "this account enters anything")
      an[AccessDeniedException] should be thrownBy DumpFolder(folder).runs(Wiki)
      an[AccessDeniedException] should be thrownBy DumpFolder(folder).run(Wiki, December)
    finally Files.setPosixFilePermissions(run, PosixFilePermissions.fromString("rwx------")): Unit
  }

  it should "tell a site info that may not be looked at as such, and only when asked" in temporary {
    folder =>
      put(folder, PageName, PageFile)
      val closed = Files.createDirectory(folder.resolve("closed"))
      val target = Files.write(closed.resolve("info"), SiteInfo)
      Files.createSymbolicLink(place(folder, SiteInfoName), target)
      Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("---------"))
      try
        assume(!Files.isExecutable(closed), "this account enters anything")
        val run = DumpFolder(folder).run(Wiki, December)
        ids(run) shouldBe Vector(101L, 102L)
        an[AccessDeniedException] should be thrownBy run.titleCodec
      finally
        Files.setPosixFilePermissions(closed, PosixFilePermissions.fromString("rwx------")): Unit
  }

  it should "give the failure of a listing that breaks off as the IOException it is" in {
    val broken = IOException("a detail")
    val listing = Stream.generate[Path](() => throw UncheckedIOException(broken))
    (the[IOException] thrownBy FolderFiles.entries(listing)) should be theSameInstanceAs broken
  }

  it should "not take a folder that may not be read for an empty one" in temporary { folder =>
    put(folder, PageName, PageFile)
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("---------"))
    try
      assume(!Files.isReadable(folder), "this account reads anything")
      an[AccessDeniedException] should be thrownBy DumpFolder(folder).runs(Wiki)
      an[AccessDeniedException] should be thrownBy DumpFolder(folder).run(Wiki, December)
    finally
      Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwx------")): Unit
  }

  "A file of a folder" should "be named by a read of it that fails, with the reason" in temporary {
    root =>
      // A folder opens as a file does on Linux, and only its read fails, without a path.
      val folder = Files.createDirectory(root.resolve("folder"))
      Using.resource(FolderFiles.open(folder)) { in =>
        for read <- Vector(() => in.read(), () => in.read(Array.ofDim[Byte](4), 0, 4)) do
          val failed = the[FileSystemException] thrownBy read()
          failed.getFile shouldBe folder.toString
          failed.getMessage shouldBe s"$folder: ${failed.getCause.getMessage}"
      }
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
    val dumps = DatabaseDumps(http, DumpSource.Site(DatabaseDumps.Root, Some(folder)))
    ids(dumps.run(Wiki, December)) shouldBe Vector(101L, 102L)
    val asked = sent.asScala.toVector

    val kept = DumpFolder(folder).run(Wiki, December)
    kept.described shouldBe true
    kept.tables shouldBe Set("page")
    ids(kept) shouldBe Vector(101L, 102L)
    sent.asScala.toVector shouldBe asked

    published = status(entry("page", PageFile), entry("category", PageFile))
    dumps.run(Wiki, December): Unit
    Files.readAllBytes(statusFile(folder)) shouldBe published
    Using.resource(Files.list(statusFile(folder).getParent))(_.count()) shouldBe 2L
  }

  it should "not keep a status that does not read" in temporary { folder =>
    val backend: Backend[Identity] =
      BackendStub.synchronous.whenAnyRequest.thenRespond(
        ResponseStub.adjust("not JSON".getBytes(UTF_8))
      )
    val dumps = DatabaseDumps(
      Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()),
      DumpSource.Site(DatabaseDumps.Root, Some(folder))
    )
    a[DumpError.Damaged] should be thrownBy dumps.run(Wiki, December)
    folder.toFile.list() shouldBe empty
  }

  it should "give a run when its status cannot be written" in temporary { root =>
    val notAFolder = write(root.resolve("taken"), Array.emptyByteArray)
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
    val dumps = DatabaseDumps(http, DumpSource.Site(DatabaseDumps.Root, Some(notAFolder)))
    dumps.run(Wiki, December).tables shouldBe Set("page")
    dumps.latest(Wiki, Set(PageTable)).map(_.date) shouldBe Some(December)
  }
