package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.title.PageTitle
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
    telling(steps*)(use, _ => ())

  private def telling[A](
      steps: Step*
  )(use: WikiPageDirectory => A, advanced: Progress => Unit): A =
    val backend = ScriptedBackend.sync(steps*)
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    val result = use(WikiPageDirectory(wiki, () => At, advanced))
    backend.assertExhausted()
    result

  private val At = Instant.parse("2026-01-02T03:04:05Z")

  private def query(params: (String, String)*)(answer: String): Step =
    Step.api(("action" -> "query") +: params*)(Reply.json(answer))

  /** A `prop=info` step whose answer gives every found page (an id, not `missing`) the keys
    * MediaWiki sends for every existing page, which `Info.default` reads plain.
    */
  private def infoStep(params: (String, String)*)(answer: String): Step =
    val body = ujson.read(answer)
    val pages = body("query").obj.get("pages").fold(Vector.empty[ujson.Value])(_.arr.toVector)
    body("query")("pages") = ujson.Arr.from(pages.map { page =>
      if page.obj.contains("pageid") && !page.obj.contains("missing") then
        ujson.Obj.from(page.obj.toSeq ++ ExistingPage)
      else page
    })
    query(("prop" -> "info") +: params*)(ujson.write(body))

  private val ExistingPage = Seq[(String, ujson.Value)](
    "contentmodel" -> "wikitext",
    "pagelanguage" -> "en",
    "touched" -> "2026-01-01T00:00:00Z",
    "lastrevid" -> 1,
    "length" -> 1
  )

  // The fixture's main page is "Main Page".
  private val siteinfo = Step.api(
    "action" -> "query",
    "meta" -> "siteinfo",
    "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
  )(Reply.fixture("/siteinfo", "site"))

  "lookup" should "tell articles, redirects, other pages and deleted ones" in {
    directory(
      infoStep("pageids" -> "1|2|3|4|5|6")(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":1,"ns":0,"title":"One"},
          |{"pageid":2,"ns":0,"title":"Old","redirect":true},
          |{"pageid":3,"ns":4,"title":"Project:Three"},
          |{"pageid":4,"missing":true},
          |{"pageid":5,"ns":0,"title":"Main Page"},
          |{"pageid":6,"ns":0,"title":"Away","redirect":true}]}}""".stripMargin
      ),
      infoStep("titles" -> "Old|Away", "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Old","to":"New"},{"from":"Away","to":"Project:Away"}],
          |"pages":[{"pageid":7,"ns":0,"title":"New"},
          |{"pageid":8,"ns":4,"title":"Project:Away"}]}}""".stripMargin
      ),
      siteinfo
    )(_.lookup(Vector(1L, 2L, 3L, 4L, 5L, 6L).map(PageId(_)))) shouldBe Map(
      PageId(1) -> PageNow.Current(Article(PageId(1), PageTitle("One"))),
      PageId(2) -> PageNow.Redirect(Some(Article(PageId(7), PageTitle("New")))),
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
      PageId(7) -> Vector(
        RedirectPage(PageId(2), PageTitle("Old")),
        RedirectPage(PageId(3), PageTitle("Alias"))
      ),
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

  "resolve" should "give each title today's article, through redirects, and the titles passed" in {
    directory(
      infoStep("titles" -> "A|B|C|D|E", "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"normalized":[{"from":"E","to":"E2"}],
          |"redirects":[{"from":"B","to":"B2"},{"from":"B2","to":"A"},{"from":"C","to":"Project:C"}],
          |"pages":[{"pageid":1,"ns":0,"title":"A"},{"pageid":3,"ns":4,"title":"Project:C"},
          |{"ns":0,"title":"D","missing":true},{"pageid":5,"ns":0,"title":"E2"}]}}""".stripMargin
      ),
      siteinfo
    )(
      _.resolve(
        Vector(PageTitle("A"), PageTitle("B"), PageTitle("C"), PageTitle("D"), PageTitle("E"))
      )
    ) shouldBe Map(
      "A" -> Resolution(Some(Article(PageId(1), PageTitle("A"))), Vector.empty),
      "B" -> Resolution(
        Some(Article(PageId(1), PageTitle("A"))),
        Vector(PageTitle("B2"), PageTitle("A"))
      ),
      "C" -> Resolution(None, Vector(PageTitle("Project:C"))),
      "D" -> Resolution(None, Vector.empty),
      "E" -> Resolution(Some(Article(PageId(5), PageTitle("E2"))), Vector(PageTitle("E2")))
    )
  }

  it should "give no article for a redirect loop, whose way ends at a redirect" in {
    directory(
      infoStep("titles" -> "Loop A|Loop B", "redirects" -> "")(
        """{"batchcomplete":true,"query":{
          |"redirects":[{"from":"Loop A","to":"Loop B"},{"from":"Loop B","to":"Loop A"}],
          |"pages":[{"pageid":11,"ns":0,"title":"Loop A","redirect":true},
          |{"pageid":12,"ns":0,"title":"Loop B","redirect":true}]}}""".stripMargin
      )
    )(_.resolve(Vector(PageTitle("Loop A"), PageTitle("Loop B")))) shouldBe Map(
      "Loop A" -> Resolution(None, Vector(PageTitle("Loop B"))),
      "Loop B" -> Resolution(None, Vector(PageTitle("Loop A")))
    )
  }

  it should "tell how many of the titles are resolved after each answer" in {
    val titles = Vector.tabulate(60)(n => PageTitle(s"T$n"))
    def answer(from: Int, until: Int): Step =
      val missing =
        (from until until).map(n => s"""{"ns":0,"title":"T$n","missing":true}""").mkString(",")
      infoStep(
        "titles" -> titles.slice(from, until).map(_.value).mkString("|"),
        "redirects" -> ""
      )(s"""{"batchcomplete":true,"query":{"pages":[$missing]}}""")
    val told = Vector.newBuilder[Progress]
    telling(answer(0, 50), answer(50, 60))(_.resolve(titles), told += _).size shouldBe 60
    told.result() shouldBe Vector(
      Progress(Phase.Targets, 0, Some(60)),
      Progress(Phase.Targets, 50, Some(60)),
      Progress(Phase.Targets, 60, Some(60))
    )
  }

  it should "ask nothing for no titles" in {
    directory()(_.resolve(Vector.empty)) shouldBe empty
  }

  private val Since = "2026-12-01T00:00:00Z"

  private def changes(params: (String, String)*)(rows: String): Step =
    query(
      ("list" -> "recentchanges") +: ("rcstart" -> Since) +: ("rcdir" -> "newer") +:
        ("rclimit" -> "max") +: params*
    )(s"""{"batchcomplete":true,"query":{"recentchanges":[$rows]}}""")

  private def log(kind: String, prop: String)(rows: String): Step =
    query(
      "list" -> "logevents",
      "letype" -> kind,
      "leprop" -> prop,
      "lestart" -> Since,
      "ledir" -> "newer",
      "lelimit" -> "max"
    )(s"""{"batchcomplete":true,"query":{"logevents":[$rows]}}""")

  "redirectChangesSince" should "tell each of its lists as it is read" in {
    val told = Vector.newBuilder[Progress]
    val changed = Vector(
      Vector("rcprop" -> "ids|title", "rcshow" -> "redirect", "rctype" -> "edit|new"),
      Vector("rcprop" -> "ids|title", "rctag" -> "mw-removed-redirect", "rctype" -> "edit"),
      Vector("rcprop" -> "ids|title", "rctag" -> "mw-blank", "rctype" -> "edit"),
      Vector(
        "rcprop" -> "title",
        "rctype" -> "new",
        "rcnamespace" -> "0",
        "rcshow" -> "!redirect"
      )
    ).map(params => changes(params*)(""))
    val logs = Vector(
      log("delete", "ids|title|type")(""),
      log("move", "details|ids|title|type")(""),
      log("import", "ids|title|type")(""),
      log("merge", "ids|title|type")("")
    )
    telling((changed ++ logs)*)(_.redirectChangesSince(Instant.parse(Since)), told += _)
    told.result() shouldBe
      Vector.tabulate(10)(n => Progress(Phase.Changes, n.toLong, Some(9)))
  }

  it should "read every change since that can make or unmake a redirect" in {
    directory(
      // Pages that are redirects now, made so or edited since; oldest first, the newest title kept.
      changes("rcprop" -> "ids|title", "rcshow" -> "redirect", "rctype" -> "edit|new")(
        """{"rcid":1,"revid":101,"old_revid":0,"pageid":8,"ns":0,"title":"Old"},{"rcid":2,"revid":102,"old_revid":0,"pageid":7,"ns":4,"title":"Project:B"},
          |{"rcid":3,"revid":103,"old_revid":0,"pageid":8,"ns":0,"title":"Renamed"}""".stripMargin
      ),
      // Edits that turned a redirect into another page, or blanked one.
      changes("rcprop" -> "ids|title", "rctag" -> "mw-removed-redirect", "rctype" -> "edit")(
        """{"rcid":4,"revid":104,"old_revid":0,"pageid":20,"ns":0,"title":"Unredirected"}"""
      ),
      changes("rcprop" -> "ids|title", "rctag" -> "mw-blank", "rctype" -> "edit")(
        """{"rcid":5,"revid":105,"old_revid":0,"pageid":21,"ns":0,"title":"Blanked"}"""
      ),
      // Articles created since: a title that led nowhere may lead to one now.
      changes(
        "rcprop" -> "title",
        "rctype" -> "new",
        "rcnamespace" -> "0",
        "rcshow" -> "!redirect"
      )("""{"rcid":9,"ns":0,"title":"Fresh article"}"""),
      log("delete", "ids|title|type")(
        """{"logid":1,"pageid":0,"logpage":30,"ns":0,"title":"Gone redirect","type":"delete","action":"delete"},
          |{"logid":2,"pageid":31,"logpage":31,"ns":0,"title":"Restored","type":"delete","action":"restore"},
          |{"logid":3,"pageid":0,"logpage":32,"ns":0,"title":"Overwritten","type":"delete","action":"delete_redir"},
          |{"logid":4,"pageid":33,"logpage":33,"ns":0,"title":"Revision deleted","type":"delete","action":"revision"},
          |{"logid":5,"pageid":0,"logpage":0,"type":"delete","action":"delete","actionhidden":true}""".stripMargin
      ),
      log("move", "details|ids|title|type")(
        """{"logid":6,"pageid":42,"logpage":40,"ns":0,"title":"Before move","type":"move","action":"move",
          |"params":{"target_ns":0,"target_title":"After move","suppressredirect":false}},
          |{"logid":7,"pageid":0,"logpage":41,"ns":0,"title":"Quiet move","type":"move","action":"move",
          |"params":{"target_ns":0,"target_title":"Quiet target","suppressredirect":true}}""".stripMargin
      ),
      log("import", "ids|title|type")(""),
      log("merge", "ids|title|type")(
        """{"logid":8,"pageid":43,"logpage":43,"ns":0,"title":"Merge source","type":"merge","action":"merge"},
          |{"logid":9,"pageid":44,"logpage":44,"ns":0,"title":"Merge dest","type":"merge","action":"merge-into"}""".stripMargin
      ),
      // What the logged pages are now, by title: the wiki's answer, not the log's.
      infoStep(
        "titles" -> "Restored|Before move|After move|Quiet move|Quiet target|Merge source|Merge dest"
      )(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":31,"ns":0,"title":"Restored","redirect":true},
          |{"pageid":42,"ns":0,"title":"Before move","redirect":true},
          |{"pageid":40,"ns":0,"title":"After move"},
          |{"ns":0,"title":"Quiet move","missing":true},
          |{"pageid":41,"ns":0,"title":"Quiet target","redirect":true},
          |{"pageid":43,"ns":0,"title":"Merge source","redirect":true},
          |{"pageid":44,"ns":0,"title":"Merge dest"}]}}""".stripMargin
      )
    )(_.redirectChangesSince(Instant.parse(Since))) shouldBe RedirectChanges(
      removed = Set(20L, 21L, 30L, 32L, 40L, 44L).map(PageId(_)),
      redirects = Vector(
        RedirectPage(PageId(8), PageTitle("Renamed")),
        RedirectPage(PageId(7), PageTitle("Project:B")),
        RedirectPage(PageId(31), PageTitle("Restored")),
        RedirectPage(PageId(42), PageTitle("Before move")),
        RedirectPage(PageId(41), PageTitle("Quiet target")),
        RedirectPage(PageId(43), PageTitle("Merge source"))
      ),
      touched = Set(
        PageTitle("Old"),
        PageTitle("Renamed"),
        PageTitle("Project:B"),
        PageTitle("Unredirected"),
        PageTitle("Blanked"),
        PageTitle("Fresh article"),
        PageTitle("Gone redirect"),
        PageTitle("Restored"),
        PageTitle("Overwritten"),
        PageTitle("Before move"),
        PageTitle("After move"),
        PageTitle("Quiet move"),
        PageTitle("Quiet target"),
        PageTitle("Merge source"),
        PageTitle("Merge dest")
      ),
      hidden = 1
    )
  }

  it should "ask about no titles when no logged page needs it" in {
    directory(
      changes("rcprop" -> "ids|title", "rcshow" -> "redirect", "rctype" -> "edit|new")(""),
      changes("rcprop" -> "ids|title", "rctag" -> "mw-removed-redirect", "rctype" -> "edit")(""),
      changes("rcprop" -> "ids|title", "rctag" -> "mw-blank", "rctype" -> "edit")(""),
      changes(
        "rcprop" -> "title",
        "rctype" -> "new",
        "rcnamespace" -> "0",
        "rcshow" -> "!redirect"
      )(""),
      log("delete", "ids|title|type")(""),
      log("move", "details|ids|title|type")(""),
      log("import", "ids|title|type")(""),
      log("merge", "ids|title|type")("")
    )(_.redirectChangesSince(Instant.parse(Since))) shouldBe RedirectChanges.None
  }
