package ua.org.wikimedia.mediawiki4s.bots.popular

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.testkit.*

/** The port over the library, scripted with the exact parameters it sends. */
class WikiPageDirectorySpec extends AnyFlatSpec with Matchers:

  private def directory[A](steps: Step*)(use: WikiPageDirectory => A): A =
    val backend = ScriptedBackend.sync(steps*)
    val result = use(WikiPageDirectory(Wiki(TestWiki.config, backend)(using VirtualTime[Identity])))
    backend.assertExhausted()
    result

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
    )(_.lookup(Vector(1, 2, 3, 4, 5, 6))) shouldBe Map(
      1L -> PageNow.Current(Article(1, "One")),
      2L -> PageNow.Redirect(Some(Article(7, "New"))),
      3L -> PageNow.NotArticle,
      4L -> PageNow.Gone,
      5L -> PageNow.NotArticle,
      6L -> PageNow.Redirect(None)
    )
  }

  private def linking(rows: String) = query(
    "list" -> "backlinks",
    "bltitle" -> "New",
    "blfilterredir" -> "redirects",
    "bllimit" -> "max"
  )(s"""{"batchcomplete":true,"query":{"backlinks":[$rows]}}""")

  "redirectsTo" should "list the redirects that lead to the article, not those that only link" in {
    directory(
      linking(
        """{"pageid":2,"ns":0,"title":"Old","redirect":true},
          |{"pageid":3,"ns":0,"title":"Alias","redirect":true}""".stripMargin
      ),
      query("prop" -> "info", "pageids" -> "2|3")(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":2,"ns":0,"title":"Old","redirect":true},
          |{"pageid":3,"ns":0,"title":"Alias","redirect":true}]}}""".stripMargin
      ),
      query("prop" -> "info", "titles" -> "Old|Alias", "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Old","to":"New"},{"from":"Alias","to":"Other"}],
          |"pages":[{"pageid":7,"ns":0,"title":"New"},{"pageid":8,"ns":0,"title":"Other"}]}}""".stripMargin
      ),
      siteinfo
    )(_.redirectsTo(Article(7, "New"))) shouldBe Vector("Old")
  }

  it should "ask nothing more when there are none" in {
    directory(linking(""))(_.redirectsTo(Article(7, "New"))) shouldBe empty
  }
