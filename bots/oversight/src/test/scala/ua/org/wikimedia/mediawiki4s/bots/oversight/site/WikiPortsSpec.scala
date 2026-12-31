package ua.org.wikimedia.mediawiki4s.bots.oversight.site

import ua.org.wikimedia.mediawiki4s.bots.oversight.Forwarding
import ua.org.wikimedia.mediawiki4s.bots.oversight.text.Matcher
import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.bots.Site
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{AbuseLogId, LogId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The ports over the library, each method scripted with the exact parameters it sends. Every
  * answer is hand-built with synthetic data.
  */
class WikiPortsSpec extends AnyFlatSpec with Matchers:

  private val site = Site("examplewiki", uri"https://example.org/w/api.php")
  private val Vandal = "ExampleVandal"
  private val Account = UserName(Vandal)
  private val Street = "1 Example Street"
  private val since = Instant.parse("2026-01-01T00:00:00Z")
  private def at(time: String) = Instant.parse(s"2026-01-01T${time}Z")

  /** A reader on a wiki that never logged in (no assertions), its requests checked at the end. */
  private def read[A](steps: Step*)(use: WikiSiteReader => A): A =
    val backend = ScriptedBackend.sync(steps*)
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    try use(WikiSiteReader(site, wiki))
    finally backend.assertExhausted()

  private def query(params: (String, String)*)(answer: String): Step =
    Step.api(("action" -> "query") +: params*)(Reply.json(answer))

  private def err(code: String, module: String = "main") =
    Reply.json(s"""{"errors":[{"code":"$code","text":"text of $code","module":"$module"}]}""")

  // ---- the reader ----

  "WikiSiteReader.operator" should "read the session's user" in {
    val user = TestSession.user
    val info = read(
      query("meta" -> "userinfo", "uiprop" -> "groups|rights|ratelimits")(
        TestSession.userInfoJson(user)
      )
    )(_.operator)
    info shouldBe user
  }

  "WikiSiteReader.oversighters" should "count the members of the suppress group" in {
    read(
      query("list" -> "allusers", "augroup" -> "suppress", "aulimit" -> "max")(
        """{"batchcomplete":true,"query":{"allusers":[
          |{"userid":1,"name":"ExampleAdmin"},{"userid":4,"name":"ExamplePatroller"}]}}""".stripMargin
      )
    )(_.oversighters) shouldBe 2
  }

  private val users = Seq("list" -> "users", "ususers" -> Vandal, "usprop" -> "blockinfo|editcount")

  private def userBlocked(expiry: String, partial: Boolean) =
    query(users*)(
      s"""{"batchcomplete":true,"query":{"users":[{"userid":9,"name":"ExampleVandal",
         |"editcount":12,"blockid":5,"blockedby":"ExampleAdmin","blockedbyid":1,
         |"blockreason":"Abuse","blockedtimestamp":"2026-01-02T00:00:00Z",
         |"blockexpiry":"$expiry","blockpartial":$partial}]}}""".stripMargin
    )

  "WikiSiteReader.account" should "read the id, the edit count and an infinite sitewide block" in {
    read(
      userBlocked("infinite", partial = false),
      query(users*)(
        """{"batchcomplete":true,"query":{"users":[{"name":"ExampleVandal","missing":true}]}}"""
      )
    ) { r => (r.account(Account), r.account(Account)) } shouldBe
      ((Some(LocalAccount(UserId(9), 12, blocked = true, stopped = true)), None))
  }

  it should "read a partial or a finite block as a block that does not stop the account" in {
    read(
      userBlocked("infinite", partial = true),
      userBlocked("2026-01-03T00:00:00Z", partial = false),
      query(users*)(
        """{"batchcomplete":true,"query":{"users":[{"userid":9,"name":"ExampleVandal",
          |"editcount":12}]}}""".stripMargin
      )
    ) { r => Vector.fill(3)(r.account(Account)) } shouldBe
      Vector.fill(2)(Some(LocalAccount(UserId(9), 12, blocked = true, stopped = false))) :+
      Some(LocalAccount(UserId(9), 12, blocked = false, stopped = false))
  }

  "WikiSiteReader.contributions" should "read the account's edits oldest first, hidden parts flagged" in {
    val revs = read(
      query(
        "list" -> "usercontribs",
        "ucuser" -> Vandal,
        "ucdir" -> "newer",
        "uclimit" -> "max",
        "ucprop" -> "comment|flags|ids|timestamp|title"
      )(
        """{"batchcomplete":true,"query":{"usercontribs":[
          |{"userid":9,"user":"ExampleVandal","pageid":7,"revid":101,"parentid":0,"ns":0,
          | "title":"Example page","timestamp":"2026-01-01T10:00:00Z","new":true,"minor":false,
          | "top":false,"comment":"first"},
          |{"userid":9,"user":"ExampleVandal","texthidden":true,"pageid":7,"revid":103,
          | "parentid":102,"ns":0,"title":"Example page","timestamp":"2026-01-01T12:00:00Z",
          | "new":false,"minor":false,"top":true,"commenthidden":true,"suppressed":true}]}}""".stripMargin
      )
    )(_.contributions(Account))
    revs shouldBe Vector(
      Rev(
        PageId(7),
        Namespace.Main,
        PageTitle("Example page"),
        RevisionId(101),
        None,
        at("10:00:00"),
        Some(UserTarget.Name(Account)),
        Some("first"),
        Hidden.Visible,
        current = false
      ),
      Rev(
        PageId(7),
        Namespace.Main,
        PageTitle("Example page"),
        RevisionId(103),
        Some(RevisionId(102)),
        at("12:00:00"),
        Some(UserTarget.Name(Account)),
        None,
        Hidden(text = true, comment = true, user = false, suppressed = true),
        current = true
      )
    )
  }

  private val deletedAnswer =
    """{"batchcomplete":true,"query":{"alldeletedrevisions":[
      |{"pageid":0,"ns":0,"title":"Deleted page","revisions":[
      | {"revid":205,"parentid":204,"user":"ExampleVandal","timestamp":"2026-01-01T09:00:00Z",
      |  "comment":"two","slots":{"main":{"contentmodel":"wikitext","contentformat":"text/x-wiki",
      |  "content":"text two"}}},
      | {"revid":204,"parentid":0,"userhidden":true,"timestamp":"2026-01-01T08:00:00Z",
      |  "commenthidden":true,"suppressed":true,"slots":{"main":{"texthidden":true}}}]}]}}""".stripMargin

  private val deletedRevs = Vector(
    ArchivedRev(
      Namespace.Main,
      PageTitle("Deleted page"),
      RevisionId(204),
      at("08:00:00"),
      None,
      None,
      None,
      Hidden(text = true, comment = true, user = true, suppressed = true)
    ),
    ArchivedRev(
      Namespace.Main,
      PageTitle("Deleted page"),
      RevisionId(205),
      at("09:00:00"),
      Some(UserTarget.Name(Account)),
      Some("two"),
      Some("text two"),
      Hidden.Visible
    )
  )

  private val deletedProps =
    Seq(
      "adrprop" -> "comment|content|ids|timestamp|user",
      "adrslots" -> "main",
      "adrlimit" -> "max"
    )

  "WikiSiteReader.deletedContributions" should "read the account's deleted revisions with their text" in {
    read(
      query((Seq("list" -> "alldeletedrevisions", "adruser" -> Vandal) ++ deletedProps)*)(
        deletedAnswer
      )
    )(_.deletedContributions(Account)) shouldBe deletedRevs
  }

  "WikiSiteReader.deletedOf" should "read one page's deleted revisions by its unprefixed title" in {
    read(
      query(
        (Seq(
          "list" -> "alldeletedrevisions",
          "adrnamespace" -> "2",
          "adrfrom" -> "ExampleVandal/notes",
          "adrto" -> "ExampleVandal/notes"
        ) ++ deletedProps)*
      )(deletedAnswer)
    )(_.deletedOf(Namespace.User, PageTitle("User:ExampleVandal/notes"))) shouldBe deletedRevs
  }

  private val logProps =
    Seq(
      "ledir" -> "newer",
      "lelimit" -> "max",
      "leprop" -> "comment|details|ids|timestamp|title|type|user"
    )

  private val logAnswer =
    """{"batchcomplete":true,"query":{"logevents":[
      |{"logid":42,"ns":0,"title":"Example page","pageid":8,"logpage":7,
      | "params":{"target_ns":0,"target_title":"Moved page","flags":["noredirect"]},
      | "type":"move","action":"move","user":"ExampleVandal","timestamp":"2026-01-01T11:00:00Z",
      | "comment":"moving","tags":[]},
      |{"logid":43,"actionhidden":true,"type":"delete","action":"delete","user":"ExampleVandal",
      | "timestamp":"2026-01-01T11:30:00Z","commenthidden":true,"suppressed":true}]}}""".stripMargin

  private val logRows = Vector(
    Log(
      LogId(42),
      "move",
      "move",
      Namespace.Main,
      Some(PageTitle("Example page")),
      Some(UserTarget.Name(Account)),
      Some("moving"),
      Vector("Moved page", "noredirect"),
      at("11:00:00"),
      Hidden.Visible,
      pageId = Some(PageId(7))
    ),
    Log(
      LogId(43),
      "delete",
      "delete",
      Namespace.Main,
      None,
      Some(UserTarget.Name(Account)),
      None,
      Vector.empty,
      at("11:30:00"),
      Hidden(text = true, comment = true, user = false, suppressed = true)
    )
  )

  "WikiSiteReader.logsBy" should "read the account's log entries oldest first" in {
    read(query((Seq("list" -> "logevents", "leuser" -> Vandal) ++ logProps)*)(logAnswer))(
      _.logsBy(Account)
    ) shouldBe logRows
  }

  "WikiSiteReader.bots" should "name the users of the group bot, fifty names a request" in {
    val names = (1 to 51).map(i => s"ExampleUser$i")
    def answer(users: Seq[String], bots: Set[String]) =
      users
        .map { n =>
          val groups = if bots(n) then "\"bot\",\"*\",\"user\"" else "\"*\",\"user\""
          s"""{"userid":${n.stripPrefix("ExampleUser")},"name":"$n","groups":[$groups]}"""
        }
        .mkString("""{"batchcomplete":true,"query":{"users":[""", ",", "]}}")
    read(
      query("list" -> "users", "ususers" -> names.take(50).mkString("|"), "usprop" -> "groups")(
        answer(names.take(50), Set("ExampleUser2"))
      ),
      query("list" -> "users", "ususers" -> "ExampleUser51", "usprop" -> "groups")(
        answer(Seq("ExampleUser51"), Set("ExampleUser51"))
      )
    )(_.bots(names.map(UserName(_)))) shouldBe Set(
      UserName("ExampleUser2"),
      UserName("ExampleUser51")
    )
    read()(_.bots(Seq.empty)) shouldBe empty
  }

  it should "ask for as many names as the wiki takes from an operator with high limits" in {
    val names = (1 to 501).map(i => s"ExampleUser$i")
    def asked(users: Seq[String]) = Step.user(
      "action" -> "query",
      "list" -> "users",
      "ususers" -> users.mkString("|"),
      "usprop" -> "groups"
    )(
      Reply.json(
        users
          .map(n => s"""{"userid":${n.stripPrefix("ExampleUser")},"name":"$n","groups":["bot"]}""")
          .mkString("""{"batchcomplete":true,"query":{"users":[""", ",", "]}}")
      )
    )
    val fx = TestSession.loggedIn(asked(names.take(500)), asked(names.drop(500)))
    WikiSiteReader(site, fx.wiki).bots(names.map(UserName(_))) should have size 501
    fx.backend.assertExhausted()
  }

  "WikiSiteReader.existing" should "keep the page ids that are pages now" in {
    read(
      query("pageids" -> "7|8")(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":7,"ns":6,"title":"File:Example.jpg"},{"pageid":8,"missing":true}]}}""".stripMargin
      )
    )(_.existing(Seq(PageId(7), PageId(8)))) shouldBe Set(PageId(7))
    read()(_.existing(Seq.empty)) shouldBe empty
  }

  "WikiSiteReader.pages" should "keep the titles that are pages now, in one query" in {
    read(
      query("titles" -> s"User:$Vandal|User talk:$Vandal")(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":7,"ns":2,"title":"User:ExampleVandal"},
          |{"ns":3,"title":"User talk:ExampleVandal","missing":true}]}}""".stripMargin
      )
    )(_.pages(Seq(PageTitle(s"User:$Vandal"), PageTitle(s"User talk:$Vandal")))) shouldBe
      Vector(PageRef(PageId(7), Namespace.User, PageTitle(s"User:$Vandal")))
    read()(_.pages(Seq.empty)) shouldBe empty
  }

  "WikiSiteReader.logsAbout" should "read the log entries of a target" in {
    read(
      query((Seq("list" -> "logevents", "letitle" -> "User:ExampleVandal") ++ logProps)*)(logAnswer)
    )(_.logsAbout(PageTitle("User:ExampleVandal"))) shouldBe logRows
  }

  private val oldestChange =
    Seq("list" -> "recentchanges", "rcdir" -> "newer", "rclimit" -> "1", "rcprop" -> "timestamp")

  private def oldest(time: String) =
    query(oldestChange*)(
      s"""{"continue":{"rccontinue":"x","continue":"-||"},"query":{"recentchanges":[
         |{"type":"edit","timestamp":"$time"}]}}""".stripMargin
    )

  "WikiSiteReader.window" should "read every change since a time, oldest first" in {
    val rows = read(
      oldest("2025-12-01T00:00:00Z"),
      query(
        "list" -> "recentchanges",
        "rcstart" -> "2026-01-01T00:00:00Z",
        "rcdir" -> "newer",
        "rclimit" -> "max",
        "rcprop" -> "comment|ids|loginfo|timestamp|title|user"
      )(
        """{"batchcomplete":true,"query":{"recentchanges":[
          |{"type":"edit","ns":0,"title":"Example page","rcid":501,"pageid":7,"revid":102,
          | "old_revid":101,"user":"ExampleVandal","timestamp":"2026-01-01T11:00:00Z","comment":"c"},
          |{"type":"log","ns":2,"title":"User:ExampleVandal","rcid":502,"pageid":0,"revid":0,
          | "old_revid":0,"user":"ExampleAdmin","timestamp":"2026-01-01T12:00:00Z",
          | "comment":"Abuse","logid":44,"logtype":"block","logaction":"block",
          | "logparams":{"duration":"infinite","flags":["nocreate"]}},
          |{"type":"log","rcid":503,"actionhidden":true,"userhidden":true,"commenthidden":true,
          | "suppressed":true,"timestamp":"2026-01-01T13:00:00Z"}]}}""".stripMargin
      ),
      oldest("2025-12-01T00:00:01Z")
    )(Forwarding.rows(_, since))
    rows shouldBe Vector(
      Change(
        "edit",
        Namespace.Main,
        PageTitle("Example page"),
        Some(PageId(7)),
        Some(RevisionId(102)),
        Some(RevisionId(101)),
        None,
        Some(UserTarget.Name(Account)),
        Some("c"),
        Vector.empty,
        at("11:00:00")
      ),
      Change(
        "log",
        Namespace.User,
        PageTitle("User:ExampleVandal"),
        None,
        None,
        None,
        Some(LogId(44)),
        Some(UserTarget.Name(UserName("ExampleAdmin"))),
        Some("Abuse"),
        Vector("infinite", "nocreate"),
        at("12:00:00"),
        logType = "block",
        logAction = "block"
      ),
      Change(
        "log",
        Namespace.Main,
        PageTitle(""),
        None,
        None,
        None,
        None,
        None,
        None,
        Vector.empty,
        at("13:00:00")
      )
    )
  }

  /** The window read from revisions and logs: two pages of revisions, then the log entries. */
  private val historySteps: Seq[Step] = Seq(
    query(
      "list" -> "allrevisions",
      "arvstart" -> "2026-01-01T00:00:00Z",
      "arvdir" -> "newer",
      "arvlimit" -> "max",
      "arvprop" -> "comment|ids|timestamp|user"
    )(
      """{"continue":{"arvcontinue":"20260101110000|102","continue":"-||"},
        |"query":{"allrevisions":[{"pageid":7,"ns":0,"title":"Example page","revisions":[
        |{"revid":101,"parentid":0,"user":"ExampleVandal","timestamp":"2026-01-01T10:00:00Z",
        | "comment":"new page"}]}]}}""".stripMargin
    ),
    query(
      "list" -> "allrevisions",
      "arvstart" -> "2026-01-01T00:00:00Z",
      "arvdir" -> "newer",
      "arvlimit" -> "max",
      "arvprop" -> "comment|ids|timestamp|user",
      "arvcontinue" -> "20260101110000|102",
      "continue" -> "-||"
    )(
      """{"batchcomplete":true,"query":{"allrevisions":[
        |{"pageid":7,"ns":0,"title":"Example page","revisions":[
        | {"revid":102,"parentid":101,"userhidden":true,"timestamp":"2026-01-01T11:00:00Z",
        |  "commenthidden":true}]}]}}""".stripMargin
    ),
    query(
      (Seq("list" -> "logevents", "lestart" -> "2026-01-01T00:00:00Z") ++ logProps)*
    )(
      """{"batchcomplete":true,"query":{"logevents":[
        |{"logid":44,"ns":2,"title":"User:ExampleVandal","pageid":0,"logpage":0,
        | "params":{"duration":"infinite"},"type":"block","action":"block",
        | "user":"ExampleAdmin","timestamp":"2026-01-01T10:30:00Z","comment":"Abuse"}]}}""".stripMargin
    )
  )

  /** The window read from revisions and logs: every edit, then every log entry. */
  private val historyRows =
    Vector(
      Change(
        "new",
        Namespace.Main,
        PageTitle("Example page"),
        Some(PageId(7)),
        Some(RevisionId(101)),
        None,
        None,
        Some(UserTarget.Name(Account)),
        Some("new page"),
        Vector.empty,
        at("10:00:00")
      ),
      Change(
        "edit",
        Namespace.Main,
        PageTitle("Example page"),
        Some(PageId(7)),
        Some(RevisionId(102)),
        Some(RevisionId(101)),
        None,
        None,
        None,
        Vector.empty,
        at("11:00:00")
      ),
      Change(
        "log",
        Namespace.User,
        PageTitle("User:ExampleVandal"),
        None,
        None,
        None,
        Some(LogId(44)),
        Some(UserTarget.Name(UserName("ExampleAdmin"))),
        Some("Abuse"),
        Vector("infinite"),
        at("10:30:00"),
        logType = "block",
        logAction = "block"
      )
    )

  it should "give the step each answer's rows before it asks for the next" in {
    def rc(continued: Boolean)(answer: String) =
      query(
        (Seq(
          "list" -> "recentchanges",
          "rcstart" -> "2026-01-01T00:00:00Z",
          "rcdir" -> "newer",
          "rclimit" -> "max",
          "rcprop" -> "comment|ids|loginfo|timestamp|title|user"
        ) ++ (if continued then Seq("rccontinue" -> "x", "continue" -> "-||") else Nil))*
      )(answer)
    def row(id: Long) =
      s"""{"type":"edit","ns":0,"title":"Example page","rcid":$id,"pageid":7,"revid":$id,
         |"old_revid":0,"user":"ExampleUser","timestamp":"2026-01-01T11:00:00Z",
         |"comment":"c"}""".stripMargin
    val backend = ScriptedBackend.sync(
      oldest("2025-12-01T00:00:00Z"),
      rc(continued = false)(
        s"""{"continue":{"rccontinue":"x","continue":"-||"},"query":{"recentchanges":[${row(
            101
          )}]}}"""
      ),
      rc(continued = true)(s"""{"batchcomplete":true,"query":{"recentchanges":[${row(102)}]}}"""),
      oldest("2025-12-01T00:00:01Z")
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    // Each step sees one answer's rows and how many requests were sent by then: the window is
    // folded as it is read, never held whole.
    val steps = WikiSiteReader(site, wiki).window(since, Vector.empty[(Vector[RevisionId], Int)]) {
      (acc, batch) => acc :+ (batch.flatMap(_.revId) -> backend.sent.size)
    }
    steps shouldBe Vector(Vector(RevisionId(101)) -> 2, Vector(RevisionId(102)) -> 3)
    backend.assertExhausted()
  }

  it should "read revisions and logs instead when recent changes do not reach back that far" in {
    read((oldest("2026-01-01T10:30:00Z") +: historySteps)*)(
      Forwarding.rows(_, since)
    ) shouldBe historyRows
  }

  it should "read revisions and logs instead when recent changes lost rows during the read" in {
    read(
      (Seq(
        oldest("2025-12-01T00:00:00Z"),
        query(
          "list" -> "recentchanges",
          "rcstart" -> "2026-01-01T00:00:00Z",
          "rcdir" -> "newer",
          "rclimit" -> "max",
          "rcprop" -> "comment|ids|loginfo|timestamp|title|user"
        )("""{"batchcomplete":true,"query":{"recentchanges":[]}}"""),
        oldest("2026-01-01T10:30:00Z")
      ) ++ historySteps)*
    )(Forwarding.rows(_, since)) shouldBe historyRows
  }

  private val revProps = "comment|ids|sha1|timestamp|user"

  private def page(revisions: String, extra: String = "") =
    s"""{"pageid":7,"ns":0,"title":"Example page"$extra,"revisions":[$revisions]}"""

  private val rev100 =
    """{"revid":100,"parentid":0,"user":"ExamplePatroller","timestamp":"2025-12-31T23:00:00Z",
      |"comment":"base","sha1":"aaaa"}""".stripMargin
  private val rev101 =
    """{"revid":101,"parentid":100,"user":"ExampleVandal","timestamp":"2026-01-01T10:00:00Z",
      |"comment":"first","sha1":"bbbb"}""".stripMargin
  private val rev102 =
    """{"revid":102,"parentid":101,"userhidden":true,"timestamp":"2026-01-01T11:00:00Z",
      |"comment":"second","sha1hidden":true,"suppressed":true}""".stripMargin

  private val base =
    Rev(
      PageId(7),
      Namespace.Main,
      PageTitle("Example page"),
      RevisionId(100),
      None,
      Instant.parse("2025-12-31T23:00:00Z"),
      Some(UserTarget.Name(UserName("ExamplePatroller"))),
      Some("base"),
      Hidden.Visible,
      current = false
    )
  private val first =
    Rev(
      PageId(7),
      Namespace.Main,
      PageTitle("Example page"),
      RevisionId(101),
      Some(RevisionId(100)),
      at("10:00:00"),
      Some(UserTarget.Name(Account)),
      Some("first"),
      Hidden.Visible,
      current = false
    )
  private val second =
    Rev(
      PageId(7),
      Namespace.Main,
      PageTitle("Example page"),
      RevisionId(102),
      Some(RevisionId(101)),
      at("11:00:00"),
      None,
      Some("second"),
      Hidden(text = true, comment = false, user = true, suppressed = true),
      current = true
    )

  "WikiSiteReader.history" should "read the revision before a time, then every later one" in {
    val revs = read(
      query(
        "prop" -> "revisions",
        "pageids" -> "7",
        "rvprop" -> revProps,
        "rvdir" -> "older",
        "rvstart" -> "2026-01-01T00:00:00Z",
        "rvlimit" -> "1"
      )(
        s"""{"continue":{"rvcontinue":"20251230000000|99","continue":"||"},
           |"query":{"pages":[${page(rev100)}]}}""".stripMargin
      ),
      query(
        "prop" -> "revisions",
        "pageids" -> "7",
        "rvprop" -> revProps,
        "rvdir" -> "newer",
        "rvstart" -> "2026-01-01T00:00:00Z",
        "rvlimit" -> "max"
      )(s"""{"batchcomplete":true,"query":{"pages":[${page(s"$rev101,$rev102")}]}}""")
    )(_.history(PageId(7), since))
    revs shouldBe Vector(base, first, second)
  }

  "WikiSiteReader.revisions" should "read revisions by id, the page's latest one current" in {
    read(
      query("revids" -> "101|102", "prop" -> "revisions|info", "rvprop" -> revProps)(
        s"""{"batchcomplete":true,"query":{"pages":[${page(
            s"$rev101,$rev102",
            ""","contentmodel":"wikitext","pagelanguage":"en","touched":"2026-01-02T00:00:00Z",""" +
              """"lastrevid":102,"length":10"""
          )}]}}"""
      )
    )(_.revisions(Seq(RevisionId(101), RevisionId(102)))) shouldBe Vector(first, second)
  }

  "WikiSiteReader.content" should "read the texts of revisions, None for a hidden one" in {
    read(
      query(
        "revids" -> "101|102",
        "prop" -> "revisions",
        "rvprop" -> "content|ids",
        "rvslots" -> "main"
      )(
        s"""{"batchcomplete":true,"query":{"pages":[${page(
            """{"revid":101,"parentid":100,"slots":{"main":{"contentmodel":"wikitext",
              |"contentformat":"text/x-wiki","content":"Lives at 1 Example Street"}}},
              |{"revid":102,"parentid":101,"suppressed":true,"slots":{"main":{"texthidden":true}}}""".stripMargin
          )}]}}"""
      )
    )(_.content(Seq(RevisionId(101), RevisionId(102)))) shouldBe Map(
      RevisionId(101) -> Some(s"Lives at $Street"),
      RevisionId(102) -> None
    )
  }

  private def compare(reply: Reply): Step =
    Step.api("action" -> "compare", "fromrev" -> "101", "torev" -> "102", "prop" -> "diff")(reply)

  "WikiSiteReader.diff" should "give the changed lines of the diff and their context without markup" in {
    read(compare(Reply.fixture("oversight", "compare")))(
      _.diff(RevisionId(101), RevisionId(102))
    ) shouldBe Some(
      Diff(
        Vector("Lives at 2 Example Road & more", "Removed <ref>note</ref>"),
        Vector(s"Lives at $Street & more", "Call \"Example Person\" 'now' ☺ ☃", ""),
        // The unchanged lines shown around the changes, once each (from the old side).
        Vector("Unchanged <b> line")
      )
    )
  }

  it should "give no difference for an empty body" in {
    read(compare(Reply.json("""{"compare":{"body":""}}""")))(
      _.diff(RevisionId(101), RevisionId(102))
    ) shouldBe
      Some(Diff(Vector.empty, Vector.empty))
  }

  it should "give None when a side is hidden from the reader" in {
    read(compare(err("missingcontent", "compare")))(
      _.diff(RevisionId(101), RevisionId(102))
    ) shouldBe None
  }

  it should "give None when the server could not load a side" in {
    val warned = Reply.json(
      """{"warnings":[{"code":"difference-bad-old-revision","text":"cannot load","module":"compare"}],
        |"compare":{"body":"<tr><td class=\"diff-addedline\"><div>half</div></td></tr>"}}""".stripMargin
    )
    read(compare(warned))(_.diff(RevisionId(101), RevisionId(102))) shouldBe None
  }

  it should "give None when the reader may not read" in {
    read(compare(err("permissiondenied")))(_.diff(RevisionId(101), RevisionId(102))) shouldBe None
    read(compare(err("readapidenied")))(_.diff(RevisionId(101), RevisionId(102))) shouldBe None
  }

  it should "give None when a side is gone from where the wiki looks" in {
    // `nosuchrevid`: a revision deleted while the search reads, so the page is followed (the
    // sweep) or the revision read whole (its history), never the wiki's search failed.
    read(compare(err("nosuchrevid")))(_.diff(RevisionId(101), RevisionId(102))) shouldBe None
  }

  "WikiSiteReader.backlinks" should "read the pages that link to a title" in {
    read(
      query("list" -> "backlinks", "bltitle" -> "User:ExampleVandal", "bllimit" -> "max")(
        """{"batchcomplete":true,"query":{"backlinks":[
          |{"pageid":11,"ns":4,"title":"Project:Noticeboard"}]}}""".stripMargin
      )
    )(_.backlinks(PageTitle("User:ExampleVandal"))) shouldBe Vector(
      PageRef(PageId(11), Namespace.Project, PageTitle("Project:Noticeboard"))
    )
  }

  "WikiSiteReader.subpages" should "list a prefixed title's subpages by its unprefixed name" in {
    read(
      query(
        "list" -> "allpages",
        "apnamespace" -> "2",
        "apprefix" -> "ExampleVandal/",
        "aplimit" -> "max"
      )(
        """{"batchcomplete":true,"query":{"allpages":[
          |{"pageid":12,"ns":2,"title":"User:ExampleVandal/notes"}]}}""".stripMargin
      )
    )(_.subpages(Namespace.User, PageTitle("User:ExampleVandal"))) shouldBe Vector(
      PageRef(PageId(12), Namespace.User, PageTitle("User:ExampleVandal/notes"))
    )
  }

  private def searchStep(query: String)(answer: String): Step =
    Step.api(
      "action" -> "query",
      "list" -> "search",
      "srsearch" -> query,
      "srnamespace" -> "*",
      "srlimit" -> "max",
      "srprop" -> "",
      "srinfo" -> "totalhits"
    )(Reply.json(answer))

  private def hits(total: Int, rows: String, extra: String = "") =
    s"""{"batchcomplete":true$extra,"query":{"searchinfo":{"totalhits":$total},"search":[$rows]}}"""

  private val hit = """{"ns":0,"title":"Example page","pageid":7}"""

  "WikiSiteReader.search" should "search every namespace for the phrase, with a POST and no snippets" in {
    val backend = ScriptedBackend.sync(
      searchStep("\"Say \\\"1 Example Street\\\"\"")(hits(1, hit))
    )
    val wiki = Wiki(TestWiki.config, backend)(using VirtualTime[Identity])
    WikiSiteReader(site, wiki).search(s"Say \"$Street\"") shouldBe
      Vector(PageRef(PageId(7), Namespace.Main, PageTitle("Example page")))
    backend.assertExhausted()
    backend.sent.map(_.method) shouldBe Vector("POST")
    backend.sent.head.uri should not include "Example"
  }

  it should "fail rather than give fewer pages than the server counted" in {
    an[WikiSiteReader.IncompleteRead] should be thrownBy
      read(searchStep(s"\"$Street\"")(hits(10001, hit)))(_.search(Street))
  }

  it should "fail when the server truncated its answer" in {
    val truncated =
      ""","warnings":[{"code":"truncatedresult","text":"truncated","module":"main"}]"""
    an[WikiSiteReader.IncompleteRead] should be thrownBy
      read(searchStep(s"\"$Street\"")(hits(1, hit, truncated)))(_.search(Street))
  }

  private val abuse =
    Seq("list" -> "abuselog", "afluser" -> Vandal, "aflprop" -> "ids", "afllimit" -> "max")

  "WikiSiteReader.abuseLog" should "read the ids of the account's AbuseFilter log entries" in {
    read(query(abuse*)("""{"batchcomplete":true,"query":{"abuselog":[{"id":31},{"id":32}]}}"""))(
      _.abuseLog(Account)
    ) shouldBe Vector(AbuseLogId(31), AbuseLogId(32))
  }

  it should "read none on a wiki without AbuseFilter" in {
    read(
      query(abuse*)(
        """{"warnings":[{"code":"unrecognizedvalues","text":"Unrecognized value","module":"query",
          |"data":{"values":["abuselog"]}},
          |{"code":"unrecognizedparams","text":"Unrecognized parameters","module":"main"}],
          |"batchcomplete":true}""".stripMargin
      )
    )(_.abuseLog(Account)) shouldBe Vector.empty
  }

  // ---- the writer ----

  private val matcher = Matcher(Seq(Street))
  private val Summary = "Removing personal data"

  /** A writer on a wiki logged in as `ExampleAdmin`; `steps` follow the login. */
  private def write[A](steps: Step*)(use: WikiSiteWriter => A): A =
    val fx = TestSession.loggedIn(steps*)
    try use(WikiSiteWriter(site, fx.wiki))
    finally fx.backend.assertExhausted()

  private def block(extra: (String, String)*)(reply: Reply): Step =
    Step.write(
      (Seq("action" -> "block", "user" -> Vandal, "expiry" -> "infinite", "reason" -> "Abuse") ++
        extra)*
    )(reply)

  private val blocked =
    Reply.json(
      """{"block":{"user":"ExampleVandal","userID":9,"expiry":"infinite","id":5,"reason":"Abuse"}}"""
    )

  "WikiSiteWriter.block" should "block the account for good" in {
    write(TestSession.csrf(), block()(blocked))(
      _.block(Account, hideName = false, reblock = false, "Abuse")
    ) shouldBe
      Outcome.Done
  }

  it should "replace a block that does not stop the account" in {
    write(TestSession.csrf(), block("reblock" -> "")(blocked))(
      _.block(Account, hideName = false, reblock = true, "Abuse")
    ) shouldBe Outcome.Done
    write(TestSession.csrf(), block("hidename" -> "", "reblock" -> "")(blocked))(
      _.block(Account, hideName = true, reblock = true, "Abuse")
    ) shouldBe Outcome.Done
  }

  it should "give a typed refusal as its code" in {
    write(TestSession.csrf(), block("hidename" -> "")(err("canthide", "block")))(
      _.block(Account, hideName = true, reblock = false, "Abuse")
    ) shouldBe Outcome.Refused("canthide")
  }

  it should "withhold a refusal code that is not a plain identifier" in {
    write(TestSession.csrf(), block()(err(s"odd $Street", "block")))(
      _.block(Account, hideName = false, reblock = false, "Abuse")
    ) shouldBe Outcome.Refused("withheld")
  }

  "WikiSiteWriter.blockEntry" should "find the latest block entry the operator made for the account" in {
    write(
      Step.user(
        "action" -> "query",
        "list" -> "logevents",
        "leprop" -> "ids",
        "letype" -> "block",
        "letitle" -> s"User:$Vandal",
        "leuser" -> "ExampleAdmin",
        "ledir" -> "older",
        "lelimit" -> "1"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"logevents":[{"logid":51,"pageid":0,"logpage":0}]}}"""
        )
      )
    )(_.blockEntry(Account)) shouldBe Some(LogId(51))
  }

  "WikiSiteWriter.suppress" should "hide the parts of each item with suppression, item by item" in {
    val s = Suppression(
      site,
      Kind.Revision,
      Some(PageTitle("Example page")),
      Vector(RevisionId(101), RevisionId(102)),
      Set(Part.Text, Part.Summary)
    )
    val outcomes = write(
      TestSession.csrf(),
      Step.write(
        "action" -> "revisiondelete",
        "type" -> "revision",
        "target" -> "Example page",
        "ids" -> "101|102",
        "hide" -> "comment|content",
        "suppress" -> "yes",
        "reason" -> "Personal data"
      )(
        Reply.json(
          """{"revisiondelete":{"status":"Success","target":"Example page","items":[
            |{"id":101,"status":"Success","texthidden":true,"commenthidden":true},
            |{"id":102,"errors":[{"code":"revdelete-hide-current","text":"current","type":"error"}]}
            |]}}""".stripMargin
        )
      )
    )(_.suppress(s, "Personal data"))
    def ref(id: Long) =
      ItemRef(site, Kind.Revision, RevisionId(id), None, Some(PageTitle("Example page")))
    outcomes shouldBe Vector(
      ItemOutcome(ref(101), Outcome.Done),
      ItemOutcome(ref(102), Outcome.Refused("revdelete-hide-current"))
    )
  }

  /** The wiki's siteinfo, read once per `Wiki` for its title codec. */
  private val siteinfoStep: Step =
    Step.user(
      "action" -> "query",
      "meta" -> "siteinfo",
      "siprop" -> "general|namespaces|namespacealiases|interwikimap|extensions"
    )(Reply.fixture("siteinfo", "site"))

  /** The read of the deleted revisions of `Deleted page` (namespace 0) with their timestamps. */
  private def deletedOfPage(reply: Reply): Step =
    Step.user(
      "action" -> "query",
      "list" -> "alldeletedrevisions",
      "adrprop" -> "ids|timestamp",
      "adrlimit" -> "max",
      "adrnamespace" -> "0",
      "adrfrom" -> "Deleted page",
      "adrto" -> "Deleted page"
    )(reply)

  /** The suppression of `Deleted page`'s deleted revisions of the second `stamp`. */
  private def archiveDelete(stamp: String, hide: String)(reply: Reply): Step =
    Step.write(
      "action" -> "revisiondelete",
      "type" -> "archive",
      "target" -> "Deleted page",
      "ids" -> stamp,
      "hide" -> hide,
      "suppress" -> "yes",
      "reason" -> "Personal data"
    )(reply)

  private def archiveRef(id: Long) =
    ItemRef(site, Kind.Archive, RevisionId(id), None, Some(PageTitle("Deleted page")))

  it should "hide deleted revisions by their timestamp, the id the answer names them by" in {
    // Recorded from the container: 204 and 205 were saved in one second, so revisiondelete
    // knows them as one item, `20260101000004`; 206 is not a deleted revision of the page.
    val s = Suppression(
      site,
      Kind.Archive,
      Some(PageTitle("Deleted page")),
      Vector(RevisionId(204), RevisionId(205), RevisionId(206)),
      Set(Part.Text, Part.Author)
    )
    write(
      siteinfoStep,
      deletedOfPage(Reply.fixture("oversight", "alldeletedrevisions-page")),
      TestSession.csrf(),
      archiveDelete("20260101000004", "content|user")(
        Reply.fixture("oversight", "revisiondelete-archive")
      )
    )(_.suppress(s, "Personal data")) shouldBe Vector(
      ItemOutcome(archiveRef(204), Outcome.Done),
      ItemOutcome(archiveRef(205), Outcome.Done),
      ItemOutcome(archiveRef(206), Outcome.Refused("notarchived"))
    )
  }

  it should "not hide a deleted revision that shares its second with one that is not planned" in {
    val s =
      Suppression(
        site,
        Kind.Archive,
        Some(PageTitle("Deleted page")),
        Vector(RevisionId(204)),
        Set(Part.Text)
      )
    write(siteinfoStep, deletedOfPage(Reply.fixture("oversight", "alldeletedrevisions-page")))(
      _.suppress(s, "Personal data")
    ) shouldBe Vector(ItemOutcome(archiveRef(204), Outcome.Refused("sametimestamp")))
  }

  it should "refuse every item, sending nothing, when the deleted revisions cannot be read" in {
    val s =
      Suppression(
        site,
        Kind.Archive,
        Some(PageTitle("Deleted page")),
        Vector(RevisionId(204), RevisionId(205)),
        Set(Part.Text)
      )
    write(siteinfoStep, deletedOfPage(err("permissiondenied")))(
      _.suppress(s, "Personal data")
    ) shouldBe Vector(204L, 205L).map(id =>
      ItemOutcome(archiveRef(id), Outcome.Refused("permissiondenied"))
    )
  }

  it should "refuse every item when the wiki refuses the whole request" in {
    val s =
      Suppression(
        site,
        Kind.Archive,
        Some(PageTitle("Deleted page")),
        Vector(RevisionId(204), RevisionId(205)),
        Set(Part.Author)
      )
    write(
      siteinfoStep,
      deletedOfPage(Reply.fixture("oversight", "alldeletedrevisions-page")),
      TestSession.csrf(),
      archiveDelete("20260101000004", "user")(err("permissiondenied"))
    )(_.suppress(s, "Personal data")) shouldBe Vector(204L, 205L).map(id =>
      ItemOutcome(archiveRef(id), Outcome.Refused("permissiondenied"))
    )
  }

  it should "hide a log entry's target and performer without a target of its own" in {
    val s = Suppression(site, Kind.Logging, None, Vector(LogId(43)), Set(Part.Target, Part.Author))
    write(
      TestSession.csrf(),
      Step.write(
        "action" -> "revisiondelete",
        "type" -> "logging",
        "ids" -> "43",
        "hide" -> "content|user",
        "suppress" -> "yes",
        "reason" -> "Personal data"
      )(
        Reply.json(
          """{"revisiondelete":{"status":"Success","items":[{"id":43,"status":"Success",
            |"actionhidden":true,"userhidden":true}]}}""".stripMargin
        )
      )
    )(_.suppress(s, "Personal data")) shouldBe
      Vector(ItemOutcome(ItemRef(site, Kind.Logging, LogId(43), None, None), Outcome.Done))
  }

  it should "hide only a log entry's comment when only the summary is hidden" in {
    val s = Suppression(site, Kind.Logging, None, Vector(LogId(44)), Set(Part.Summary))
    write(
      TestSession.csrf(),
      Step.write(
        "action" -> "revisiondelete",
        "type" -> "logging",
        "ids" -> "44",
        "hide" -> "comment",
        "suppress" -> "yes",
        "reason" -> "Personal data"
      )(
        Reply.json(
          """{"revisiondelete":{"status":"Success","items":[{"id":44,"status":"Success",
            |"commenthidden":true}]}}""".stripMargin
        )
      )
    )(_.suppress(s, "Personal data")) shouldBe
      Vector(ItemOutcome(ItemRef(site, Kind.Logging, LogId(44), None, None), Outcome.Done))
  }

  private def saved(newRev: Long) =
    Reply.json(
      s"""{"edit":{"result":"Success","pageid":7,"title":"Example page","contentmodel":"wikitext",
         |"oldrevid":${newRev - 1},"newrevid":$newRev,"newtimestamp":"2026-01-02T00:00:00Z"}}""".stripMargin
    )

  /** The read of page 7's current text by its id, answering it as `title`. */
  private def readPage(title: String, revId: Long, time: String, text: String): Step =
    Step.user(
      "action" -> "query",
      "pageids" -> "7",
      "prop" -> "revisions",
      "rvprop" -> "content|ids|timestamp",
      "rvslots" -> "main"
    )(Reply.json(TestSession.pageJson(title, PageId(7), RevisionId(revId), time, text)))

  /** The redacting edit of page 7, guarded by the revision read. */
  private def redacting(text: String, baseRev: Long, time: String)(reply: Reply): Step =
    Step.write(
      "action" -> "edit",
      "pageid" -> "7",
      "text" -> text,
      "summary" -> Summary,
      "baserevid" -> baseRev.toString,
      "starttimestamp" -> time,
      "nocreate" -> ""
    )(reply)

  private def readRevision(answerPageId: Long): Step =
    Step.user(
      "action" -> "query",
      "revids" -> "100",
      "prop" -> "revisions",
      "rvprop" -> "content|ids",
      "rvslots" -> "main"
    )(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"pages":[{"pageid":$answerPageId,"ns":0,
           |"title":"Example page","revisions":[{"revid":100,"parentid":0,
           |"slots":{"main":{"content":"Clean text"}}}]}]}}""".stripMargin
      )
    )

  "WikiSiteWriter.clean" should "restore a clean revision's text, guarded by the base revision" in {
    val edit = CleanEdit(
      site,
      PageId(7),
      PageTitle("Example page"),
      RevisionId(102),
      CleanKind.Restore(RevisionId(100)),
      "preview"
    )
    write(
      readRevision(7),
      TestSession.csrf(),
      Step.write(
        "action" -> "edit",
        "pageid" -> "7",
        "text" -> "Clean text",
        "summary" -> Summary,
        "baserevid" -> "102",
        "nocreate" -> ""
      )(saved(110))
    )(_.clean(edit, Summary, matcher).outcome) shouldBe Outcome.Done
  }

  it should "refuse to restore a revision of another page" in {
    val edit = CleanEdit(
      site,
      PageId(7),
      PageTitle("Example page"),
      RevisionId(102),
      CleanKind.Restore(RevisionId(100)),
      "preview"
    )
    write(readRevision(8))(_.clean(edit, Summary, matcher).outcome) shouldBe
      Outcome.Refused("otherpage")
  }

  private def undoing(rev: Long, newRev: Long) =
    Step.write(
      "action" -> "edit",
      "pageid" -> "7",
      "undo" -> rev.toString,
      "summary" -> Summary,
      "nocreate" -> ""
    )(saved(newRev))

  /** The read back of the texts of the revisions a clean edit saved before its last. */
  private def readSaved(texts: (Long, String)*): Step =
    val revisions = texts
      .map((id, text) => s"""{"revid":$id,"slots":{"main":{"content":"$text"}}}""")
      .mkString(",")
    Step.user(
      "action" -> "query",
      "revids" -> texts.map((id, _) => id).mkString("|"),
      "prop" -> "revisions",
      "rvprop" -> "content|ids",
      "rvslots" -> "main"
    )(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"pages":[{"pageid":7,"ns":0,
           |"title":"Example page","revisions":[$revisions]}]}}""".stripMargin
      )
    )

  it should "undo the account's revisions newest first, then redact what still matches" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Undo(Vector(RevisionId(103), RevisionId(105))),
        "preview"
      )
    val fx = TestSession.loggedIn(
      TestSession.csrf(),
      undoing(105, 111),
      undoing(103, 112),
      readPage("Example page", 112, "2026-01-02T00:00:02Z", s"Still at $Street"),
      redacting("Still at [removed]", 112, "2026-01-02T00:00:02Z")(saved(113)),
      readSaved(111L -> s"Between, at $Street", 112L -> s"Still at $Street")
    )
    // The undos' revisions stay in the page's history: both still carry the string, so the
    // applier suppresses their text; the redaction's, the last, is clean and current.
    WikiSiteWriter(site, fx.wiki).clean(edit, Summary, matcher) shouldBe
      CleanResult(
        Outcome.Done,
        Vector(RevisionId(111), RevisionId(112), RevisionId(113)),
        Vector(RevisionId(111), RevisionId(112))
      )
    fx.backend.assertExhausted()
    fx.sent
      .map(r => r.params.get("undo").orElse(r.params.get("text").map(_ => "redact")))
      .flatten shouldBe
      Vector("105", "103", "redact")
  }

  it should "send no redacting edit when the undone page no longer matches" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Undo(Vector(RevisionId(105))),
        "preview"
      )
    write(
      TestSession.csrf(),
      undoing(105, 111),
      readPage("Example page", 111, "2026-01-02T00:00:01Z", "Clean")
    )(_.clean(edit, Summary, matcher)) shouldBe CleanResult(Outcome.Done, Vector(RevisionId(111)))
  }

  it should "name an undo's revision that still carries the string when a later undo cleaned it" in {
    // Undoing the newer revision leaves the older one's string in the revision saved; undoing the
    // older one then cleans the page, and the first undo's revision is left in the history.
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Undo(Vector(RevisionId(103), RevisionId(105))),
        "preview"
      )
    write(
      TestSession.csrf(),
      undoing(105, 111),
      undoing(103, 112),
      readPage("Example page", 112, "2026-01-02T00:00:02Z", "Clean"),
      readSaved(111L -> s"At $Street")
    )(_.clean(edit, Summary, matcher)) shouldBe
      CleanResult(Outcome.Done, Vector(RevisionId(111), RevisionId(112)), Vector(RevisionId(111)))
  }

  it should "name the saved revisions when a later step of the clean edit is refused" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Undo(Vector(RevisionId(103), RevisionId(105))),
        "preview"
      )
    write(
      TestSession.csrf(),
      undoing(105, 111),
      Step.write(
        "action" -> "edit",
        "pageid" -> "7",
        "undo" -> "103",
        "summary" -> Summary,
        "nocreate" -> ""
      )(err("protectedpage", "edit"))
    )(_.clean(edit, Summary, matcher)) shouldBe
      CleanResult(Outcome.Refused("protectedpage"), Vector(RevisionId(111)))
  }

  it should "redact the current text, guarded by the revision it read" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Redact,
        "preview"
      )
    write(
      readPage("Example page", 105, "2026-01-01T12:00:00Z", s"At $Street."),
      TestSession.csrf(),
      redacting("At [removed].", 105, "2026-01-01T12:00:00Z")(saved(106))
    )(_.clean(edit, Summary, matcher)) shouldBe CleanResult(Outcome.Done, Vector(RevisionId(106)))
  }

  it should "refuse, sending nothing, when the page was moved since the plan" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Redact,
        "preview"
      )
    write(readPage("Moved page", 105, "2026-01-01T12:00:00Z", s"At $Street."))(
      _.clean(edit, Summary, matcher).outcome
    ) shouldBe Outcome.Refused("moved")
  }

  it should "refuse, sending nothing, when the current text no longer matches" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Redact,
        "preview"
      )
    write(readPage("Example page", 106, "2026-01-01T12:00:00Z", "Clean now"))(
      _.clean(edit, Summary, matcher).outcome
    ) shouldBe Outcome.Refused("nochange")
  }

  it should "read the page again after an edit conflict" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Redact,
        "preview"
      )
    write(
      readPage("Example page", 105, "2026-01-01T12:00:00Z", s"At $Street."),
      TestSession.csrf(),
      redacting("At [removed].", 105, "2026-01-01T12:00:00Z")(err("editconflict", "edit")),
      readPage("Example page", 106, "2026-01-01T12:10:00Z", s"At $Street, again."),
      redacting("At [removed], again.", 106, "2026-01-01T12:10:00Z")(saved(107))
    )(_.clean(edit, Summary, matcher).outcome) shouldBe Outcome.Done
  }

  it should "redact the current text when later edits conflict with the undo" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(106),
        CleanKind.Undo(Vector(RevisionId(105))),
        "preview"
      )
    write(
      TestSession.csrf(),
      Step.write(
        "action" -> "edit",
        "pageid" -> "7",
        "undo" -> "105",
        "summary" -> Summary,
        "nocreate" -> ""
      )(err("undofailure", "edit")),
      readPage("Example page", 106, "2026-01-02T00:00:01Z", s"At $Street, edited later."),
      redacting("At [removed], edited later.", 106, "2026-01-02T00:00:01Z")(saved(107))
    )(_.clean(edit, Summary, matcher).outcome) shouldBe Outcome.Done
  }

  it should "give any other refused undo as its code" in {
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(105),
        CleanKind.Undo(Vector(RevisionId(105))),
        "preview"
      )
    write(
      TestSession.csrf(),
      Step.write(
        "action" -> "edit",
        "pageid" -> "7",
        "undo" -> "105",
        "summary" -> Summary,
        "nocreate" -> ""
      )(err("protectedpage", "edit"))
    )(_.clean(edit, Summary, matcher).outcome) shouldBe Outcome.Refused("protectedpage")
  }

  it should "redact the current text when the wiki will not undo a revision whose text is hidden" in {
    // ApiEditPage (MediaWiki 1.43 to 1.47) answers `nosuchrevid` for an undo of a revision whose
    // text an administrator has hidden, so the undo cannot clean the page; the redaction still can.
    val edit =
      CleanEdit(
        site,
        PageId(7),
        PageTitle("Example page"),
        RevisionId(106),
        CleanKind.Undo(Vector(RevisionId(105))),
        "preview"
      )
    write(
      TestSession.csrf(),
      Step.write(
        "action" -> "edit",
        "pageid" -> "7",
        "undo" -> "105",
        "summary" -> Summary,
        "nocreate" -> ""
      )(err("nosuchrevid", "edit")),
      readPage("Example page", 106, "2026-01-02T00:00:01Z", s"At $Street.\nKept edit."),
      redacting("At [removed].\nKept edit.", 106, "2026-01-02T00:00:01Z")(saved(107))
    )(_.clean(edit, Summary, matcher).outcome) shouldBe Outcome.Done
  }

  // ---- the central wiki ----

  private val GasToken = "gas-1+\\"

  private val gasTokenStep =
    Step.user("action" -> "query", "meta" -> "tokens", "type" -> "setglobalaccountstatus")(
      Reply.json(
        s"""{"batchcomplete":true,"query":{"tokens":{"setglobalaccountstatustoken":"gas-1+\\\\"}}}"""
      )
    )

  private def central[A](steps: Step*)(use: WikiCentral => A): A =
    val fx = TestSession.loggedIn(steps*)
    try use(WikiCentral(fx.wiki))
    finally fx.backend.assertExhausted()

  "WikiCentral.account" should "read the global account, its hide and its attached and unattached wikis" in {
    val account = central(
      Step.user(
        "action" -> "query",
        "meta" -> "globaluserinfo",
        "guiuser" -> Vandal,
        "guiprop" -> "editcount|merged|unattached"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"globaluserinfo":{"home":"examplewiki","id":1001,
            |"registration":"2020-01-02T03:04:05Z","name":"ExampleVandal","locked":true,
            |"hidden":true,
            |"merged":[{"wiki":"examplewiki","url":"https://example.org","id":9,
            | "timestamp":"2020-01-02T03:04:05Z","method":"new","editcount":40,
            | "registration":"2020-01-02T03:04:05Z"}],
            |"editcount":42,
            |"unattached":[
            | {"wiki":"specialwiki","editcount":"7","registration":"2022-03-04T05:06:07Z"},
            | {"wiki":"closedwiki","editcount":1,"registration":"2022-03-04T05:06:07Z"},
            | {"wiki":"privatewiki","editcount":1,"registration":"2022-03-04T05:06:07Z"},
            | {"wiki":"unknownwiki","editcount":1,"registration":"2022-03-04T05:06:07Z"}]
            |}}}""".stripMargin
        )
      ),
      siteMatrix
    )(_.account(Account))
    account shouldBe Some(
      GlobalAccount(
        locked = true,
        42,
        Vector(Site.wikimedia("examplewiki", "https://example.org")),
        Vector(
          Site.wikimedia("specialwiki", "https://special.example.org"),
          Site.wikimedia("closedwiki", "https://closed.example.org"),
          Site.wikimedia("privatewiki", "https://private.example.org")
        ),
        unplaced = Vector("unknownwiki"),
        hidden = true
      )
    )
  }

  private val siteMatrix =
    Step.user(
      "action" -> "sitematrix",
      "smsiteprop" -> "dbname|url",
      "smlangprop" -> "site",
      "smlimit" -> "max"
    )(
      Reply.fixture("oversight", "sitematrix")
    )

  it should "read None for a name without a global account" in {
    central(
      Step.user(
        "action" -> "query",
        "meta" -> "globaluserinfo",
        "guiuser" -> Vandal,
        "guiprop" -> "editcount|merged|unattached"
      )(Reply.json("""{"batchcomplete":true,"query":{"globaluserinfo":{"missing":true}}}"""))
    )(_.account(Account)) shouldBe None
  }

  "WikiCentral.rights" should "be the operator's rights on the central wiki" in {
    central()(_.rights) shouldBe TestSession.user.rights
  }

  private def lockStep(hide: Boolean)(reply: Reply): Step =
    Step.write(
      (Seq(
        "action" -> "setglobalaccountstatus",
        "user" -> Vandal,
        "locked" -> "lock",
        "reason" -> "Cross-wiki abuse",
        "token" -> GasToken
      ) ++ Option.when(hide)("hidden" -> "suppressed"))*
    )(reply)

  private def lockAnswer(locked: Boolean, hidden: String) =
    Reply.json(
      s"""{"setglobalaccountstatus":{"user":"ExampleVandal","locked":$locked,"hidden":"$hidden",
         |"reason":"Cross-wiki abuse"}}""".stripMargin
    )

  private def refusal(code: String, locked: Boolean, hidden: String) =
    Reply.json(
      s"""{"error":[[{"code":"$code","text":"text of $code"}]],
         |"setglobalaccountstatus":{"user":"ExampleVandal","locked":$locked,"hidden":"$hidden"}}""".stripMargin
    )

  private def reread(reply: Reply): Step =
    Step.user("action" -> "query", "meta" -> "globaluserinfo", "guiuser" -> Vandal)(reply)

  private def account(locked: Boolean, hidden: Boolean) =
    Reply.json(
      s"""{"batchcomplete":true,"query":{"globaluserinfo":{"home":"examplewiki","id":1001,
         |"registration":"2020-01-02T03:04:05Z","name":"ExampleVandal"
         |${if locked then ""","locked":true""" else ""}${
          if hidden then ""","hidden":true""" else ""
        }
         |}}}""".stripMargin
    )

  "WikiCentral.lock" should "lock and hide the account" in {
    central(gasTokenStep, lockStep(hide = true)(lockAnswer(true, "suppressed")))(
      _.lock(Account, hide = true, "Cross-wiki abuse")
    ) shouldBe Outcome.Done
  }

  it should "report a lock answered short of the asked hide" in {
    central(gasTokenStep, lockStep(hide = true)(lockAnswer(true, "lists")))(
      _.lock(Account, hide = true, "Cross-wiki abuse")
    ) shouldBe Outcome.Refused("notapplied; now locked, hidden (lists)")
  }

  it should "keep the hide level the refusal sent when the account reads hidden again" in {
    central(
      gasTokenStep,
      lockStep(hide = true)(refusal("centralauth-state-mismatch", true, "lists")),
      reread(account(locked = true, hidden = true))
    )(_.lock(Account, hide = true, "Cross-wiki abuse")) shouldBe
      Outcome.Refused("centralauth-state-mismatch; now locked, hidden (lists)")
  }

  it should "lock without a hide" in {
    central(gasTokenStep, lockStep(hide = false)(lockAnswer(true, "")))(
      _.lock(Account, hide = false, "Cross-wiki abuse")
    ) shouldBe Outcome.Done
  }

  it should "read the account again after a refusal and report what holds" in {
    central(
      gasTokenStep,
      lockStep(hide = true)(refusal("centralauth-admin-too-many-edits", false, "")),
      reread(account(locked = true, hidden = false))
    )(_.lock(Account, hide = true, "Cross-wiki abuse")) shouldBe
      Outcome.Refused("centralauth-admin-too-many-edits; now locked, not hidden")
  }

  it should "report the state sent with the refusal when the account cannot be read again" in {
    central(
      gasTokenStep,
      lockStep(hide = true)(refusal("centralauth-admin-too-many-edits", true, "")),
      reread(err("readapidenied"))
    )(_.lock(Account, hide = true, "Cross-wiki abuse")) shouldBe
      Outcome.Refused("centralauth-admin-too-many-edits; now locked, not hidden")
  }

  it should "say the state is unknown when neither tells it" in {
    central(
      gasTokenStep,
      lockStep(hide = false)(err("nosuchuser", "setglobalaccountstatus")),
      reread(Reply.json("""{"batchcomplete":true,"query":{"globaluserinfo":{"missing":true}}}"""))
    )(_.lock(Account, hide = false, "Cross-wiki abuse")) shouldBe
      Outcome.Refused("nosuchuser; state unknown")
  }
