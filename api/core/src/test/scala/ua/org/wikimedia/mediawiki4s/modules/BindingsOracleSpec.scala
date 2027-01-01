package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.modules.UserInfo as UserInfoBinding
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}
import ua.org.wikimedia.mediawiki4s.api.*
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Multi, Single}
import ua.org.wikimedia.mediawiki4s.model.ModuleInfo
import ua.org.wikimedia.mediawiki4s.session.{ClientLogin, Credentials, SessionCore, UserInfo}
import ua.org.wikimedia.mediawiki4s.testkit.*

import java.time.Instant
import ua.org.wikimedia.mediawiki4s.id.{FileArchiveId, PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{
  CategoryName,
  Category,
  File,
  FileName,
  Namespace,
  PageRef,
  PageTitle,
  TitleText
}
import ua.org.wikimedia.mediawiki4s.user.UserName

class BindingsOracleSpec extends AnyFlatSpec with Matchers:

  /** The modules as the core snapshot records them: a name is its own path when the snapshot has it
    * (`main`, `json`, `paraminfo`, `edit`, ...), else a query submodule (`query+{name}`).
    */
  private def modules(names: String*): Seq[ModuleInfo] =
    names.map(n => CoreSnapshot.info(if CoreSnapshot.paths.contains(n) then n else s"query+$n"))

  private def check(request: ApiRequest, names: String*): Vector[String] =
    ParamInfoOracle.violations(
      request.action,
      request.params ++ Pipeline.fixedParams(request, WikiConfig.forHost("example.org")),
      modules(("main" +: "json" +: names)*)
    )

  private def c(key: String) = Continuation(Map(key -> "x", "continue" -> "||"))

  "every binding" should "send only parameters and enum values that paraminfo lists" in {
    val categoryMembers = Seq(
      CategoryMembers(
        CategoryMembersParams(PageRef.category(Category("Example")))
          .limit(10)
          .namespace(Namespace.Main, Namespace.Category)
          .`type`(
            CategoryMembersParams.Type.Page,
            CategoryMembersParams.Type.Subcat,
            CategoryMembersParams.Type.File
          )
      ).request,
      CategoryMembers(Category("Example")).request.continued(c("cmcontinue")),
      CategoryMembers(CategoryMembersParams(PageRef.Id(PageId(1)))).request
    )
    categoryMembers.foreach(r => check(r, "query", "categorymembers") shouldBe empty)

    val meta =
      Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++ Revisions.userid ++ Revisions.comment
    val wiki = Wiki(TestWiki.config, ScriptedBackend.sync())
    val everyProp = meta ++ Revisions.content ++ Revisions.size ++ Revisions.sha1 ++
      Revisions.flags ++ Revisions.tags ++ Revisions.parsedcomment ++ Revisions.userhidden ++
      Revisions.commenthidden ++ Revisions.slots
    val revisions = Seq(
      wiki.query
        .titles(Seq(PageTitle("A")))
        .prop(
          Revisions(
            meta ++ Revisions.content ++ Revisions.size ++ Revisions.sha1 ++ Revisions.flags ++
              Revisions.tags ++ Revisions.parsedcomment
          )
        )
        .requests(50)
        .head
        .continued(c("rvcontinue")),
      wiki.query.pageIds(Seq(PageId(1L), PageId(2L))).prop(Revisions(meta)).requests(50).head,
      Revisions.historyById(PageId(1L), meta).request,
      Revisions
        .history(
          PageTitle("A"),
          everyProp,
          RevisionsParams().limit(5).dir(RevisionsParams.Dir.Newer)
        )
        .request,
      Revisions
        .history(PageTitle("A"), meta, RevisionsParams().dir(RevisionsParams.Dir.Older))
        .request
    )
    revisions.foreach(r => check(r, "query", "revisions") shouldBe empty)
    revisions.map(_.params.toMap.get("rvlimit")) shouldBe
      Seq(None, None, Some(Single("max")), Some(Single("5")), Some(Single("max")))
    revisions.map(_.params.toMap.get("rvslots")) shouldBe
      Seq(Some(Multi(Seq("main"))), None, None, Some(Multi(Seq("main"))), None)
    revisions(3).params.toMap.get("rvprop") shouldBe Some(
      Multi(
        Seq("comment", "content", "flags", "ids", "parsedcomment", "sha1", "size", "tags") ++
          Seq("timestamp", "user", "userid")
      )
    )

    val imageInfo = Seq(
      wiki.query
        .titles(Seq(PageTitle("File:Example.jpg")))
        .prop(
          ImageInfo(
            ImageInfo.all ++ ImageInfo.userhidden ++ ImageInfo.commenthidden,
            ImageInfoParams().limit(3)
          )
        )
        .requests(50)
        .head
        .continued(c("iicontinue")),
      wiki.query
        .titles(Seq(PageTitle("File:Example.jpg")))
        .prop(ImageInfo(ImageInfo.url, ImageInfoParams().limitMax()))
        .requests(50)
        .head,
      ImageInfo
        .history(
          File("Example.jpg"),
          ImageInfo.all ++ ImageInfo.userhidden ++ ImageInfo.commenthidden,
          ImageInfoParams().limit(3)
        )
        .request
        .continued(c("iistart")),
      ImageInfo.history(File("Example.jpg"), ImageInfo.url).request,
      ImageInfo
        .history(
          File("Example.jpg"),
          ImageInfo.url ++ ImageInfo.thumb,
          ImageInfoParams().urlwidth(320).urlheight(200)
        )
        .request,
      wiki.query
        .titles(Seq(PageTitle("File:Example.jpg")))
        .prop(ImageInfo(ImageInfo.thumb, ImageInfoParams().urlwidth(320).urlheight(200)))
        .requests(50)
        .head
    )
    imageInfo.foreach(r => check(r, "query", "imageinfo") shouldBe empty)
    imageInfo.map(_.params.toMap.get("iilimit")) shouldBe Seq(
      Some(Single("3")),
      Some(Single("max")),
      Some(Single("3")),
      Some(Single("max")),
      Some(Single("max")),
      None
    )
    imageInfo.takeRight(2).foreach { r =>
      r.params.toMap.get("iiurlwidth") shouldBe Some(Single("320"))
      r.params.toMap.get("iiurlheight") shouldBe Some(Single("200"))
    }
    for i <- Seq(0, 2) do
      imageInfo(i).params.toMap.get("iiprop").collect { case Multi(v) => v.size } shouldBe Some(18)
    imageInfo(2).params.toMap.get("titles") shouldBe Some(Multi(Seq("File:Example.jpg")))

    val records = Seq(
      wiki.query
        .titles(Seq(PageTitle("A")))
        .prop(Revisions(Revisions.recordFields))
        .requests(50)
        .head,
      Revisions.history(PageTitle("A"), Revisions.recordFields).request,
      Revisions.history(PageTitle("A"), Revisions.recordFieldsWithContent).request
    )
    records.foreach(r => check(r, "query", "revisions") shouldBe empty)
    check(
      ImageInfo.history(File("Example.jpg"), ImageInfo.recordFields).request,
      "query",
      "imageinfo"
    ) shouldBe empty

    val infoCalls = Seq(
      wiki.query.titles(Seq(PageTitle("A"))).prop(Info()).requests(50).head,
      wiki.query
        .titles(Seq(PageTitle("A")))
        .prop(
          Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid ++ Info.displaytitle)
        )
        .requests(50)
        .head
        .continued(c("incontinue"))
    )
    infoCalls.foreach(r => check(r, "query", "info") shouldBe empty)
    infoCalls(1).params.toMap.get("inprop") shouldBe Some(
      Multi(Seq("displaytitle", "protection", "talkid", "url"))
    )
    val categoryInfoCall = wiki.query
      .titles(Seq(PageTitle("Category:A")))
      .prop(CategoryInfo())
      .requests(50)
      .head
      .continued(c("cicontinue"))
    check(categoryInfoCall, "query", "categoryinfo") shouldBe empty
    val sizesCall = CategoryInfo.byNames(Seq(CategoryName("A"))).request
    check(sizesCall, "query", "categoryinfo") shouldBe empty
    val pagePropsCall = wiki.query
      .titles(Seq(PageTitle("A")))
      .prop(PageProps(PagePropsParams().prop("wikibase_item", "displaytitle")))
      .requests(50)
      .head
      .continued(c("ppcontinue"))
    check(pagePropsCall, "query", "pageprops") shouldBe empty

    val linkModules = Seq(
      Links(
        LinksParams()
          .limit(2)
          .namespace(Namespace.Main, Namespace.Talk)
          .dir(LinksParams.Dir.Descending)
      ),
      Templates(),
      Images(),
      Categories(
        Categories.title ++ Categories.sortkey ++ Categories.timestamp ++ Categories.hidden
      ),
      LangLinks(LangLinks.link ++ LangLinks.url ++ LangLinks.langname ++ LangLinks.autonym),
      Redirects(Redirects.pageid ++ Redirects.title ++ Redirects.fragment)
    )
    linkModules.foreach { m =>
      check(
        ApiRequest("query", ("prop" -> Multi(Seq(m.name))) +: m.params),
        "query",
        m.name
      ) shouldBe empty
    }
    Seq(
      (Links.generator(), "links"),
      (Templates.generator(), "templates"),
      (Images.generator(), "images"),
      (Categories.generator(), "categories"),
      (Redirects.generator(), "redirects")
    ).foreach { (g, name) =>
      ParamInfoOracle.generatorViolations(
        g.generatorParams,
        modules(name).head,
        modules("query").head
      ) shouldBe empty
    }

    val allUserFields = Users.identity ++ Users.editcount ++ Users.registration ++ Users.groups ++
      Users.implicitgroups ++ Users.rights ++ Users.emailable ++ Users.gender ++ Users.block
    val allAllUsersFields = Users.identity ++ Users.editcount ++ Users.registration ++
      Users.groups ++ Users.implicitgroups ++ Users.rights ++ Users.block
    val allRevisionFields = Revisions.ids ++ Revisions.timestamp ++ Revisions.user ++
      Revisions.comment ++ Revisions.content ++ Revisions.texthidden ++ Revisions.suppressed ++
      Revisions.userhidden ++ Revisions.commenthidden
    val allContribFields = UserContribs.user ++ UserContribs.ids ++ UserContribs.title ++
      UserContribs.timestamp ++ UserContribs.flags ++ UserContribs.comment ++ UserContribs.size ++
      UserContribs.sizediff ++ UserContribs.tags
    Seq(
      (Users.byNames(Seq(UserName("ExampleUser")), allUserFields).request, "users"),
      (Users.byNames(Seq(UserName("ExampleUser"))).request, "users"),
      (
        AllUsers(allAllUsersFields, AllUsersParams().limit(5).witheditsonly()).request,
        "allusers"
      ),
      (AllUsers.active(Users.identity).request, "allusers"),
      (AllUsers().request.continued(c("aufrom")), "allusers"),
      (UserContribs.byUser(UserName("ExampleUser"), allContribFields).request, "usercontribs"),
      (
        UserContribs.byUser(UserName("ExampleUser")).request.continued(c("uccontinue")),
        "usercontribs"
      )
    ).foreach((r, name) => check(r, "query", name) shouldBe empty)

    val everyAllPages = AllPagesParams()
      .from(TitleText("A"))
      .to(TitleText("Z"))
      .prefix("Example")
      .namespace(Namespace.User)
      .filterredir(AllPagesParams.Filterredir.Nonredirects)
      .filterlanglinks(AllPagesParams.Filterlanglinks.Withoutlanglinks)
      .minsize(1L)
      .maxsize(100L)
      .prtype(AllPagesParams.Prtype.Edit, AllPagesParams.Prtype.Move)
      .prlevel(AllPagesParams.Prlevel.Sysop)
      .prfiltercascade(AllPagesParams.Prfiltercascade.Noncascading)
      .prexpiry(AllPagesParams.Prexpiry.Indefinite)
      .limit(5)
      .dir(AllPagesParams.Dir.Descending)
    val everyAllRedirects = AllRedirectsParams()
      .from(TitleText("A"))
      .to(TitleText("Z"))
      .prefix("Example")
      .namespace(Namespace.User)
      .limit(5)
      .dir(AllRedirectsParams.Dir.Descending)
    val allRedirectFields =
      AllRedirects.ids ++ AllRedirects.title ++ AllRedirects.fragment ++ AllRedirects.interwiki
    val everyBacklinks = BacklinksParams(PageRef.Id(PageId(1)))
      .namespace(Namespace.Main, Namespace.Talk)
      .dir(BacklinksParams.Dir.Descending)
      .filterredir(BacklinksParams.Filterredir.Redirects)
      .limit(5)
    Seq(
      (AllPages(everyAllPages).request, "allpages"),
      (AllPages().request.continued(c("apcontinue")), "allpages"),
      (AllRedirects(allRedirectFields, everyAllRedirects).request, "allredirects"),
      (AllRedirects(AllRedirects.title, AllRedirectsParams().unique()).request, "allredirects"),
      (AllRedirects().request.continued(c("arcontinue")), "allredirects"),
      (Backlinks(everyBacklinks).request, "backlinks"),
      (Backlinks(PageTitle("A")).request.continued(c("blcontinue")), "backlinks"),
      (Backlinks.throughRedirects(everyBacklinks).request, "backlinks"),
      (Backlinks.throughRedirects(PageTitle("A")).request, "backlinks"),
      (UserInfoBinding().request, "userinfo")
    ).foreach((r, name) => check(r, "query", name) shouldBe empty)
    Seq(
      (AllPages(everyAllPages).generatorParams, "allpages"),
      (AllPages().generatorParams, "allpages"),
      (AllRedirects(allRedirectFields, everyAllRedirects).generatorParams, "allredirects"),
      (
        AllRedirects(AllRedirects.title, AllRedirectsParams().unique()).generatorParams,
        "allredirects"
      ),
      (AllRedirects().generatorParams, "allredirects"),
      (Backlinks(everyBacklinks).generatorParams, "backlinks"),
      (Backlinks(PageTitle("A")).generatorParams, "backlinks"),
      (Backlinks.throughRedirects(everyBacklinks).generatorParams, "backlinks"),
      (Backlinks.throughRedirects(PageTitle("A")).generatorParams, "backlinks")
    ).foreach { (g, name) =>
      ParamInfoOracle.generatorViolations(
        g,
        modules(name).head,
        modules("query").head
      ) shouldBe empty
    }

    val everyLogField = LogEvents.ids ++ LogEvents.title ++ LogEvents.`type` ++
      LogEvents.user ++ LogEvents.userid ++ LogEvents.timestamp ++ LogEvents.comment ++
      LogEvents.parsedcomment ++ LogEvents.details ++ LogEvents.tags ++ LogEvents.visibility
    val everyChange = RecentChanges.changetype ++ RecentChanges.title ++ RecentChanges.ids ++
      RecentChanges.user ++ RecentChanges.userid ++ RecentChanges.flags ++ RecentChanges.sizes ++
      RecentChanges.timestamp ++ RecentChanges.comment ++ RecentChanges.parsedcomment ++
      RecentChanges.redirect ++ RecentChanges.patrolled ++ RecentChanges.loginfo ++
      RecentChanges.tags ++ RecentChanges.sha1 ++ RecentChanges.visibility
    val everyHit = Search.page ++ Search.size ++ Search.wordcount ++ Search.timestamp ++
      Search.snippet ++ Search.titlesnippet ++ Search.categorysnippet ++ Search.redirecttitle ++
      Search.redirectsnippet ++ Search.sectiontitle ++ Search.sectionsnippet ++
      Search.isfilematch ++ Search.extensiondata
    val start = Instant.parse("2026-01-02T00:00:00Z")
    Seq(
      (
        LogEvents(
          everyLogField,
          LogEventsParams()
            .limit(2)
            .dir(LogEventsParams.Dir.Newer)
            .start(start)
            .user(UserName("ExampleUser"))
            .page(LogEventsParams.Page.Title(PageTitle("Example page")))
            .`type`(LogEventsParams.Type.Move)
        ).request,
        "logevents"
      ),
      (LogEvents().request.continued(c("lecontinue")), "logevents"),
      (
        RecentChanges(
          everyChange,
          RecentChangesParams()
            .show(RecentChangesParams.Show.NotBot)
            .toponly()
            .dir(RecentChangesParams.Dir.Newer)
            .start(start)
            .`type`(RecentChangesParams.Type.Edit, RecentChangesParams.Type.Log)
        ).request,
        "recentchanges"
      ),
      (RecentChanges().request.continued(c("rccontinue")), "recentchanges"),
      (
        Search(everyHit, SearchParams("example").what(SearchParams.What.Text).limit(2)).request,
        "search"
      ),
      (Search("example").request.continued(c("sroffset")), "search"),
      (Search("example", Search.page).request, "search"),
      (Search.answers("example", Search.page).request, "search"),
      (
        Search
          .answers(Search.page, SearchParams("example").info(SearchParams.Info.Totalhits))
          .request,
        "search"
      )
    ).foreach((r, name) => check(r, "query", name) shouldBe empty)
    LogEvents(everyLogField).params.head shouldBe "leprop" -> Multi(
      Seq("comment", "details", "ids", "parsedcomment", "tags", "timestamp", "title", "type") ++
        Seq("user", "userid")
    )
    Seq(
      (RecentChanges(everyChange).generatorParams, "recentchanges"),
      (RecentChanges().generatorParams, "recentchanges"),
      (Search(everyHit, SearchParams("example").limit(2)).generatorParams, "search"),
      (Search("example").generatorParams, "search"),
      (AllRevisions(Revisions.ids).generatorParams, "allrevisions"),
      (
        AllRevisions(
          Revisions.ids,
          AllRevisionsParams()
            .users(UserFilter.Only(UserName("ExampleUser")))
            .generatetitles()
            .limit(5)
        ).generatorParams,
        "allrevisions"
      )
    ).foreach { (g, name) =>
      ParamInfoOracle.generatorViolations(
        g,
        modules(name).head,
        modules("query").head
      ) shouldBe empty
    }

    val everyParseField = Parse.title ++ Parse.revid ++ Parse.text ++ Parse.wikitext ++
      Parse.displaytitle ++ Parse.categories ++ Parse.links ++ Parse.templates ++ Parse.images ++
      Parse.externallinks ++ Parse.parsewarnings ++ Parse.visibility ++
      Parse.langlinks ++ Parse.iwlinks ++ Parse.tocdata ++ Parse.sections ++ Parse.showtoc ++
      Parse.properties ++ Parse.indicators ++ Parse.modules ++ Parse.jsconfigvars ++
      Parse.encodedjsconfigvars ++ Parse.headhtml ++ Parse.categorieshtml ++ Parse.subtitle ++
      Parse.parsewarningshtml ++ Parse.limitreporthtml ++ Parse.parsetree ++
      Parse.parsedsummary
    Seq(
      Parse.fromWikitext("[[Example one]]", PageTitle("Example page"), everyParseField).request,
      Parse.page(PageTitle("A"), Parse.text).request,
      Parse(
        everyParseField,
        ParseParams()
          .source(ParseParams.Source.Revision(RevisionId(5001)))
          .section("1")
          .disableeditsection()
          .useskin("vector-2022")
      ).request
    ).foreach(r => check(r, "parse") shouldBe empty)

    val everyExpandField =
      ExpandTemplates.wikitext ++ ExpandTemplates.ttl ++ ExpandTemplates.volatile
    Seq(
      ExpandTemplates(
        everyExpandField,
        ExpandTemplatesParams("{{PAGENAME}} {{#expr:1+1}}")
          .title(PageTitle("Example page"))
          .revid(RevisionId(5001))
      ).request,
      ExpandTemplates("x").request
    ).foreach(r => check(r, "expandtemplates") shouldBe empty)

    val everyCompareField = Compare.ids ++ Compare.title ++ Compare.diff ++ Compare.diffsize ++
      Compare.rel ++ Compare.size ++ Compare.timestamp ++ Compare.user ++ Compare.comment ++
      Compare.parsedcomment ++ Compare.visibility ++ Compare.archive
    Seq(
      Compare(
        Compare.diff ++ Compare.diffsize,
        CompareParams()
          .fromslots("main")
          .fromtextSlot("main", "line one")
          .toslots("main")
          .totextSlot("main", "line two")
      ).request,
      Compare.revisions(RevisionId(1), RevisionId(2)).request,
      Compare.revisions(RevisionId(1), RevisionId(2), everyCompareField).request,
      Compare(
        everyCompareField,
        CompareParams()
          .from(Compare.Side.Title(PageTitle("Example page")))
          .to(Compare.Side.Relative(Compare.Relative.Prev))
          .difftype(CompareParams.Difftype.Unified)
      ).request
    ).foreach(r => check(r, "compare") shouldBe empty)

    val deleted = Seq(
      AllDeletedRevisions.byUser(UserName("ExampleUser"), allRevisionFields).request,
      AllDeletedRevisions.ofPage(Namespace.User, TitleText("ExampleUser"), Revisions.ids).request,
      AllDeletedRevisions
        .byUser(UserName("ExampleUser"), Revisions.ids)
        .request
        .continued(c("adrcontinue"))
    )
    deleted.foreach(r => check(r, "query", "alldeletedrevisions") shouldBe empty)

    val all = Seq(
      AllRevisions(allRevisionFields).request,
      AllRevisions.byUser(UserName("ExampleUser"), Revisions.ids).request,
      AllRevisions(
        Revisions.ids,
        AllRevisionsParams()
          .namespace(Namespace.Main, Namespace.User)
          .start(start)
          .dir(AllRevisionsParams.Dir.Newer)
          .users(UserFilter.Except(UserName("ExampleBot")))
      ).request,
      AllRevisions(Revisions.ids).request.continued(c("arvcontinue"))
    )
    all.foreach(r => check(r, "query", "allrevisions") shouldBe empty)
    Seq(
      Revisions.historyWithPage(PageTitle("Example"), allRevisionFields).request,
      Revisions.historyWithPageById(PageId(1L), Revisions.ids, RevisionsParams().limit(1)).request
    ).foreach(r => check(r, "query", "revisions") shouldBe empty)

    check(ParamInfo("query+revisions").request, "paraminfo") shouldBe empty

    check(FileRepoInfo().request, "query", "filerepoinfo") shouldBe empty
    check(FileRepoInfo.rules().request, "query", "filerepoinfo", "siteinfo") shouldBe empty
    check(
      ApiRequest("query", ("prop" -> Single("imageinfo")) +: ImageInfo.facts().params),
      "query",
      "imageinfo"
    ) shouldBe empty

    val siteInfoRequests = Seq(
      SiteInfo().request,
      SiteInfo.temporaryNames().request,
      SiteInfo.markupWords().request,
      SiteInfo.linkRules().request,
      SiteInfo.specialPages().request,
      SiteInfo.numbers().request,
      SiteInfo(
        SiteInfoParams().prop(SiteInfoParams.Prop.General, SiteInfoParams.Prop.Statistics)
      ).request
    )
    siteInfoRequests.foreach(r => check(r, "query", "siteinfo") shouldBe empty)
    siteInfoRequests.head.params.toMap.get("siprop") shouldBe Some(Multi(SiteInfo.DefaultProps))

    val generator = CategoryMembers(
      CategoryMembersParams(PageRef.category(Category("Example")))
        .limit(10)
        .namespace(Namespace.Main, Namespace.Category)
        .`type`(CategoryMembersParams.Type.Page)
    ).generatorParams
    ParamInfoOracle.generatorViolations(
      generator,
      modules("categorymembers").head,
      modules("query").head
    ) shouldBe empty

    val flagship = wiki.query
      .generator(
        CategoryMembers(
          CategoryMembersParams(PageRef.category(Category("Example")))
            .namespace(Namespace.File)
            .limitMax()
        )
      )
      .prop(Info(Info.default ++ Info.url ++ Info.protection ++ Info.talkid ++ Info.displaytitle))
      .prop(Revisions(Revisions.ids ++ Revisions.timestamp ++ Revisions.content))
      .prop(ImageInfo(ImageInfo.all))
      .prop(CategoryInfo())
      .redirects()
      .requests(50)
      .head
    val (generatorPart, rest) = flagship.params.partition((k, _) =>
      k == "generator" || k.startsWith("gcm") || k.startsWith("gei")
    )
    generatorPart.map((name, _) => name) should contain("generator")
    ParamInfoOracle.generatorViolations(
      generatorPart,
      modules("categorymembers").head,
      modules("query").head
    ) shouldBe empty
    check(
      flagship.copy(params = rest),
      "query",
      "info",
      "revisions",
      "imageinfo",
      "categoryinfo"
    ) shouldBe empty

    check(
      EmbeddedIn(
        EmbeddedInParams(PageRef.page(PageTitle("Template:Example")))
          .namespace(Namespace.Main, Namespace.File)
          .limit(10)
          .filterredir(EmbeddedInParams.Filterredir.Nonredirects)
      ).request.continued(c("eicontinue")),
      "query",
      "embeddedin"
    ) shouldBe empty
    ParamInfoOracle.generatorViolations(
      EmbeddedIn(PageTitle("Template:Example")).generatorParams,
      modules("embeddedin").head,
      modules("query").head
    ) shouldBe empty
    check(
      wiki.query
        .revIds(Seq(RevisionId(1), RevisionId(2)))
        .prop(Revisions(Revisions.ids))
        .requests(50)
        .head,
      "query",
      "revisions"
    ) shouldBe empty
  }

  "the oracle" should "report an unknown parameter, an unknown enum value and an unknown action" in {
    val ms = modules("main", "query", "revisions")
    ParamInfoOracle.violations("query", Vector("rvbogus" -> Single("x")), ms) should have size 1
    ParamInfoOracle.violations(
      "query",
      Vector("rvprop" -> Multi(Seq("ids", "nonsense"))),
      ms
    ) should have size 1
    ParamInfoOracle.violations("nosuchaction", Vector.empty, ms) should have size 1
    ParamInfoOracle.violations(
      "query",
      Vector("errorformat" -> Single("plain")),
      ms
    ) should have size 1
  }

  it should "read an empty value of a multi-valued parameter as no values, as MediaWiki does" in {
    val ms = modules("main", "query", "revisions")
    ParamInfoOracle.violations("query", Vector("rvprop" -> Single("")), ms) shouldBe empty
    ParamInfoOracle.violations("query", Vector("rvdir" -> Single("")), ms) should have size 1
  }

  it should "accept a templated parameter name and reject an empty variable" in {
    val ms =
      Seq("main", "query", "query+revisions").map(CoreSnapshot.info)
    ParamInfoOracle.violations(
      "query",
      Vector("rvcontentformat-main" -> Single("text/x-wiki")),
      ms
    ) shouldBe empty
    ParamInfoOracle.violations(
      "query",
      Vector("rvcontentformat-" -> Single("text/x-wiki")),
      ms
    ) should have size 1
  }

  it should "report a parameter the snapshot no longer has" in {
    val revisions = CoreSnapshot.info("query+revisions")
    val without = revisions.copy(parameters = revisions.parameters.filterNot(_.name == "slots"))
    val found = ParamInfoOracle.violations(
      "query",
      generated.RevisionsParams().slots(generated.RevisionsParams.Slots.Main).toParams,
      Seq(CoreSnapshot.info("main"), without)
    )
    found should have size 1
    found.head should include("rvslots")
  }

  it should "accept max for a limit-typed parameter" in {
    val ms = modules("main", "query", "revisions")
    ParamInfoOracle.violations("query", Vector("rvlimit" -> Single("max")), ms) shouldBe empty
  }

  it should "report a generator parameter the module lacks and a module that cannot generate" in {
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("categorymembers"), "gcmbogus" -> Single("x")),
      modules("categorymembers").head,
      modules("query").head
    ) should have size 1
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("info")),
      modules("info").head,
      modules("query").head
    ) should not be empty
  }

  it should "report a parameter without the generator prefix and a generator value of another module" in {
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("categorymembers"), "cmlimit" -> Single("5")),
      modules("categorymembers").head,
      modules("query").head
    ) should not be empty
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> Single("embeddedin")),
      modules("categorymembers").head,
      modules("query").head
    ) should not be empty
  }

  it should "check the three values of eifilterredir" in {
    EmbeddedInParams.Filterredir.values.map(_.wire).toSeq shouldBe
      Seq("all", "nonredirects", "redirects")
    EmbeddedInParams.Filterredir.values.foreach { v =>
      check(
        EmbeddedIn(
          EmbeddedInParams(PageRef.page(PageTitle("Template:Example"))).filterredir(v)
        ).request,
        "query",
        "embeddedin"
      ) shouldBe empty
    }
    check(
      EmbeddedIn(
        EmbeddedInParams(PageRef.page(PageTitle("Template:Example")))
          .param("eifilterredir", Single("bogus"))
      ).request,
      "query",
      "embeddedin"
    ) should have size 1
  }

  private val fakeToken = "t+\\"

  /** The request as the session sends it: `assert` (not for login and logout) and the token. */
  "the oracle" should "name a generator by the value the request sends" in {
    ParamInfoOracle.generatorViolations(
      Vector("generator" -> ParamValue.Multi(Seq("links", "templates"))),
      modules("links").head,
      modules("query").head
    ) should contain("generator 'links|templates' is not the module 'links'")
  }

  private def asSent(request: ApiRequest): ApiRequest =
    val asserted =
      if Pipeline.SessionActions(request.action) then request
      else request.param("assert", Single("user"))
    if request.token.isDefined then asserted.param("token", Single(fakeToken)) else asserted

  "the write and session requests" should "send only parameters and values that paraminfo lists" in {
    val t = Instant.parse("2026-01-01T00:00:00Z")
    val p = UploadParams().filename(FileName("Example.png"))
    // `tags` is left out of these checks: a stock wiki defines no tag, so its enum is empty.
    val edits = Seq(
      Edit(
        EditParams(PageRef.page(PageTitle("A")))
          .text("x")
          .summary("s")
          .baserevid(RevisionId(1))
          .basetimestamp(t)
          .starttimestamp(t)
          .createonly()
          .nocreate()
          .section("new")
          .sectiontitle("H")
          .appendtext("a")
          .prependtext("p")
          .minor()
          .bot()
          .md5("00")
      ).request,
      Edit(EditParams(PageRef.Id(PageId(1))).text("x")).request
    )
    edits.foreach(r => check(asSent(r), "edit") shouldBe empty)
    val uploads = Seq(
      Upload
        .file(p.comment("c").text("t").ignorewarnings(), Array[Byte](1), "image/png")
        .request,
      Upload.chunk(p.stash().filesize(10).offset(0).filekey("k"), Array[Byte](1)).request,
      Upload.publish(p.filekey("k").comment("c")).request
    )
    uploads.foreach(r => check(asSent(r), "upload") shouldBe empty)
    check(
      asSent(
        RevisionDelete(
          RevisionDeleteParams(
            RevisionDeleteParams.Items.Revisions(
              Seq(RevisionId(1), RevisionId(2)),
              Some(PageTitle("A"))
            )
          )
            .hide(RevisionDeleteParams.Hide.Content, RevisionDeleteParams.Hide.Comment)
            .show(RevisionDeleteParams.Show.User)
            .suppress(RevisionDeleteParams.Suppress.Yes)
            .reason("r")
        ).request
      ),
      "revisiondelete"
    ) shouldBe empty
    check(
      asSent(
        Block(
          BlockParams(BlockParams.Target.Reblock(UserName("A")))
            .expiry("infinite")
            .hidename()
            .nocreate()
            .autoblock()
            .reason("r")
        ).request
      ),
      "block"
    ) shouldBe empty
    Seq(SessionCore.loginTokenRequest, SessionCore.tokenRequest("csrf"), UserInfo.request)
      .foreach(r => check(asSent(r), "query", "tokens", "userinfo") shouldBe empty)
    check(
      asSent(SessionCore.loginRequest("ExampleAdmin@ExampleBot", "not-a-real-password", fakeToken)),
      "login"
    ) shouldBe empty
    check(asSent(SessionCore.logoutRequest(fakeToken)), "logout") shouldBe empty
    // `username`, `password` and an answer's fields are the dynamic parameters of the wiki's
    // authentication requests, which paraminfo does not list.
    val dynamic = Set("username", "password", "OATHToken")
    Seq(
      ClientLogin.firstRequest(
        Credentials.Account("ExampleAdmin", "not-a-real-password"),
        fakeToken,
        "https://example.org/w/api.php"
      ),
      ClientLogin.continueRequest(Map.empty, fakeToken),
      ClientLogin.continueRequest(Map("OATHToken" -> "123456"), fakeToken)
    ).foreach { r =>
      val sent = asSent(r)
      check(
        sent.copy(params = sent.params.filterNot((name, _) => dynamic(name))),
        "clientlogin"
      ) shouldBe
        empty
    }

    // Every parameter the two bindings can send is in a request above.
    val sent = (edits ++ uploads).flatMap(_.params.map((name, _) => name)).toSet
    sent should contain allOf (
      "title",
      "pageid",
      "text",
      "summary",
      "baserevid",
      "basetimestamp",
      "starttimestamp",
      "createonly",
      "nocreate",
      "section",
      "sectiontitle",
      "appendtext",
      "prependtext",
      "minor",
      "bot",
      "md5",
      "filename",
      "comment",
      "ignorewarnings",
      "stash",
      "filesize",
      "offset",
      "filekey"
    )
    uploads.map(_.files.map(_.name)) shouldBe Seq(Vector("file"), Vector("chunk"), Vector.empty)
  }

  "the page-management writes" should "send only parameters and values that paraminfo lists" in {
    val t = Instant.parse("2026-01-01T00:00:00Z")
    // `tags` is left out, as above: a stock wiki defines no tag.
    val requests = Seq(
      Move(
        MoveParams(PageRef.page(PageTitle("A")), PageTitle("B"))
          .reason("r")
          .movetalk()
          .movesubpages()
          .noredirect()
      ).request ->
        "move",
      Move(
        MoveParams(PageRef.Id(PageId(1)), PageTitle("B"))
          .ignorewarnings()
          .watchlist(MoveParams.Watchlist.Nochange)
      ).request -> "move",
      Move(PageTitle("A"), PageTitle("B"), "r").request -> "move",
      Delete(
        DeleteParams(PageRef.page(PageTitle("A"))).reason("r").deletetalk()
      ).request -> "delete",
      Delete(
        DeleteParams(PageRef.Id(PageId(1)))
          .oldimage("20260101000000!Example.png")
          .watchlist(DeleteParams.Watchlist.Nochange)
      ).request -> "delete",
      Delete(PageTitle("A"), "r").request -> "delete",
      Undelete(PageTitle("A"), "r").request -> "undelete",
      Undelete(
        UndeleteParams(PageTitle("A"))
          .timestamps(t)
          .fileids(FileArchiveId(1))
          .undeletetalk()
          .watchlist(UndeleteParams.Watchlist.Nochange)
      ).request -> "undelete",
      Protect(PageTitle("A"), Seq("edit" -> "sysop"), "infinite", "r").request -> "protect",
      Protect(
        ProtectParams(PageRef.Id(PageId(1)), Seq("edit=sysop", "move=all"))
          .expiry("1 week", "infinite")
          .cascade()
          .watchlist(ProtectParams.Watchlist.Nochange)
      ).request -> "protect",
      Purge(
        PurgeParams().pages(PageSelection.titles(PageTitle("A"))).forcelinkupdate()
      ).request -> "purge",
      Purge(
        PurgeParams().pages(PageSelection.Ids(Seq(PageId(1)))).forcerecursivelinkupdate()
      ).request -> "purge",
      Purge(
        PurgeParams().pages(PageSelection.Revisions(Seq(RevisionId(1)))).redirects().converttitles()
      ).request -> "purge",
      Purge.titles(Seq(PageTitle("A"), PageTitle("B"))).request -> "purge"
    )
    requests.foreach((r, m) => withClue(r)(check(asSent(r), m) shouldBe empty))
    requests.map((request, _) => request.token).distinct shouldBe Seq(Some("csrf"), None)
    requests.collect { case (request, "purge") => request.token }.distinct shouldBe Seq(None)
    // Every parameter of the five modules but `tags`, `token`, the deprecated `watch` and `unwatch`,
    // `watchlistexpiry`, and purge's `continue` and generator is in a request above.
    val sent = requests.flatMap((r, m) => r.params.map((k, _) => s"$m.$k")).toSet
    val left = Set("tags", "token", "watch", "unwatch", "watchlistexpiry", "continue", "generator")
    val expected = Seq(MoveParams.meta, DeleteParams.meta, UndeleteParams.meta, ProtectParams.meta)
      .appended(PurgeParams.meta)
      .flatMap(meta => meta.parameters.map(p => s"${meta.name}.${p.wireName}"))
      .filterNot(name => left(name.drop(name.indexOf('.') + 1)))
      .toSet
    expected -- sent shouldBe empty
  }

  it should "know the tags parameter and report any tag, as a stock wiki lists none" in {
    val tagged = Seq(
      Edit(EditParams(PageRef.page(PageTitle("A"))).tags("example")).request,
      Upload.publish(UploadParams().filename(FileName("Example.png")).tags("example")).request
    )
    tagged.zip(Seq("edit", "upload")).foreach { (r, m) =>
      val found = check(asSent(r), m)
      found should have size 1
      found.head should include("is not an option of 'tags'")
    }
  }

  it should "report an unknown parameter, value or flag of each module family" in {
    check(
      asSent(Edit(EditParams(PageRef.page(PageTitle("A")))).request.param("bogus", Single("x"))),
      "edit"
    ) should
      have size 1
    check(
      asSent(Edit(EditParams(PageRef.page(PageTitle("A")))).request.param("text", ParamValue.Flag)),
      "edit"
    ) should
      have size 1
    check(
      asSent(
        Upload
          .publish(UploadParams().filename(FileName("Example.png")))
          .request
          .param("bogus", Single("x"))
      ),
      "upload"
    ) should have size 1
    check(asSent(SessionCore.tokenRequest("notatoken")), "query", "tokens") should have size 1
    check(
      asSent(UserInfo.request.param("uiprop", Multi(Seq("rights", "nonsense")))),
      "query",
      "userinfo"
    ) should have size 1
    check(
      asSent(SessionCore.loginRequest("u", "p", fakeToken).param("lgbogus", Single("x"))),
      "login"
    ) should have size 1
    check(asSent(SessionCore.logoutRequest(fakeToken).param("bogus", Single("x"))), "logout") should
      have size 1
  }
