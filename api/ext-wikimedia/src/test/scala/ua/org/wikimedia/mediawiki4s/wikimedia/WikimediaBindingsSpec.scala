package ua.org.wikimedia.mediawiki4s.wikimedia

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki}
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, ParamValue, Pipeline}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.modules.{
  BindingStyle,
  BindingSupport,
  DeclaredKeyUses,
  IdKeyCheck,
  ModuleMeta,
  ModuleUnavailable,
  SetSnapshot
}
import ua.org.wikimedia.mediawiki4s.query.{ListModule, PageResult, PropModule}
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.wikimedia.model.{
  FilterRef,
  ImageSource,
  LocalBlock,
  MergedAccount,
  UnattachedAccount
}

import java.nio.file.Path
import java.time.Instant
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.{
  AbuseFilterId,
  AbuseLogId,
  GlobalUserId,
  PageId,
  RevisionId,
  UserId
}
import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** The response sides of the Wikimedia pack, scripted on hand-built answers whose keys follow the
  * extensions' PHP source (CentralAuth `ApiQueryGlobalUserInfo`, GlobalUsage `ApiQueryGlobalUsage`,
  * PageImages `ApiQueryPageImages`, TextExtracts `ApiQueryExtracts`).
  */
class WikimediaBindingsSpec extends AnyFlatSpec with Matchers:

  private val snapshot = SetSnapshot("wikimedia")

  private def wiki(backend: ScriptedBackend[Identity]) = Wiki(TestWiki.config, backend)

  private def response(json: String): ApiResponse = ApiResponse(ujson.read(json), Nil, None, true)

  private def obj(json: String): ujson.Obj = ujson.read(json).obj

  private def at(text: String) = Instant.parse(text)

  private val unrecognized =
    """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x","data":{"values":["%s"]},"module":"query"}],"query":{}}"""

  // GlobalUserInfo

  private def gui(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq("action" -> "query", "meta" -> "globaluserinfo", "guiuser" -> "ExampleUser") ++ pairs*
    )(reply)

  private val everyGlobal = GlobalUserInfo.identity ++ GlobalUserInfo.groups ++
    GlobalUserInfo.rights ++ GlobalUserInfo.merged ++ GlobalUserInfo.unattached ++
    GlobalUserInfo.editcount

  private val identityJson =
    """"home":"examplewiki","id":1001,"registration":"2020-01-02T03:04:05Z","name":"ExampleUser""""

  "GlobalUserInfo" should "decode a global account with its local accounts" in {
    val backend = ScriptedBackend.sync(
      gui("guiprop" -> "editcount|groups|merged|rights|unattached")(
        Reply.fixture("/wikimedia", "globaluserinfo")
      )
    )
    val u = wiki(backend).call(GlobalUserInfo.byName(UserName("ExampleUser"), everyGlobal)).get
    (u.id, u.name, u.home, u.registration, u.locked, u.hidden, u.editcount) shouldBe
      (
        GlobalUserId(1001),
        "ExampleUser",
        Some("examplewiki"),
        at("2020-01-02T03:04:05Z"),
        false,
        false,
        42L
      )
    (u.groups, u.rights) shouldBe (Vector.empty, Vector.empty)
    u.merged shouldBe Vector(
      MergedAccount(
        "examplewiki",
        "https://example.org",
        UserId(5001),
        at("2020-01-02T03:04:05Z"),
        Some("new"),
        40L,
        at("2020-01-02T03:04:05Z"),
        Vector("sysop"),
        None
      ),
      MergedAccount(
        "example2wiki",
        "https://two.example.org",
        UserId(5002),
        at("2021-02-03T04:05:06Z"),
        Some("login"),
        2L,
        at("2021-02-03T04:05:06Z"),
        Vector.empty,
        Some(LocalBlock("infinity", "Example reason"))
      )
    )
    u.unattached shouldBe Vector(
      UnattachedAccount("example3wiki", 7L, at("2022-03-04T05:06:07Z"), Vector.empty, None)
    )
    backend.assertExhausted()
  }

  it should "offer in one selection what an oversight check reads" in {
    val oversight = GlobalUserInfo.identity ++ GlobalUserInfo.editcount ++
      GlobalUserInfo.merged ++ GlobalUserInfo.unattached
    val row = GlobalUserInfo(oversight, GlobalUserInfoParams().user(UserName("ExampleUser")))
      .decode(response(Fixtures.load("/wikimedia", "globaluserinfo")))
      .get
    (row.locked, row.hidden, row.editcount) shouldBe (false, false, 42L)
    (row.merged.map(_.wiki), row.unattached.map(_.wiki)) shouldBe
      (Vector("examplewiki", "example2wiki"), Vector("example3wiki"))
  }

  it should "read the flags, and an account without a home wiki, an attachment method or groups" in {
    val answer = response(
      """{"batchcomplete":true,"query":{"globaluserinfo":{"home":null,"id":1002,""" +
        """"registration":"2020-01-02T03:04:05Z","name":"ExampleBot","locked":true,"hidden":true,""" +
        """"merged":[{"wiki":"examplewiki","url":"https://example.org","id":5003,""" +
        """"timestamp":"2020-01-02T03:04:05Z","method":null,"editcount":0,""" +
        """"registration":"2020-01-02T03:04:05Z"}]}}}"""
    )
    val row = GlobalUserInfo(
      GlobalUserInfo.identity ++ GlobalUserInfo.merged,
      GlobalUserInfoParams().user(UserName("ExampleBot"))
    ).decode(answer).get
    (row.home, row.locked, row.hidden) shouldBe (None, true, true)
    row.merged.map(a => (a.method, a.groups, a.blocked)) shouldBe Vector((None, Vector.empty, None))
    val homeless = response(
      """{"query":{"globaluserinfo":{"id":1002,"registration":"2020-01-02T03:04:05Z","name":"ExampleBot"}}}"""
    )
    GlobalUserInfo(GlobalUserInfo.identity, GlobalUserInfoParams())
      .decode(homeless)
      .get
      .home shouldBe
      None
  }

  it should "give None for a name without a global account" in {
    val backend = ScriptedBackend.sync(
      gui()(Reply.json("""{"batchcomplete":true,"query":{"globaluserinfo":{"missing":true}}}"""))
    )
    wiki(backend).call(GlobalUserInfo.byName(UserName("ExampleUser"))) shouldBe None
    backend.assertExhausted()
  }

  it should "send the account's name with a space for each underscore" in {
    GlobalUserInfo.byName(UserName("Example_User")).request.params.toMap.get("guiuser") shouldBe
      Some(Single("Example User"))
  }

  it should "send no guiprop for the default selection and the sorted selection otherwise" in {
    val backend = ScriptedBackend.sync(
      gui()(Reply.json(s"""{"batchcomplete":true,"query":{"globaluserinfo":{$identityJson}}}""")),
      gui("guiprop" -> "editcount|merged")(
        Reply.json(
          s"""{"batchcomplete":true,"query":{"globaluserinfo":{$identityJson,"merged":[],"editcount":3}}}"""
        )
      )
    )
    val w = wiki(backend)
    w.call(GlobalUserInfo.byName(UserName("ExampleUser"))).map(u => (u.id, u.home)) shouldBe
      Some((GlobalUserId(1001), Some("examplewiki")))
    val call = GlobalUserInfo.byName(
      UserName("ExampleUser"),
      GlobalUserInfo.identity ++ GlobalUserInfo.merged ++ GlobalUserInfo.editcount
    )
    w.call(call).map(u => (u.merged, u.editcount)) shouldBe Some((Vector.empty, 3L))
    backend.assertExhausted()
  }

  it should "fail with ModuleUnavailable on a wiki without CentralAuth" in {
    val backend = ScriptedBackend.sync(
      gui("guiprop" -> "editcount|merged")(Reply.json(unrecognized.format("globaluserinfo")))
    )
    val call = GlobalUserInfo.byName(
      UserName("ExampleUser"),
      GlobalUserInfo.identity ++ GlobalUserInfo.merged ++ GlobalUserInfo.editcount
    )
    the[ModuleUnavailable] thrownBy wiki(backend).call(call) shouldBe
      ModuleUnavailable("query+globaluserinfo")
    backend.assertExhausted()
  }

  it should "fail loudly, naming the field, for an account without a selected field" in {
    val fields = GlobalUserInfo.identity ++ GlobalUserInfo.editcount ++ GlobalUserInfo.merged
    val call = GlobalUserInfo(fields, GlobalUserInfoParams().user(UserName("ExampleUser")))
    val noCount = the[NoSuchElementException] thrownBy call.decode(
      response(s"""{"query":{"globaluserinfo":{$identityJson,"merged":[]}}}""")
    )
    noCount.getMessage should include("editcount")
    val noWiki = the[IllegalArgumentException] thrownBy call.decode(
      response(
        s"""{"query":{"globaluserinfo":{$identityJson,"editcount":1,"merged":[{"url":"https://example.org"}]}}}"""
      )
    )
    noWiki.getMessage should (include("field merged") and include("key wiki is absent"))
    val noAnswer = the[IllegalArgumentException] thrownBy call.decode(response("""{"query":{}}"""))
    noAnswer.getMessage should include("globaluserinfo")
    val account = """{"wiki":"examplewiki","url":"https://example.org"}"""
    val noId = the[IllegalArgumentException] thrownBy call.decode(
      response(
        s"""{"query":{"globaluserinfo":{$identityJson,"editcount":1,"merged":[$account]}}}"""
      )
    )
    noId.getMessage shouldBe s"globaluserinfo: key merged[].id is absent in $account"
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors(
      """GlobalUserInfo.byName(UserName("A")).decode(response("{}")).get.editcount"""
    ).head.message should include("value editcount is not a member of")
    typeCheckErrors(
      """GlobalUserInfo.byName(UserName("A"), GlobalUserInfo.merged).decode(response("{}")).get.unattached"""
    ).head.message should include("value unattached is not a member of")
    typeCheckErrors("GlobalUserInfo.identity ++ GlobalUserInfo.identity").head.message should
      include("selected twice")
    typeCheckErrors("GlobalUserInfo.recordFields ++ GlobalUserInfo.editcount").head.message should
      include("selected twice")
  }

  "GlobalUserInfo.toRecord" should "carry the global id and leave the local id open" in {
    val row = GlobalUserInfo.recordFields.decode(
      obj(
        """{"home":"examplewiki","id":7001,"registration":"2020-01-02T03:04:05Z","name":"ExampleUser","editcount":420}"""
      )
    )
    GlobalUserInfo.toRecord(row) shouldBe
      AccountRecord(
        UserName("ExampleUser"),
        None,
        Some(GlobalUserId(7001)),
        Some(at("2020-01-02T03:04:05Z")),
        Some(420L)
      )
  }

  it should "not accept a row of another selection" in {
    typeCheckErrors(
      """GlobalUserInfo.toRecord(GlobalUserInfo.identity.decode(ujson.Obj()))"""
    ).head.message should include("Required")
  }

  // The three props

  "the three props" should "name their modules and send their limits" in {
    (GlobalUsage().name, PageImages().name, Extracts().name) shouldBe
      ("globalusage", "pageimages", "extracts")
    GlobalUsage().params shouldBe
      Vector("guprop" -> Multi(Seq("url")), "gulimit" -> Single("max"))
    PageImages().params shouldBe
      Vector("piprop" -> Multi(Seq("name", "thumbnail")), "pilimit" -> Single("max"))
    Extracts().params shouldBe Vector("exlimit" -> Single("max"))
    Extracts(ExtractsParams().intro().plaintext()).params shouldBe
      Vector("exintro" -> Flag, "explaintext" -> Flag, "exlimit" -> Single("max"))
    GlobalUsage(GlobalUsage.page, GlobalUsageParams().limit(2)).params shouldBe
      Vector("gulimit" -> Single("2"))
    PageImages(PageImages.original, PageImagesParams().limit(5)).params shouldBe
      Vector("piprop" -> Multi(Seq("original")), "pilimit" -> Single("5"))
    Extracts(ExtractsParams().limit(3)).params shouldBe Vector("exlimit" -> Single("3"))
  }

  private val everyImage = PageImages.name ++ PageImages.thumbnail ++ PageImages.original
  private val everyUse =
    GlobalUsage.page ++ GlobalUsage.url ++ GlobalUsage.pageid ++ GlobalUsage.namespace

  private val propTitles = Seq("File:Example.jpg", "Example page", "Missing page")

  it should "decode a row per page in one query" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "pageimages|extracts|globalusage",
        "titles" -> propTitles.mkString("|"),
        "piprop" -> "name|original|thumbnail",
        "pithumbsize" -> "100",
        "pilimit" -> "max",
        "exintro" -> "",
        "explaintext" -> "",
        "exlimit" -> "max",
        "guprop" -> "namespace|pageid|url",
        "gulimit" -> "max"
      )(Reply.fixture("/wikimedia", "pageprops"))
    )
    val results = wiki(backend).query
      .titles(propTitles.map(PageTitle(_)))
      .prop(PageImages(everyImage, PageImagesParams().thumbsize(100L)))
      .prop(Extracts(ExtractsParams().intro().plaintext()))
      .prop(GlobalUsage(everyUse))
      .pages
      .all
    val rows = results.collect { case PageResult.Found(id, _, _, r, _) => id -> r }.toMap
    val file = rows(PageId(101))
    (file.pageimages.pageimage, file.pageimages.thumbnail, file.pageimages.original) shouldBe
      (
        Some(FileName("Example.jpg")),
        Some(
          ImageSource(
            "https://upload.example.org/thumb/Example.jpg/100px-Example.jpg",
            Some(100),
            Some(75)
          )
        ),
        Some(ImageSource("https://upload.example.org/Example.jpg", Some(800), Some(600)))
      )
    file.globalusage.map(u => (u.title, u.wiki, u.url, u.pageid, u.ns)) shouldBe Vector(
      (
        PageTitle("Example_page"),
        "en.example.org",
        Some("https://en.example.org/wiki/Example_page"),
        PageId(201),
        Namespace.Main
      ),
      (
        PageTitle("Project:Example_two"),
        "uk.example.org",
        Some("https://uk.example.org/wiki/Project:Example_two"),
        PageId(202),
        Namespace.Project
      )
    )
    file.extracts shouldBe None
    val page = rows(PageId(102))
    page.extracts shouldBe Some("Example extract.")
    (page.pageimages.pageimage, page.pageimages.thumbnail, page.pageimages.original) shouldBe
      (None, None, None)
    page.globalusage shouldBe Vector.empty
    results should contain(PageResult.Missing(Some(PageTitle("Missing page")), None))
    backend.assertExhausted()
  }

  it should "read a use sent with numbers, and an empty url as None" in {
    val page = obj(
      """{"pageid":101,"ns":6,"title":"File:Example.jpg","globalusage":[{"title":"Example_page","wiki":"en.example.org","url":"","pageid":201,"ns":0}]}"""
    )
    GlobalUsage(everyUse).decode(page).map(u => (u.url, u.pageid, u.ns)) shouldBe
      Vector((None, PageId(201), Namespace.Main))
  }

  it should "read an extract beyond the limit, and a page without one, as None" in {
    Extracts().decode(obj("""{"pageid":102,"ns":0,"title":"Example page"}""")) shouldBe None
    Extracts().decode(
      obj("""{"pageid":101,"ns":6,"title":"File:Example.jpg","extract":""}""")
    ) shouldBe
      None
  }

  it should "read an unknown image size as None, and an image without an address as no image" in {
    val page = (images: String) =>
      PageImages(everyImage).decode(
        obj(s"""{"pageid":103,"ns":6,"title":"File:Example.ogg",$images}""")
      )
    val sound = page(
      """"pageimage":"Example.ogg","original":{"source":"https://upload.example.org/Example.ogg","width":0,"height":0}"""
    )
    (sound.pageimage, sound.original) shouldBe
      (
        Some(FileName("Example.ogg")),
        Some(ImageSource("https://upload.example.org/Example.ogg", None, None))
      )
    val unexpanded = page(
      """"pageimage":"Example.ogg","thumbnail":{"source":null,"width":50,"height":50},"original":{"source":null,"width":0,"height":0}"""
    )
    (unexpanded.pageimage, unexpanded.thumbnail, unexpanded.original) shouldBe
      (Some(FileName("Example.ogg")), None, None)
  }

  it should "fail with ModuleUnavailable on a wiki without GlobalUsage" in {
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "prop" -> "globalusage",
        "titles" -> propTitles.mkString("|"),
        "guprop" -> "url",
        "gulimit" -> "max"
      )(Reply.json(unrecognized.format("globalusage")))
    )
    val pages = wiki(backend).query.titles(propTitles.map(PageTitle(_))).prop(GlobalUsage()).pages
    the[ModuleUnavailable] thrownBy pages.all shouldBe ModuleUnavailable("query+globalusage")
    backend.assertExhausted()
  }

  it should "read a namespace sent as a string or as a number" in {
    GlobalUsage(GlobalUsage.namespace)
      .decode(
        obj(
          """{"globalusage":[{"title":"A","wiki":"en.example.org","ns":"6"},{"title":"B","wiki":"en.example.org","ns":100}]}"""
        )
      )
      .map(_.ns) shouldBe Vector(Namespace.File, Namespace(100))
  }

  it should "fail loudly, naming the field, for a row without a selected field or a malformed one" in {
    val noPageId = the[NoSuchElementException] thrownBy GlobalUsage(everyUse).decode(
      obj(
        """{"globalusage":[{"title":"Example_page","wiki":"en.example.org","url":"","ns":"0"}]}"""
      )
    )
    noPageId.getMessage should include("field pageid")
    val noWidth = the[IllegalArgumentException] thrownBy PageImages(everyImage).decode(
      obj("""{"thumbnail":{"source":"https://upload.example.org/a.jpg","height":75}}""")
    )
    noWidth.getMessage should (include("field thumbnail") and include("key width is absent"))
    val notText = the[IllegalArgumentException] thrownBy Extracts().decode(obj("""{"extract":5}"""))
    notText.getMessage should include("extract")
    val failed = the[DecodeError] thrownBy {
      val backend = ScriptedBackend.sync(
        Step.api(
          "action" -> "query",
          "prop" -> "globalusage",
          "titles" -> "File:Example.jpg",
          "guprop" -> "pageid",
          "gulimit" -> "max"
        )(
          Reply.json(
            """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":6,"title":"File:Example.jpg","globalusage":[{"title":"A","wiki":"en.example.org"}]}]}}"""
          )
        )
      )
      wiki(backend).query
        .titles(Seq(PageTitle("File:Example.jpg")))
        .prop(GlobalUsage(GlobalUsage.page ++ GlobalUsage.pageid))
        .pages
        .all
    }
    failed.getMessage should
      (include("prop globalusage") and include("field pageid: key pageid is absent"))
  }

  it should "refuse a caller's continue inside F, naming it" in {
    val refused = Seq(
      () => GlobalUsage(GlobalUsage.page, GlobalUsageParams().continue("x")).params,
      () => PageImages(PageImages.name, PageImagesParams().continue(5L)).params,
      () => Extracts(ExtractsParams().continue(5L)).params
    )
    refused.map(r =>
      (the[IllegalArgumentException] thrownBy r()).getMessage.takeWhile(_ != ' ')
    ) shouldBe
      Seq("gucontinue", "picontinue", "excontinue")
  }

  it should "not compile a read of a field that was not selected or a duplicate selection" in {
    typeCheckErrors("""GlobalUsage().decode(ujson.Obj()).head.pageid""").head.message should
      include("value pageid is not a member of")
    typeCheckErrors("""PageImages().decode(ujson.Obj()).original""").head.message should
      include("value original is not a member of")
    typeCheckErrors("GlobalUsage.default ++ GlobalUsage.url").head.message should
      include("selected twice")
    typeCheckErrors("PageImages.default ++ PageImages.name").head.message should
      include("selected twice")
  }

  // one join of a page's answers: the merged JSON, decoded once

  private val JoinTitle = "File:Example.jpg"

  private def joinPage(pairs: (String, ujson.Value)*): ujson.Obj = ujson.Obj.from(
    Seq[(String, ujson.Value)]("pageid" -> 101, "ns" -> 6, "title" -> JoinTitle) ++ pairs
  )

  /** The pages of a query of `module` for one title, answered in two parts: `first` with a
    * continuation on `continueKey`, then `second` with `batchcomplete`.
    */
  private def joined[Name <: String & Singleton, R, P](
      module: PropModule[Name, R, P],
      continueKey: String
  )(first: ujson.Obj, second: ujson.Obj) =
    val sent = Seq("action" -> "query", "prop" -> (module.name: String), "titles" -> JoinTitle) ++
      module.params.map((name, value) => name -> Pipeline.encodeValue(value))
    val started = ujson.Obj(
      "continue" -> ujson.Obj(continueKey -> "x", "continue" -> "||"),
      "query" -> ujson.Obj("pages" -> ujson.Arr(first))
    )
    val completed =
      ujson.Obj("batchcomplete" -> true, "query" -> ujson.Obj("pages" -> ujson.Arr(second)))
    val backend = ScriptedBackend.sync(
      Step.api(sent*)(Reply.json(ujson.write(started))),
      Step.api(sent ++ Seq(continueKey -> "x", "continue" -> "||")*)(
        Reply.json(ujson.write(completed))
      )
    )
    val pages = wiki(backend).query.titles(Seq(PageTitle(JoinTitle))).prop(module).pages.all
    backend.assertExhausted()
    pages

  private def use(title: String): ujson.Obj =
    ujson.Obj("title" -> title, "wiki" -> "en.example.org", "url" -> "")

  "GlobalUsage" should "join two answers of one page into one row" in {
    val pages = joined(GlobalUsage(), "gucontinue")(
      joinPage("globalusage" -> ujson.Arr(use("A"))),
      joinPage("globalusage" -> ujson.Arr(use("B"), use("C")))
    )
    pages match
      case Vector(PageResult.Found(_, _, _, p, _)) =>
        p.globalusage.map(_.title) shouldBe Vector("A", "B", "C")
      case other => fail(s"not one found page: $other")
  }

  "PageImages" should "join two answers of one page into one row" in {
    val original = ujson.Obj(
      "source" -> "https://upload.example.org/A.jpg",
      "width" -> 800,
      "height" -> 600
    )
    val pages = joined(PageImages(everyImage), "picontinue")(
      joinPage("pageimage" -> "A.jpg", "original" -> original),
      joinPage()
    )
    pages match
      case Vector(PageResult.Found(_, _, _, p, _)) =>
        (p.pageimages.pageimage, p.pageimages.thumbnail, p.pageimages.original) shouldBe
          (
            Some(FileName("A.jpg")),
            None,
            Some(ImageSource("https://upload.example.org/A.jpg", Some(800), Some(600)))
          )
      case other => fail(s"not one found page: $other")
  }

  "Extracts" should "join two answers of one page into one row" in {
    val pages =
      joined(Extracts(), "excontinue")(joinPage("extract" -> "Example extract."), joinPage())
    pages match
      case Vector(PageResult.Found(_, _, _, p, _)) => p.extracts shouldBe Some("Example extract.")
      case other                                   => fail(s"not one found page: $other")
  }

  it should "read the extract a later answer carries" in {
    // A page beyond `exlimit` comes without its extract in the first answer; the continuation
    // brings it, and the found page's row is read from both answers merged.
    val pages =
      joined(Extracts(), "excontinue")(joinPage(), joinPage("extract" -> "Example extract."))
    pages shouldBe Vector(
      PageResult.Found(
        PageId(101),
        Namespace.File,
        PageTitle(JoinTitle),
        (extracts = Some("Example extract.")),
        joinPage("extract" -> "Example extract.")
      )
    )
  }

  // AbuseLog

  private def abuselog(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq("action" -> "query", "list" -> "abuselog", "afluser" -> "ExampleVandal") ++ pairs*
    )(reply)

  "AbuseLog" should "page through an account's entries, reading the ids" in {
    val first =
      """{"continue":{"aflcontinue":"20261201000000|7","continue":"-||"},"query":{"abuselog":[{"id":9,"filter_id":"12"},{"id":8,"filter_id":""}]}}"""
    val second = """{"batchcomplete":true,"query":{"abuselog":[{"id":7,"filter_id":"global-3"}]}}"""
    val backend = ScriptedBackend.sync(
      abuselog("aflprop" -> "ids", "afllimit" -> "max")(Reply.json(first)),
      abuselog(
        "aflprop" -> "ids",
        "afllimit" -> "max",
        "aflcontinue" -> "20261201000000|7",
        "continue" -> "-||"
      )(Reply.json(second))
    )
    val rows = wiki(backend).pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.ids)).all
    rows.map(r => (r.id, r.filterId)) shouldBe Vector(
      (AbuseLogId(9), Some(FilterRef.Local(AbuseFilterId(12)))),
      (AbuseLogId(8), None),
      (AbuseLogId(7), Some(FilterRef.Global(AbuseFilterId(3))))
    )
    backend.assertExhausted()
  }

  it should "read the default props, an entry without a revision and the actions taken" in {
    val entry =
      """{"id":5,"filter_id":"12","user":"ExampleVandal","ns":0,"title":"Example","action":"edit","result":"warn,disallow","timestamp":"2026-12-01T00:00:00Z","hidden":false}"""
    val saved =
      """{"id":4,"filter_id":"12","user":"ExampleVandal","ns":2,"title":"User:ExampleVandal","action":"edit","result":"","timestamp":"2026-11-30T00:00:00Z","hidden":true,"revid":31}"""
    val backend = ScriptedBackend.sync(
      abuselog(
        "aflprop" -> "action|hidden|ids|result|revid|timestamp|title|user",
        "afllimit" -> "max"
      )(Reply.json(s"""{"batchcomplete":true,"query":{"abuselog":[$entry,$saved]}}"""))
    )
    val rows = wiki(backend).pager(AbuseLog.byUser(UserName("ExampleVandal"))).all
    rows.map(r => (r.id, r.ns, r.title, r.result, r.hidden, r.revid)) shouldBe Vector(
      (AbuseLogId(5), Namespace.Main, "Example", Vector("warn", "disallow"), false, None),
      (
        AbuseLogId(4),
        Namespace.User,
        "User:ExampleVandal",
        Vector.empty,
        true,
        Some(RevisionId(31))
      )
    )
    rows.head.timestamp shouldBe at("2026-12-01T00:00:00Z")
    backend.assertExhausted()
  }

  it should "read a filter sent as a number, and fail naming the field for text in neither form" in {
    def ids(entry: String) =
      ScriptedBackend.sync(
        abuselog("aflprop" -> "ids", "afllimit" -> "max")(
          Reply.json(s"""{"batchcomplete":true,"query":{"abuselog":[$entry]}}""")
        )
      )
    val number = ids("""{"id":6,"filter_id":12}""")
    wiki(number)
      .pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.ids))
      .all
      .map(_.filterId) shouldBe
      Vector(Some(FilterRef.Local(AbuseFilterId(12))))
    number.assertExhausted()
    val wrong = ids("""{"id":6,"filter_id":"global-x"}""")
    val failure = the[DecodeError] thrownBy wiki(wrong)
      .pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.ids))
      .all
    failure.getMessage should include("filterId")
    wrong.assertExhausted()
  }

  "FilterRef" should "read a local and a global filter and give back their wire form" in {
    FilterRef.of("3") shouldBe Some(FilterRef.Local(AbuseFilterId(3)))
    FilterRef.of("global-3") shouldBe Some(FilterRef.Global(AbuseFilterId(3)))
    Seq(FilterRef.Local(AbuseFilterId(3)), FilterRef.Global(AbuseFilterId(3)))
      .foreach(ref => FilterRef.of(ref.wire) shouldBe Some(ref))
    FilterRef.Global(AbuseFilterId(3)).wire shouldBe "global-3"
    Seq("", "global-", "global-x", "-3", "x", "3x", "global--3", "+3", "99999999999999999999")
      .foreach(text => FilterRef.of(text) shouldBe None)
  }

  "AbuseLog" should "read its user as an account, an address or an imported author" in {
    def users(names: String*) =
      AbuseLog(AbuseLog.user)
        .decodeBatch(
          response(
            s"""{"query":{"abuselog":[${names.map(n => s"""{"user":"$n"}""").mkString(",")}]}}"""
          )
        )
        .map(_.user)
        .toVector
    users("Example_Vandal", "192.0.2.5", "2001:db8::5", "imported>Example") shouldBe Vector(
      UserTarget.Name(UserName("Example Vandal")),
      UserTarget.Ip("192.0.2.5"),
      UserTarget.Ip("2001:db8::5"),
      UserTarget.Interwiki("imported>Example")
    )
  }

  "AbuseLog" should "read details as an object, an empty array as an empty object" in {
    val backend = ScriptedBackend.sync(
      abuselog("aflprop" -> "details|ids", "afllimit" -> "max")(
        Reply.fixture("/wikimedia", "abuselog-details")
      )
    )
    val rows = wiki(backend)
      .pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.ids ++ AbuseLog.details))
      .all
    rows.head.details.obj.keySet shouldBe Set("action", "user_name")
    rows(1).details shouldBe ujson.Obj()
    backend.assertExhausted()
  }

  it should "fail on details that are neither an object nor an empty array" in {
    val backend = ScriptedBackend.sync(
      abuselog("aflprop" -> "details", "afllimit" -> "max")(
        Reply.json("""{"batchcomplete":true,"query":{"abuselog":[{"id":9,"details":[1]}]}}""")
      )
    )
    val failure = the[DecodeError] thrownBy wiki(backend)
      .pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.details))
      .all
    failure.getMessage should include("details")
    backend.assertExhausted()
  }

  it should "read REL1_43's revid of a hidden filter as None" in {
    val backend = ScriptedBackend.sync(
      abuselog(
        "aflprop" -> "action|hidden|ids|result|revid|timestamp|title|user",
        "afllimit" -> "max"
      )(Reply.fixture("/wikimedia", "abuselog-rel143"))
    )
    val rows = wiki(backend).pager(AbuseLog.byUser(UserName("ExampleVandal"))).all
    rows.map(r => (r.revid, r.filterId)) shouldBe Vector(
      (None, None),
      (Some(RevisionId(31)), Some(FilterRef.Local(AbuseFilterId(12))))
    )
    backend.assertExhausted()
    val bad = ScriptedBackend.sync(
      abuselog("aflprop" -> "revid", "afllimit" -> "max")(
        Reply.json("""{"batchcomplete":true,"query":{"abuselog":[{"id":9,"revid":"x"}]}}""")
      )
    )
    val failure =
      the[DecodeError] thrownBy wiki(bad)
        .pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.revid))
        .all
    failure.getMessage should include("revid")
    bad.assertExhausted()
  }

  it should "fail with ModuleUnavailable on a wiki without AbuseFilter" in {
    val backend = ScriptedBackend.sync(
      abuselog("aflprop" -> "ids", "afllimit" -> "max")(
        Reply.json(unrecognized.format("abuselog"))
      )
    )
    the[ModuleUnavailable] thrownBy wiki(backend)
      .pager(AbuseLog.byUser(UserName("ExampleVandal"), AbuseLog.ids))
      .all shouldBe ModuleUnavailable("query+abuselog")
    backend.assertExhausted()
  }

  // SiteMatrix

  private def sitematrix(pairs: (String, String)*)(reply: Reply) =
    Step.api(
      Seq(
        "action" -> "sitematrix",
        "smsiteprop" -> "dbname|url",
        "smlangprop" -> "site",
        "smlimit" -> "max"
      ) ++ pairs*
    )(reply)

  "SiteMatrix" should "read the language groups' wikis, then the special ones, through query-continue" in {
    val first =
      """{"sitematrix":{"count":4,"0":{"site":[{"url":"https://xx.example.org","dbname":"xxwiki"},{"url":"https://xx.example.org/dict","dbname":"xxwiktionary","closed":true}]},"1":{"site":[]},"specials":[{"url":"https://office.example.org","dbname":"officewiki","private":true,"fishbowl":true}]},"query-continue":{"sitematrix":{"smcontinue":"special|zzwiki"}}}"""
    val second =
      """{"sitematrix":{"count":4,"specials":[{"url":"https://zz.example.org","dbname":"zzwiki","nonglobal":true}]}}"""
    val backend = ScriptedBackend.sync(
      sitematrix()(Reply.json(first)),
      sitematrix("smcontinue" -> "special|zzwiki")(Reply.json(second))
    )
    val fields = SiteMatrix.dbname ++ SiteMatrix.url ++ SiteMatrix.states
    val sites = wiki(backend).pager(SiteMatrix(fields)).all
    sites.map(s => (s.dbname, s.closed, s.restricted, s.fishbowl, s.nonglobal)) shouldBe Vector(
      ("xxwiki", false, false, false, false),
      ("xxwiktionary", true, false, false, false),
      ("officewiki", false, true, true, false),
      ("zzwiki", false, false, false, true)
    )
    sites.last.url shouldBe "https://zz.example.org"
    backend.assertExhausted()
  }

  "AbuseLog.byUser" should "send an account's name or an address as afluser" in {
    def user(log: ListModule[?]) = log.params.toMap.get("afluser")
    user(AbuseLog.byUser(UserTarget.Ip("192.0.2.5"))) shouldBe Some(Single("192.0.2.5"))
    user(AbuseLog.byUser(UserName("Example_Vandal"), AbuseLog.ids)) shouldBe
      Some(Single("Example Vandal"))
  }

  it should "send its own langprop whatever the params set, and fail on a wiki without SiteMatrix" in {
    SiteMatrix(
      SiteMatrix.dbname,
      SiteMatrixParams().langprop(SiteMatrixParams.Langprop.Name)
    ).request.params.toMap
      .get("smlangprop") shouldBe Some(Multi(Seq("site")))
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "sitematrix",
        "smsiteprop" -> "dbname",
        "smlangprop" -> "site",
        "smlimit" -> "max"
      )(Reply.json("""{"errors":[{"code":"badvalue","text":"x","module":"main"}]}"""))
    )
    the[ModuleUnavailable] thrownBy wiki(backend).pager(SiteMatrix(SiteMatrix.dbname)).all shouldBe
      ModuleUnavailable("sitematrix")
    backend.assertExhausted()
  }

  // Against the snapshot

  "the bindings" should "send only what the snapshot lists" in {
    def check(path: String, params: Vector[(String, ParamValue)]) =
      withClue(path)(
        ParamInfoOracle.violations("query", params, Seq(snapshot.info(path))) shouldBe empty
      )
    check(
      "query+globalusage",
      GlobalUsage(
        everyUse,
        GlobalUsageParams()
          .limit(2)
          .namespace(Namespace.Main, Namespace.Project)
          .site("enwiki")
          .filterlocal()
      ).params
    )
    check(
      "query+pageimages",
      PageImages(
        everyImage,
        PageImagesParams()
          .thumbsize(100L)
          .license(PageImagesParams.License.Any)
          .langcode("uk")
      ).params
    )
    check(
      "query+extracts",
      Extracts(
        ExtractsParams()
          .intro()
          .plaintext()
          .sentences(2L)
          .sectionformat(ExtractsParams.Sectionformat.Plain)
      ).params
    )
    check(
      "query+globaluserinfo",
      GlobalUserInfo
        .byName(UserName("ExampleUser"), everyGlobal)
        .request
        .params
        .filterNot((name, _) => name == "meta")
    )
    check(
      "query+globaluserinfo",
      GlobalUserInfo(
        GlobalUserInfo.identity,
        GlobalUserInfoParams().id(GlobalUserId(1001))
      ).request.params
        .filterNot((name, _) => name == "meta")
    )
    check(
      "query+abuselog",
      AbuseLog(
        AbuseLog.default ++ AbuseLog.filter ++ AbuseLog.details,
        AbuseLogParams().user("ExampleVandal").title(PageTitle("Example")).limit(10)
      ).params
    )
    withClue("sitematrix")(
      ParamInfoOracle.violations(
        "sitematrix",
        SiteMatrix(
          SiteMatrix.default ++ SiteMatrix.lang,
          SiteMatrixParams().limit(10).state(SiteMatrixParams.State.Closed)
        ).request.params,
        Seq(snapshot.info("sitematrix"))
      ) shouldBe empty
    )
    GlobalUserInfo
      .byName(UserName("ExampleUser"), everyGlobal)
      .request
      .params
      .toMap
      .get("guiprop") shouldBe
      Some(Multi(Seq("editcount", "groups", "merged", "rights", "unattached")))
  }

  they should "send a write only with what the snapshot lists, the session's token included" in {
    import SetGlobalAccountStatusParams.{Hidden, Locked}
    val path = "setglobalaccountstatus"
    val writes = Seq(
      SetGlobalAccountStatusParams("ExampleVandal")
        .locked(Locked.Lock)
        .hidden(Hidden.Suppressed)
        .reason("Cross-wiki abuse")
        .statecheck("0123456789abcdef0123456789abcdef"),
      SetGlobalAccountStatusParams("ExampleVandal")
        .locked(Locked.Unlock)
        .hidden(Hidden.Empty)
        .reason("Cross-wiki abuse"),
      SetGlobalAccountStatusParams("ExampleVandal").hidden(Hidden.Lists).reason("Cross-wiki abuse")
    ).map(SetGlobalAccountStatus(_).request)
    for request <- writes do
      request.token shouldBe Some(path)
      ParamInfoOracle.violations(
        request.action,
        request.params :+ ("token" -> Single("t+\\")),
        Seq(snapshot.info(path))
      ) shouldBe empty
  }

  // The binding style, as BindingStyleSpec checks it for core

  /** The pack's binding files, found as core's are: the files of the package that export a
    * generated class.
    */
  private val files: Vector[Path] = BindingStyle.bindingFiles(
    BindingStyle.sourceDir(
      "api/ext-wikimedia",
      "src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia"
    )
  )

  private val objects: Vector[Class[?]] =
    BindingStyle.bindingObjects(files, "ua.org.wikimedia.mediawiki4s.wikimedia")

  "Each binding of the pack" should "state its response tier once, on a line of its own" in {
    BindingStyle.statedTiers(files) shouldBe Map(
      "AbuseLog" -> "selected",
      "Extracts" -> "fixed",
      "GlobalUsage" -> "selected",
      "GlobalUserInfo" -> "selected",
      "PageImages" -> "selected",
      "SetGlobalAccountStatus" -> "fixed",
      "SiteMatrix" -> "selected"
    )
  }

  it should "have no default argument: overloads instead" in {
    BindingStyle.defaultArguments(objects) shouldBe empty
  }

  private val limitForms: Map[String, () => Vector[(String, ParamValue)]] = Map(
    "AbuseLog.apply()" -> (() => AbuseLog().params),
    "AbuseLog.apply(Fields)" -> (() => AbuseLog(AbuseLog.ids).params),
    "AbuseLog.apply(Fields, AbuseLogParams)" ->
      (() => AbuseLog(AbuseLog.ids, AbuseLogParams().title(PageTitle("Example"))).params),
    "AbuseLog.byUser(Serializable)" -> (() => AbuseLog.byUser(UserName("ExampleUser")).params),
    "AbuseLog.byUser(Serializable, Fields)" -> (() =>
      AbuseLog.byUser(UserName("ExampleUser"), AbuseLog.ids).params
    ),
    "Extracts.apply()" -> (() => Extracts().params),
    "Extracts.apply(ExtractsParams)" -> (() => Extracts(ExtractsParams().intro()).params),
    "GlobalUsage.apply()" -> (() => GlobalUsage().params),
    "GlobalUsage.apply(Fields)" -> (() => GlobalUsage(GlobalUsage.pageid).params),
    "GlobalUsage.apply(Fields, GlobalUsageParams)" ->
      (() => GlobalUsage(GlobalUsage.pageid, GlobalUsageParams().filterlocal()).params),
    "PageImages.apply()" -> (() => PageImages().params),
    "PageImages.apply(Fields)" -> (() => PageImages(PageImages.original).params),
    "PageImages.apply(Fields, PageImagesParams)" ->
      (() => PageImages(PageImages.original, PageImagesParams().thumbsize(100L)).params),
    "SiteMatrix.apply()" -> (() => SiteMatrix().request.params),
    "SiteMatrix.apply(Fields)" -> (() => SiteMatrix(SiteMatrix.dbname).request.params),
    "SiteMatrix.apply(Fields, SiteMatrixParams)" ->
      (() =>
        SiteMatrix(
          SiteMatrix.dbname,
          SiteMatrixParams().state(SiteMatrixParams.State.Closed)
        ).request.params
      )
  )

  it should "send the limit max from every entry point of a module with a limit" in {
    def hasLimit(meta: ModuleMeta) = meta.parameters.exists(_.name == "limit")
    val withLimit = BindingStyle
      .entryPoints(objects)
      .filter(e =>
        objects
          .find(BindingStyle.simpleName(_) == e.objectName)
          .flatMap(BindingStyle.metaOf)
          .exists(hasLimit)
      )
      .map(_.key)
      .toSet
    withLimit shouldBe limitForms.keySet
    val wrong = limitForms.toSeq.flatMap { (label, sent) =>
      val meta = BindingStyle
        .metaOf(objects.find(c => label.startsWith(BindingStyle.simpleName(c) + ".")).get)
        .get
      val name = BindingSupport.wireName(meta, "limit")
      val limit = sent().collectFirst { case (`name`, value) => value }
      Option.when(limit != Some(Single("max")))(s"$label: $name is $limit")
    }
    wrong shouldBe empty
  }

  it should "list the other entry points: those of modules without a limit" in {
    BindingStyle.entryPoints(objects).map(_.key).toSet -- limitForms.keySet shouldBe Set(
      "GlobalUserInfo.apply(Fields, GlobalUserInfoParams)",
      "GlobalUserInfo.byName(String)",
      "GlobalUserInfo.byName(String, Fields)",
      "SetGlobalAccountStatus.apply(SetGlobalAccountStatusParams)"
    )
  }

  it should "read every id key as the kind id-keys.tsv gives it" in {
    val fields = IdKeyCheck.fields(objects)
    val modules = snapshot.paths.toSet
    fields.map(_.module).toSet should not be empty
    IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
    IdKeyCheck.unused(fields, IdKeyCheck.lines, modules, wildcards = false) shouldBe empty
    IdKeyCheck.staleLeftOut(fields, IdKeyCheck.LeftOut, modules) shouldBe empty
  }

  it should "read no key that it does not declare, the pack's models too" in {
    DeclaredKeyUses.problems(
      Seq(
        BindingStyle
          .sourceDir("api/ext-wikimedia", "src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia")
      ),
      objects :+ assessments.ProjectPages.getClass
    ) shouldBe empty
  }
