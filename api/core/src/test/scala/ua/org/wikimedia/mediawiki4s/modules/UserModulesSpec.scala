package ua.org.wikimedia.mediawiki4s.modules

import java.time.Instant
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.{ActiveUser, UserBlock, UserLookup}
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.id.{BlockId, PageId, RevisionId, UserId}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

class UserModulesSpec extends AnyFlatSpec with Matchers:

  private val timestamp = Instant.parse("2026-01-02T03:04:05Z")
  private val standard = Vector("*", "user", "autoconfirmed")

  private def reply(name: String) = Reply.fixture("/userlists", name)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  private val everyUser = Users.identity ++ Users.editcount ++ Users.registration ++
    Users.groups ++ Users.implicitgroups ++ Users.rights ++ Users.emailable ++ Users.gender ++
    Users.block

  private val everyContribution = UserContribs.user ++ UserContribs.ids ++ UserContribs.title ++
    UserContribs.timestamp ++ UserContribs.flags ++ UserContribs.comment ++ UserContribs.size ++
    UserContribs.sizediff ++ UserContribs.tags

  private val lookupNames =
    Seq("ExampleUser", "ExampleBlocked", "NoSuchUser", "<bad>").map(UserName(_))

  private val blockNames =
    Seq("ExampleUser", "ExampleBlocked", "ExampleHidden", "ExampleBot").map(UserName(_))

  private val compositeReason = "There are multiple blocks against your account and/or IP address."

  /** A block of `lookup_1_47`: the composite one (no id) has no blocker and the composite reason.
    */
  private def blockOf(
      id: Option[BlockId],
      by: Option[UserName],
      autoblocking: Option[Boolean],
      hidden: Boolean
  ): UserBlock =
    val reason = if id.isEmpty then compositeReason else "Example reason"
    UserBlock(id, by, reason, timestamp, "infinite", autoblocking, hidden)

  "Users" should "tell found, missing and invalid users apart" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "users",
        "ususers" -> lookupNames.mkString("|"),
        "usprop" -> "blockinfo|editcount|groups"
      )(reply("lookup"))
    )
    val wiki = Wiki(TestWiki.config, backend)
    val fields = Users.identity ++ Users.editcount ++ Users.groups ++ Users.block
    val result = wiki.pager(Users.byNames(lookupNames, fields)).all
    val found = result.collect { case UserLookup.Found(row) => row }
    found.map(r => (r.userid, r.name, r.editcount, r.groups, r.block)) shouldBe Vector(
      (UserId(1001), UserName("ExampleUser"), 42L, standard, None),
      (
        UserId(1003),
        UserName("ExampleBlocked"),
        3L,
        standard,
        Some(
          UserBlock(
            Some(BlockId(5)),
            Some(UserName("ExampleAdmin")),
            "Example reason",
            timestamp,
            "infinite",
            None,
            false
          )
        )
      )
    )
    result should contain(UserLookup.MissingName(UserName("NoSuchUser")))
    result should contain(UserLookup.Invalid("<bad>"))
    result should contain(UserLookup.MissingId(UserId(999999999)))
    result should have size 5
    backend.assertExhausted()
  }

  it should "read every field of a full selection" in {
    val list = Users.byNames(lookupNames, everyUser)
    val decoded = list.decodeBatch(response(Fixtures.load("/userlists", "lookup")))
    val first = decoded.collect { case UserLookup.Found(r) => r }.head
    (first.userid, first.name, first.editcount, first.registration, first.rights) shouldBe
      (
        UserId(1001),
        "ExampleUser",
        42L,
        Some(Instant.parse("2020-01-02T03:04:05Z")),
        Vector("read", "edit")
      )
    (first.implicitgroups, first.emailable, first.gender) shouldBe (standard, true, "unknown")
  }

  it should "read a registration the wiki does not have as None" in {
    val list = Users.byNames(Seq(UserName("ExampleBot")), Users.identity ++ Users.registration)
    val decoded = list.decodeBatch(
      response(
        """{"batchcomplete":true,"query":{"users":[{"userid":1002,"name":"ExampleBot","registration":null}]}}"""
      )
    )
    decoded.collect { case UserLookup.Found(r) => (r.userid, r.registration) } shouldBe
      Vector((UserId(1002), None))
  }

  it should "send no usprop for the default selection" in {
    Users.byNames(Seq(UserName("ExampleUser"))).request.params shouldBe
      Vector("list" -> Single("users"), "ususers" -> Multi(Seq("ExampleUser")))
    Users.byNames(Seq(UserName("Example_User"))).request.params.toMap.apply("ususers") shouldBe
      Multi(Seq("Example User"))
    Users
      .byNames(Seq(UserName("A")), Users.identity ++ Users.gender ++ Users.editcount)
      .request
      .params shouldBe
      Vector(
        "list" -> Single("users"),
        "usprop" -> Multi(Seq("editcount", "gender")),
        "ususers" -> Multi(Seq("A"))
      )
    val ignored =
      UsersParams().which(UsersParams.Which.Names(Seq("A"))).prop(UsersParams.Prop.Rights)
    Users(Users.identity, ignored).request.params.map((name, _) => name) should not contain "usprop"
  }

  it should "fail inside the pager for no name and for more than 500, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val wiki = Wiki(TestWiki.config, backend)
    val none = wiki.pager(Users.byNames(Nil))
    val many = wiki.pager(Users.byNames((1 to 501).map(i => UserName(s"ExampleUser$i"))))
    (the[IllegalArgumentException] thrownBy none.all).getMessage shouldBe
      "ususers is empty: give Users.byNames at least one name"
    (the[IllegalArgumentException] thrownBy many.all).getMessage shouldBe
      "ususers has 501 names, at most 500 in one request: split them over several requests"
    Users.byNames((1 to 500).map(i => UserName(s"ExampleUser$i"))).params.size shouldBe 1
    backend.sent shouldBe empty
  }

  it should "fail loudly, naming the field, for a found user without a selected field" in {
    val list = Users.byNames(Seq(UserName("ExampleUser")), Users.identity ++ Users.editcount)
    val thrown = the[NoSuchElementException] thrownBy list.decodeBatch(
      response("""{"query":{"users":[{"userid":1001,"name":"ExampleUser"}]}}""")
    )
    thrown.getMessage should include("editcount")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """Users.byNames(Seq(UserName("A"))).decodeBatch(response("{}")).collect { case UserLookup.Found(r) => r.editcount }"""
    ).head.message should include("value editcount is not a member of")
    typeCheckErrors("Users.identity ++ Users.identity").head.message should
      include("selected twice")
    typeCheckErrors("Users.editcount ++ Users.editcount").head.message should
      include("selected twice")
  }

  "Users.toRecord" should "carry the local id and leave the global id open" in {
    val decoded = Users
      .byNames(Seq(UserName("ExampleUser")), Users.recordFields)
      .decodeBatch(response(Fixtures.load("/userlists", "lookup")))
    val rows = decoded.collect { case UserLookup.Found(row) => row }
    Users.toRecord(rows.head) shouldBe AccountRecord(
      UserName("ExampleUser"),
      Some(UserId(1001)),
      None,
      Some(Instant.parse("2020-01-02T03:04:05Z")),
      Some(42L)
    )
  }

  it should "give no registration date for an account without one" in {
    val rows = Users
      .byNames(Seq(UserName("ExampleBot")), Users.recordFields)
      .decodeBatch(
        response(
          """{"query":{"users":[{"userid":1002,"name":"ExampleBot","editcount":7,"registration":null}]}}"""
        )
      )
      .collect { case UserLookup.Found(row) => row }
    Users.toRecord(rows.head) shouldBe
      AccountRecord(UserName("ExampleBot"), Some(UserId(1002)), None, None, Some(7L))
  }

  it should "not accept a row of another selection" in {
    typeCheckErrors(
      """Users.toRecord(Users.identity.decode(ujson.Obj("userid" -> 1, "name" -> "A")))"""
    ).head.message should include("Required")
  }

  "AllUsers" should "decode users with the default and with a full selection" in {
    val plain = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allusers", "aulimit" -> "max")(
        reply("allusers_plain")
      )
    )
    Wiki(TestWiki.config, plain)
      .pager(AllUsers())
      .step(None)
      .items
      .map(r => (r.userid, r.name)) shouldBe Vector(
      (UserId(1001), "ExampleUser"),
      (UserId(1002), "ExampleBot")
    )
    plain.assertExhausted()

    val full = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "allusers",
        "aulimit" -> "2",
        "auwitheditsonly" -> "",
        "auactiveusers" -> "",
        "auprop" -> "editcount|groups|registration"
      )(reply("allusers"))
    )
    val module = AllUsers.active(
      Users.identity ++ Users.editcount ++ Users.groups ++ Users.registration,
      AllUsersParams().limit(2).witheditsonly()
    )
    val items = Wiki(TestWiki.config, full).pager(module).step(None).items
    items.map(_.recentActions) shouldBe Vector(3, 2)
    val first: ActiveUser[?] = items.head
    items.head.user.editcount shouldBe 42L
    items.head.user.groups.size shouldBe 3
    items(1).user.registration shouldBe Some(Instant.parse("2021-01-02T03:04:05Z"))
    first.recentActions shouldBe 3
    full.assertExhausted()
  }

  it should "read an account without a registration date as None and every shared field" in {
    val list = AllUsers(AllUsers.identity ++ AllUsers.registration ++ AllUsers.block)
    val rows = list.decodeBatch(
      response(
        """{"query":{"allusers":[{"userid":1,"name":"ExampleUser","registration":null},
          |{"userid":2,"name":"ExampleBlocked","registration":"2020-01-02T03:04:05Z","blockid":5,
          |"blockedby":"ExampleAdmin","blockedbyid":1004,"blockreason":"Example reason",
          |"blockedtimestamp":"2026-01-02T03:04:05Z","blockexpiry":"infinite"}]}}""".stripMargin
      )
    )
    rows.map(r => (r.name, r.registration, r.block.flatMap(_.id))) shouldBe
      Vector(
        ("ExampleUser", None, None),
        ("ExampleBlocked", Some(Instant.parse("2020-01-02T03:04:05Z")), Some(BlockId(5)))
      )
    list.params.map((name, _) => name).toSet shouldBe Set("aulimit", "auprop")
    list.params.toMap.apply("auprop") shouldBe Multi(Seq("blockinfo", "registration"))
  }

  it should "read an empty or absent registration as None and a timestamp as Some" in {
    val list = AllUsers(AllUsers.identity ++ AllUsers.registration)
    val rows = list.decodeBatch(
      response(
        """{"query":{"allusers":[{"userid":1,"name":"ExampleUser","registration":""},
          |{"userid":2,"name":"ExampleBot"},
          |{"userid":3,"name":"ExampleBlocked","registration":"2020-01-02T03:04:05Z"}]}}""".stripMargin
      )
    )
    rows.map(_.registration) shouldBe
      Vector(None, None, Some(Instant.parse("2020-01-02T03:04:05Z")))
    val active = AllUsers
      .active(AllUsers.identity ++ AllUsers.registration)
      .decodeBatch(
        response(
          """{"query":{"allusers":[{"userid":1,"name":"ExampleUser","registration":"","recentactions":1}]}}"""
        )
      )
    active.map(a => (a.user.registration, a.recentActions)) shouldBe Vector((None, 1))
  }

  it should "read a block by its expiry, with an absent id or blocker as None" in {
    val list = Users.byNames(Seq(UserName("A")), Users.identity ++ Users.block)
    val items = list
      .decodeBatch(
        response(
          """{"query":{"users":[
            |{"userid":1,"name":"ExampleUser"},
            |{"userid":2,"name":"ExampleBlocked","blockid":null,"blockedby":"ExampleAdmin",
            |"blockedbyid":1004,"blockreason":"Example reason",
            |"blockedtimestamp":"2026-01-02T03:04:05Z","blockexpiry":"infinite"},
            |{"userid":3,"name":"ExampleBot","blockid":6,"blockedby":"","blockedbyid":0,
            |"blockreason":"","blockedtimestamp":"2026-01-02T03:04:05Z","blockexpiry":"2027-01-02T03:04:05Z"},
            |{"userid":4,"name":"ExampleVandal","blockedby":"ExampleAdmin","blockedbyid":1004,
            |"blockreason":"","blockedtimestamp":"2026-01-02T03:04:05Z","blockexpiry":"infinite"}]}}""".stripMargin
        )
      )
      .collect { case UserLookup.Found(r) => r.block }
    items shouldBe Vector(
      None,
      Some(
        UserBlock(
          None,
          Some(UserName("ExampleAdmin")),
          "Example reason",
          timestamp,
          "infinite",
          None,
          false
        )
      ),
      Some(UserBlock(Some(BlockId(6)), None, "", timestamp, "2027-01-02T03:04:05Z", None, false)),
      Some(UserBlock(None, Some(UserName("ExampleAdmin")), "", timestamp, "infinite", None, false))
    )
  }

  it should "read the autoblocking and hidden flags of MediaWiki 1.47's block details" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "users",
        "ususers" -> blockNames.mkString("|"),
        "usprop" -> "blockinfo"
      )(reply("lookup_1_47"))
    )
    val found = Wiki(TestWiki.config, backend)
      .pager(Users.byNames(blockNames, Users.identity ++ Users.block))
      .all
      .collect { case UserLookup.Found(r) => (r.name, r.block) }
    found shouldBe Vector(
      ("ExampleUser", None),
      (
        "ExampleBlocked",
        Some(blockOf(Some(BlockId(5)), Some(UserName("ExampleAdmin")), Some(true), false))
      ),
      (
        "ExampleHidden",
        Some(blockOf(Some(BlockId(7)), Some(UserName("ExampleAdmin")), Some(false), true))
      ),
      ("ExampleBot", Some(blockOf(None, None, None, false)))
    )
    backend.assertExhausted()
  }

  it should "read the same flags in AllUsers' rows" in {
    val users = ujson.read(Fixtures.load("/userlists", "lookup_1_47"))("query")("users")
    val rows = AllUsers(AllUsers.identity ++ AllUsers.block).decodeBatch(
      response(ujson.write(ujson.Obj("query" -> ujson.Obj("allusers" -> users))))
    )
    rows.map(r => r.block.map(b => (b.autoblocking, b.hidden))) shouldBe Vector(
      None,
      Some((Some(true), false)),
      Some((Some(false), true)),
      Some((None, false))
    )
  }

  it should "read the block details of MediaWiki 1.43, which lack both flags, as None and false" in {
    val decoded = Users
      .byNames(lookupNames, Users.identity ++ Users.block)
      .decodeBatch(response(Fixtures.load("/userlists", "lookup")))
    decoded.collect { case UserLookup.Found(r) =>
      r.block.map(b => (b.autoblocking, b.hidden))
    } shouldBe
      Vector(None, Some((None, false)))
  }

  it should "send tempexpired and read MediaWiki 1.47's expiry of a temporary account" in {
    val names = Seq("ExampleUser", "~2026-1", "~2026-2").map(UserName(_))
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "users",
        "ususers" -> names.mkString("|"),
        "usprop" -> "tempexpired"
      )(reply("tempexpired_1_47"))
    )
    val found = Wiki(TestWiki.config, backend)
      .pager(Users.byNames(names, Users.identity ++ Users.tempexpired))
      .all
      .collect { case UserLookup.Found(r) => (r.name, r.tempexpired) }
    found shouldBe Vector(("ExampleUser", None), ("~2026-1", Some(false)), ("~2026-2", Some(true)))
    backend.assertExhausted()
  }

  it should "send tempexpired as auprop and read it in AllUsers' rows" in {
    val list = AllUsers(AllUsers.identity ++ AllUsers.tempexpired)
    list.params.toMap.apply("auprop") shouldBe Multi(Seq("tempexpired"))
    val users = ujson.read(Fixtures.load("/userlists", "tempexpired_1_47"))("query")("users")
    val rows = list.decodeBatch(
      response(ujson.write(ujson.Obj("query" -> ujson.Obj("allusers" -> users))))
    )
    rows.map(_.tempexpired) shouldBe Vector(None, Some(false), Some(true))
  }

  it should "read an answer without tempexpired, a wiki before 1.46, as None" in {
    val decoded = Users
      .byNames(lookupNames, Users.identity ++ Users.tempexpired)
      .decodeBatch(response(Fixtures.load("/userlists", "lookup")))
    decoded.collect { case UserLookup.Found(r) => r.tempexpired } shouldBe Vector(None, None)
    val rows = AllUsers(AllUsers.identity ++ AllUsers.tempexpired)
      .decodeBatch(response(Fixtures.load("/userlists", "allusers")))
    rows.map(_.tempexpired) shouldBe Vector(None, None)
  }

  it should "fail naming the list and the key for an invalid or missing item without it" in {
    val list = Users.byNames(Seq(UserName("A")))
    val invalid = the[IllegalArgumentException] thrownBy
      list.decodeBatch(response("""{"query":{"users":[{"invalid":true}]}}"""))
    invalid.getMessage should (include("users") and include("name"))
    val missing = the[IllegalArgumentException] thrownBy
      list.decodeBatch(response("""{"query":{"users":[{"missing":true}]}}"""))
    missing.getMessage shouldBe """users: key userid is absent in {"missing":true}"""
  }

  it should "follow the continuation" in {
    val params = Seq("action" -> "query", "list" -> "allusers", "aulimit" -> "max")
    val backend = ScriptedBackend.sync(
      Step.api(params*)(reply("allusers_plain")),
      Step.api((params ++ Seq("aufrom" -> "x", "continue" -> "-||"))*)(
        Reply.json("""{"batchcomplete":true,"query":{"allusers":[]}}""")
      )
    )
    Wiki(TestWiki.config, backend).pager(AllUsers()).all should have size 2
    backend.assertExhausted()
  }

  it should "give no users and surface the warning on a wiki without the module" in {
    val backend = ScriptedBackend.sync(
      Step.api("action" -> "query", "list" -> "allusers", "aulimit" -> "max")(
        Reply.fixture("/warnings", "unrecognizedvalues")
      )
    )
    val batch = Wiki(TestWiki.config, backend).pager(AllUsers()).step(None)
    batch.items shouldBe empty
    batch.next shouldBe None
    batch.warnings.map(_.code) shouldBe List("unrecognizedvalues")
    backend.assertExhausted()
  }

  it should "send active users with a limit unless the params have one" in {
    AllUsers.active(Users.identity).params shouldBe
      Vector("aulimit" -> Single("max"), "auactiveusers" -> Flag)
    AllUsers.active(Users.identity, AllUsersParams().limit(3)).params.toMap.get("aulimit") shouldBe
      Some(Single("3"))
  }

  it should "fail loudly for an active user without recent actions and for a missing field" in {
    val thrown = the[NoSuchElementException] thrownBy AllUsers
      .active(Users.identity)
      .decodeBatch(response("""{"query":{"allusers":[{"userid":1,"name":"ExampleUser"}]}}"""))
    thrown.getMessage should include("recentactions")
    val missing = the[NoSuchElementException] thrownBy AllUsers(Users.identity ++ Users.editcount)
      .decodeBatch(response("""{"query":{"allusers":[{"userid":1,"name":"ExampleUser"}]}}"""))
    missing.getMessage should include("editcount")
  }

  it should "not compile a read of a field that was not selected" in {
    typeCheckErrors("AllUsers().decodeBatch(response(\"{}\")).head.editcount").head.message should
      include("value editcount is not a member of")
    typeCheckErrors(
      "AllUsers.active(Users.identity).decodeBatch(response(\"{}\")).head.user.groups"
    ).head.message should include("value groups is not a member of")
    typeCheckErrors("AllUsers.editcount ++ Users.editcount").head.message should
      include("selected twice")
  }

  "UserContribs" should "decode the selected fields" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "list" -> "usercontribs",
        "ucuser" -> "ExampleUser",
        "uclimit" -> "max",
        "ucprop" -> "comment|flags|ids|size|sizediff|tags|timestamp|title"
      )(reply("contribs"))
    )
    val rows = Wiki(TestWiki.config, backend)
      .pager(UserContribs.byUser(UserName("ExampleUser"), everyContribution))
      .step(None)
      .items
    rows.map(r =>
      (r.userid, r.user, r.pageid, r.revid, r.parentid, r.ns, r.title, r.timestamp)
    ) shouldBe Vector(
      (
        Some(UserId(1001)),
        UserTarget.Name(UserName("ExampleUser")),
        PageId(101),
        RevisionId(5002),
        Some(RevisionId(5000)),
        0,
        "Example page",
        timestamp
      ),
      (
        Some(UserId(1001)),
        UserTarget.Name(UserName("ExampleUser")),
        PageId(102),
        RevisionId(5001),
        None,
        1,
        "Talk:Example page",
        Instant.parse("2026-01-01T03:04:05Z")
      )
    )
    rows.map(r =>
      (r.newpage, r.minor, r.top, r.comment, r.commenthidden, r.bytes, r.sizediff, r.tags)
    ) shouldBe
      Vector(
        (false, true, true, Some("Example edit"), false, Some(120L), Some(100L), Vector.empty),
        (
          true,
          false,
          false,
          Some("Example edit two"),
          false,
          Some(20L),
          Some(20L),
          Vector("mw-undo")
        )
      )
    backend.assertExhausted()
  }

  it should "send the default selection's props explicitly" in {
    UserContribs.byUser(UserName("ExampleUser")).request.params shouldBe
      Vector(
        "list" -> Single("usercontribs"),
        "ucprop" -> Multi(Seq("comment", "flags", "ids", "size", "timestamp", "title")),
        "ucuser" -> Multi(Seq("ExampleUser")),
        "uclimit" -> Single("max")
      )
    UserContribs
      .byUser(UserName("ExampleUser"), UserContribs.user)
      .request
      .params
      .map((name, _) => name) shouldBe
      Vector("list", "ucuser", "uclimit")
    val ignored =
      UserContribsParams(UserContribsParams.By.Users(Seq(UserName("A"))))
        .limit(5)
        .prop(UserContribsParams.Prop.Tags)
    UserContribs(UserContribs.user ++ UserContribs.ids, ignored).request.params shouldBe
      Vector(
        "list" -> Single("usercontribs"),
        "ucprop" -> Multi(Seq("ids")),
        "ucuser" -> Multi(Seq("A")),
        "uclimit" -> Single("5")
      )
  }

  it should "read the userid 0 of an unregistered (IP) contributor as None and its user as an address" in {
    UserContribs
      .byUser(UserName("192.0.2.1"), UserContribs.user)
      .decodeBatch(
        response(
          """{"query":{"usercontribs":[{"userid":0,"user":"192.0.2.1"},{"userid":1001,"user":"Example_User"},{"userid":0,"user":"imported>Example"}]}}"""
        )
      )
      .map(r => (r.userid, r.user)) shouldBe
      Vector(
        (None, UserTarget.Ip("192.0.2.1")),
        (Some(UserId(1001)), UserTarget.Name(UserName("Example User"))),
        (None, UserTarget.Interwiki("imported>Example"))
      )
  }

  it should "read a temporary account as a name, since the answer has no flag for it" in {
    UserContribs
      .byUser(UserName("~2026-12345-6"), UserContribs.user)
      .decodeBatch(
        response("""{"query":{"usercontribs":[{"userid":2002,"user":"~2026-12345-6"}]}}""")
      )
      .map(_.user) shouldBe Vector(UserTarget.Name(UserName("~2026-12345-6")))
  }

  it should "read a hidden comment as None and keep the rest" in {
    val list =
      UserContribs.byUser(UserName("ExampleUser"), UserContribs.user ++ UserContribs.comment)
    list
      .decodeBatch(
        response(
          """{"batchcomplete":true,"query":{"usercontribs":[{"userid":1001,"user":"ExampleUser","commenthidden":true}]}}"""
        )
      )
      .map(r => (r.userid, r.user, r.comment, r.commenthidden)) shouldBe
      Vector((Some(UserId(1001)), UserTarget.Name(UserName("ExampleUser")), None, true))
  }

  it should "read a size the wiki does not have as None, and a flag it leaves out as false" in {
    val list = UserContribs.byUser(
      UserName("ExampleUser"),
      UserContribs.user ++ UserContribs.size ++ UserContribs.flags
    )
    list
      .decodeBatch(
        response("""{"query":{"usercontribs":[{"userid":1001,"user":"ExampleUser"}]}}""")
      )
      .map(r => (r.bytes, r.newpage, r.minor, r.top)) shouldBe Vector((None, false, false, false))
  }

  it should "fail loudly, naming the field, for a row without a selected field" in {
    val thrown = the[NoSuchElementException] thrownBy UserContribs
      .byUser(UserName("ExampleUser"), UserContribs.user ++ UserContribs.ids)
      .decodeBatch(
        response("""{"query":{"usercontribs":[{"userid":1001,"user":"ExampleUser"}]}}""")
      )
    thrown.getMessage should include("pageid")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      "UserContribs.byUser(UserName(\"A\"), UserContribs.user).decodeBatch(response(\"{}\")).head.title"
    ).head.message should include("value title is not a member of")
    typeCheckErrors(
      "UserContribs.byUser(UserName(\"A\")).decodeBatch(response(\"{}\")).head.tags"
    ).head.message should
      include("value tags is not a member of")
    typeCheckErrors("UserContribs.user ++ UserContribs.user").head.message should
      include("selected twice")
    typeCheckErrors("UserContribs.default ++ UserContribs.ids").head.message should
      include("selected twice")
  }

  "AllUsers" should "refuse a property only list=users knows inside F, sending nothing" in {
    val backend = ScriptedBackend.sync()
    val pager = Wiki(TestWiki.config, backend).pager(AllUsers(Users.identity ++ Users.emailable))
    val message = (the[IllegalArgumentException] thrownBy pager.all).getMessage
    message should startWith("query+allusers: auprop has no value emailable, ")
    backend.sent shouldBe empty
    backend.assertExhausted()
  }
