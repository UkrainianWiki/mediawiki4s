package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, PagedCall}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{Backlink, BacklinkWithVia, PageEntry}
import ua.org.wikimedia.mediawiki4s.session
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageRef, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The read lists of fixed rows (`allpages`, `backlinks`) and `meta=userinfo`. */
class ReadListsSpec extends AnyFlatSpec with Matchers:

  private def fixture(name: String) = Reply.fixture("/lists", name)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  /** The items of the first batch of `call`, sent through a pager with a one-step script of the
    * call's own parameters.
    */
  private def one[A](call: PagedCall[A], params: (String, String)*)(reply: Reply): Vector[A] =
    val backend = ScriptedBackend.sync(Step.api(params*)(reply))
    val items = Wiki(TestWiki.config, backend).pager(call).step(None).items
    backend.assertExhausted()
    items

  private val allPages = Seq("action" -> "query", "list" -> "allpages", "aplimit" -> "max")

  "AllPages" should "decode pages and follow the continuation" in {
    val backend = ScriptedBackend.sync(
      Step.api(allPages*)(fixture("allpages")),
      Step.api(allPages ++ Seq("apcontinue" -> "x", "continue" -> "-||")*)(
        Reply.json("""{"batchcomplete":true,"query":{"allpages":[]}}""")
      )
    )
    Wiki(TestWiki.config, backend).pager(AllPages()).all shouldBe
      Vector(
        PageEntry(PageId(101L), Namespace.Main, PageTitle("Example page")),
        PageEntry(PageId(102L), Namespace.Main, PageTitle("Example page two"))
      )
    backend.assertExhausted()
  }

  it should "list the subpages of a page by prefix and namespace" in {
    val pages = one(
      AllPages(AllPagesParams().prefix("Example page/").namespace(Namespace.User)),
      "action" -> "query",
      "list" -> "allpages",
      "apprefix" -> "Example page/",
      "apnamespace" -> "2",
      "aplimit" -> "max"
    )(
      Reply.json(
        """{"batchcomplete":true,"query":{"allpages":[""" +
          """{"pageid":108,"ns":2,"title":"User:Example page/Sub"}]}}"""
      )
    )
    pages.map(p => (p.pageId, p.ns, p.title)) shouldBe Vector(
      (PageId(108), Namespace.User, "User:Example page/Sub")
    )
  }

  it should "send aplimit=max unless the params set a limit" in {
    AllPages().request.params shouldBe
      Vector("list" -> Single("allpages"), "aplimit" -> Single("max"))
    AllPages(AllPagesParams().limit(5)).params shouldBe Vector("aplimit" -> Single("5"))
  }

  it should "fail loudly, naming the list and the key, for a page without its id" in {
    val thrown = the[IllegalArgumentException] thrownBy AllPages().decodeBatch(
      response("""{"query":{"allpages":[{"ns":0,"title":"Example page"}]}}""")
    )
    thrown.getMessage should startWith("allpages:")
    thrown.getMessage should include("missing keys in dictionary: pageid")
  }

  private val backlinks =
    Seq("action" -> "query", "list" -> "backlinks", "bltitle" -> "Example page")

  "Backlinks" should "decode a redirect and a plain page" in {
    val rows = one(
      Backlinks(BacklinksParams(PageRef.page(PageTitle("Example page"))).limit(2)),
      (backlinks :+ ("bllimit" -> "2"))*
    )(fixture("backlinks"))
    rows shouldBe Vector(
      Backlink(PageId(103L), Namespace.Main, PageTitle("Example redirect"), true),
      Backlink(PageId(105L), Namespace.Talk, PageTitle("Talk:Example page"), false)
    )
  }

  it should "send bllimit=max for a title" in {
    Backlinks(PageTitle("Example page")).params shouldBe
      Vector("bltitle" -> Single("Example page"), "bllimit" -> Single("max"))
  }

  it should "refuse blredirect inside the pager and the query, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config, backend)
    val params = BacklinksParams(PageRef.page(PageTitle("Example page"))).redirect()
    val fromPager = the[IllegalArgumentException] thrownBy wiki.pager(Backlinks(params)).all
    val fromQuery =
      the[IllegalArgumentException] thrownBy wiki.query.generator(Backlinks(params)).pages.all
    Seq(fromPager, fromQuery).foreach { e =>
      e.getMessage should startWith("blredirect is set:")
      e.getMessage should include("Backlinks.throughRedirects")
    }
    backend.sent shouldBe empty
  }

  it should "fail loudly, naming the list and the key, for a row without its title" in {
    val thrown =
      the[IllegalArgumentException] thrownBy Backlinks(PageTitle("Example page")).decodeBatch(
        response("""{"query":{"backlinks":[{"pageid":105,"ns":1}]}}""")
      )
    thrown.getMessage should startWith("backlinks:")
    thrown.getMessage should include("missing keys in dictionary: title")
  }

  "Backlinks.throughRedirects" should "give each redirect the pages that link through it" in {
    val rows = one(
      Backlinks.throughRedirects(PageTitle("Example page")),
      (backlinks ++ Seq("bllimit" -> "max", "blredirect" -> ""))*
    )(fixture("backlinks_redirects"))
    rows shouldBe Vector(
      BacklinkWithVia(
        PageId(103L),
        Namespace.Main,
        PageTitle("Example redirect"),
        true,
        Vector(
          Backlink(PageId(104L), Namespace.Main, PageTitle("Example linker"), false),
          Backlink(PageId(106L), Namespace.Main, PageTitle("Example double redirect"), true)
        )
      ),
      BacklinkWithVia(
        PageId(105L),
        Namespace.Talk,
        PageTitle("Talk:Example page"),
        false,
        Vector.empty
      ),
      BacklinkWithVia(
        PageId(107L),
        Namespace.Main,
        PageTitle("Example lone redirect"),
        true,
        Vector.empty
      )
    )
  }

  it should "send blredirect in place when the params set it, and the limit max" in {
    Backlinks
      .throughRedirects(BacklinksParams(PageRef.page(PageTitle("Example page"))).redirect())
      .params shouldBe
      Vector(
        "bltitle" -> Single("Example page"),
        "blredirect" -> Flag,
        "bllimit" -> Single("max")
      )
    Backlinks
      .throughRedirects(
        BacklinksParams(PageRef.page(PageTitle("Example page"))).redirect(false).limit(7)
      )
      .params shouldBe
      Vector("bltitle" -> Single("Example page"), "bllimit" -> Single("7"), "blredirect" -> Flag)
  }

  it should "fail loudly, naming the list and the key, for a page behind a redirect without its id" in {
    val thrown = the[IllegalArgumentException] thrownBy Backlinks
      .throughRedirects(PageTitle("Example page"))
      .decodeBatch(
        response(
          """{"query":{"backlinks":[{"pageid":103,"ns":0,"title":"Example redirect",""" +
            """"redirect":true,"redirlinks":[{"ns":0,"title":"Example linker"}]}]}}"""
        )
      )
    thrown.getMessage should startWith("backlinks: $['redirlinks'][0]:")
    thrown.getMessage should include("missing keys in dictionary: pageid")
  }

  "the generators" should "yield g-prefixed parameters" in {
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())
    wiki.query.generator(AllPages(AllPagesParams().limit(5))).requests(50).map(_.params) shouldBe
      Vector(Vector("generator" -> Single("allpages"), "gaplimit" -> Single("5")))
    Backlinks(PageTitle("A")).generatorParams shouldBe Vector(
      "generator" -> Single("backlinks"),
      "gbltitle" -> Single("A"),
      "gbllimit" -> Single("max")
    )
    Backlinks.throughRedirects(PageTitle("A")).generatorParams shouldBe Vector(
      "generator" -> Single("backlinks"),
      "gbltitle" -> Single("A"),
      "gbllimit" -> Single("max"),
      "gblredirect" -> Flag
    )
  }

  "UserInfo" should "send the session's request and decode its model" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
        Reply.fixture("/session", "userinfo_anon")
      )
    )
    val info = Wiki(TestWiki.config, backend).call(UserInfo())
    info.user.account shouldBe None
    info shouldBe session.UserInfo(
      None,
      UserTarget.Ip("192.0.2.1"),
      Set("*"),
      Set("read", "edit"),
      Map.empty
    )
    UserInfo().request shouldBe session.UserInfo.request
    UserInfo().request.params shouldBe Vector(
      "meta" -> Multi(Seq("userinfo")),
      "uiprop" -> Multi(Seq("groups", "rights", "ratelimits"))
    )
    backend.assertExhausted()
  }
