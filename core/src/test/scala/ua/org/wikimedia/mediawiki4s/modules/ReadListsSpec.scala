package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, PagedCall}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{Backlink, BacklinkWithVia, PageEntry}
import ua.org.wikimedia.mediawiki4s.session
import ua.org.wikimedia.mediawiki4s.testkit.*

import java.time.Instant
import scala.compiletime.testing.typeCheckErrors

/** The read lists: of fixed rows (`allpages`, `backlinks`), `meta=userinfo`, and of selections
  * (`logevents`, `recentchanges`, `search`).
  */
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
      Vector(PageEntry(101L, 0, "Example page"), PageEntry(102L, 0, "Example page two"))
    backend.assertExhausted()
  }

  it should "list the subpages of a page by prefix and namespace" in {
    val pages = one(
      AllPages(AllPagesParams().prefix("Example page/").namespace(2)),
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
    pages.map(p => (p.pageId, p.ns, p.title)) shouldBe Vector((108L, 2, "User:Example page/Sub"))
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
      Backlinks(BacklinksParams().title("Example page").limit(2)),
      (backlinks :+ ("bllimit" -> "2"))*
    )(fixture("backlinks"))
    rows shouldBe Vector(
      Backlink(103L, 0, "Example redirect", true),
      Backlink(105L, 1, "Talk:Example page", false)
    )
  }

  it should "send bllimit=max for a title" in {
    Backlinks("Example page").params shouldBe
      Vector("bltitle" -> Single("Example page"), "bllimit" -> Single("max"))
  }

  it should "refuse blredirect inside the pager and the query, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config, backend)
    val params = BacklinksParams().title("Example page").redirect()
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
    val thrown = the[IllegalArgumentException] thrownBy Backlinks("Example page").decodeBatch(
      response("""{"query":{"backlinks":[{"pageid":105,"ns":1}]}}""")
    )
    thrown.getMessage should startWith("backlinks:")
    thrown.getMessage should include("missing keys in dictionary: title")
  }

  "Backlinks.throughRedirects" should "give each redirect the pages that link through it" in {
    val rows = one(
      Backlinks.throughRedirects("Example page"),
      (backlinks ++ Seq("bllimit" -> "max", "blredirect" -> ""))*
    )(fixture("backlinks_redirects"))
    rows shouldBe Vector(
      BacklinkWithVia(
        103L,
        0,
        "Example redirect",
        true,
        Vector(
          Backlink(104L, 0, "Example linker", false),
          Backlink(106L, 0, "Example double redirect", true)
        )
      ),
      BacklinkWithVia(105L, 1, "Talk:Example page", false, Vector.empty),
      BacklinkWithVia(107L, 0, "Example lone redirect", true, Vector.empty)
    )
  }

  it should "send blredirect in place when the params set it, and the limit max" in {
    Backlinks.throughRedirects(BacklinksParams().redirect().title("Example page")).params shouldBe
      Vector(
        "blredirect" -> Flag,
        "bltitle" -> Single("Example page"),
        "bllimit" -> Single("max")
      )
    Backlinks
      .throughRedirects(BacklinksParams().title("Example page").redirect(false).limit(7))
      .params shouldBe
      Vector("bltitle" -> Single("Example page"), "bllimit" -> Single("7"), "blredirect" -> Flag)
  }

  it should "fail loudly, naming the list and the key, for a page behind a redirect without its id" in {
    val thrown = the[IllegalArgumentException] thrownBy Backlinks
      .throughRedirects("Example page")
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
    Backlinks("A").generatorParams shouldBe Vector(
      "generator" -> Single("backlinks"),
      "gbltitle" -> Single("A"),
      "gbllimit" -> Single("max")
    )
    Backlinks.throughRedirects("A").generatorParams shouldBe Vector(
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
    info.anonymous shouldBe true
    info shouldBe session.UserInfo(0L, "192.0.2.1", true, Set("*"), Set("read", "edit"), Map.empty)
    UserInfo().request shouldBe session.UserInfo.request
    UserInfo().request.params shouldBe Vector(
      "meta" -> Multi(Seq("userinfo")),
      "uiprop" -> Multi(Seq("groups", "rights", "ratelimits"))
    )
    backend.assertExhausted()
  }

  private def at(seconds: Int) = Instant.parse(f"2026-01-02T03:04:$seconds%02dZ")

  private val everyLogField = LogEvents.ids ++ LogEvents.title ++ LogEvents.`type` ++
    LogEvents.user ++ LogEvents.userid ++ LogEvents.timestamp ++ LogEvents.comment ++
    LogEvents.parsedcomment ++ LogEvents.details ++ LogEvents.tags ++ LogEvents.visibility

  private val logRequest = Seq(
    "action" -> "query",
    "list" -> "logevents",
    "leprop" -> "comment|details|ids|parsedcomment|tags|timestamp|title|type|user|userid",
    "lelimit" -> "max"
  )

  private lazy val logRows = one(LogEvents(everyLogField), logRequest*)(fixture("logevents"))

  "LogEvents" should "decode an entry and keep its details as JSON" in {
    val first = logRows.head
    (first.logid, first.pageid, first.logpage, first.revid) shouldBe
      (7001L, Some(101L), Some(101L), None)
    (first.ns, first.title, first.logtype, first.action) shouldBe
      (Some(0), Some("Example page"), "move", "move")
    (first.user, first.userid, first.anon, first.temp) shouldBe
      (Some("ExampleUser"), Some(1001L), false, false)
    (first.timestamp, first.comment, first.parsedcomment, first.tags) shouldBe
      (at(5), Some("Example move"), Some("Example move"), Vector.empty)
    first.params.map(_("target_title").str) shouldBe Some("Example page two")
    (first.actionhidden, first.userhidden, first.commenthidden, first.suppressed) shouldBe
      (false, false, false, false)
  }

  it should "read a hidden user and comment as None with their flags, and a page id of 0 as None" in {
    val second = logRows(1)
    (second.pageid, second.logpage, second.user, second.userid) shouldBe
      (None, Some(102L), None, None)
    (second.comment, second.parsedcomment, second.tags) shouldBe
      (None, None, Vector("example-tag"))
    (second.userhidden, second.commenthidden, second.suppressed, second.actionhidden) shouldBe
      (true, true, true, false)
    second.params shouldBe Some(ujson.Obj())
  }

  it should "read a hidden action's title, page ids and details as None" in {
    val third = logRows(2)
    (third.ns, third.title, third.pageid, third.logpage, third.params) shouldBe
      (None, None, None, None, None)
    (third.actionhidden, third.suppressed, third.logid, third.logtype) shouldBe
      (true, false, 7003L, "block")
    third.user shouldBe Some("ExampleAdmin")
  }

  it should "read an unregistered performer and an associated revision" in {
    val fourth = logRows(3)
    (fourth.user, fourth.userid, fourth.anon, fourth.revid) shouldBe
      (Some("192.0.2.1"), None, true, Some(5002L))
    fourth.comment shouldBe Some("")
  }

  it should "send the default selection and lelimit=max, filter by user or title, and not be a generator" in {
    LogEvents().request.params shouldBe Vector(
      "list" -> Single("logevents"),
      "leprop" -> Multi(Seq("comment", "details", "ids", "timestamp", "title", "type", "user")),
      "lelimit" -> Single("max")
    )
    LogEvents(LogEvents.ids, LogEventsParams().user("ExampleUser").limit(5)).params shouldBe
      Vector(
        "leprop" -> Multi(Seq("ids")),
        "leuser" -> Single("ExampleUser"),
        "lelimit" -> Single("5")
      )
    LogEvents(LogEvents.ids, LogEventsParams().title("Example page")).params shouldBe Vector(
      "leprop" -> Multi(Seq("ids")),
      "letitle" -> Single("Example page"),
      "lelimit" -> Single("max")
    )
    typeCheckErrors("LogEvents(): ua.org.wikimedia.mediawiki4s.query.GeneratorModule") should
      not be empty
  }

  it should "ask for the props that bring the visibility flags" in {
    LogEvents(LogEvents.visibility).params.head shouldBe
      "leprop" -> Multi(Seq("comment", "title", "user"))
    LogEvents(LogEvents.details ++ LogEvents.actionhidden).params.head shouldBe
      "leprop" -> Multi(Seq("details", "title"))
  }

  it should "fail loudly, naming the field, for an entry without a selected field" in {
    val thrown = the[NoSuchElementException] thrownBy LogEvents(LogEvents.timestamp).decodeBatch(
      response("""{"query":{"logevents":[{"logid":7001}]}}""")
    )
    thrown.getMessage should include("field timestamp")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """LogEvents(LogEvents.ids).decodeBatch(response("{}")).map(_.timestamp)"""
    ).head.message should include("value timestamp is not a member of")
    typeCheckErrors("LogEvents.ids ++ LogEvents.ids").head.message should include("selected twice")
    typeCheckErrors("LogEvents.visibility ++ LogEvents.actionhidden").head.message should
      include("selected twice")
  }

  private val everyChange = RecentChanges.changetype ++ RecentChanges.title ++
    RecentChanges.ids ++ RecentChanges.user ++ RecentChanges.userid ++ RecentChanges.flags ++
    RecentChanges.sizes ++ RecentChanges.timestamp ++ RecentChanges.comment ++
    RecentChanges.parsedcomment ++ RecentChanges.redirect ++ RecentChanges.loginfo ++
    RecentChanges.tags ++ RecentChanges.sha1 ++ RecentChanges.visibility

  private val changeRequest = Seq(
    "action" -> "query",
    "list" -> "recentchanges",
    "rcprop" -> ("comment|flags|ids|loginfo|parsedcomment|redirect|sha1|sizes|tags|timestamp|" +
      "title|user|userid"),
    "rclimit" -> "max"
  )

  private lazy val changeRows =
    one(RecentChanges(everyChange), changeRequest*)(fixture("recentchanges"))

  "RecentChanges" should "decode an edit" in {
    val edit = changeRows.head
    (edit.changetype, edit.ns, edit.title, edit.rcid) shouldBe
      ("edit", Some(0), Some("Example page"), 9002L)
    (edit.pageid, edit.revid, edit.old_revid) shouldBe (Some(101L), Some(5002L), Some(5001L))
    (edit.user, edit.userid, edit.anon, edit.temp) shouldBe
      (Some("ExampleUser"), Some(1001L), false, false)
    (edit.bot, edit.newpage, edit.minor, edit.oldlen, edit.newlen) shouldBe
      (false, false, true, 20L, 120L)
    (edit.timestamp, edit.comment, edit.parsedcomment, edit.redirect, edit.tags) shouldBe
      (at(5), Some("Example edit"), Some("Example edit"), false, Vector.empty)
    (edit.logid, edit.logtype, edit.logaction, edit.logparams) shouldBe (None, None, None, None)
    (edit.sha1, edit.sha1hidden) shouldBe
      (Some("0123456789abcdef0123456789abcdef01234567"), false)
  }

  it should "decode a log entry: no revision ids, no sha1, the log's own data" in {
    val log = changeRows(1)
    (log.changetype, log.pageid, log.revid, log.old_revid, log.bot) shouldBe
      ("log", None, None, None, true)
    (log.logid, log.logtype, log.logaction) shouldBe (Some(7005L), Some("block"), Some("block"))
    log.logparams.map(_("duration").str) shouldBe Some("infinity")
    log.sha1 shouldBe None
  }

  it should "read a hidden log entry's parts as None with the visibility flags set" in {
    val hidden = changeRows(2)
    (hidden.ns, hidden.title, hidden.pageid, hidden.revid, hidden.old_revid) shouldBe
      (None, None, None, None, None)
    (hidden.user, hidden.userid, hidden.comment, hidden.parsedcomment) shouldBe
      (None, None, None, None)
    (hidden.logid, hidden.logtype, hidden.logaction, hidden.logparams) shouldBe
      (None, None, None, None)
    (hidden.actionhidden, hidden.userhidden, hidden.commenthidden, hidden.suppressed) shouldBe
      (true, true, true, true)
    hidden.rcid shouldBe 9004L
  }

  it should "read an empty sha1 as None and a hidden one with its flag" in {
    val rows = RecentChanges(RecentChanges.sha1).decodeBatch(
      response(
        """{"query":{"recentchanges":[{"type":"new","sha1":""},""" +
          """{"type":"edit","sha1hidden":true}]}}"""
      )
    )
    rows.map(r => (r.sha1, r.sha1hidden)) shouldBe Vector((None, false), (None, true))
  }

  it should "read the patrol flags" in {
    val rows = RecentChanges(RecentChanges.patrolled).decodeBatch(
      response(
        """{"query":{"recentchanges":[{"type":"new","patrolled":true,"unpatrolled":false,""" +
          """"autopatrolled":true}]}}"""
      )
    )
    rows.map(r => (r.patrolled, r.unpatrolled, r.autopatrolled)) shouldBe
      Vector((true, false, true))
  }

  it should "read oldest first from a start time, with the default selection" in {
    val start = Instant.parse("2026-01-02T00:00:00Z")
    val rows = one(
      RecentChanges(
        RecentChanges.default,
        RecentChangesParams().dir(RecentChangesParams.Dir.Newer).start(start)
      ),
      "action" -> "query",
      "list" -> "recentchanges",
      "rcprop" -> "ids|timestamp|title",
      "rcdir" -> "newer",
      "rcstart" -> "2026-01-02T00:00:00Z",
      "rclimit" -> "max"
    )(
      Reply.json(
        """{"batchcomplete":true,"query":{"recentchanges":[{"type":"new","ns":0,""" +
          """"title":"Example page","pageid":101,"revid":5001,"old_revid":0,"rcid":9001,""" +
          """"timestamp":"2026-01-02T03:04:01Z"}]}}"""
      )
    )
    rows.map(r => (r.changetype, r.title, r.revid, r.old_revid, r.actionhidden)) shouldBe
      Vector(("new", Some("Example page"), Some(5001L), None, false))
    RecentChanges().params shouldBe
      Vector("rcprop" -> Multi(Seq("ids", "timestamp", "title")), "rclimit" -> Single("max"))
  }

  it should "fail loudly, naming the field, for a change without a selected field" in {
    val thrown = the[NoSuchElementException] thrownBy RecentChanges(RecentChanges.sizes)
      .decodeBatch(response("""{"query":{"recentchanges":[{"type":"edit","oldlen":1}]}}"""))
    thrown.getMessage should include("field newlen")
    (the[NoSuchElementException] thrownBy RecentChanges(RecentChanges.changetype).decodeBatch(
      response("""{"query":{"recentchanges":[{}]}}""")
    )).getMessage should include("field changetype")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """RecentChanges(RecentChanges.ids).decodeBatch(response("{}")).map(_.user)"""
    ).head.message should include("value user is not a member of")
    typeCheckErrors("RecentChanges.flags ++ RecentChanges.flags").head.message should
      include("selected twice")
  }

  private val everyHit = Search.page ++ Search.size ++ Search.wordcount ++ Search.timestamp ++
    Search.snippet ++ Search.titlesnippet ++ Search.categorysnippet ++ Search.redirecttitle ++
    Search.redirectsnippet ++ Search.sectiontitle ++ Search.sectionsnippet ++ Search.isfilematch

  "Search" should "decode a full hit and a bare one" in {
    val hits = one(
      Search("example", everyHit),
      "action" -> "query",
      "list" -> "search",
      "srprop" -> ("categorysnippet|isfilematch|redirectsnippet|redirecttitle|sectionsnippet|" +
        "sectiontitle|size|snippet|timestamp|titlesnippet|wordcount"),
      "srsearch" -> "example",
      "srlimit" -> "max"
    )(fixture("search"))
    val (full, bare) = (hits(0), hits(1))
    (full.ns, full.title, full.pageid, full.bytes, full.wordcount, full.timestamp) shouldBe
      (0, "Example page", 101L, 120L, 20L, at(5))
    full.snippet shouldBe Some("An <span class=\"searchmatch\">example</span> page")
    full.titlesnippet shouldBe Some("<span class=\"searchmatch\">Example</span> page")
    (full.categorysnippet, full.redirecttitle, full.sectiontitle, full.sectionsnippet) shouldBe
      (None, Some("Example redirect"), Some("Example section"), None)
    full.redirectsnippet shouldBe Some("<span class=\"searchmatch\">Example</span> redirect")
    full.isfilematch shouldBe false
    (bare.title, bare.pageid, bare.bytes, bare.snippet, bare.titlesnippet) shouldBe
      ("Example page two", 102L, 0L, None, None)
    (bare.redirecttitle, bare.redirectsnippet, bare.sectiontitle, bare.sectionsnippet) shouldBe
      (None, None, None, None)
  }

  it should "send the default selection, and take CirrusSearch values as strings" in {
    Search(
      Search.default,
      SearchParams("example")
        .sort("last_edit_desc")
        .param("srqiprofile", Single("popular_inclinks"))
    ).params shouldBe Vector(
      "srprop" -> Multi(Seq("size", "snippet", "timestamp", "wordcount")),
      "srsearch" -> Single("example"),
      "srsort" -> Single("last_edit_desc"),
      "srqiprofile" -> Single("popular_inclinks"),
      "srlimit" -> Single("max")
    )
    Search("example").params shouldBe Search(Search.default, SearchParams("example")).params
    Search("example", Search.page).params shouldBe
      Vector("srsearch" -> Single("example"), "srlimit" -> Single("max"))
  }

  it should "read extension data as JSON when the wiki sends it" in {
    val rows = Search("example", Search.page ++ Search.extensiondata).decodeBatch(
      response(
        """{"query":{"search":[{"ns":0,"title":"A","pageid":1,""" +
          """"extensiondata":{"example":{"x":1}}},{"ns":0,"title":"B","pageid":2}]}}"""
      )
    )
    rows.map(_.extensiondata.map(_("example")("x").num)) shouldBe Vector(Some(1.0), None)
  }

  it should "fail loudly, naming the field, for a hit without a selected field" in {
    val thrown = the[NoSuchElementException] thrownBy Search("example", Search.wordcount)
      .decodeBatch(response("""{"query":{"search":[{"ns":0,"title":"A","pageid":1}]}}"""))
    thrown.getMessage should include("field wordcount")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """Search("example", Search.page).decodeBatch(response("{}")).map(_.wordcount)"""
    ).head.message should include("value wordcount is not a member of")
    typeCheckErrors("Search.snippet ++ Search.snippet").head.message should
      include("selected twice")
  }

  "the selected generators" should "yield g-prefixed parameters without the selection" in {
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())
    Search("example").generatorParams shouldBe Vector(
      "generator" -> Single("search"),
      "gsrsearch" -> Single("example"),
      "gsrlimit" -> Single("max")
    )
    RecentChanges(RecentChanges.patrolled, RecentChangesParams().limit(5)).generatorParams shouldBe
      Vector("generator" -> Single("recentchanges"), "grclimit" -> Single("5"))
    wiki.query.generator(RecentChanges()).requests(50).map(_.params) shouldBe
      Vector(Vector("generator" -> Single("recentchanges"), "grclimit" -> Single("max")))
  }
