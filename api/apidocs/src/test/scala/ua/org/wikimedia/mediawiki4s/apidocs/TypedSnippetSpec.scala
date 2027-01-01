package ua.org.wikimedia.mediawiki4s.apidocs

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.apidocs.Snippet.NotTyped
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.modules.Info

/** The typed form of reads, calls and writes: a request written as a call of core's bindings, or
  * why it has none.
  */
class TypedSnippetSpec extends AnyFlatSpec with Matchers:

  private lazy val docs = ApiDocs()
  private val typedOn = SnippetOptions(comments = false, redactSecrets = true, typed = true)
  private val commented = SnippetOptions(comments = true, redactSecrets = true, typed = true)
  private val kept = SnippetOptions(comments = false, redactSecrets = false, typed = true)
  private val ImportCategoryMembers =
    "// import ua.org.wikimedia.mediawiki4s.modules.CategoryMembers"
  private val ImportEdit = "// import ua.org.wikimedia.mediawiki4s.modules.Edit"
  private val ImportPurge = "// import ua.org.wikimedia.mediawiki4s.modules.Purge"
  private val ImportParamValue = "// import ua.org.wikimedia.mediawiki4s.api.ParamValue"
  private val ImportCategory = "// import ua.org.wikimedia.mediawiki4s.title.Category"
  private val ImportTitle = "// import ua.org.wikimedia.mediawiki4s.title.PageTitle"
  private val ImportSelection = "// import ua.org.wikimedia.mediawiki4s.modules.PageSelection"
  private val ImportPageRef = "// import ua.org.wikimedia.mediawiki4s.title.PageRef"

  private def request(query: String): ApiRequest = Query.request(query, docs).get

  private def typed(query: String): Either[NotTyped, String] =
    Snippet.typed(request(query), docs, typedOn)

  /** The expression of a typed snippet: its last line. */
  private def call(query: String): String = typed(query).map(_.linesIterator.toVector.last) match
    case Right(text)  => text
    case Left(reason) => fail(s"$query: no typed form: ${reason.summary}")

  private val listQuery = "action=query&list=categorymembers&cmtitle=Category:Physics"
  private val revisionsQuery =
    "action=query&prop=revisions&titles=API|Main%20Page&rvslots=*" +
      "&rvprop=timestamp|user|comment|content"
  private val generatorQuery =
    "action=query&generator=categorymembers&gcmtitle=Category:Physics&prop=info"
  private val redirectsQuery = "action=query&prop=langlinks&titles=Main%20Page&redirects="
  private val refusedQuery =
    "action=query&prop=revisions&titles=Main%20Page&rvlimit=5&rvprop=timestamp|user|comment"
  private val unknownPropQuery = "action=query&prop=revisions&titles=X&rvprop=ids|nosuchprop"
  private val pageSetGeneratorQuery = "action=query&generator=links&titles=Main%20Page&prop=info"
  private val listRedirectsQuery = "action=query&list=allpages&redirects="
  private val mixedQuery =
    "action=query&prop=revisions&meta=siteinfo&titles=Main%20Page&rvprop=user|comment"
  private val unreadableQuery = "action=query&meta=siteinfo&siprop=interwikimap"
  private val packQuery = "action=wbgetentities&ids=Q42"
  private val unknownActionQuery = "action=nosuchaction&x=1"

  private val all = Vector(
    listQuery,
    revisionsQuery,
    generatorQuery,
    redirectsQuery,
    refusedQuery,
    unknownPropQuery,
    pageSetGeneratorQuery,
    listRedirectsQuery,
    mixedQuery,
    unreadableQuery,
    packQuery,
    unknownActionQuery
  )

  "Snippet.typed" should "write one list module as a pager" in {
    val code = typed(listQuery).toOption.get
    code.linesIterator.toVector.last shouldBe
      "wiki.pager(CategoryMembers(CategoryMembersParams(PageRef.Title(Category(\"Physics\"))))).all"
    code.linesIterator.toVector should contain(ImportCategoryMembers)
  }

  it should "write a page set with a selection of the prop's values in request order" in {
    call(revisionsQuery) shouldBe
      "wiki.query.titles(Seq(PageTitle(\"API\"), PageTitle(\"Main Page\"))).prop(Revisions(Revisions.timestamp ++ " +
      "Revisions.user ++ Revisions.comment ++ Revisions.content, RevisionsParams().slotsAll()))" +
      ".pages.all"
  }

  it should "write a page set of titles, and leave a title with an underscore raw" in {
    val code = typed("action=query&titles=Main%20Page&prop=info").toOption.get
    code.linesIterator.toVector.last shouldBe
      "wiki.query.titles(Seq(PageTitle(\"Main Page\"))).prop(Info()).pages.all"
    code.linesIterator.toVector should contain(ImportTitle)
    typed("action=query&titles=Main_Page&prop=info") shouldBe
      Left(NotTyped.Changed("query", "titles"))
  }

  it should "write a generator with a prop module" in {
    call(generatorQuery) shouldBe
      "wiki.query.generator(CategoryMembers(CategoryMembersParams(PageRef.Title(Category(\"Physics\")))))" +
      ".prop(Info()).pages.all"
  }

  it should "write redirects as .redirects()" in {
    call(redirectsQuery) should endWith(".prop(LangLinks()).redirects().pages.all")
  }

  it should "write page ids as PageId values and revision ids as RevisionId values" in {
    typed("action=query&prop=info&pageids=1|2").map(_.linesIterator.toVector) shouldBe Right(
      Vector(
        "// import ua.org.wikimedia.mediawiki4s.modules.Info",
        "// import ua.org.wikimedia.mediawiki4s.id.PageId",
        "wiki.query.pageIds(Seq(PageId(1), PageId(2))).prop(Info()).pages.all"
      )
    )
    typed("action=query&prop=categories&revids=7").map(_.linesIterator.toVector) shouldBe Right(
      Vector(
        "// import ua.org.wikimedia.mediawiki4s.modules.Categories",
        "// import ua.org.wikimedia.mediawiki4s.id.RevisionId",
        "wiki.query.revIds(Seq(RevisionId(7))).prop(Categories()).pages.all"
      )
    )
    call("action=query&prop=info&revids=2300000000|7") shouldBe
      "wiki.query.revIds(Seq(RevisionId(2300000000L), RevisionId(7))).prop(Info()).pages.all"
    call("action=query&prop=info&pageids=3000000000") shouldBe
      "wiki.query.pageIds(Seq(PageId(3000000000L))).prop(Info()).pages.all"
    typed("action=query&prop=info&pageids=x") shouldBe Left(NotTyped.StrayParameter("pageids"))
  }

  it should "write a page-id set that compiles" in {
    typeCheckErrors(
      "(wiki: Wiki[Identity]) => wiki.query.pageIds(Seq(PageId(1), PageId(2))).prop(Info()).pages.all"
    ) shouldBe empty
  }

  it should "write a revision-id set that compiles" in {
    typeCheckErrors(
      "(wiki: Wiki[Identity]) => wiki.query.revIds(Seq(RevisionId(7))).prop(Info()).pages.all"
    ) shouldBe empty
  }

  it should "include the selections without a prop value beside the chosen ones" in {
    call("action=query&prop=info&titles=X&inprop=url") should
      include(".prop(Info(Info.default ++ Info.url))")
    call("action=query&prop=categories&titles=X&clprop=hidden|sortkey") should
      include(".prop(Categories(Categories.title ++ Categories.hidden ++ Categories.sortkey))")
  }

  it should "pick the first selection in table order of two that send the same value" in {
    call("action=query&prop=imageinfo&titles=File:X.png&iiprop=url&iiurlwidth=120") should
      include(
        ".prop(ImageInfo(ImageInfo.filehidden ++ ImageInfo.url, ImageInfoParams().urlwidth(120L)))"
      )
  }

  it should "import the id and namespace types its params pass, in the whole text" in {
    typed("action=compare&fromrev=1&torev=2") shouldBe Right(
      "// import ua.org.wikimedia.mediawiki4s.modules.Compare\n" +
        "// import ua.org.wikimedia.mediawiki4s.id.RevisionId\n" +
        "wiki.call(Compare(Compare.default, CompareParams().from(Compare.Side.Rev(RevisionId(1))).to(Compare.Side.Rev(RevisionId(2)))))"
    )
    typed("action=query&list=recentchanges&rcnamespace=0").map(_.linesIterator.toVector) should
      matchPattern {
        case Right(lines: Vector[String] @unchecked)
            if lines.contains("// import ua.org.wikimedia.mediawiki4s.title.Namespace") =>
      }
  }

  it should "use the default selection without a prop when it sends the recorded default" in {
    call("action=query&list=recentchanges") shouldBe "wiki.pager(RecentChanges()).all"
    call("action=query&list=recentchanges&rcnamespace=0") shouldBe
      "wiki.pager(RecentChanges(RecentChanges.default, RecentChangesParams().namespace(Namespace.Main))).all"
    typed("action=query&prop=revisions&titles=X") shouldBe Left(
      NotTyped.NoDefault("query+revisions")
    )
    typed("action=query&prop=imageinfo&titles=File:X.png") shouldBe
      Left(NotTyped.NoDefault("query+imageinfo"))
  }

  it should "write a meta module as a call, in the form that sends what the request sends" in {
    call("action=query&meta=siteinfo") shouldBe "wiki.call(SiteInfo())"
    call("action=query&meta=siteinfo&siprop=general|namespaces") should
      startWith("wiki.call(SiteInfo(SiteInfoParams().prop(")
    call("action=query&meta=userinfo") shouldBe "wiki.call(UserInfo())"
    call("action=query&meta=userinfo&uiprop=groups|rights|ratelimits") shouldBe
      "wiki.call(UserInfo())"
    typed("action=query&meta=userinfo&uiprop=groups") shouldBe
      Left(NotTyped.Changed("query+userinfo", "uiprop"))
  }

  it should "write the generator form of a selection binding, which sends no prop" in {
    call("action=query&generator=recentchanges&grcnamespace=0&prop=info") should
      include(
        ".generator(RecentChanges(RecentChanges.default, RecentChangesParams().namespace(Namespace.Main)))"
      )
    typed("action=query&generator=recentchanges&grcprop=title&prop=info") shouldBe
      Left(NotTyped.Changed("query+recentchanges", "grcprop"))
    call("action=query&generator=templates&prop=info") shouldBe
      "wiki.query.generator(Templates.generator(TemplatesParams())).prop(Info()).pages.all"
  }

  it should "keep the order prop= names its modules in" in {
    call("action=query&prop=info|categories&titles=X") shouldBe
      "wiki.query.titles(Seq(PageTitle(\"X\"))).prop(Info()).prop(Categories()).pages.all"
    call("action=query&prop=categories|info&titles=X") shouldBe
      "wiki.query.titles(Seq(PageTitle(\"X\"))).prop(Categories()).prop(Info()).pages.all"
  }

  it should "leave rvslots=main with content to the binding, which sends it itself" in {
    call("action=query&prop=revisions&titles=X&rvprop=content&rvslots=main") shouldBe
      "wiki.query.titles(Seq(PageTitle(\"X\"))).prop(Revisions(Revisions.content)).pages.all"
  }

  it should "have no typed form for slots without the main slot, which content reads alone" in {
    typed("action=query&prop=revisions&titles=X&rvprop=content&rvslots=aux") shouldBe
      Left(NotTyped.Unreadable("query+revisions"))
    call("action=query&prop=revisions&titles=X&rvprop=content&rvslots=*") should
      startWith("wiki.query.titles(Seq(PageTitle(\"X\"))).prop(Revisions(")
    call("action=query&prop=revisions&titles=X&rvprop=content&rvslots=aux|main") should
      startWith("wiki.query.titles(Seq(PageTitle(\"X\"))).prop(Revisions(")
    typed("action=query&list=allrevisions&arvprop=content&arvslots=aux") shouldBe
      Left(NotTyped.Unreadable("query+allrevisions"))
    call("action=query&list=allrevisions&arvprop=content&arvslots=main") should
      startWith("wiki.pager(AllRevisions(")
    typed("action=query&list=alldeletedrevisions&adruser=X&adrprop=content&adrslots=aux") shouldBe
      Left(NotTyped.Unreadable("query+alldeletedrevisions"))
  }

  it should "have no typed form for a page set that names a page twice, which the engine sends once" in {
    for (wire, value) <- Vector("titles" -> "A|B|A", "pageids" -> "1|1", "revids" -> "7|8|7") do
      typed(s"action=query&prop=info&$wire=$value") shouldBe Left(NotTyped.StrayParameter(wire))
  }

  it should "have no typed form for a selector that names a module twice, which the call sends once" in {
    typed("action=query&list=allpages|allpages") shouldBe Left(NotTyped.StrayParameter("list"))
    typed("action=query&meta=siteinfo|siteinfo") shouldBe Left(NotTyped.StrayParameter("meta"))
    typed("action=query&titles=A&prop=info|info") shouldBe Left(NotTyped.StrayParameter("prop"))
    typed("action=query&list=allpages").isRight shouldBe true
    typed("action=query&titles=A&prop=info").isRight shouldBe true
  }

  it should "compare an addition's value as sent, its values in order" in {
    typed("action=query&meta=userinfo&uiprop=ratelimits|groups|rights") shouldBe
      Left(NotTyped.Changed("query+userinfo", "uiprop"))
  }

  it should "name the parameter no form carries" in {
    typed("action=query&meta=userinfo&uiprop=groups|rights|ratelimits&uiattachedwiki=x") shouldBe
      Left(NotTyped.Changed("query+userinfo", "uiattachedwiki"))
  }

  it should "have no typed form for an empty page set" in {
    for wire <- Vector("titles", "pageids", "revids") do
      typed(s"action=query&prop=info&$wire=") shouldBe Left(NotTyped.StrayParameter(wire))
  }

  it should "leave out the library's own parameters" in {
    call("action=query&list=allpages&maxlag=5&format=json&formatversion=2&continue=") shouldBe
      "wiki.pager(AllPages()).all"
  }

  it should "lay out each call on a line of its own with its module's help under comments" in {
    val lines =
      Snippet.typed(request(generatorQuery), docs, commented).toOption.get.linesIterator.toVector
    lines.head shouldBe ImportCategoryMembers
    lines.tail.head shouldBe "// import ua.org.wikimedia.mediawiki4s.modules.Info"
    lines(2) shouldBe ImportCategory
    lines(3) shouldBe ImportPageRef
    lines(4) shouldBe "wiki.query"
    lines(5) should startWith(
      "  .generator(CategoryMembers(CategoryMembersParams(PageRef.Title(Category(\"Physics\"))))) // "
    )
    lines(6) should startWith("  .prop(Info()) // ")
    lines.drop(7) shouldBe Vector("  .pages", "  .all")
    val list =
      Snippet.typed(request(listQuery), docs, commented).toOption.get.linesIterator.toVector
    list.takeRight(2).head should startWith("wiki.pager(CategoryMembers(")
    list.takeRight(2).head should include(") // ")
    list.last shouldBe "  .all"
  }

  it should "redact a secret, or have no typed form when the secret is kept" in {
    val secret = "action=query&list=allpages&appassword=hunter2-secret"
    val code = Snippet.typed(request(secret), docs, typedOn).toOption.get
    code should not include "hunter2"
    code should include("\"<redacted>\"")
    Snippet.typed(request(secret), docs, kept) shouldBe Left(NotTyped.Secret("appassword"))
  }

  it should "give the reason a request stays raw" in {
    typed(refusedQuery) shouldBe Left(NotTyped.Refused("query+revisions", "rvlimit"))
    typed(unknownPropQuery) shouldBe
      Left(NotTyped.NoSelection("query+revisions", Set("ids", "nosuchprop")))
    typed(pageSetGeneratorQuery) shouldBe Left(NotTyped.PageSetWithGenerator)
    typed(listRedirectsQuery) shouldBe Left(NotTyped.StrayParameter("redirects"))
    typed(mixedQuery) shouldBe Left(NotTyped.Mixed)
    typed(unreadableQuery) shouldBe Left(NotTyped.Unreadable("query+siteinfo"))
    typed(packQuery) shouldBe Left(NotTyped.NoBinding("wbgetentities"))
    typed(unknownActionQuery) shouldBe Left(NotTyped.UnknownAction("nosuchaction"))
  }

  it should "have no typed form for the other cases the shapes and bindings rule out" in {
    typed("action=query&list=allpages|categorymembers&cmtitle=X") shouldBe Left(NotTyped.Mixed)
    typed("action=query&prop=info") shouldBe Left(NotTyped.Mixed)
    typed("action=query&prop=nosuch&titles=X") shouldBe Left(NotTyped.NoBinding("query+nosuch"))
    typed("action=query&prop=pageimages&titles=X") shouldBe
      Left(NotTyped.NoBinding("query+pageimages"))
    typed("action=query&list=allpages&uselang=en") shouldBe
      Left(NotTyped.StrayParameter("uselang"))
    typed("action=query&prop=info&titles=X&indexpageids=") shouldBe
      Left(NotTyped.StrayParameter("indexpageids"))
    typed("action=query&prop=&titles=X") shouldBe Left(NotTyped.StrayParameter("prop"))
    typed("action=query&prop=info&titles=X&redirects=no") shouldBe
      Left(NotTyped.StrayParameter("redirects"))
    typed("action=query&list=search") shouldBe Left(NotTyped.NotBuildable("query+search"))
    typed(
      "action=query&prop=revisions&titles=X&rvprop=content&rvcontentformat-main=text/x-wiki"
    ) shouldBe
      Left(NotTyped.Templated("rvcontentformat-main"))
    typed("action=query&prop=info&titles=X&inprop=") shouldBe
      Left(NotTyped.NoSelection("query+info", Set.empty))
  }

  it should "refuse a thumbnail size the binding refuses" in {
    val base = "action=query&prop=imageinfo&titles=File:X.png&iiprop=url"
    typed(s"$base&iiurlwidth=0") shouldBe Left(NotTyped.Refused("query+imageinfo", "iiurlwidth"))
    typed(s"$base&iiurlheight=wide") shouldBe
      Left(NotTyped.Refused("query+imageinfo", "iiurlheight"))
  }

  it should "keep the read rules of a list's model" in {
    typed("action=query&list=categorymembers&cmtitle=Category:X&cmprop=timestamp") shouldBe
      Left(NotTyped.Unreadable("query+categorymembers"))
    call("action=query&list=categorymembers&cmtitle=Category:X&cmprop=ids|title|timestamp") should
      startWith("wiki.pager(CategoryMembers(")
  }

  // Calls and writes of an action

  it should "write a typed write as a call of its binding, its params in the request's order" in {
    call(
      "action=edit&title=Test&summary=test%20summary&text=article%20content&baserevid=1234567" +
        "&token=123ABC"
    ) shouldBe
      "wiki.call(Edit(EditParams(PageRef.Title(PageTitle(\"Test\"))).summary(\"test summary\")" +
      ".text(\"article content\").baserevid(RevisionId(1234567))))"
    typed("action=edit&title=Test&text=x&token=123ABC").map(_.linesIterator.toVector.head) shouldBe
      Right(ImportEdit)
    call(
      "action=move&from=Badtitle&to=Goodtitle&token=123ABC&reason=Misspelled%20title&movetalk="
    ) shouldBe
      "wiki.call(Move(MoveParams(PageRef.Title(PageTitle(\"Badtitle\")), PageTitle(\"Goodtitle\"))" +
      ".reason(\"Misspelled title\")" +
      ".movetalk()))"
  }

  it should "write a purge's titles as a page selection, and no typed generator" in {
    call("action=purge&titles=Main%20Page|API") shouldBe
      "wiki.call(Purge(PurgeParams()" +
      ".pages(PageSelection.Titles(Seq(PageTitle(\"Main Page\"), PageTitle(\"API\"))))))"
    typed("action=purge&generator=allpages&gapnamespace=0&gaplimit=10") shouldBe
      Left(NotTyped.Mixed)
    typed("action=purge&generator=allpages") shouldBe Left(NotTyped.Mixed)
  }

  it should "publish a stashed upload, and have no typed form for an upload from a url" in {
    // `Query.request` reads a boolean's `1` as the flag, which MediaWiki reads alike.
    call("action=upload&filename=Wiki.png&filekey=filekey&ignorewarnings=1&token=123ABC") shouldBe
      "wiki.call(Upload.publish(UploadParams().filename(FileName(\"Wiki.png\")).filekey(\"filekey\")" +
      ".ignorewarnings()))"
    typed(
      "action=upload&filename=Wiki.png&url=http%3A//upload.example.org/Wiki.png&token=123ABC"
    ) shouldBe Left(NotTyped.Unreadable("upload"))
  }

  it should "write the call bindings of an action, with a selection where they take one" in {
    call("action=paraminfo&modules=parse|query%2Ballpages") shouldBe
      "wiki.call(ParamInfo(ParamInfoParams().modules(\"parse\", \"query+allpages\")))"
    call("action=compare&fromrev=1&torev=2") shouldBe
      "wiki.call(Compare(Compare.default, CompareParams().from(Compare.Side.Rev(RevisionId(1))).to(Compare.Side.Rev(RevisionId(2)))))"
    call("action=parse&page=Example&prop=text|categories") shouldBe
      "wiki.call(Parse(Parse.title ++ Parse.parsedsummary ++ Parse.visibility ++ Parse.text ++ " +
      "Parse.categories, " +
      "ParseParams().source(ParseParams.Source.Page(PageRef.Title(PageTitle(\"Example\"))))))"
    call("action=expandtemplates&text=%7B%7BExample%7D%7D&prop=wikitext") shouldBe
      "wiki.call(ExpandTemplates(ExpandTemplates.wikitext, " +
      "ExpandTemplatesParams(\"{{Example}}\")))"
  }

  it should "carry a name the docs lack in an action's request with param, not drop it" in {
    call("action=edit&title=X&foo=bar&token=123ABC") shouldBe
      "wiki.call(Edit(EditParams(PageRef.Title(PageTitle(\"X\"))).param(\"foo\", ParamValue.Single(\"bar\"))))"
    typed("action=edit&title=X&foo=bar").map(
      _.linesIterator.toVector.takeWhile(_.startsWith(Snippet.ImportLine))
    ) shouldBe Right(Vector(ImportEdit, ImportParamValue, ImportPageRef, ImportTitle))
  }

  it should "give the reason an action's call stays raw" in {
    typed("action=parse&page=Example") shouldBe Left(NotTyped.NoDefault("parse"))
    typed("action=expandtemplates&text=x") shouldBe Left(NotTyped.NoDefault("expandtemplates"))
    typed("action=parse&text=x&onlypst=&prop=text") shouldBe
      Left(NotTyped.Refused("parse", "onlypst"))
    typed("action=compare&fromrev=1&torev=2&slots=main") shouldBe
      Left(NotTyped.Refused("compare", "slots"))
    typed("action=edit&title=Test&text=x&uselang=en&token=123ABC") shouldBe
      Left(NotTyped.StrayParameter("uselang"))
    typed("action=login&lgname=ExampleUser&lgpassword=x&lgtoken=x") shouldBe
      Left(NotTyped.NoBinding("login"))
    typed("action=emailuser&target=ExampleUser&text=x&token=123ABC") shouldBe
      Left(NotTyped.NoBinding("emailuser"))
  }

  it should "write the user's info as a call, and no typed form for a uiprop it would change" in {
    call("action=query&meta=userinfo") shouldBe "wiki.call(UserInfo())"
    typed("action=query&meta=userinfo&uiprop=blockinfo|groups|rights|hasmsg") shouldBe
      Left(NotTyped.Changed("query+userinfo", "uiprop"))
  }

  it should "never show a secret of a write or a login when secrets are redacted" in {
    val edit = request("action=edit&title=Test&text=x&token=s3cr3t")
    val login = request("action=login&lgname=ExampleUser&lgpassword=s3cr3t&lgtoken=s3cr3t")
    for redact <- Vector(true, false); comments <- Vector(true, false) do
      val options = SnippetOptions(comments, redact, typed = true)
      val rawOptions = options.copy(typed = false)
      withClue(options) {
        Snippet.typed(edit, docs, options).isRight shouldBe true
        Snippet.render(edit, docs, options) should not include "s3cr3t"
        Snippet.typed(login, docs, options) shouldBe Left(NotTyped.NoBinding("login"))
        // The raw form, as without `typed`: redacted, or the values kept when asked for.
        Snippet.render(login, docs, options) shouldBe Snippet.render(login, docs, rawOptions)
        if redact then Snippet.render(login, docs, options) should not include "s3cr3t"
      }
  }

  it should "leave the session's token out of a kept write, and keep no other secret" in {
    call("action=edit&title=Test&text=x&token=s3cr3t") should not include "s3cr3t"
    Snippet.typed(request("action=edit&title=Test&text=x&token=s3cr3t"), docs, kept) shouldBe
      Right(
        "// import ua.org.wikimedia.mediawiki4s.modules.Edit\n" +
          ImportPageRef + "\n" + ImportTitle + "\n" +
          "wiki.call(Edit(EditParams(PageRef.Title(PageTitle(\"Test\"))).text(\"x\")))"
      )
    val other = request("action=edit&title=Test&text=x&password=s3cr3t&token=s3cr3t")
    Snippet.typed(other, docs, kept) shouldBe Left(NotTyped.Secret("password"))
    val redacted = Snippet.typed(other, docs, typedOn).toOption.get
    redacted should not include "s3cr3t"
    redacted should include("\"<redacted>\"")
  }

  it should "lay out an action's call on one line with its module's help under comments" in {
    val lines = Snippet
      .typed(request("action=purge&titles=Main%20Page"), docs, commented)
      .toOption
      .get
      .linesIterator
      .toVector
    val code =
      "wiki.call(Purge(PurgeParams().pages(PageSelection.Titles(Seq(PageTitle(\"Main Page\")))))) // "
    lines should have size 4
    lines.take(3) shouldBe Vector(ImportPurge, ImportSelection, ImportTitle)
    lines.last should startWith(code)
    lines.last.length should be > code.length
  }

  "NotTyped" should "say each reason in one line" in {
    val reasons = Vector(
      NotTyped.UnknownAction("x"),
      NotTyped.NoBinding("query+x"),
      NotTyped.Mixed,
      NotTyped.StrayParameter("x"),
      NotTyped.PageSetWithGenerator,
      NotTyped.NoSelection("query+x", Set("a", "b")),
      NotTyped.NoDefault("query+x"),
      NotTyped.Refused("query+x", "x"),
      NotTyped.Changed("query+x", "x"),
      NotTyped.Unreadable("query+x"),
      NotTyped.NotBuildable("query+x"),
      NotTyped.Templated("x"),
      NotTyped.Secret("x")
    )
    for reason <- reasons do
      withClue(reason)(reason.summary should (not be empty and not include "\n"))
  }

  it should "quote a module path the same way in every reason that names one" in {
    val quoted = "\"query+x\""
    val withPath = Vector(
      NotTyped.NoBinding("query+x"),
      NotTyped.NoSelection("query+x", Set("a")),
      NotTyped.NoDefault("query+x"),
      NotTyped.Refused("query+x", "y"),
      NotTyped.Changed("query+x", "y"),
      NotTyped.Unreadable("query+x"),
      NotTyped.NotBuildable("query+x")
    )
    for reason <- withPath do withClue(reason)(reason.summary should include(quoted))
  }

  "Snippet.render" should "write the raw form as before without typed" in {
    val rawOff = typedOn.copy(typed = false)
    Snippet.render(request(listQuery), docs, rawOff) shouldBe
      ImportCategory + "\n" + ImportPageRef + "\n" +
      "QueryParams.meta.request(QueryParams().list(QueryParams.List.Categorymembers).toParams ++ " +
      "CategoryMembersParams(PageRef.Title(Category(\"Physics\"))).toParams)"
    Snippet.render(request(revisionsQuery), docs, rawOff) shouldBe
      ImportSelection + "\n" + ImportTitle + "\n" +
      "QueryParams.meta.request(QueryParams().prop(QueryParams.Prop.Revisions)" +
      ".pages(PageSelection.Titles(Seq(PageTitle(\"API\"), PageTitle(\"Main Page\")))).toParams ++ " +
      "RevisionsParams().slotsAll()" +
      ".prop(RevisionsParams.Prop.Timestamp, RevisionsParams.Prop.User, " +
      "RevisionsParams.Prop.Comment, RevisionsParams.Prop.Content).toParams)"
    SnippetOptions(comments = false).typed shouldBe false
    SnippetOptions(comments = false, redactSecrets = false).typed shouldBe false
  }

  it should "write the typed form with typed, and the raw form when there is none" in {
    for query <- all do
      val raw = Snippet.render(request(query), docs, SnippetOptions(comments = false))
      val expected = typed(query).getOrElse(raw)
      Snippet.render(request(query), docs, typedOn) shouldBe expected
    typed(refusedQuery).isLeft shouldBe true
    Snippet.render(request(refusedQuery), docs, typedOn) should include(".toParams")
  }
