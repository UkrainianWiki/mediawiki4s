package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId, RecentChangeId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, PagedCall}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.testkit.*

import java.time.Instant
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}
import ua.org.wikimedia.mediawiki4s.modules.RecentChanges.{Change, ChangeType}

/** The read lists of selections: `logevents`, `recentchanges` and `search`. */
class SelectedListsSpec extends AnyFlatSpec with Matchers:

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
      (LogId(7001), Some(PageId(101)), Some(PageId(101)), None)
    (first.ns, first.title, first.logtype, first.action) shouldBe
      (Some(Namespace.Main), Some("Example page"), "move", "move")
    (first.user, first.userid) shouldBe
      (Some(UserTarget.Name(UserName("ExampleUser"))), Some(UserId(1001)))
    (first.timestamp, first.comment, first.parsedcomment, first.tags) shouldBe
      (at(5), Some("Example move"), Some("Example move"), Vector.empty)
    first.params.map(_("target_title").str) shouldBe Some("Example page two")
    (first.actionhidden, first.userhidden, first.commenthidden, first.suppressed) shouldBe
      (false, false, false, false)
  }

  it should "read a hidden user and comment as None with their flags, and a page id of 0 as None" in {
    val second = logRows(1)
    (second.pageid, second.logpage, second.user, second.userid) shouldBe
      (None, Some(PageId(102)), None, None)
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
      (true, false, LogId(7003), "block")
    third.user shouldBe Some(UserTarget.Name(UserName("ExampleAdmin")))
  }

  it should "read an unregistered performer and an associated revision" in {
    val fourth = logRows(3)
    (fourth.user, fourth.userid, fourth.revid) shouldBe
      (Some(UserTarget.Ip("192.0.2.1")), None, Some(RevisionId(5002)))
    fourth.comment shouldBe Some("")
  }

  it should "read a temporary account's entry as a temporary user" in {
    LogEvents.user
      .decode(ujson.read("""{"user":"~2026-12345-6","temp":true}""").obj)
      .user shouldBe Some(UserTarget.Temp(UserName("~2026-12345-6")))
    RecentChanges.user
      .decode(ujson.read("""{"user":"~2026-12345-6","temp":true}""").obj)
      .user shouldBe Some(UserTarget.Temp(UserName("~2026-12345-6")))
  }

  it should "send the default selection and lelimit=max, filter by user or title, and not be a generator" in {
    LogEvents().request.params shouldBe Vector(
      "list" -> Single("logevents"),
      "leprop" -> Multi(Seq("comment", "details", "ids", "timestamp", "title", "type", "user")),
      "lelimit" -> Single("max")
    )
    LogEvents(
      LogEvents.ids,
      LogEventsParams().user(UserName("ExampleUser")).limit(5)
    ).params shouldBe
      Vector(
        "leprop" -> Multi(Seq("ids")),
        "leuser" -> Single("ExampleUser"),
        "lelimit" -> Single("5")
      )
    LogEvents(
      LogEvents.ids,
      LogEventsParams().page(LogEventsParams.Page.Title(PageTitle("Example page")))
    ).params shouldBe Vector(
      "leprop" -> Multi(Seq("ids")),
      "letitle" -> Single("Example page"),
      "lelimit" -> Single("max")
    )
    typeCheckErrors(
      "LogEvents(): ua.org.wikimedia.mediawiki4s.query.GeneratorModule"
    ).head.message should
      include("Required: ua.org.wikimedia.mediawiki4s.query.GeneratorModule")
  }

  it should "ask for the props that bring the visibility flags" in {
    LogEvents(LogEvents.visibility).params.head shouldBe
      "leprop" -> Multi(Seq("comment", "title", "user"))
    LogEvents(LogEvents.details ++ LogEvents.actionhidden).params.head shouldBe
      "leprop" -> Multi(Seq("details", "title"))
  }

  it should "offer suppressed only with every part it covers, and read it for a suppressed performer" in {
    typeCheckErrors("LogEvents.title ++ LogEvents.suppressed").head.message should
      include("private value suppressed can only be accessed from object LogEvents")
    val rows = one(
      LogEvents(LogEvents.title ++ LogEvents.visibility),
      "action" -> "query",
      "list" -> "logevents",
      "leprop" -> "comment|title|user",
      "lelimit" -> "max"
    )(
      Reply.json(
        """{"batchcomplete":true,"query":{"logevents":[{"ns":0,"title":"Example page",""" +
          """"userhidden":true,"comment":"Example move","suppressed":true}]}}"""
      )
    )
    rows.map(r => (r.title, r.actionhidden, r.userhidden, r.commenthidden, r.suppressed)) shouldBe
      Vector((Some("Example page"), false, true, false, true))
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
      (ChangeType.Edit, Some(Namespace.Main), Some("Example page"), RecentChangeId(9002))
    (edit.pageid, edit.revid, edit.old_revid) shouldBe (
      Some(PageId(101)),
      Some(RevisionId(5002)),
      Some(RevisionId(5001))
    )
    (edit.user, edit.userid) shouldBe
      (Some(UserTarget.Name(UserName("ExampleUser"))), Some(UserId(1001)))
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
      (ChangeType.Log, None, None, None, true)
    (log.logid, log.logtype, log.logaction) shouldBe
      (Some(LogId(7005)), Some("block"), Some("block"))
    log.logparams.map(_("duration").str) shouldBe Some("infinity")
    log.sha1 shouldBe None
  }

  it should "read a log id of 0 as none" in {
    val rows = RecentChanges(RecentChanges.loginfo).decodeBatch(
      response("""{"query":{"recentchanges":[{"type":"log","logid":0,"logtype":"block"}]}}""")
    )
    rows.map(_.logid).toVector shouldBe Vector(None)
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
    hidden.rcid shouldBe RecentChangeId(9004)
  }

  it should "read an unregistered performer" in {
    val anonymous = changeRows(3)
    (anonymous.user, anonymous.userid) shouldBe (Some(UserTarget.Ip("192.0.2.1")), None)
    (anonymous.changetype, anonymous.revid, anonymous.comment) shouldBe
      (ChangeType.Edit, Some(RevisionId(5003)), Some(""))
  }

  it should "offer suppressed only with every part it covers, and read it for a suppressed performer" in {
    typeCheckErrors("RecentChanges.title ++ RecentChanges.suppressed").head.message should
      include("private value suppressed can only be accessed from object RecentChanges")
    val rows = one(
      RecentChanges(RecentChanges.title ++ RecentChanges.visibility),
      "action" -> "query",
      "list" -> "recentchanges",
      "rcprop" -> "comment|title|user",
      "rclimit" -> "max"
    )(
      Reply.json(
        """{"batchcomplete":true,"query":{"recentchanges":[{"type":"edit","ns":0,""" +
          """"title":"Example page","userhidden":true,"comment":"Example edit",""" +
          """"suppressed":true}]}}"""
      )
    )
    rows.map(r => (r.title, r.actionhidden, r.userhidden, r.commenthidden, r.suppressed)) shouldBe
      Vector((Some("Example page"), false, true, false, true))
    RecentChanges.default.labels should not contain "suppressed"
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
      Vector((ChangeType.New, Some("Example page"), Some(RevisionId(5001)), None, false))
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

  it should "read each kind of change with the ids it has" in {
    val rows = one(
      RecentChanges(RecentChanges.change),
      "action" -> "query",
      "list" -> "recentchanges",
      "rcprop" -> "ids|loginfo",
      "rclimit" -> "max"
    )(fixture("recentchanges-kinds"))
    rows.map(_.change) shouldBe Vector(
      Change.Edit(RevisionId(5002), RevisionId(5001)),
      Change.New(RevisionId(5003)),
      Change.Log(Some(LogId(7005)), None),
      Change.Log(None, None),
      Change.Log(Some(LogId(7006)), Some(RevisionId(5007))),
      Change.Categorize(RevisionId(5004), Some(RevisionId(5000))),
      Change.Categorize(RevisionId(5006), None),
      Change.External(Some(RevisionId(5005)), Some(RevisionId(5004))),
      Change.External(None, None)
    )
  }

  it should "fail naming the field for an edit without its previous revision" in {
    val thrown = the[IllegalArgumentException] thrownBy RecentChanges(RecentChanges.change)
      .decodeBatch(
        response(
          """{"query":{"recentchanges":[{"type":"edit","revid":5002,"old_revid":0,"rcid":1}]}}"""
        )
      )
    thrown.getMessage should include("field change")
    thrown.getMessage should include("old_revid")
  }

  it should "fail naming the field for a type the binding does not know" in {
    val thrown = the[IllegalArgumentException] thrownBy RecentChanges(RecentChanges.changetype)
      .decodeBatch(response("""{"query":{"recentchanges":[{"type":"flow","rcid":1}]}}"""))
    thrown.getMessage should include("field changetype")
    thrown.getMessage should include("flow")
    thrown.getMessage should not include "rcid"
  }

  it should "read every type the wiki writes" in {
    ChangeType.values.map(_.wire).toSet shouldBe
      Set("edit", "new", "log", "categorize", "external")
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
      (Namespace.Main, PageTitle("Example page"), PageId(101), 120L, 20L, at(5))
    full.snippet shouldBe Some("An <span class=\"searchmatch\">example</span> page")
    full.titlesnippet shouldBe Some("<span class=\"searchmatch\">Example</span> page")
    (full.categorysnippet, full.redirecttitle, full.sectiontitle, full.sectionsnippet) shouldBe
      (None, Some(PageTitle("Example redirect")), Some("Example section"), None)
    full.redirectsnippet shouldBe Some("<span class=\"searchmatch\">Example</span> redirect")
    full.isfilematch shouldBe false
    (bare.title, bare.pageid, bare.bytes, bare.snippet, bare.titlesnippet) shouldBe
      (PageTitle("Example page two"), PageId(102), 0L, None, None)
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
    Search("example", Search.page).params shouldBe Vector(
      "srprop" -> Single(""),
      "srsearch" -> Single("example"),
      "srlimit" -> Single("max")
    )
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
