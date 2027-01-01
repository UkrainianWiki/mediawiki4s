package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.attribute.{FileTime, PosixFilePermissions}
import java.nio.file.{AccessDeniedException, Files, Path}
import java.time.LocalDate

import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.BackendStub
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.dumps.DumpTesting.{SiteInfo, sha1, temporary}
import ua.org.wikimedia.mediawiki4s.dumps.tables.{CategoryTable, PageTable}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}

class DumpSourceSpec extends AnyFlatSpec with Matchers:

  private val Wiki = "xx.wikipedia"
  private val December = LocalDate.of(2026, 12, 1)
  private val November = LocalDate.of(2026, 11, 1)
  private val Newer = "20261201"
  private val Older = "20261101"

  private val Variable = "MEDIAWIKI4S_DUMPS"

  "DumpSource.fromEnv" should "take the folder the variable names, before the mounted one" in
    temporary { root =>
      val named = Files.createDirectory(root.resolve("named"))
      val mounted = Files.createDirectory(root.resolve("mounted"))
      val env = Map(Variable -> named.toString)
      DumpSource.fromEnv(env, mounted) shouldBe DumpSource.Folder(named, false)
      DumpSource.fromEnv(env) shouldBe DumpSource.Folder(named, false)
    }

  it should "refuse a variable that names no folder, naming both" in temporary { root =>
    val mounted = Files.createDirectory(root.resolve("mounted"))
    val file = Files.write(root.resolve("file"), Array.emptyByteArray)
    Vector(root.resolve("missing"), file).foreach { path =>
      val error = the[IllegalArgumentException] thrownBy
        DumpSource.fromEnv(Map(Variable -> path.toString), mounted)
      error.getMessage should include(Variable)
      error.getMessage should include(path.toString)
    }
  }

  it should "take the mounted folder when no variable is set, or an empty one" in temporary {
    mounted =>
      Vector(Map.empty[String, String], Map(Variable -> "")).foreach { env =>
        DumpSource.fromEnv(env, mounted) shouldBe DumpSource.Folder(mounted, false)
      }
  }

  it should "take the site when nothing is mounted" in temporary { root =>
    val env = Map("XDG_CACHE_HOME" -> root.resolve("cache").toString)
    val file = Files.write(root.resolve("file"), Array.emptyByteArray)
    Vector(root.resolve("missing"), file).foreach { mounted =>
      DumpSource.fromEnv(env, mounted) shouldBe DumpSource.Site(
        DatabaseDumps.Root,
        Some(root.resolve("cache").resolve("mediawiki4s").resolve("dumps"))
      )
    }
    Files.exists(root.resolve("cache")) shouldBe false
  }

  it should "take the site when the variable says so, though the dumps are mounted" in temporary {
    mounted =>
      val env = Map(Variable -> "site", "XDG_CACHE_HOME" -> mounted.resolve("cache").toString)
      DumpSource.fromEnv(env, mounted) shouldBe DumpSource.site(env)
  }

  it should "take only the bare word for the site, so that a folder may have that name" in
    temporary { root =>
      val named = Files.createDirectory(root.resolve("site"))
      val env = Map(Variable -> named.toString)
      DumpSource.fromEnv(env, root) shouldBe DumpSource.Folder(named, false)
      // A folder or an error, by what the folder the tests run in holds.
      Vector("./site", "Site", "site/").map(other => Map(Variable -> other)).foreach { env =>
        Try(DumpSource.fromEnv(env, root)).toOption should not contain DumpSource.site(env)
      }
    }

  it should "read the process's environment when none is given" in {
    def chosen(source: => DumpSource): Either[String, DumpSource] =
      Try(source).toEither.left.map(_.getMessage)
    chosen(DumpSource.fromEnv()) shouldBe chosen(DumpSource.fromEnv(sys.env))
  }

  "DumpSource.defaultFolder" should "be under XDG_CACHE_HOME, else under ~/.cache" in {
    DumpSource.defaultFolder(Map("XDG_CACHE_HOME" -> "cache")) shouldBe
      Path.of("cache", "mediawiki4s", "dumps")
    val home = Path.of(sys.props("user.home"), ".cache", "mediawiki4s", "dumps")
    DumpSource.defaultFolder(Map.empty) shouldBe home
    DumpSource.defaultFolder(Map("XDG_CACHE_HOME" -> "")) shouldBe home
  }

  "A source" should "tell in a line what it is" in {
    DumpSource.site(Map.empty).line shouldBe "the dumps' site"
    DumpSource.Site(uri"https://example.org/mirror", None).line shouldBe
      "the dumps' site at https://example.org/mirror"
    DumpSource.folder(DumpSource.Mounted).line shouldBe "the dumps in /public/dumps/public"
  }

  "A site" should "keep nothing when it streams" in {
    DumpSource.site(Map.empty).streaming shouldBe DumpSource.Site(DatabaseDumps.Root, None)
  }

  /** Fails on any request. */
  private val offline: Http =
    val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF((request: GenericRequest[?, ?]) => fail(s"a request: ${request.uri}"))
    Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())

  private def dumps(root: Path): DatabaseDumps = DatabaseDumps(offline, DumpSource.folder(root))

  private val PageFile: Array[Byte] =
    val rows = "(101,0,'Alpha',0,0,0.5,'20261101000000',NULL,7001,11,NULL,NULL)"
    Using.resource(DumpSite.done("page", rows).body.get.apply())(_.readAllBytes())

  private def runFolder(root: Path, stamp: String): Path = root.resolve("xxwiki").resolve(stamp)

  private def put(root: Path, stamp: String, name: String, bytes: Array[Byte]): Unit =
    val folder = Files.createDirectories(runFolder(root, stamp))
    Files.write(folder.resolve(name), bytes): Unit

  private def putTable(root: Path, stamp: String, table: String): Unit =
    put(root, stamp, s"xxwiki-$stamp-$table.sql.gz", PageFile)

  private def describe(root: Path, stamp: String, jobs: String*): Unit =
    val text = jobs.mkString("""{"version": "0.8", "jobs": {""", ",", "}}")
    put(root, stamp, "dumpstatus.json", text.getBytes(UTF_8))

  private def done(job: String, file: String, bytes: Array[Byte]): String =
    s""""$job": {"status": "done", "files":
       | {"$file": {"size": ${bytes.length}, "sha1": "${sha1(bytes)}"}}}""".stripMargin

  private def finished(stamp: String, table: String): String =
    done(s"${table}table", s"xxwiki-$stamp-$table.sql.gz", PageFile)

  private def waiting(table: String): String = s""""${table}table": {"status": "waiting"}"""

  /** A finished run with the `page` table. */
  private def putRun(root: Path, stamp: String): Unit =
    putTable(root, stamp, "page")
    describe(root, stamp, finished(stamp, "page"))

  private val Pages: Set[DumpTable] = Set(PageTable)

  private def latest(root: Path): Option[LocalDate] = dumps(root).latest(Wiki, Pages).map(_.date)

  /** Every file and folder under `root`, with the time of its last change. */
  private def listing(root: Path): Vector[(Path, FileTime)] =
    Using.resource(Files.walk(root)) {
      _.iterator.asScala.map(path => path -> Files.getLastModifiedTime(path)).toVector
    }

  "The dumps in a folder" should "list its runs, the newest first, without latest" in temporary {
    root =>
      Vector(Older, Newer).foreach(putRun(root, _))
      dumps(root).runs(Wiki) shouldBe Vector(December, November)
      val link = root.resolve("xxwiki").resolve("latest")
      Files.createSymbolicLink(link, runFolder(root, Newer))
      dumps(root).runs(Wiki) shouldBe Vector(December, November)
      latest(root) shouldBe Some(December)
      Files.delete(link)
      putTable(root, "latest", "page")
      dumps(root).runs(Wiki) shouldBe Vector(December, November)
      latest(root) shouldBe Some(December)
      dumps(root).runs("xx.wikisource") shouldBe empty
      dumps(root).latest("xx.wikisource", Pages) shouldBe None
  }

  they should "be read where they lie, with nothing written" in temporary { root =>
    val name = s"xxwiki-$Newer-siteinfo-namespaces.json.gz"
    putTable(root, Newer, "page")
    put(root, Newer, name, SiteInfo)
    describe(root, Newer, finished(Newer, "page"), done("namespaces", name, SiteInfo))
    val before = listing(root)
    Vector(dumps(root).latest(Wiki, Pages).get, dumps(root).run(Wiki, December)).foreach { run =>
      run.described shouldBe true
      run.store shouldBe None
      run.raw("page")(_ => ()) shouldBe 1L
      run.titleCodec.title(Namespace(100), TitleText("Приклад")) shouldBe
        Some(PageTitle("Портал:Приклад"))
    }
    listing(root) shouldBe before
  }

  they should "be compared by SHA-1 only when the source verifies" in temporary { root =>
    putRun(root, Newer)
    val altered = PageFile.updated(4, (PageFile(4) + 1).toByte)
    put(root, Newer, s"xxwiki-$Newer-page.sql.gz", altered)
    dumps(root).latest(Wiki, Pages).get.raw("page")(_ => ()) shouldBe 1L
    val verified = DatabaseDumps(offline, DumpSource.Folder(root, true))
    Vector(verified.latest(Wiki, Pages).get, verified.run(Wiki, December)).foreach { run =>
      a[DumpError.Mismatch] should be thrownBy run.raw("page")(_ => ())
    }
  }

  they should "be told missing with their folder, not taken for none" in temporary { root =>
    def told(dumps: DatabaseDumps, folder: Path): Unit =
      val missing = DumpError.NoFile(folder.toString)
      (the[DumpError.NoFile] thrownBy dumps.runs(Wiki)) shouldBe missing
      (the[DumpError.NoFile] thrownBy dumps.latest(Wiki, Pages)) shouldBe missing
      (the[DumpError.NoFile] thrownBy dumps.run(Wiki, December)) shouldBe missing: Unit
    val never = root.resolve("never")
    told(dumps(never), never)
    (the[DumpError.NoFile] thrownBy dumps(never).runs(Wiki)) should have message
      s"no such dump file or folder: $never"

    val mounted = Files.createDirectory(root.resolve("mounted"))
    putRun(mounted, Newer)
    val opened = dumps(mounted)
    opened.latest(Wiki, Pages).map(_.date) shouldBe Some(December)
    Files.move(mounted, root.resolve("elsewhere"))
    told(opened, mounted)
  }

  they should "be told missing also when the folder goes while its runs are looked at" in temporary {
    root =>
      val mounted = Files.createDirectory(root.resolve("mounted"))
      putRun(mounted, Newer)
      val folder = DumpFolder(mounted)
      val status = folder.status(Wiki, December).get
      Files.move(mounted, root.resolve("elsewhere"))
      val missing = DumpError.NoFile(mounted.toString)
      (the[DumpError.NoFile] thrownBy folder.status(Wiki, December)) shouldBe missing
      (the[DumpError.NoFile] thrownBy folder.opened(Wiki, December, status)) shouldBe missing
  }

  "The latest run in a folder" should "be one that has finished the tables" in temporary { root =>
    putRun(root, Older)
    putTable(root, Newer, "page")
    describe(root, Newer, waiting("page"))
    latest(root) shouldBe Some(November)
    describe(root, Newer, finished(Newer, "page"), waiting("category"))
    latest(root) shouldBe Some(December)
    describe(root, Older, waiting("page"))
    describe(root, Newer, waiting("page"))
    latest(root) shouldBe None
  }

  it should "have a status, which a run asked for by its date need not" in temporary { root =>
    putRun(root, Older)
    putTable(root, Newer, "page")
    latest(root) shouldBe Some(November)
    dumps(root).latest(Wiki, Set.empty[DumpTable]).map(_.date) shouldBe Some(November)
    val run = dumps(root).run(Wiki, December)
    run.described shouldBe false
    run.raw("page")(_ => ()) shouldBe 1L
  }

  it should "not be an older one for a table the newest does not list" in temporary { root =>
    putRun(root, Older)
    // Just begun: a status, and no table's file yet.
    describe(root, Newer, waiting("category"))
    val missing = DumpError.NoTable("page", s"xxwiki $Newer in $root")
    (the[DumpError.NoTable] thrownBy latest(root)) shouldBe missing
    putTable(root, Newer, "category")
    (the[DumpError.NoTable] thrownBy latest(root)) shouldBe missing
    (the[DumpError.NoTable] thrownBy
      dumps(root).run(Wiki, December).raw("page")(_ => ())) shouldBe missing
  }

  it should "be the newest with a status when no table is wanted" in temporary { root =>
    putRun(root, Older)
    describe(root, Newer)
    val run = dumps(root).latest(Wiki, Set.empty[DumpTable]).get
    run.date shouldBe December
    run.tables shouldBe empty
  }

  it should "tell a finished table without its file when it is read, naming the folder" in
    temporary { root =>
      putRun(root, Older)
      val both = Vector("page", "category").map(finished(Newer, _))
      describe(root, Newer, both*)
      putTable(root, Newer, "page")
      val wanted: Set[DumpTable] = Set(PageTable, CategoryTable)
      val run = dumps(root).latest(Wiki, wanted).get
      run.date shouldBe December
      (the[DumpError.NoFile] thrownBy run.raw("category")(_ => ())) shouldBe
        DumpError.NoFile(s"${runFolder(root, Newer)}/xxwiki-$Newer-category.sql.gz")
    }

  it should "pass over a run that is gone or is no folder" in temporary { root =>
    putRun(root, Older)
    // What is left of a removed run: a link to nothing.
    Files.createSymbolicLink(runFolder(root, Newer), root.resolve("missing"))
    latest(root) shouldBe Some(November)
    Files.write(runFolder(root, "20261202"), Array.emptyByteArray)
    latest(root) shouldBe Some(November)
    dumps(root).runs(Wiki) shouldBe Vector(November)
  }

  it should "pass over a run that is removed while it is looked at" in temporary { root =>
    Vector(Older, Newer).foreach(putRun(root, _))
    val folder = DumpFolder(root)
    folder.dated(Wiki) shouldBe Vector(December, November)
    val status = folder.status(Wiki, December).get
    Using.resource(Files.list(runFolder(root, Newer)))(_.forEach(Files.delete(_)))
    Files.delete(runFolder(root, Newer))
    folder.status(Wiki, December) shouldBe None
    // Removed after its status was read: the run is given, and its tables are told missing.
    a[DumpError.NoFile] should be thrownBy
      folder.opened(Wiki, December, status).raw("page")(_ => ())
  }

  it should "not be an older one when a newer may not be read" in temporary { root =>
    Vector(Older, Newer).foreach(putRun(root, _))
    val newest = runFolder(root, Newer)
    val closed = Vector(newest.resolve("dumpstatus.json") -> "rw-------", newest -> "rwx------")
    closed.foreach { (path, open) =>
      Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("---------"))
      try
        assume(!Files.isReadable(path), "this account reads anything")
        val refused = the[AccessDeniedException] thrownBy latest(root)
        refused.getMessage should include(newest.toString)
      finally Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(open)): Unit
    }
  }

  it should "fail on a status that does not read, naming the file" in temporary { root =>
    putRun(root, Older)
    put(root, Newer, "dumpstatus.json", "not JSON".getBytes(UTF_8))
    val error = the[DumpError.Damaged] thrownBy latest(root)
    error.getMessage should include(runFolder(root, Newer).resolve("dumpstatus.json").toString)
  }

  "A run in a folder" should "be told missing by the folder's name" in temporary { root =>
    (the[DumpError.NoFile] thrownBy dumps(root).run(Wiki, December)).getMessage should
      include(runFolder(root, Newer).toString)
  }
