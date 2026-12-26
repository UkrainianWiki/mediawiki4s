package ua.org.wikimedia.mediawiki4s.dumps

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, TitleText}

class DumpRunSpec extends AnyFlatSpec with Matchers:

  private object PageTable extends DumpTable("page", "pagetable")
  private object CategoryLinksTable extends DumpTable("categorylinks", "categorylinkstable")
  private object ChangeTagTable extends DumpTable("change_tag", "changetagstable")

  private val Both: Set[DumpTable] = Set(PageTable, CategoryLinksTable)

  private val December = LocalDate.of(2026, 12, 1)
  private val November = LocalDate.of(2026, 11, 1)

  private val Listing = "https://dumps.wikimedia.org/xxwiki/"
  private val Sum = "ab01" * 10

  private val DecemberStatus = s"${Listing}20261201/dumpstatus.json"
  private val NovemberStatus = s"${Listing}20261101/dumpstatus.json"

  private def listing(folders: String*): String =
    folders
      .map(folder => s"""<a href="$folder/">$folder/</a>""")
      .mkString("<html><body><pre><a href=\"../\">../</a>\n", "\n", "\n</pre></body></html>")

  private val TwoRuns = listing("20261101", "20261201", "latest")

  private def done(date: String, table: String): String =
    s"""{"status": "done", "updated": "2026-12-02 00:00:00", "files":
       |{"xxwiki-$date-$table.sql.gz": {"size": 101, "url": "/elsewhere", "sha1": "$Sum"}}}""".stripMargin

  private def status(jobs: (String, String)*): String =
    jobs
      .map { case (name, job) => s""""$name": $job""" }
      .mkString("""{"version": "0.8", "jobs": {""", ",", "}}")

  private def complete(date: String): String =
    status(
      "pagetable" -> done(date, "page"),
      "categorylinkstable" -> done(date, "categorylinks")
    )

  private final class Server(
      pages: Map[String, String],
      refused: Set[String],
      files: Map[String, Array[Byte]]
  ):
    def this(pages: Map[String, String], refused: Set[String]) =
      this(pages, refused, Map.empty[String, Array[Byte]])
    def this(pages: Map[String, String]) = this(pages, Set.empty[String])
    val sent = ConcurrentLinkedQueue[String]()
    private val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        val address = request.uri.toString
        sent.add(address)
        pages.get(address) match
          case _ if refused(address) =>
            ResponseStub.adjust(Array.emptyByteArray, StatusCode.Forbidden)
          case Some(text) => ResponseStub.adjust(text.getBytes(UTF_8))
          case None       =>
            files
              .get(address)
              .fold(
                ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound)
              )(ResponseStub.adjust(_))
      }
    val dumps = DatabaseDumps(
      Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ()),
      DumpSource.Site(DatabaseDumps.Root, None)
    )
    def requests: Vector[String] = sent.asScala.toVector

  private def server(december: String, november: String = complete("20261101")): Server =
    Server(Map(Listing -> TwoRuns, DecemberStatus -> december, NovemberStatus -> november))

  "DatabaseDumps.runs" should "give the listing's dated folders, the newest first" in {
    val site = Server(Map(Listing -> listing("20261101", "20261399", "20261201", "latest")))
    site.dumps.runs("xx.wikipedia") shouldBe Vector(December, November)
    site.requests shouldBe Vector(Listing)
  }

  it should "give none for a wiki without dumps" in {
    Server(Map.empty).dumps.runs("xx.wikipedia") shouldBe empty
  }

  it should "tell a listing that is too long, not drop its newest runs" in {
    val site = Server(Map(Listing -> (" " * (4 * 1024 * 1024) + TwoRuns)))
    a[DumpError.Damaged] should be thrownBy site.dumps.runs("xx.wikipedia")
  }

  it should "read a listing of several MiB" in {
    val site = Server(Map(Listing -> (" " * (2 * 1024 * 1024) + TwoRuns)))
    site.dumps.runs("xx.wikipedia") shouldBe Vector(December, November)
  }

  it should "tell a refused listing as such" in {
    val site = Server(Map(Listing -> TwoRuns), Set(Listing))
    the[DumpError.Http] thrownBy site.dumps.runs("xx.wikipedia") shouldBe
      DumpError.Http(403, Listing)
    the[DumpError.Http] thrownBy site.dumps.latest("xx.wikipedia", Both) shouldBe
      DumpError.Http(403, Listing)
  }

  "DatabaseDumps.run" should "list the finished tables by the names of their files" in {
    val site = server(
      status(
        "changetagstable" -> done("20261201", "change_tag"),
        "pagetable" -> """{"status": "waiting"}""",
        "redirecttable" ->
          """{"status": "in-progress", "files": {"xxwiki-20261201-redirect.sql.gz": {}}}""",
        "abstractsdump" ->
          """{"status": "done", "files": {"xxwiki-20261201-abstract.xml.gz": {}}}"""
      )
    )
    val run = site.dumps.run("xx.wikipedia", December)
    run.wiki shouldBe "xx.wikipedia"
    run.date shouldBe December
    run.tables shouldBe Set("change_tag")
    val file = s"${Listing}20261201/xxwiki-20261201-change_tag.sql.gz"
    the[DumpError.NoFile] thrownBy run.raw("change_tag")(_ => ()) shouldBe DumpError.NoFile(file)
    the[DumpError.NoTable] thrownBy run.raw("page")(_ => ()) shouldBe
      DumpError.NoTable("page", "xxwiki 20261201")
    site.requests shouldBe Vector(DecemberStatus, file)
  }

  it should "tell a run without a status file" in {
    a[DumpError.NoFile] should be thrownBy
      Server(Map.empty).dumps.run("xx.wikipedia", December)
  }

  it should "tell a status that does not read as damaged" in {
    val texts = Vector(
      "<html>",
      "[]",
      """{"version": "0.8"}""",
      """{"jobs": []}""",
      """{"jobs": {"pagetable": 1}}""",
      """{"jobs": {"pagetable": {"files": {}}}}""",
      """{"jobs": {"pagetable": {"status": "done", "files": []}}}""",
      status(
        "pagetable" ->
          s"""{"status": "done", "files": {"xxwiki-20261201-page.sql.gz": {"sha1": "$Sum"}}}"""
      ),
      status(
        "pagetable" ->
          """{"status": "done", "files": {"xxwiki-20261201-page.sql.gz": {"size": 101}}}"""
      ),
      status(
        "pagetable" ->
          s"""{"status": "done",
            |"files": {"xxwiki-20261201-page.sql.gz": {"size": 1.5, "sha1": "$Sum"}}}""".stripMargin
      )
    )
    texts.foreach { text =>
      withClue(text) {
        a[DumpError.Damaged] should be thrownBy
          server(text).dumps.run("xx.wikipedia", December)
      }
    }
  }

  it should "refuse a size that is negative or does not fit a Long, naming the file" in {
    Vector("-1", "1e30", "9223372036854775808").foreach { size =>
      withClue(size) {
        val entry = s"""{"size": $size, "sha1": "$Sum"}"""
        val text = status(
          "pagetable" ->
            s"""{"status": "done", "files": {"xxwiki-20261201-page.sql.gz": $entry}}"""
        )
        val error = the[DumpError.Damaged] thrownBy server(text).dumps.run("xx.wikipedia", December)
        error.getMessage should include("xxwiki-20261201-page.sql.gz")
      }
    }
  }

  it should "refuse a SHA-1 that is not 40 hexadecimal digits, naming the file" in {
    Vector("", "ab01", "g" * 40, "a" * 41, "../" * 13 + "a").foreach { sha1 =>
      withClue(sha1) {
        val text = status(
          "pagetable" ->
            s"""{"status": "done", "files":
               |{"xxwiki-20261201-page.sql.gz": {"size": 101, "sha1": "$sha1"}}}""".stripMargin
        )
        val error = the[DumpError.Damaged] thrownBy server(text).dumps.run("xx.wikipedia", December)
        error.getMessage should include("xxwiki-20261201-page.sql.gz")
      }
    }
  }

  it should "name the file without a size" in {
    val text = status(
      "pagetable" -> """{"status": "done", "files": {"xxwiki-20261201-page.sql.gz": {}}}"""
    )
    val error = the[DumpError.Damaged] thrownBy server(text).dumps.run("xx.wikipedia", December)
    error.getMessage should include("xxwiki-20261201-page.sql.gz")
  }

  private val SiteInfoName = "xxwiki-20261201-siteinfo-namespaces.json.gz"
  private val SiteInfoAddress = s"${Listing}20261201/$SiteInfoName"

  private val SiteInfoDone =
    s"""{"status": "done", "files": {"$SiteInfoName": {"size": 1, "sha1": "$Sum"}}}"""

  "A run of the site" should "read its own site info as it streams, once and only when asked" in {
    val site = Server(
      Map(
        DecemberStatus -> status(
          "pagetable" -> done("20261201", "page"),
          "namespaces" -> SiteInfoDone
        )
      ),
      Set.empty[String],
      Map(SiteInfoAddress -> DumpTesting.SiteInfo)
    )
    val run = site.dumps.run("xx.wikipedia", December)
    site.requests shouldBe Vector(DecemberStatus)
    run.titleCodec.title(Namespace(100), TitleText("Приклад")) shouldBe
      Some(PageTitle("Портал:Приклад"))
    run.titleCodec.title(Namespace.File, TitleText("Приклад.jpg")) shouldBe
      Some(PageTitle("Файл:Приклад.jpg"))
    site.requests shouldBe Vector(DecemberStatus, SiteInfoAddress)
  }

  it should "tell its site info missing, when asked, while the namespaces job is not done" in {
    val site = server(
      status("pagetable" -> done("20261201", "page"), "namespaces" -> """{"status": "waiting"}""")
    )
    val run = site.dumps.run("xx.wikipedia", December)
    run.tables shouldBe Set("page")
    (the[DumpError.NoFile] thrownBy run.titleCodec) shouldBe DumpError.NoFile(SiteInfoName)
    site.requests shouldBe Vector(DecemberStatus)
  }

  it should "tell a site info that does not read as damaged, naming it" in {
    val site = Server(
      Map(DecemberStatus -> status("namespaces" -> SiteInfoDone)),
      Set.empty[String],
      Map(SiteInfoAddress -> "not gzip".getBytes(UTF_8))
    )
    val run = site.dumps.run("xx.wikipedia", December)
    (the[DumpError.Damaged] thrownBy run.titleCodec).getMessage should include(SiteInfoName)
  }

  "DatabaseDumps.latest" should "give the newest run that has the tables" in {
    val site = server(complete("20261201"))
    site.dumps.latest("xx.wikipedia", Both).map(_.date) shouldBe Some(December)
    site.requests shouldBe Vector(Listing, DecemberStatus)
  }

  it should "not wait for the namespaces job" in {
    val waiting = status(
      "pagetable" -> done("20261201", "page"),
      "categorylinkstable" -> done("20261201", "categorylinks"),
      "namespaces" -> """{"status": "waiting"}"""
    )
    server(waiting).dumps.latest("xx.wikipedia", Both).map(_.date) shouldBe Some(December)
  }

  it should "pass over a run that still has a wanted table to finish" in {
    val unfinished = Vector(
      """{"status": "waiting"}""",
      """{"status": "in-progress", "files": {"xxwiki-20261201-categorylinks.sql.gz": {}}}""",
      """{"status": "failed"}""",
      """{"status": "done"}""",
      """{"status": "done", "files": {}}"""
    )
    unfinished.foreach { job =>
      withClue(job) {
        val site = server(
          status("pagetable" -> done("20261201", "page"), "categorylinkstable" -> job)
        )
        site.dumps.latest("xx.wikipedia", Both).map(_.date) shouldBe Some(November)
        site.requests shouldBe Vector(Listing, DecemberStatus, NovemberStatus)
      }
    }
  }

  it should "not give an older run for a table the newer one does not list" in {
    val site = server(status("pagetable" -> """{"status": "waiting"}"""))
    the[DumpError.NoTable] thrownBy site.dumps.latest("xx.wikipedia", Both) shouldBe
      DumpError.NoTable("categorylinks", "xxwiki 20261201")
    site.requests shouldBe Vector(Listing, DecemberStatus)
  }

  it should "find a table by its job's name, which is not the table's" in {
    val site = server(status("changetagstable" -> done("20261201", "change_tag")))
    site.dumps.latest("xx.wikipedia", Set(ChangeTagTable)).map(_.date) shouldBe Some(December)
  }

  it should "pass over a folder without a status yet" in {
    val site = Server(Map(Listing -> TwoRuns, NovemberStatus -> complete("20261101")))
    site.dumps.latest("xx.wikipedia", Both).map(_.date) shouldBe Some(November)
    site.requests shouldBe Vector(Listing, DecemberStatus, NovemberStatus)
  }

  it should "not pass over a run whose status is refused" in {
    val site = Server(
      Map(Listing -> TwoRuns, NovemberStatus -> complete("20261101")),
      Set(DecemberStatus)
    )
    the[DumpError.Http] thrownBy site.dumps.latest("xx.wikipedia", Both) shouldBe
      DumpError.Http(403, DecemberStatus)
    site.requests shouldBe Vector(Listing, DecemberStatus)
  }

  it should "give the newest run with a status when no table is wanted" in {
    val site = Server(Map(Listing -> TwoRuns, NovemberStatus -> status()))
    site.dumps.latest("xx.wikipedia", Set.empty[DumpTable]).map(_.date) shouldBe Some(November)
  }

  it should "give none for a wiki with no run, or none finished" in {
    Server(Map.empty).dumps.latest("xx.wikipedia", Both) shouldBe None
    val waiting = status(
      "pagetable" -> """{"status": "waiting"}""",
      "categorylinkstable" -> """{"status": "waiting"}"""
    )
    server(waiting, waiting).dumps.latest("xx.wikipedia", Both) shouldBe None
  }

  it should "fail on a status that is not JSON" in {
    a[DumpError.Damaged] should be thrownBy
      server("not JSON").dumps.latest("xx.wikipedia", Both)
  }

  "DatabaseDumps.database" should "name a wiki's database as the dumps do" in {
    DatabaseDumps.database("uk.wikipedia") shouldBe "ukwiki"
    DatabaseDumps.database("uk.wikisource") shouldBe "ukwikisource"
    DatabaseDumps.database("zh-min-nan.wikipedia") shouldBe "zh_min_nanwiki"
    DatabaseDumps.database("commons.wikimedia") shouldBe "commonswiki"
    DatabaseDumps.database("www.wikidata") shouldBe "wikidatawiki"
  }

  it should "name a chapter's wiki by its project, and a wiki of all of Wikimedia as a wiki" in {
    for chapter <- Vector("ua", "pl", "be", "nyc", "punjabi") do
      DatabaseDumps.database(s"$chapter.wikimedia") shouldBe s"${chapter}wikimedia"
    DatabaseDumps.database("pa-us.wikimedia") shouldBe "pa_uswikimedia"
    DatabaseDumps.database("ee.wikimedia") shouldBe "etwikimedia"
    DatabaseDumps.database("ee.wikipedia") shouldBe "eewiki"
    val shared = Vector(
      "advisory",
      "commons",
      "donate",
      "foundation",
      "incubator",
      "login",
      "meta",
      "outreach",
      "quality",
      "species",
      "strategy",
      "usability",
      "vote",
      "wikimania",
      "wikimania2012"
    )
    for name <- shared do DatabaseDumps.database(s"$name.wikimedia") shouldBe s"${name}wiki"
  }

  it should "name a renamed language's database by its old code" in {
    DatabaseDumps.database("be-tarask.wikipedia") shouldBe "be_x_oldwiki"
    DatabaseDumps.database("be-tarask.wikisource") shouldBe "be_x_oldwikisource"
    DatabaseDumps.database("be.wikipedia") shouldBe "bewiki"
  }
