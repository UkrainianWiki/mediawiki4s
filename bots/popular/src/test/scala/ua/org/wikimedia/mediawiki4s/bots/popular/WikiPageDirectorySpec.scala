package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.testkit.*

/** The port over the library, scripted with the exact parameters it sends. */
class WikiPageDirectorySpec extends AnyFlatSpec with Matchers:

  private def directory[A](steps: Step*)(use: WikiPageDirectory => A): A =
    val backend = ScriptedBackend.sync(steps*)
    val result =
      use(WikiPageDirectory(Wiki(TestWiki.config, backend)(using VirtualTime[Identity]), () => At))
    backend.assertExhausted()
    result

  private val At = Instant.parse("2026-01-02T03:04:05Z")

  private def query(params: (String, String)*)(answer: String): Step =
    Step.api(("action" -> "query") +: params*)(Reply.json(answer))

  // The fixture's main page is "Main Page".
  private val siteinfo = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
  )(Reply.fixture("/siteinfo", "site"))

  "lookup" should "tell articles, redirects, other pages and deleted ones" in {
    directory(
      query("prop" -> "info", "pageids" -> "1|2|3|4|5|6")(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":1,"ns":0,"title":"One"},
          |{"pageid":2,"ns":0,"title":"Old","redirect":true},
          |{"pageid":3,"ns":4,"title":"Project:Three"},
          |{"pageid":4,"missing":true},
          |{"pageid":5,"ns":0,"title":"Main Page"},
          |{"pageid":6,"ns":0,"title":"Away","redirect":true}]}}""".stripMargin
      ),
      query("prop" -> "info", "titles" -> "Old|Away", "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Old","to":"New"},{"from":"Away","to":"Project:Away"}],
          |"pages":[{"pageid":7,"ns":0,"title":"New"},
          |{"pageid":8,"ns":4,"title":"Project:Away"}]}}""".stripMargin
      ),
      siteinfo
    )(_.lookup(Vector(1L, 2L, 3L, 4L, 5L, 6L).map(PageId(_)))) shouldBe Map(
      PageId(1) -> PageNow.Current(Article(PageId(1), "One")),
      PageId(2) -> PageNow.Redirect(Some(Article(PageId(7), "New"))),
      PageId(3) -> PageNow.NotArticle,
      PageId(4) -> PageNow.Gone,
      PageId(5) -> PageNow.NotArticle,
      PageId(6) -> PageNow.Redirect(None)
    )
  }

  "redirectsOf" should "give the redirects that lead to each page, none for a page without" in {
    directory(
      query(
        "prop" -> "redirects",
        "pageids" -> "7|8",
        "rdlimit" -> "max",
        "rdprop" -> "pageid|title"
      )(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":7,"ns":0,"title":"New","redirects":[
          |{"pageid":2,"ns":0,"title":"Old"},{"pageid":3,"ns":0,"title":"Alias"}]},
          |{"pageid":8,"ns":0,"title":"Other"}]}}""".stripMargin
      )
    )(_.redirectsOf(Vector(PageId(7), PageId(8)))) shouldBe Map(
      PageId(7) -> Vector(RedirectPage(PageId(2), "Old"), RedirectPage(PageId(3), "Alias")),
      PageId(8) -> Vector.empty
    )
  }

  it should "ask nothing for no pages" in {
    directory()(_.redirectsOf(Vector.empty)) shouldBe empty
  }

  "redirectTargets" should "read every redirect into the article namespace, without interwiki ones" in {
    val request = Seq(
      "list" -> "allredirects",
      "arprop" -> "ids|interwiki|title",
      "arnamespace" -> "0",
      "arlimit" -> "max"
    )
    val redirects = directory(
      query(request*)(
        """{"continue":{"arcontinue":"B|8","continue":"-||"},"query":{"allredirects":[
          |{"fromid":5,"ns":0,"title":"A"},{"fromid":7,"ns":0,"title":"A"},
          |{"fromid":9,"ns":0,"title":"Elsewhere","interwiki":"de"}]}}""".stripMargin
      ),
      query((request ++ Seq("arcontinue" -> "B|8", "continue" -> "-||"))*)(
        """{"batchcomplete":true,"query":{"allredirects":[{"fromid":8,"ns":0,"title":"B"}]}}"""
      )
    )(_.redirectTargets())
    redirects.size shouldBe 3
    Vector(5L, 7L, 8L, 9L).map(id => redirects.targetOf(PageId(id))) shouldBe
      Vector(Some("A"), Some("A"), Some("B"), None)
    redirects.readAt shouldBe At
  }

  "articlesAt" should "give each title today's article, through redirects, and none for other pages" in {
    directory(
      query("prop" -> "info", "titles" -> "A|B|C|D|E", "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"normalized":[{"from":"E","to":"E2"}],
          |"redirects":[{"from":"B","to":"B2"},{"from":"B2","to":"A"},{"from":"C","to":"Project:C"}],
          |"pages":[{"pageid":1,"ns":0,"title":"A"},{"pageid":3,"ns":4,"title":"Project:C"},
          |{"ns":0,"title":"D","missing":true},{"pageid":5,"ns":0,"title":"E2"}]}}""".stripMargin
      ),
      siteinfo
    )(_.articlesAt(Vector("A", "B", "C", "D", "E"))) shouldBe Map(
      "A" -> Some(Article(PageId(1), "A")),
      "B" -> Some(Article(PageId(1), "A")),
      "C" -> None,
      "D" -> None,
      "E" -> Some(Article(PageId(5), "E2"))
    )
  }

  it should "ask nothing for no titles" in {
    directory()(_.articlesAt(Vector.empty)) shouldBe empty
  }
