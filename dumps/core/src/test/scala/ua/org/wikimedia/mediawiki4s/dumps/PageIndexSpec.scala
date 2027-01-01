package ua.org.wikimedia.mediawiki4s.dumps

import java.time.LocalDate

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{
  Namespace,
  NamespaceInfo,
  PageTitle,
  SiteInfo,
  TitleCodec,
  TitleText
}

class PageIndexSpec extends AnyFlatSpec with Matchers:

  private val Main = Namespace.Main
  private val Project = Namespace.Project

  private def page(id: Long, namespace: Namespace, title: String, redirect: Boolean) =
    PageRow(PageId(id), namespace, TitleText(title), redirect)

  private def redirect(from: Long, namespace: Namespace, title: String) =
    RedirectRow(PageId(from), namespace, TitleText(title), None, None)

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
      RedirectRow(PageId(6), Main, TitleText("Elsewhere"), Some("en"), None),
      redirect(8, Main, "Немає_такої"),
      redirect(10, Project, "Правила"),
      redirect(99, Main, "Стаття")
    ).foreach(builder.addRedirect)
    builder.result()

  "PageIndex" should "find a page by its namespace and title, and by its id" in {
    index.page(Main, TitleText("Стаття")) shouldBe Some(article)
    index.page(Project, TitleText("Правила")) shouldBe Some(project)
    index.page(Main, TitleText("Правила")) shouldBe Some(toProject)
    index.page(PageId(3)) shouldBe Some(second)
    index.page(Main, TitleText("Немає_такої")) shouldBe None
    index.page(PageId(99)) shouldBe None
    index.target(PageId(3)) shouldBe Some(redirect(3, Main, "Стаття"))
    index.size shouldBe 10
  }

  it should "follow a chain of redirects to the page at its end" in {
    index.path(Main, TitleText("Перше_ім'я")) shouldBe Vector(first, second, article)
    index.resolve(Main, TitleText("Перше_ім'я")) shouldBe Some(article)
    index.resolve(Main, TitleText("Стаття")) shouldBe Some(article)
    index.resolve(Main, TitleText("Правила")) shouldBe Some(project)
  }

  it should "end a path at a loop, an interwiki target, a redirect without its row and a missing target" in {
    index.path(Main, TitleText("Петля_А")) shouldBe Vector(loopA, loopB)
    index.path(Main, TitleText("Назовні")) shouldBe Vector(outward)
    index.path(Main, TitleText("Без_цілі")) shouldBe Vector(broken)
    index.path(Main, TitleText("До_нікуди")) shouldBe Vector(dangling)
    Seq("Петля_А", "Назовні", "Без_цілі", "До_нікуди").map(t =>
      index.resolve(Main, TitleText(t))
    ) shouldBe
      Seq(None, None, None, None)
    index.path(Main, TitleText("Немає_такої")) shouldBe Vector.empty
    index.resolve(Main, TitleText("Немає_такої")) shouldBe None
  }

  it should "end a path at a redirect into the Special namespace, and take a namespace only" in {
    val builder = PageIndex.builder()
    val toSpecial = page(11, Main, "До_спеціальної", true)
    builder.addPage(toSpecial)
    builder.addRedirect(redirect(11, Namespace.Special, "Пошук"))
    val special = builder.result()
    special.path(Main, TitleText("До_спеціальної")) shouldBe Vector(toSpecial)
    special.resolve(Main, TitleText("До_спеціальної")) shouldBe None
    special.page(Namespace.Main, TitleText("До_спеціальної")) shouldBe Some(toSpecial)
    typeCheckErrors("special.page(0, \"До_спеціальної\")") should not be empty
    typeCheckErrors("special.page(Namespace.Main, \"До_спеціальної\")") should not be empty
  }

  "PageIndex.title" should "write a row's title as the wiki does, its namespace's local name first" in {
    val codec = TitleCodec(
      SiteInfo(
        SiteInfo.General(
          sitename = "Example Wiki",
          mainpage = PageTitle("Main Page"),
          base = "https://example.org/wiki/Main_Page",
          generator = "MediaWiki 1.47.0",
          caseRule = NamespaceInfo.Case.FirstLetter,
          lang = "uk",
          server = "https://example.org",
          articlepath = "/wiki/$1",
          scriptpath = "/w",
          wikiid = "examplewiki",
          maxuploadsize = None,
          minuploadchunksize = 1024L,
          miserMode = false,
          timezone = "UTC"
        ),
        Vector(
          NamespaceInfo(Main, "", None, NamespaceInfo.Case.FirstLetter),
          NamespaceInfo(Project, "Вікіпедія", Some("Project"), NamespaceInfo.Case.FirstLetter)
        ),
        Vector.empty,
        Vector.empty,
        Vector.empty
      )
    )
    PageIndex.title(page(3, Project, "Правила_гри", true), codec) shouldBe
      Some(PageTitle("Вікіпедія:Правила гри"))
    PageIndex.title(article, codec) shouldBe Some(PageTitle("Стаття"))
    PageIndex.title(page(9, Namespace(2600), "Стаття", false), codec) shouldBe None
  }

  private val December = "20261201"
  private val November = "20261101"

  private val pageRows =
    "(1,0,'Стаття',0,0,0.5,'20261130120000',NULL,101,20,'wikitext',NULL)," +
      "(2,0,'Інше_ім\\'я',1,0,0.5,'20261130120000',NULL,102,20,'wikitext',NULL)," +
      "(3,4,'Правила',1,0,0.5,'20261130120000',NULL,103,20,'wikitext',NULL)"

  private val redirectRows =
    "(2,0,'Стаття','',''),(3,0,'Стаття',NULL,NULL),(4,0,'Elsewhere','de','Part')"

  private val both =
    Vector(DumpSite.done("page", pageRows), DumpSite.done("redirect", redirectRows))

  "PageIndex.read" should "read both tables of the run" in {
    val site = DumpSite(Map(December -> both))
    val read = PageIndex.read(site.dumps.run("xx.wikipedia", LocalDate.of(2026, 12, 1)))
    read.size shouldBe 3
    read.page(PageId(3)) shouldBe Some(page(3, Project, "Правила", true))
    read.path(Main, TitleText("Інше_ім'я")).map(_.id) shouldBe Vector(PageId(2), PageId(1))
    read.page(Main, TitleText("Інше ім'я")).map(_.id) shouldBe Some(PageId(2))
    read.page(PageId(2)).map(_.title) shouldBe Some(TitleText("Інше ім'я"))
    site.requests shouldBe Vector(
      DumpSite.status(December),
      DumpSite.file(December, "page"),
      DumpSite.file(December, "redirect")
    )
  }

  it should "take an empty interwiki or fragment for none, as it takes NULL" in {
    val site = DumpSite(Map(December -> both))
    val read = PageIndex.read(site.dumps.run("xx.wikipedia", LocalDate.of(2026, 12, 1)))
    read.target(PageId(2)) shouldBe Some(redirect(2, Main, "Стаття"))
    read.target(PageId(3)) shouldBe Some(redirect(3, Main, "Стаття"))
    read.target(PageId(4)) shouldBe
      Some(RedirectRow(PageId(4), Main, TitleText("Elsewhere"), Some("de"), Some("Part")))
  }

  private def latest(runs: Map[String, Vector[DumpSite.Job]]): Option[LocalDate] =
    PageIndex.latest(DumpSite(runs).dumps, "xx.wikipedia").map(_.date)

  "PageIndex.latest" should "give the newest run in which both tables are done" in {
    latest(Map(November -> both, December -> both)) shouldBe Some(LocalDate.of(2026, 12, 1))
    both.map(_.table).foreach { unfinished =>
      withClue(unfinished) {
        val jobs = both.filterNot(_.table == unfinished) :+ DumpSite.waiting(unfinished)
        latest(Map(November -> both, December -> jobs)) shouldBe Some(LocalDate.of(2026, 11, 1))
        latest(Map(December -> jobs)) shouldBe None
      }
    }
    latest(Map.empty) shouldBe None
  }

  it should "tell a run that has no such table, not give an older one" in {
    both.map(_.table).foreach { missing =>
      val jobs = both.filterNot(_.table == missing)
      the[DumpError.NoTable] thrownBy latest(Map(November -> both, December -> jobs)) shouldBe
        DumpError.NoTable(missing, "xxwiki 20261201")
    }
  }
