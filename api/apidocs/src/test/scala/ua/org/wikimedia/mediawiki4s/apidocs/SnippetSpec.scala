package ua.org.wikimedia.mediawiki4s.apidocs

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Flag
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.api.Pipeline
import ua.org.wikimedia.mediawiki4s.id.{LogId, PageId}
import ua.org.wikimedia.mediawiki4s.modules.PageSelection
import ua.org.wikimedia.mediawiki4s.modules.generated.*
import ua.org.wikimedia.mediawiki4s.title.{Category, Namespace, PageRef, PageTitle}

class SnippetSpec extends AnyFlatSpec with Matchers:

  private lazy val docs = ApiDocs()
  private val off = SnippetOptions(comments = false)

  /** As `WriteExamples` writes MediaWiki's examples: the values kept, placeholders included. */
  private val keep = SnippetOptions(comments = false, redactSecrets = false)
  private val on = SnippetOptions(comments = true)
  private val ImportParamValue = "// import ua.org.wikimedia.mediawiki4s.api.ParamValue"
  private val ImportInstant = "// import java.time.Instant"
  private val ImportNamespace = "// import ua.org.wikimedia.mediawiki4s.title.Namespace"
  private val ImportPageId = "// import ua.org.wikimedia.mediawiki4s.id.PageId"
  private val ImportRevisionId = "// import ua.org.wikimedia.mediawiki4s.id.RevisionId"
  private val ImportLogId = "// import ua.org.wikimedia.mediawiki4s.id.LogId"
  private val ImportCategory = "// import ua.org.wikimedia.mediawiki4s.title.Category"
  private val ImportPageRef = "// import ua.org.wikimedia.mediawiki4s.title.PageRef"
  private val ImportTitle = "// import ua.org.wikimedia.mediawiki4s.title.PageTitle"
  private val ImportSelection = "// import ua.org.wikimedia.mediawiki4s.modules.PageSelection"

  private def importsOf(text: String, line: String): Int = text.linesIterator.count(_ == line)

  private def query(q: String): String = Snippet.render(Query.request(q, docs).get, docs, keep)

  /** What `toRequest` adds beside the parameters: post, write and the token type. */
  private def flags(request: ApiRequest): (Boolean, Boolean, Option[String]) =
    (request.post, request.write, request.token)

  /** The parameters by name, each as the pipeline encodes its value. */
  private def wire(params: Vector[(String, ParamValue)]): Map[String, String] =
    params.map((name, value) => name -> Pipeline.encodeValue(value)).toMap

  "SnippetOptions" should "redact secrets unless told to keep them" in {
    SnippetOptions(comments = true).redactSecrets shouldBe true
    SnippetOptions(comments = false).redactSecrets shouldBe true
    SnippetOptions.Default shouldBe SnippetOptions(comments = false, redactSecrets = true)
  }

  private val login = ApiRequest(
    "login",
    "lgname" -> Single("ExampleBot@bot"),
    "lgpassword" -> Single("hunter2-secret"),
    "lgtoken" -> Single("abc123-token+\\")
  )

  "render" should "write a secret's value as <redacted>, in the same setter, by default" in {
    val redacted: ApiRequest =
      LoginParams().name("ExampleBot@bot").password("<redacted>").token("<redacted>").toRequest
    val code =
      "LoginParams().name(\"ExampleBot@bot\").password(\"<redacted>\").token(\"<redacted>\")" +
        ".toRequest"
    Snippet.render(login, docs) shouldBe code
    Snippet.render(login, docs, off) shouldBe code
    redacted.params.map((name, _) => name) shouldBe login.params.map((name, _) => name)
    val commented = Snippet.render(login, docs, SnippetOptions(comments = true))
    commented should not include "hunter2"
    commented should not include "abc123"
    commented should include(".password(\"<redacted>\")")
    Snippet.render(login, docs, keep) should include(".password(\"hunter2-secret\")")
  }

  it should "redact an argument, a name the docs mark sensitive and a raw request's secret" in {
    val account = ApiRequest(
      "createaccount",
      "createtoken" -> Single("abc123-token"),
      "username" -> Single("ExampleUser"),
      "password" -> Single("hunter2-secret"),
      "retype" -> Single("hunter2-secret")
    )
    val code = Snippet.render(account, docs)
    code should not include "hunter2"
    code should not include "abc123"
    code should startWith("// import ua.org.wikimedia.mediawiki4s.api.ParamValue\n")
    code should include("CreateAccountParams(\"<redacted>\")")
    code should include(".param(\"password\", ParamValue.Single(\"<redacted>\"))")
    code should include(".param(\"retype\", ParamValue.Single(\"<redacted>\"))")
    code should include(".param(\"username\", ParamValue.Single(\"ExampleUser\"))")
    val explain = ApiDocs(Vector("explain", "core"))
    val sensitive =
      ApiRequest("query", "list" -> Single("examplelist"), "exsecret" -> Single("hunter2-known"))
    val listed = Snippet.render(sensitive, explain)
    listed should not include "hunter2"
    listed should include(".param(\"exsecret\", ParamValue.Single(\"<redacted>\"))")
    val unknown = Snippet.render(
      ApiRequest("nosuchaction", "secretpassword" -> Multi(Seq("hunter2-a", "hunter2-b"))),
      docs
    )
    unknown should not include "hunter2"
    unknown should include("ParamValue.Multi(Seq(\"<redacted>\"))")
  }

  it should "not end a comment's first sentence at e.g. or I.E., in any case" in {
    val explain = ApiDocs(Vector("explain", "core"))
    val request = ApiRequest(
      "query",
      "list" -> Single("examplelist"),
      "excount" -> Single("3"),
      "exmode" -> Single("fancy")
    )
    val code = Snippet.render(request, explain, on)
    code should include(".count(3L) // How many to list, e.g. Ten or fewer.\n")
    code should include(
      ".mode(ExampleListParams.Mode.Fancy) // How to list, I.E. Plain or fancy.\n"
    )
    code should not include "The rest"
  }

  it should "write a one-module action" in {
    Snippet.render(
      "opensearch",
      Vector("search" -> Single("Example"), "limit" -> Single("5")),
      docs,
      off
    ) shouldBe
      "OpenSearchParams(\"Example\").limit(5).toRequest"
  }

  it should "combine a query with a list and a prop module" in {
    Snippet.render(
      "query",
      Query.parse("list=categorymembers&cmtitle=Category:Physics&cmlimit=max&prop=info", docs),
      docs,
      off
    ) shouldBe
      ImportCategory + "\n" + ImportPageRef + "\n" +
      "QueryParams.meta.request(QueryParams().list(QueryParams.List.Categorymembers).prop(QueryParams.Prop.Info).toParams ++ " +
      "CategoryMembersParams(PageRef.Title(Category(\"Physics\"))).limitMax().toParams)"
  }

  it should "use toGeneratorParams for a generator and not call generator(...)" in {
    val code = query("action=query&generator=categorymembers&gcmtitle=Category:Physics&prop=info")
    code should include("toGeneratorParams")
    code should not include ".generator("
    code shouldBe ImportCategory + "\n" + ImportPageRef + "\n" +
      "QueryParams.meta.request(QueryParams().prop(QueryParams.Prop.Info).toParams ++ " +
      "CategoryMembersParams(PageRef.Title(Category(\"Physics\"))).toGeneratorParams)"
  }

  it should "give a generator its segment also without parameters of its own" in {
    query("action=purge&generator=allpages") shouldBe
      "PurgeParams.meta.request(AllPagesParams().toGeneratorParams)"
  }

  it should "build a write that takes a generator through the action's metadata" in {
    query("action=purge&generator=allpages&gapnamespace=0") shouldBe
      ImportNamespace + "\n" +
      "PurgeParams.meta.request(AllPagesParams().namespace(Namespace.Main).toGeneratorParams)"
    val purge: ApiRequest =
      PurgeParams.meta.request(AllPagesParams().namespace(Namespace.Main).toGeneratorParams)
    purge.write shouldBe true
    flags(purge) shouldBe flags(PurgeParams().toRequest)
    wire(purge.params) shouldBe Map("generator" -> "allpages", "gapnamespace" -> "0")

    val rotate =
      "action=imagerotate&generator=categorymembers&gcmtitle=Category:Flip&rotation=180" +
        "&token=123ABC"
    query(rotate) shouldBe ImportCategory + "\n" + ImportPageRef + "\n" +
      "ImageRotateParams.meta.request(ImageRotateParams(ImageRotateParams.Rotation.V180)" +
      ".token(\"123ABC\").toParams ++ CategoryMembersParams(PageRef.Title(Category(\"Flip\")))" +
      ".toGeneratorParams)"
    val rotated: ApiRequest = ImageRotateParams.meta.request(
      ImageRotateParams(ImageRotateParams.Rotation.V180).token("123ABC").toParams ++
        CategoryMembersParams(PageRef.Title(Category("Flip"))).toGeneratorParams
    )
    rotated.write shouldBe true
    rotated.token should not be empty
    flags(rotated) shouldBe
      flags(ImageRotateParams(ImageRotateParams.Rotation.V180).token("123ABC").toRequest)
    wire(rotated.params) shouldBe
      wire(Query.parse(rotate, docs).filterNot((name, _) => name == "action"))
  }

  it should "fall back to param for a value outside a closed enumeration" in {
    val code = query("action=query&list=categorymembers&cmtitle=Category:Physics&cmtype=bogus")
    code should include(".param(\"cmtype\", ParamValue.Multi(Seq(\"bogus\")))")
    code.linesIterator.next() shouldBe ImportParamValue
  }

  it should "comment each setter with its description" in {
    val code = Snippet.render(
      "opensearch",
      Vector("search" -> Single("Example"), "limit" -> Single("5")),
      docs,
      on
    )
    code should include("// ")
    code shouldBe
      "OpenSearchParams(\"Example\") // Search the wiki using the OpenSearch protocol.\n" +
      "  .limit(5) // Maximum number of results to return.\n" +
      "  .toRequest"
  }

  it should "lay a combined request out over lines with comments" in {
    val params = Query.parse("list=categorymembers&cmtitle=Category:Physics&cmlimit=max", docs)
    Snippet.render("query", params, docs, on) shouldBe
      """|// import ua.org.wikimedia.mediawiki4s.title.Category
         |// import ua.org.wikimedia.mediawiki4s.title.PageRef
         |QueryParams.meta.request(
         |  QueryParams() // Fetch data from and about MediaWiki.
         |    .list(QueryParams.List.Categorymembers)
         |    .toParams ++
         |  CategoryMembersParams(PageRef.Title(Category("Physics"))) // List all pages in a given category.
         |    .limitMax() // The maximum number of pages to return.
         |    .toParams
         |)""".stripMargin
  }

  it should "end a comment that introduces values with a full stop" in {
    val code = Snippet.render(
      "query",
      Query.parse("action=query&prop=revisions&titles=T&rvprop=user", docs),
      docs,
      on
    )
    code should include(
      "\n    .prop(RevisionsParams.Prop.User) // Which properties to get for each revision.\n"
    )
  }

  it should "write a Scala hard keyword in backticks" in {
    query("action=query&list=categorymembers&cmtitle=Category:C&cmtype=page&export=") shouldBe
      ImportCategory + "\n" + ImportPageRef + "\n" +
      "QueryParams.meta.request(QueryParams().list(QueryParams.List.Categorymembers).`export`().toParams ++ " +
      "CategoryMembersParams(PageRef.Title(Category(\"C\"))).`type`(CategoryMembersParams.Type.Page).toParams)"
    query("action=checktoken&type=csrf&token=123ABC") shouldBe
      "CheckTokenParams(CheckTokenParams.Type.Csrf, \"123ABC\").toRequest"
  }

  it should "know the hard keywords of the Scala 3 scanner" in {
    Snippet.HardKeywords should contain allOf (
      "type",
      "export",
      "given",
      "then",
      "enum",
      "this",
      "macro",
      "forSome",
      "yield",
      "match",
      "lazy"
    )
    Snippet.HardKeywords should contain noneOf (
      "using",
      "end",
      "inline",
      "opaque",
      "open",
      "transparent",
      "infix",
      "derives",
      "extension",
      "as",
      "into"
    )
    Snippet.identifier("type") shouldBe "`type`"
    Snippet.identifier("forSome") shouldBe "`forSome`"
    Snippet.identifier("limitMax") shouldBe "limitMax"
    Snippet.identifier("with-dash") shouldBe "`with-dash`"
  }

  it should "write a core namespace as its constant and any other as Namespace(n)" in {
    query("action=query&list=allpages&apnamespace=-2") shouldBe
      ImportNamespace + "\n" +
      "QueryParams.meta.request(QueryParams().list(QueryParams.List.Allpages).toParams ++ " +
      "AllPagesParams().namespace(Namespace.Media).toParams)"
    query("action=query&list=allpages&apnamespace=3") should
      include("AllPagesParams().namespace(Namespace.UserTalk)")
    query("action=query&list=allpages&apnamespace=100") should
      include("AllPagesParams().namespace(Namespace(100))")
    val ns: ApiRequest =
      QueryParams.meta.request(
        QueryParams().list(QueryParams.List.Allpages).toParams ++
          AllPagesParams().namespace(Namespace(100)).toParams
      )
    wire(ns.params) shouldBe Map("list" -> "allpages", "apnamespace" -> "100")
  }

  it should "name for every core namespace a constant of Namespace that is that namespace" in {
    (Namespace.CanonicalNames.keys.toVector :+ Namespace.Main).foreach { ns =>
      val name = Snippet.namespaceText(ns).stripPrefix("Namespace.")
      Namespace.getClass.getMethod(name).invoke(Namespace) shouldBe Integer.valueOf(ns.value)
    }
  }

  it should "keep a namespace that is not a whole number as written, without the import" in {
    val text = query("action=query&list=allpages&apnamespace=06")
    text should include("AllPagesParams().param(\"apnamespace\", ParamValue.Single(\"06\"))")
    text should not include ImportNamespace
  }

  it should "write a page selection and a user filter as their cases, each imported once" in {
    val marked = query("action=setnotificationtimestamp&titles=Example&torevid=7")
    marked should include(
      "SetNotificationTimestampParams().pages(SetNotificationTimestampParams.Pages.Selected(" +
        "PageSelection.Titles(Seq(PageTitle(\"Example\")))))" +
        ".at(SetNotificationTimestampParams.At.Before(RevisionId(7)))"
    )
    importsOf(marked, "// import ua.org.wikimedia.mediawiki4s.modules.PageSelection") shouldBe 1
    val revisions = query("action=query&list=allrevisions&arvexcludeuser=ExampleBot")
    revisions should include(".users(UserFilter.Except(UserName(\"ExampleBot\")))")
    importsOf(revisions, "// import ua.org.wikimedia.mediawiki4s.modules.UserFilter") shouldBe 1
  }

  it should "write a nested page selection of page ids or of revision ids as its case" in {
    query("action=setnotificationtimestamp&pageids=7|8") should include(
      ".pages(SetNotificationTimestampParams.Pages.Selected(" +
        "PageSelection.Ids(Seq(PageId(7), PageId(8)))))"
    )
    query("action=setnotificationtimestamp&revids=9") should include(
      ".pages(SetNotificationTimestampParams.Pages.Selected(" +
        "PageSelection.Revisions(Seq(RevisionId(9)))))"
    )
  }

  it should "write MediaWiki's revisiondelete example as one Items call" in {
    val example = docs.modules.find(_.path == "revisiondelete").get.examples.head.query
    example should include("type=revision")
    query(example) shouldBe "// import ua.org.wikimedia.mediawiki4s.id.RevisionId\n" +
      ImportTitle + "\n" +
      "RevisionDeleteParams(RevisionDeleteParams.Items.Revisions(Seq(RevisionId(12345)), " +
      "Some(PageTitle(\"Main Page\")))).hide(RevisionDeleteParams.Hide.Content).token(\"123ABC\")" +
      ".toRequest"
  }

  it should "write a title value as the literal of its form, one no literal sends as a pair" in {
    query("action=query&list=categorymembers&cmtitle=Category:Example%20files") should include(
      "CategoryMembersParams(PageRef.Title(Category(\"Example files\")))"
    )
    // The category is the argument of its sum: a member that no case sends writes the module raw.
    query("action=query&list=categorymembers&cmtitle=Kategorie:Example") should include(
      "++ Vector(\"cmtitle\" -> ParamValue.Single(\"Kategorie:Example\")))"
    )
    query("action=upload&filename=Example.jpg") should include(
      "UploadParams().filename(FileName(\"Example.jpg\"))"
    )
    query("action=query&list=allpages&apfrom=B") should include(".from(TitleText(\"B\"))")
    val pages = query("action=query&titles=Main%20Page|API")
    pages should include(
      ".pages(PageSelection.Titles(Seq(PageTitle(\"Main Page\"), PageTitle(\"API\"))))"
    )
    importsOf(pages, ImportTitle) shouldBe 1
    val spaced = query("action=query&titles=Main_Page")
    spaced should include(".param(\"titles\", ParamValue.Multi(Seq(\"Main_Page\")))")
    spaced should not include ImportTitle
  }

  it should "write a user value as the case of its form, a form the parameter lacks as a pair" in {
    val ImportUserName = "// import ua.org.wikimedia.mediawiki4s.user.UserName"
    val ImportUserTarget = "// import ua.org.wikimedia.mediawiki4s.user.UserTarget"
    val blocks = query("action=query&list=blocks&bkusers=192.0.2.5|ExampleUser")
    blocks should include(
      ".whose(BlocksParams.Whose.Users(Seq(UserTarget.Ip(\"192.0.2.5\"), UserName(\"ExampleUser\"))))"
    )
    importsOf(blocks, ImportUserName) shouldBe 1
    importsOf(blocks, ImportUserTarget) shouldBe 1
    query("action=block&user=192.0.2.0/24") should include(
      "BlockParams(BlockParams.Target.User(UserTarget.Range(\"192.0.2.0/24\")))"
    )
    val byId = query("action=query&prop=revisions&titles=Example&rvuser=%231001")
    byId should include("RevisionsParams().users(UserFilter.Only(UserTarget.Id(UserId(1001))))")
    importsOf(byId, "// import ua.org.wikimedia.mediawiki4s.id.UserId") shouldBe 1
    query("action=query&list=usercontribs&ucuser=ExampleImport%3EExampleUser") should include(
      "UserContribsParams(UserContribsParams.By.Users(Seq(UserTarget.Interwiki(\"ExampleImport>ExampleUser\"))))"
    )
    val spaced = query("action=query&prop=revisions&titles=Example&rvuser=Example_User")
    spaced should include(".param(\"rvuser\", ParamValue.Single(\"Example_User\"))")
    spaced should not include ImportUserName
    query("action=query&list=usercontribs&ucuser=%231001") should include(
      // ucuser takes no user id, and a module whose argument sum it is goes raw
      "Vector(\"ucuser\" -> ParamValue.Multi(Seq(\"#1001\"))))"
    )
    query("action=query&prop=revisions&titles=Example&rvuser=%230001") should include(
      ".param(\"rvuser\", ParamValue.Single(\"#0001\"))"
    )
  }

  it should "write an id as its type, each type imported once" in {
    val two = query("action=query&pageids=1|2")
    two should include("QueryParams().pages(PageSelection.Ids(Seq(PageId(1), PageId(2))))")
    importsOf(two, ImportPageId) shouldBe 1
    query("action=query&pageids=3000000000") should include("Ids(Seq(PageId(3000000000L)))")
    val revisions = query("action=query&prop=revisions&revids=7&rvstartid=5")
    revisions should include(
      "QueryParams().prop(QueryParams.Prop.Revisions).pages(PageSelection.Revisions(Seq(RevisionId(7))))"
    )
    revisions should include("RevisionsParams().start(RevisionsParams.Start.From(RevisionId(5)))")
    importsOf(revisions, ImportRevisionId) shouldBe 1
    val both = query("action=query&pageids=7&list=logevents&leids=9")
    both should include("LogEventsParams().ids(LogId(9))")
    importsOf(both, ImportPageId) shouldBe 1
    importsOf(both, ImportLogId) shouldBe 1
    val patrol = query("action=patrol&rcid=7")
    patrol should include("PatrolParams(PatrolParams.Target.RecentChange(RecentChangeId(7)))")
    importsOf(patrol, "// import ua.org.wikimedia.mediawiki4s.id.RecentChangeId") shouldBe 1
    val built: ApiRequest = QueryParams.meta.request(
      QueryParams()
        .pages(PageSelection.Ids(Seq(PageId(7))))
        .list(QueryParams.List.Logevents)
        .toParams ++
        LogEventsParams().ids(LogId(9)).toParams
    )
    wire(built.params) shouldBe Map("pageids" -> "7", "list" -> "logevents", "leids" -> "9")
  }

  it should "keep an id that is not one whole number as written" in {
    Seq("x", "07", "1|x").foreach { value =>
      val text = query(s"action=query&pageids=$value")
      text should include(".param(\"pageids\", ParamValue.")
      text should not include "mediawiki4s.id."
    }
  }

  it should "write the values of each kind" in {
    query(
      "action=query&pageids=1|2&list=categorymembers&cmtitle=Category:C&cmnamespace=0|-1&cmlimit=20"
    ) shouldBe
      ImportPageId + "\n" + ImportSelection + "\n" + ImportCategory + "\n" + ImportNamespace + "\n" +
      ImportPageRef + "\n" +
      "QueryParams.meta.request(QueryParams().pages(PageSelection.Ids(Seq(PageId(1), PageId(2)))).list(QueryParams.List.Categorymembers).toParams ++ " +
      "CategoryMembersParams(PageRef.Title(Category(\"C\"))).namespace(Namespace.Main, Namespace.Special).limit(20).toParams)"
    query("action=opensearch&search=x&namespace=*") shouldBe
      "OpenSearchParams(\"x\").namespaceAll().toRequest"
    query("action=undelete&title=T&timestamps=2007-07-03T22:00:45Z|2007-07-02T19:48:56Z") shouldBe
      ImportInstant + "\n" + ImportTitle + "\n" +
      "UndeleteParams(PageTitle(\"T\")).timestamps(Instant.parse(\"2007-07-03T22:00:45Z\"), " +
      "Instant.parse(\"2007-07-02T19:48:56Z\")).toRequest"
    query("action=query&titles=%1FA|B%1FC&redirects=1") shouldBe
      ImportSelection + "\n" + ImportTitle + "\n" +
      "QueryParams().pages(PageSelection.Titles(Seq(PageTitle(\"A|B\"), PageTitle(\"C\")))).redirects().toRequest"
  }

  it should "write an open enumeration's unknown value as a string" in {
    query("action=query&prop=revisions&titles=T&rvslots=main|extra") shouldBe
      ImportSelection + "\n" + ImportTitle + "\n" +
      "QueryParams.meta.request(QueryParams().prop(QueryParams.Prop.Revisions)" +
      ".pages(PageSelection.Titles(Seq(PageTitle(\"T\")))).toParams ++ " +
      "RevisionsParams().slots(RevisionsParams.Slots.Main, \"extra\").toParams)"
  }

  it should "write a templated parameter with its variables first" in {
    query("action=query&prop=revisions&titles=T&rvcontentformat-main=text/x-wiki") should include(
      "RevisionsParams().contentformatSlot(\"main\", RevisionsParams.ContentformatSlot.TextXWiki)"
    )
  }

  it should "fall back to param for an unknown parameter, a dynamic one and a malformed value" in {
    query("action=query&list=categorymembers&cmtitle=Category:C&cmfoo=1") should include(
      "CategoryMembersParams(PageRef.Title(Category(\"C\"))).param(\"cmfoo\", ParamValue.Single(\"1\"))"
    )
    query(
      "action=clientlogin&username=Example&logintoken=123ABC&loginreturnurl=http://example.org/"
    ) shouldBe
      ImportParamValue + "\n" +
      "ClientLoginParams(\"123ABC\").param(\"username\", ParamValue.Single(\"Example\"))" +
      ".returnurl(\"http://example.org/\").toRequest"
    query("action=query&list=categorymembers&cmtitle=Category:C&cmstart=now") should include(
      "(PageRef.Title(Category(\"C\"))).param(\"cmstart\", ParamValue.Single(\"now\"))"
    )
    // A malformed member of the module's argument sum leaves the whole module raw.
    query("action=query&list=categorymembers&cmpageid=abc") should include(
      "++ Vector(\"cmpageid\" -> ParamValue.Single(\"abc\")))"
    )
  }

  it should "keep a multi-value whose typed values would not send its wire value" in {
    // A lone U+001F splits into no values, which a setter would send as "", not as U+001F.
    val separator = Snippet.literal("\u001f")
    Snippet.render(ApiRequest("query", "titles" -> Single("\u001f")), docs, off) shouldBe
      ImportParamValue + "\n" +
      s"QueryParams().param(\"titles\", ParamValue.Single($separator)).toRequest"
    Snippet.render(ApiRequest("query", "titles" -> Single("\u001fA")), docs, off) should include(
      ".param(\"titles\", ParamValue.Single(" + Snippet.literal("\u001fA") + "))"
    )
    // The same for an argument: the module is written as its pairs.
    Snippet.render(
      ApiRequest("protect", "title" -> Single("A"), "protections" -> Single("\u001f")),
      docs,
      off
    ) should include(s"\"protections\" -> ParamValue.Single($separator)")
    // A value the setter sends as it is keeps the typed form.
    Snippet.render(ApiRequest("query", "titles" -> Single("\u001fA|B")), docs, off) shouldBe
      ImportSelection + "\n" + ImportTitle + "\n" +
      "QueryParams().pages(PageSelection.Titles(Seq(PageTitle(\"A|B\")))).toRequest"
    Snippet.render(ApiRequest("query", "titles" -> Single("A|")), docs, off) shouldBe
      ImportSelection + "\n" + ImportTitle + "\n" +
      "QueryParams().pages(PageSelection.Titles(Seq(PageTitle(\"A\"), PageTitle(\"\")))).toRequest"
  }

  it should "fall back to param for an internal value of an enumeration" in {
    val mixed = ApiDocs(Vector("bare", "core"))
    val code = Snippet.render(
      "query",
      Query.parse(
        "action=query&list=categorymembers&cmtitle=Category:Example&cmtype=page|hidden",
        mixed
      ),
      mixed,
      off
    )
    code shouldBe
      ImportParamValue + "\n" +
      "// import ua.org.wikimedia.mediawiki4s.bare.generated.CategoryMembersParams\n" +
      "QueryParams.meta.request(QueryParams().list(QueryParams.List.Categorymembers).toParams ++ " +
      "CategoryMembersParams(\"Category:Example\").param(\"cmtype\", " +
      "ParamValue.Multi(Seq(\"page\", \"hidden\"))).toParams)"
  }

  it should "write a module that cannot take its arguments as raw parameters" in {
    query("action=emailuser&target=WikiSysop&text=Content&token=123ABC") shouldBe
      ImportParamValue + "\n" +
      "EmailUserParams.meta.request(Vector(\"target\" -> ParamValue.Single(\"WikiSysop\"), " +
      "\"text\" -> ParamValue.Single(\"Content\"), \"token\" -> ParamValue.Single(\"123ABC\")))"
    query("action=imagerotate&rotation=45&titles=File:A.png") should include(
      "\"rotation\" -> ParamValue.Single(\"45\")"
    )
    query("action=nosuchaction&a=b") shouldBe
      ImportParamValue + "\n" + "ApiRequest(\"nosuchaction\", \"a\" -> ParamValue.Single(\"b\"))"
  }

  it should "give the main module's parameters to MainParams" in {
    query("action=query&meta=siteinfo&uselang=de") shouldBe
      "QueryParams.meta.request(QueryParams().meta(QueryParams.Meta.Siteinfo).toParams ++ " +
      "MainParams().uselang(\"de\").toParams)"
  }

  it should "escape a string literal" in {
    Snippet.render(
      "opensearch",
      Vector("search" -> Single("a\"b\\c\u0001d\u200ee\nКиїв \\u0041")),
      docs,
      off
    ) shouldBe
      "OpenSearchParams(\"a\\\"b\\\\c\\u0001d\\u200ee\\u000aКиїв \\\\u0041\").toRequest"
  }

  it should "write a pack's class with its import" in {
    query("action=wbgetentities&ids=Q1|Q2&props=labels&languagefallback=") shouldBe
      "// import ua.org.wikimedia.mediawiki4s.wikibase.generated.WbGetEntitiesParams\n" +
      "WbGetEntitiesParams().ids(\"Q1\", \"Q2\").props(WbGetEntitiesParams.Props.Labels)" +
      ".languagefallback().toRequest"
    query("action=query&prop=globalusage&titles=File:Example.jpg&gulimit=5&guprop=url") shouldBe
      ImportSelection + "\n" + ImportTitle + "\n" +
      "// import ua.org.wikimedia.mediawiki4s.wikimedia.generated.GlobalUsageParams\n" +
      "QueryParams.meta.request(QueryParams().prop(\"globalusage\")" +
      ".pages(PageSelection.Titles(Seq(PageTitle(\"File:Example.jpg\")))).toParams ++ " +
      "GlobalUsageParams().limit(5).prop(GlobalUsageParams.Prop.Url).toParams)"
  }

  it should "render an ApiRequest, dropping an action parameter" in {
    Snippet.render(OpenSearchParams("Example").limitMax().toRequest, docs, off) shouldBe
      "OpenSearchParams(\"Example\").limitMax().toRequest"
    Snippet.render(
      "opensearch",
      Vector("action" -> Single("opensearch"), "search" -> Single("x")),
      docs,
      off
    ) shouldBe
      "OpenSearchParams(\"x\").toRequest"
  }

  it should "render every example of the core set" in {
    val examples = docs.modules.filter(_.set == "core").flatMap(_.examples)
    examples should not be empty
    examples.foreach(example => query(example.query) should not be empty)
  }

  // The code below is what `render` writes, compiled here as it is: it builds the same parameters.

  it should "write code that compiles and builds the request" in {
    val one = Snippet.render(
      "undelete",
      Query.parse("action=undelete&title=T&timestamps=2007-07-03T22:00:45Z", docs).drop(1),
      docs,
      off
    )
    one shouldBe ImportInstant + "\n" + ImportTitle + "\n" +
      "UndeleteParams(PageTitle(\"T\")).timestamps(Instant.parse(\"2007-07-03T22:00:45Z\")).toRequest"
    val built: ApiRequest =
      UndeleteParams(PageTitle("T")).timestamps(Instant.parse("2007-07-03T22:00:45Z")).toRequest
    wire(built.params) shouldBe Map("title" -> "T", "timestamps" -> "2007-07-03T22:00:45Z")

    val q =
      "action=query&generator=categorymembers&gcmtitle=Category:C&gcmtype=page|bogus&prop=revisions" +
        "&rvslots=main|extra&rvcontentformat-main=text/x-wiki&export=&pageids=7&titles=%1FA|B%1FC" +
        "&uselang=de&gcmnamespace=*"
    val params = Query.parse(q, docs)
    query(
      q
    ) shouldBe ImportParamValue + "\n" + ImportCategory + "\n" + ImportPageRef + "\n" +
      "QueryParams.meta.request(QueryParams().prop(QueryParams.Prop.Revisions).`export`()" +
      ".param(\"pageids\", ParamValue.Multi(Seq(\"7\")))" +
      ".param(\"titles\", ParamValue.Multi(Seq(\"A|B\", \"C\"))).toParams ++ " +
      "CategoryMembersParams(PageRef.Title(Category(\"C\")))" +
      ".param(\"cmtype\", ParamValue.Multi(Seq(\"page\", \"bogus\"))).namespaceAll().toGeneratorParams ++ " +
      "RevisionsParams().slots(RevisionsParams.Slots.Main, \"extra\")" +
      ".contentformatSlot(\"main\", RevisionsParams.ContentformatSlot.TextXWiki).toParams ++ " +
      "MainParams().uselang(\"de\").toParams)"
    val combined: ApiRequest = QueryParams.meta.request(
      QueryParams()
        .prop(QueryParams.Prop.Revisions)
        .`export`()
        .param("pageids", ParamValue.Multi(Seq("7")))
        .param("titles", ParamValue.Multi(Seq("A|B", "C")))
        .toParams ++ CategoryMembersParams(PageRef.Title(Category("C")))
        .param("cmtype", ParamValue.Multi(Seq("page", "bogus")))
        .namespaceAll()
        .toGeneratorParams ++ RevisionsParams()
        .slots(RevisionsParams.Slots.Main, "extra")
        .contentformatSlot("main", RevisionsParams.ContentformatSlot.TextXWiki)
        .toParams ++ MainParams().uselang("de").toParams
    )
    wire(combined.params) shouldBe wire(params.filterNot((name, _) => name == "action"))

    val raw: ApiRequest = ApiRequest(
      "emailuser",
      "target" -> ParamValue.Single("WikiSysop"),
      "flag" -> ParamValue.Flag,
      "many" -> ParamValue.Multi(Seq("a", "b"))
    )
    Snippet.render(raw, docs, off) shouldBe ImportParamValue + "\n" +
      "EmailUserParams.meta.request(Vector(\"target\" -> ParamValue.Single(\"WikiSysop\"), " +
      "\"flag\" -> ParamValue.Flag, \"many\" -> ParamValue.Multi(Seq(\"a\", \"b\"))))"
    val rawBuilt: ApiRequest = EmailUserParams.meta.request(
      Vector(
        "target" -> ParamValue.Single("WikiSysop"),
        "flag" -> ParamValue.Flag,
        "many" -> ParamValue.Multi(Seq("a", "b"))
      )
    )
    rawBuilt.params shouldBe raw.params
    flags(rawBuilt) shouldBe flags(EmailUserParams("WikiSysop", "s", "t").toRequest)

    val commented: ApiRequest = QueryParams.meta.request(
      QueryParams() // Fetch data from and about MediaWiki.
        .list(QueryParams.List.Categorymembers)
        .toParams ++
        CategoryMembersParams( // List all pages in a given category.
          PageRef.Title(Category("Physics"))
        ).toParams
    )
    wire(commented.params) shouldBe Map(
      "list" -> "categorymembers",
      "cmtitle" -> "Category:Physics"
    )
  }

  "Query.parse" should "parse percent-encoding, +, | and \u001f, and flags" in {
    Query.parse("action=query&titles=A%20B|C+D&redirects=&indexpageids=1", docs) shouldBe
      Vector(
        "action" -> Single("query"),
        "titles" -> Multi(Seq("A B", "C D")),
        "redirects" -> Flag,
        "indexpageids" -> Flag
      )
    Query.parse("action=query&titles=%1FA|B%1FC", docs)(1) shouldBe ("titles" -> Multi(
      Seq("A|B", "C")
    ))
  }

  it should "decode an escape only of two ASCII hex digits" in {
    Query.decode("a%41b") shouldBe "aAb"
    Query.decode("a%\uFF11\uFF11b") shouldBe "a%\uFF11\uFF11b"
    Query.decode("a%\u0661\u0662b") shouldBe "a%\u0661\u0662b"
  }

  "Query.request" should "build a query's request, its action apart" in {
    Query.request("action=query&list=categorymembers&cmtitle=A&action=x", docs) shouldBe Some(
      ApiRequest(
        "query",
        "list" -> Multi(Seq("categorymembers")),
        "cmtitle" -> Single("A")
      )
    )
    Query.request("list=categorymembers&cmtitle=A", docs) shouldBe None
    Query.request("action=&list=categorymembers", docs) shouldBe None
  }

  "Query.parse" should "split only a parameter the docs know as multi" in {
    Query.parse("action=query&list=categorymembers&cmtitle=A|B&cmtype=page|subcat", docs) shouldBe
      Vector(
        "action" -> Single("query"),
        "list" -> Multi(Seq("categorymembers")),
        "cmtitle" -> Single("A|B"),
        "cmtype" -> Multi(Seq("page", "subcat"))
      )
    Query.parse("list=categorymembers&cmtype=page|subcat", docs) shouldBe
      Vector("list" -> Single("categorymembers"), "cmtype" -> Single("page|subcat"))
  }

  it should "split the parameters of a generator and keep what does not decode" in {
    Query.parse(
      "action=query&generator=categorymembers&gcmtype=page|file&x=100%&e=&&y",
      docs
    ) shouldBe
      Vector(
        "action" -> Single("query"),
        "generator" -> Single("categorymembers"),
        "gcmtype" -> Multi(Seq("page", "file")),
        "x" -> Single("100%"),
        "e" -> Single(""),
        "y" -> Single("")
      )
    Query.parse("action=query&titles=&redirects=yes&t=%C3%A9%E2", docs) shouldBe
      Vector(
        "action" -> Single("query"),
        "titles" -> Multi(Seq.empty),
        "redirects" -> Single("yes"),
        "t" -> Single("é\uFFFD")
      )
  }

  /** The hand-written set whose action has sums: `page` and `items` its arguments, `block` and
    * `diffto` its setters.
    */
  private lazy val grouped = ApiDocs(Vector("groups", "core"))

  private def groups(params: (String, ParamValue)*): String =
    Snippet.render(ApiRequest("examplegroups", params*), grouped)

  private val revisions =
    Vector("type" -> Single("revision"), "ids" -> Multi(Seq("7", "8")), "target" -> Single("X"))

  "Snippet of a sum" should "write a request's page id as the PageRef case" in {
    val code = groups((Vector("pageid" -> Single("7")) ++ revisions :+ ("fromid" -> Single("1")))*)
    code should endWith(
      "ExampleGroupsParams(PageRef.Id(PageId(7)), ExampleGroupsParams.Items.Revisions(" +
        "Seq(RevisionId(7), RevisionId(8)), Some(PageTitle(\"X\")))).fromid(PageId(1)).toRequest"
    )
    code should include("// import ua.org.wikimedia.mediawiki4s.title.PageRef\n")
    code should include(ImportRevisionId)
    groups((Vector("title" -> Single("X")) ++ revisions)*) should include(
      "ExampleGroupsParams(PageRef.Title(PageTitle(\"X\")), "
    )
  }

  it should "write an alone group's members as one case" in {
    val page = Vector("pageid" -> Single("7"))
    groups(
      (page ++ Vector(
        "type" -> Single("archive"),
        "ids" -> Single("20260102030405"),
        "target" -> Single("X")
      ))*
    ) should include(
      "ExampleGroupsParams.Items.Archived(Seq(Instant.parse(\"2026-01-02T03:04:05Z\")), PageTitle(\"X\"))"
    )
    groups((page ++ Vector("type" -> Single("revision"), "ids" -> Single("7")))*) should include(
      "ExampleGroupsParams.Items.Revisions(Seq(RevisionId(7)), None)"
    )
    groups((page ++ Vector("type" -> Single("page"), "targetid" -> Single("5")))*) should include(
      "ExampleGroupsParams.Items.Page(PageRef.Id(PageId(5)))"
    )
    val setters = groups(
      (page ++ revisions ++ Vector("diffto" -> Single("prev"), "reblock" -> Flag))*
    )
    setters should endWith(".diffto(DiffTo.Prev).block(ExampleGroupsParams.Block.Again).toRequest")
    setters should include("// import ua.org.wikimedia.mediawiki4s.modules.DiffTo\n")
    groups((page ++ revisions :+ ("diffto" -> Single("7")))*) should endWith(
      ".diffto(DiffTo.Revision(RevisionId(7))).toRequest"
    )
  }

  it should "write a compare side's relative revision as Compare.Relative" in {
    val code =
      groups((Vector("pageid" -> Single("7")) ++ revisions :+ ("torelative" -> Single("prev")))*)
    code should endWith(".to(Compare.Side.Relative(Compare.Relative.Prev)).toRequest")
    code should include("// import ua.org.wikimedia.mediawiki4s.modules.Compare\n")
    groups(
      (Vector("pageid" -> Single("7")) ++ revisions :+ ("torev" -> Single("9")))*
    ) should endWith(
      ".to(Compare.Side.Rev(RevisionId(9))).toRequest"
    )
  }

  it should "keep two members of a max group as param calls" in {
    val code =
      groups(
        (Vector("pageid" -> Single("7")) ++ revisions ++ Vector(
          "newblock" -> Flag,
          "reblock" -> Flag
        ))*
      )
    code should include(".param(\"newblock\", ")
    code should include(".param(\"reblock\", ")
    code should not include ".block("
  }

  it should "give no typed snippet for an only group set twice" in {
    val code = groups((Vector("pageid" -> Single("7"), "title" -> Single("X")) ++ revisions)*)
    code should include("ExampleGroupsParams.meta.request(Vector(")
    code should not include "PageRef"
  }
