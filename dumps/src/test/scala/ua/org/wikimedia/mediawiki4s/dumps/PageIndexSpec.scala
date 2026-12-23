package ua.org.wikimedia.mediawiki4s.dumps

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate
import java.util.zip.GZIPOutputStream

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.StatusCode
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.UserAgent
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.Namespace
import scala.compiletime.testing.typeCheckErrors

class PageIndexSpec extends AnyFlatSpec with Matchers:

  private val Main = Namespace.Main
  private val Project = Namespace.Project

  private def page(id: Long, namespace: Namespace, title: String, redirect: Boolean) =
    PageRow(PageId(id), namespace, title, redirect)

  private def redirect(from: Long, namespace: Namespace, title: String) =
    RedirectRow(PageId(from), namespace, title, None, None)

  private val article = page(1, Main, "Стаття", false)
  private val first = page(2, Main, "Перше_ім'я", true)
  private val second = page(3, Main, "Друге_ім'я", true)
  private val loopA = page(4, Main, "Петля_А", true)
  private val loopB = page(5, Main, "Петля_Б", true)
  private val outward = page(6, Main, "Назовні", true)
  private val broken = page(7, Main, "Без_цілі", true)
  private val dangling = page(8, Main, "До_нікуди", true)
  private val project = page(9, Project, "Правила", false)
  private val toProject = page(10, Main, "Правила", true)

  private val index =
    val builder = PageIndex.builder()
    Seq(article, first, second, loopA, loopB, outward, broken, dangling, project, toProject)
      .foreach(builder.addPage)
    Seq(
      redirect(2, Main, "Друге_ім'я"),
      redirect(3, Main, "Стаття"),
      redirect(4, Main, "Петля_Б"),
      redirect(5, Main, "Петля_А"),
      RedirectRow(PageId(6), Main, "Elsewhere", Some("en"), None),
      redirect(8, Main, "Немає_такої"),
      redirect(10, Project, "Правила"),
      redirect(99, Main, "Стаття")
    ).foreach(builder.addRedirect)
    builder.result()

  "PageIndex" should "find a page by its namespace and title, and by its id" in {
    index.page(Main, "Стаття") shouldBe Some(article)
    index.page(Project, "Правила") shouldBe Some(project)
    index.page(Main, "Правила") shouldBe Some(toProject)
    index.page(PageId(3)) shouldBe Some(second)
    index.page(Main, "Немає_такої") shouldBe None
    index.page(PageId(99)) shouldBe None
    index.target(PageId(3)) shouldBe Some(redirect(3, Main, "Стаття"))
    index.size shouldBe 10
  }

  it should "follow a chain of redirects to the page at its end" in {
    index.path(Main, "Перше_ім'я") shouldBe Vector(first, second, article)
    index.resolve(Main, "Перше_ім'я") shouldBe Some(article)
    index.resolve(Main, "Стаття") shouldBe Some(article)
    index.resolve(Main, "Правила") shouldBe Some(project)
  }

  it should "end a path at a loop, an interwiki target, a redirect without its row and a missing target" in {
    index.path(Main, "Петля_А") shouldBe Vector(loopA, loopB)
    index.path(Main, "Назовні") shouldBe Vector(outward)
    index.path(Main, "Без_цілі") shouldBe Vector(broken)
    index.path(Main, "До_нікуди") shouldBe Vector(dangling)
    Seq("Петля_А", "Назовні", "Без_цілі", "До_нікуди").map(index.resolve(Main, _)) shouldBe
      Seq(None, None, None, None)
    index.path(Main, "Немає_такої") shouldBe Vector.empty
    index.resolve(Main, "Немає_такої") shouldBe None
  }

  it should "end a path at a redirect into the Special namespace, and take a namespace only" in {
    val builder = PageIndex.builder()
    val toSpecial = page(11, Main, "До_спеціальної", true)
    builder.addPage(toSpecial)
    builder.addRedirect(redirect(11, Namespace.Special, "Пошук"))
    val special = builder.result()
    special.path(Main, "До_спеціальної") shouldBe Vector(toSpecial)
    special.resolve(Main, "До_спеціальної") shouldBe None
    special.page(Namespace.Main, "До_спеціальної") shouldBe Some(toSpecial)
    typeCheckErrors("special.page(0, \"До_спеціальної\")") should not be empty
  }

  it should "read both tables of one run" in {
    val pages =
      "INSERT INTO `page` VALUES (1,0,'Стаття',0,0,0.5,'20261130120000',NULL,101,20,'wikitext',NULL)," +
        "(2,0,'Інше_ім\\'я',1,0,0.5,'20261130120000',NULL,102,20,'wikitext',NULL);\n"
    val redirects = "INSERT INTO `redirect` VALUES (2,0,'Стаття','','');\n"
    val files = Map(
      "https://dumps.wikimedia.org/xxwiki/20261201/xxwiki-20261201-page.sql.gz" -> gzip(pages),
      "https://dumps.wikimedia.org/xxwiki/20261201/xxwiki-20261201-redirect.sql.gz" ->
        gzip(redirects)
    )
    val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
      .thenRespondF { (request: GenericRequest[?, ?]) =>
        val address = request.uri.toString
        ResponseStub.adjust(files.getOrElse(address, fail(s"unexpected: $address")))
      }
    val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
    val read = PageIndex.read(DatabaseDumps(http), "xx.wikipedia", LocalDate.of(2026, 12, 1))
    read.size shouldBe 2
    read.path(Main, "Інше_ім'я").map(_.id) shouldBe Vector(PageId(2), PageId(1))
  }

  it should "take the newest run in which both tables are done" in {
    def feed(day: String) =
      s"""<rss><channel><link>http://download.wikimedia.org/xxwiki/$day</link></channel></rss>"""
    def latest(page: Option[String], redirect: Option[String]) =
      val feeds = Map(
        "https://dumps.wikimedia.org/xxwiki/latest/xxwiki-latest-page.sql.gz-rss.xml" -> page,
        "https://dumps.wikimedia.org/xxwiki/latest/xxwiki-latest-redirect.sql.gz-rss.xml" ->
          redirect
      )
      val backend: Backend[Identity] = BackendStub.synchronous.whenAnyRequest
        .thenRespondF { (request: GenericRequest[?, ?]) =>
          feeds.get(request.uri.toString) match
            case Some(Some(day)) => ResponseStub.adjust(feed(day).getBytes(UTF_8))
            case Some(None)      => ResponseStub.adjust(Array.emptyByteArray, StatusCode.NotFound)
            case None            => fail(s"unexpected: ${request.uri}")
        }
      val http = Http(backend, UserAgent("Example/1.0 (https://example.org)"), _ => ())
      PageIndex.latestRun(DatabaseDumps(http), "xx.wikipedia")
    latest(Some("20261201"), Some("20261220")) shouldBe Some(LocalDate.of(2026, 12, 1))
    latest(Some("20261220"), Some("20261201")) shouldBe Some(LocalDate.of(2026, 12, 1))
    latest(Some("20261220"), None) shouldBe None
  }

  private def gzip(text: String): Array[Byte] =
    val bytes = ByteArrayOutputStream()
    val out = GZIPOutputStream(bytes)
    out.write(text.getBytes(UTF_8))
    out.close()
    bytes.toByteArray
