package ua.org.wikimedia.mediawiki4s.modules

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.{ApiResponse, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.model.PageLink
import ua.org.wikimedia.mediawiki4s.query.GeneratorModule

import java.nio.file.{Files, Path}
import java.util.Arrays
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{
  Category,
  File,
  FileTitle,
  Namespace,
  PageRef,
  PageTitle,
  TitleText
}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** What every hand-written binding file shares, so that the bindings read alike. */
class BindingStyleSpec extends AnyFlatSpec with Matchers:

  /** The binding files: the files directly in `modules/` that export a generated class. */
  private lazy val bindingFiles: Vector[Path] =
    BindingStyle.bindingFiles(
      BindingStyle.sourceDir("api/core", "src/main/scala/ua/org/wikimedia/mediawiki4s/modules")
    )

  /** The tier each binding states: a selection of fields, or a fixed row or model. */
  private val Tiers: Map[String, String] = Map(
    "AllDeletedRevisions" -> "selected",
    "AllPages" -> "fixed",
    "AllRedirects" -> "selected",
    "AllRevisions" -> "selected",
    "AllUsers" -> "selected",
    "Backlinks" -> "fixed",
    "Block" -> "fixed",
    "Categories" -> "selected",
    "Redirects" -> "selected",
    "CategoryInfo" -> "fixed",
    "CategoryMembers" -> "fixed",
    "Compare" -> "selected",
    "Delete" -> "fixed",
    "Edit" -> "fixed",
    "EmbeddedIn" -> "fixed",
    "ExpandTemplates" -> "selected",
    "FileRepoInfo" -> "fixed",
    "ImageInfo" -> "selected",
    "Images" -> "fixed",
    "Info" -> "selected",
    "LangLinks" -> "selected",
    "Links" -> "fixed",
    "LogEvents" -> "selected",
    "Move" -> "fixed",
    "PageProps" -> "fixed",
    "ParamInfo" -> "fixed",
    "Parse" -> "selected",
    "Protect" -> "fixed",
    "Purge" -> "fixed",
    "RecentChanges" -> "selected",
    "RevisionDelete" -> "fixed",
    "Revisions" -> "selected",
    "Search" -> "selected",
    "SiteInfo" -> "fixed",
    "Templates" -> "fixed",
    "Undelete" -> "fixed",
    "Upload" -> "fixed",
    "UserContribs" -> "selected",
    "UserInfo" -> "fixed",
    "Users" -> "selected"
  )

  "Each binding file" should "state its response tier once, on a line of its own" in {
    BindingStyle.statedTiers(bindingFiles) shouldBe Tiers
  }

  "The shared lookup" should "find only files that export a generated class, and show a missing tier as empty" in {
    val dir = Files.createTempDirectory("binding-style")
    try
      def write(name: String, lines: String*) =
        Files.write(dir.resolve(name), Arrays.asList(lines*))
      write("Untiered.scala", "package x", "export generated.UntieredParams", "object Untiered")
      write(
        "Tiered.scala",
        "export generated.TieredParams",
        "/** Response tier: fixed (`model.Row`).",
        "  */"
      )
      write("Helper.scala", "object Helper", "/** Response tier: fixed. */")
      val files = BindingStyle.bindingFiles(dir)
      files.map(_.getFileName.toString) shouldBe Vector("Tiered.scala", "Untiered.scala")
      BindingStyle.statedTiers(files) shouldBe Map("Tiered" -> "fixed", "Untiered" -> "")
    finally
      val stream = Files.list(dir)
      try stream.forEach(Files.delete(_))
      finally stream.close()
      Files.delete(dir)
  }

  private type Params = Vector[(String, ParamValue)]

  /** An entry point called with params that set no limit: its label, its module, whether it is a
    * generator form (the limit then carries the prefix `g`) and the parameters it sends.
    */
  private final case class Form(
      label: String,
      meta: ModuleMeta,
      generator: Boolean,
      sent: () => Params
  )

  private def form(label: String, meta: ModuleMeta)(sent: => Params): Form =
    Form(label, meta, false, () => sent)

  private def generatorForm(label: String, meta: ModuleMeta)(sent: => Params): Form =
    Form(label, meta, true, () => sent)

  private val users = Users.identity ++ Users.editcount
  private val contribs = UserContribs.user ++ UserContribs.ids
  private val byExampleUser = UserContribsParams.By.Users(Seq(UserName("ExampleUser")))
  private val revisions = Revisions.ids ++ Revisions.timestamp
  private val files = ImageInfo.url ++ ImageInfo.size
  private val changes = RecentChanges.user ++ RecentChanges.flags
  private val hits = Search.page ++ Search.snippet

  private val forms: Seq[Form] = Seq(
    form(
      "AllDeletedRevisions.apply(Fields, AllDeletedRevisionsParams)",
      AllDeletedRevisionsParams.meta
    )(
      AllDeletedRevisions(
        revisions,
        AllDeletedRevisionsParams().user(UserName("ExampleUser"))
      ).request.params
    ),
    form("AllDeletedRevisions.byUser(Object, Fields)", AllDeletedRevisionsParams.meta)(
      AllDeletedRevisions.byUser(UserName("ExampleUser"), revisions).request.params
    ),
    form("AllDeletedRevisions.ofPage(int, String, Fields)", AllDeletedRevisionsParams.meta)(
      AllDeletedRevisions.ofPage(Namespace.User, TitleText("ExampleUser"), revisions).request.params
    ),
    form("AllPages.apply()", AllPagesParams.meta)(AllPages().request.params),
    generatorForm("AllPages.apply()", AllPagesParams.meta)(AllPages().generatorParams),
    form("AllPages.apply(AllPagesParams)", AllPagesParams.meta)(
      AllPages(AllPagesParams().prefix("Example")).request.params
    ),
    generatorForm("AllPages.apply(AllPagesParams)", AllPagesParams.meta)(
      AllPages(AllPagesParams().prefix("Example")).generatorParams
    ),
    form("AllRevisions.apply(Fields)", AllRevisionsParams.meta)(
      AllRevisions(revisions).request.params
    ),
    generatorForm("AllRevisions.apply(Fields)", AllRevisionsParams.meta)(
      AllRevisions(revisions).generatorParams
    ),
    form("AllRevisions.apply(Fields, AllRevisionsParams)", AllRevisionsParams.meta)(
      AllRevisions(revisions, AllRevisionsParams().namespace(Namespace.Main)).request.params
    ),
    generatorForm("AllRevisions.apply(Fields, AllRevisionsParams)", AllRevisionsParams.meta)(
      AllRevisions(revisions, AllRevisionsParams().namespace(Namespace.Main)).generatorParams
    ),
    form("AllRevisions.byUser(Object, Fields)", AllRevisionsParams.meta)(
      AllRevisions.byUser(UserName("ExampleUser"), revisions).request.params
    ),
    generatorForm("AllRevisions.byUser(Object, Fields)", AllRevisionsParams.meta)(
      AllRevisions.byUser(UserName("ExampleUser"), revisions).generatorParams
    ),
    form("AllUsers.apply()", AllUsersParams.meta)(AllUsers().request.params),
    form("AllUsers.apply(Fields)", AllUsersParams.meta)(AllUsers(users).request.params),
    form("AllUsers.apply(Fields, AllUsersParams)", AllUsersParams.meta)(
      AllUsers(users, AllUsersParams().from("B")).request.params
    ),
    form("AllUsers.active()", AllUsersParams.meta)(AllUsers.active().request.params),
    form("AllUsers.active(Fields)", AllUsersParams.meta)(AllUsers.active(users).request.params),
    form("AllUsers.active(Fields, AllUsersParams)", AllUsersParams.meta)(
      AllUsers.active(users, AllUsersParams().from("B")).request.params
    ),
    form("Backlinks.apply(String)", BacklinksParams.meta)(
      Backlinks(PageTitle("Example")).request.params
    ),
    generatorForm("Backlinks.apply(String)", BacklinksParams.meta)(
      Backlinks(PageTitle("Example")).generatorParams
    ),
    form("Backlinks.apply(BacklinksParams)", BacklinksParams.meta)(
      Backlinks(BacklinksParams(PageRef.page(PageTitle("Example")))).request.params
    ),
    generatorForm("Backlinks.apply(BacklinksParams)", BacklinksParams.meta)(
      Backlinks(BacklinksParams(PageRef.page(PageTitle("Example")))).generatorParams
    ),
    form("Backlinks.throughRedirects(String)", BacklinksParams.meta)(
      Backlinks.throughRedirects(PageTitle("Example")).request.params
    ),
    generatorForm("Backlinks.throughRedirects(String)", BacklinksParams.meta)(
      Backlinks.throughRedirects(PageTitle("Example")).generatorParams
    ),
    form("Backlinks.throughRedirects(BacklinksParams)", BacklinksParams.meta)(
      Backlinks.throughRedirects(BacklinksParams(PageRef.page(PageTitle("Example")))).request.params
    ),
    generatorForm("Backlinks.throughRedirects(BacklinksParams)", BacklinksParams.meta)(
      Backlinks
        .throughRedirects(BacklinksParams(PageRef.page(PageTitle("Example"))))
        .generatorParams
    ),
    form("Categories.apply()", CategoriesParams.meta)(Categories().params),
    form("Categories.apply(Fields)", CategoriesParams.meta)(Categories(Categories.hidden).params),
    form("Categories.apply(Fields, CategoriesParams)", CategoriesParams.meta)(
      Categories(Categories.hidden, CategoriesParams().show(CategoriesParams.Show.Hidden)).params
    ),
    form("Redirects.apply()", RedirectsParams.meta)(Redirects().params),
    form("Redirects.apply(Fields)", RedirectsParams.meta)(Redirects(Redirects.fragment).params),
    form("Redirects.apply(Fields, RedirectsParams)", RedirectsParams.meta)(
      Redirects(Redirects.title, RedirectsParams().show(RedirectsParams.Show.NotFragment)).params
    ),
    generatorForm("Redirects.generator()", RedirectsParams.meta)(
      Redirects.generator().generatorParams
    ),
    generatorForm("Redirects.generator(RedirectsParams)", RedirectsParams.meta)(
      Redirects.generator(RedirectsParams().namespace(Namespace.Main)).generatorParams
    ),
    generatorForm("Categories.generator()", CategoriesParams.meta)(
      Categories.generator().generatorParams
    ),
    generatorForm("Categories.generator(CategoriesParams)", CategoriesParams.meta)(
      Categories.generator(CategoriesParams().show(CategoriesParams.Show.Hidden)).generatorParams
    ),
    form("CategoryMembers.apply(Object, CategoryForm)", CategoryMembersParams.meta)(
      CategoryMembers(Category("Example")).request.params
    ),
    generatorForm("CategoryMembers.apply(Object, CategoryForm)", CategoryMembersParams.meta)(
      CategoryMembers(Category("Example")).generatorParams
    ),
    form("CategoryMembers.apply(CategoryMembersParams)", CategoryMembersParams.meta)(
      CategoryMembers(CategoryMembersParams(PageRef.category(Category("Example")))).request.params
    ),
    generatorForm("CategoryMembers.apply(CategoryMembersParams)", CategoryMembersParams.meta)(
      CategoryMembers(CategoryMembersParams(PageRef.category(Category("Example")))).generatorParams
    ),
    form("EmbeddedIn.apply(String)", EmbeddedInParams.meta)(
      EmbeddedIn(PageTitle("Template:Example")).request.params
    ),
    generatorForm("EmbeddedIn.apply(String)", EmbeddedInParams.meta)(
      EmbeddedIn(PageTitle("Template:Example")).generatorParams
    ),
    form("EmbeddedIn.apply(EmbeddedInParams)", EmbeddedInParams.meta)(
      EmbeddedIn(EmbeddedInParams(PageRef.page(PageTitle("Template:Example")))).request.params
    ),
    generatorForm("EmbeddedIn.apply(EmbeddedInParams)", EmbeddedInParams.meta)(
      EmbeddedIn(EmbeddedInParams(PageRef.page(PageTitle("Template:Example")))).generatorParams
    ),
    form("ImageInfo.apply(Fields)", ImageInfoParams.meta)(ImageInfo(files).params),
    form("ImageInfo.apply(Fields, ImageInfoParams)", ImageInfoParams.meta)(
      ImageInfo(files, ImageInfoParams().urlwidth(120)).params
    ),
    form("ImageInfo.facts()", ImageInfoParams.meta)(ImageInfo.facts().params),
    form("ImageInfo.history(Object, Fields, FileForm)", ImageInfoParams.meta)(
      ImageInfo.history(File("Example.png"), files).request.params
    ),
    form("ImageInfo.history(Object, Fields, ImageInfoParams, FileForm)", ImageInfoParams.meta)(
      ImageInfo.history(File("Example.png"), files, ImageInfoParams().urlwidth(120)).request.params
    ),
    form("Images.apply()", ImagesParams.meta)(Images().params),
    form("Images.apply(ImagesParams)", ImagesParams.meta)(
      Images(ImagesParams().images(File("A.png"))).params
    ),
    generatorForm("Images.generator()", ImagesParams.meta)(Images.generator().generatorParams),
    generatorForm("Images.generator(ImagesParams)", ImagesParams.meta)(
      Images.generator(ImagesParams().images(File("A.png"))).generatorParams
    ),
    form("LangLinks.apply()", LangLinksParams.meta)(LangLinks().params),
    form("LangLinks.apply(Fields)", LangLinksParams.meta)(LangLinks(LangLinks.url).params),
    form("LangLinks.apply(Fields, LangLinksParams)", LangLinksParams.meta)(
      LangLinks(LangLinks.url, LangLinksParams().lang("de")).params
    ),
    form("Links.apply()", LinksParams.meta)(Links().params),
    form("Links.apply(LinksParams)", LinksParams.meta)(
      Links(LinksParams().namespace(Namespace.Main)).params
    ),
    generatorForm("Links.generator()", LinksParams.meta)(Links.generator().generatorParams),
    generatorForm("Links.generator(LinksParams)", LinksParams.meta)(
      Links.generator(LinksParams().namespace(Namespace.Main)).generatorParams
    ),
    form("LogEvents.apply()", LogEventsParams.meta)(LogEvents().request.params),
    form("LogEvents.apply(Fields)", LogEventsParams.meta)(LogEvents(LogEvents.ids).request.params),
    form("LogEvents.apply(Fields, LogEventsParams)", LogEventsParams.meta)(
      LogEvents(LogEvents.ids, LogEventsParams().user(UserName("ExampleUser"))).request.params
    ),
    form("AllRedirects.apply()", AllRedirectsParams.meta)(AllRedirects().request.params),
    generatorForm("AllRedirects.apply()", AllRedirectsParams.meta)(AllRedirects().generatorParams),
    form("AllRedirects.apply(Fields)", AllRedirectsParams.meta)(
      AllRedirects(AllRedirects.ids).request.params
    ),
    generatorForm("AllRedirects.apply(Fields)", AllRedirectsParams.meta)(
      AllRedirects(AllRedirects.ids).generatorParams
    ),
    form("AllRedirects.apply(Fields, AllRedirectsParams)", AllRedirectsParams.meta)(
      AllRedirects(
        AllRedirects.ids,
        AllRedirectsParams().namespace(Namespace.Project)
      ).request.params
    ),
    generatorForm("AllRedirects.apply(Fields, AllRedirectsParams)", AllRedirectsParams.meta)(
      AllRedirects(
        AllRedirects.ids,
        AllRedirectsParams().namespace(Namespace.Project)
      ).generatorParams
    ),
    form("RecentChanges.apply()", RecentChangesParams.meta)(RecentChanges().request.params),
    generatorForm("RecentChanges.apply()", RecentChangesParams.meta)(
      RecentChanges().generatorParams
    ),
    form("RecentChanges.apply(Fields)", RecentChangesParams.meta)(
      RecentChanges(changes).request.params
    ),
    generatorForm("RecentChanges.apply(Fields)", RecentChangesParams.meta)(
      RecentChanges(changes).generatorParams
    ),
    form("RecentChanges.apply(Fields, RecentChangesParams)", RecentChangesParams.meta)(
      RecentChanges(changes, RecentChangesParams().toponly()).request.params
    ),
    generatorForm("RecentChanges.apply(Fields, RecentChangesParams)", RecentChangesParams.meta)(
      RecentChanges(changes, RecentChangesParams().toponly()).generatorParams
    ),
    form("Revisions.apply(Fields)", RevisionsParams.meta)(Revisions(revisions).params),
    form("Revisions.apply(Fields, RevisionsParams)", RevisionsParams.meta)(
      Revisions(revisions, RevisionsParams().slotsAll()).params
    ),
    form("Revisions.history(String, Fields)", RevisionsParams.meta)(
      Revisions.history(PageTitle("Example"), revisions).request.params
    ),
    form("Revisions.history(String, Fields, RevisionsParams)", RevisionsParams.meta)(
      Revisions
        .history(PageTitle("Example"), revisions, RevisionsParams().slotsAll())
        .request
        .params
    ),
    form("Revisions.historyById(long, Fields)", RevisionsParams.meta)(
      Revisions.historyById(PageId(1L), revisions).request.params
    ),
    form("Revisions.historyById(long, Fields, RevisionsParams)", RevisionsParams.meta)(
      Revisions.historyById(PageId(1L), revisions, RevisionsParams().slotsAll()).request.params
    ),
    form("Revisions.historyWithPage(String, Fields)", RevisionsParams.meta)(
      Revisions.historyWithPage(PageTitle("Example"), revisions).request.params
    ),
    form("Revisions.historyWithPage(String, Fields, RevisionsParams)", RevisionsParams.meta)(
      Revisions
        .historyWithPage(PageTitle("Example"), revisions, RevisionsParams().slotsAll())
        .request
        .params
    ),
    form("Revisions.historyWithPageById(long, Fields)", RevisionsParams.meta)(
      Revisions.historyWithPageById(PageId(1L), revisions).request.params
    ),
    form("Revisions.historyWithPageById(long, Fields, RevisionsParams)", RevisionsParams.meta)(
      Revisions
        .historyWithPageById(PageId(1L), revisions, RevisionsParams().slotsAll())
        .request
        .params
    ),
    form("Search.answers(String, Fields)", SearchParams.meta)(
      Search.answers("example", hits).request.params
    ),
    form("Search.answers(Fields, SearchParams)", SearchParams.meta)(
      Search.answers(hits, SearchParams("example")).request.params
    ),
    form("Search.apply(String)", SearchParams.meta)(Search("example").request.params),
    generatorForm("Search.apply(String)", SearchParams.meta)(Search("example").generatorParams),
    form("Search.apply(String, Fields)", SearchParams.meta)(
      Search("example", hits).request.params
    ),
    generatorForm("Search.apply(String, Fields)", SearchParams.meta)(
      Search("example", hits).generatorParams
    ),
    form("Search.apply(Fields, SearchParams)", SearchParams.meta)(
      Search(hits, SearchParams("example")).request.params
    ),
    generatorForm("Search.apply(Fields, SearchParams)", SearchParams.meta)(
      Search(hits, SearchParams("example")).generatorParams
    ),
    form("Templates.apply()", TemplatesParams.meta)(Templates().params),
    form("Templates.apply(TemplatesParams)", TemplatesParams.meta)(
      Templates(TemplatesParams().namespace(Namespace.Template)).params
    ),
    generatorForm("Templates.generator()", TemplatesParams.meta)(
      Templates.generator().generatorParams
    ),
    generatorForm("Templates.generator(TemplatesParams)", TemplatesParams.meta)(
      Templates.generator(TemplatesParams().namespace(Namespace.Template)).generatorParams
    ),
    form("UserContribs.byUser(Object)", UserContribsParams.meta)(
      UserContribs.byUser(UserName("ExampleUser")).request.params
    ),
    form("UserContribs.byUser(Object, Fields)", UserContribsParams.meta)(
      UserContribs.byUser(UserName("ExampleUser"), contribs).request.params
    ),
    form("UserContribs.apply(Fields, UserContribsParams)", UserContribsParams.meta)(
      UserContribs(contribs, UserContribsParams(byExampleUser)).request.params
    )
  )

  /** The forms that send no limit of their own, and why. */
  private val Unsized: Map[String, String] = Map(
    "ImageInfo.apply(Fields)" ->
      "iilimit counts the versions of each file, not rows: without it the latest version only",
    "ImageInfo.apply(Fields, ImageInfoParams)" ->
      "iilimit counts the versions of each file, not rows: without it the latest version only",
    "ImageInfo.facts()" -> "a picture is of the latest version",
    "Revisions.apply(Fields)" -> "rvlimit pages one page's history: the prop form refuses it",
    "Revisions.apply(Fields, RevisionsParams)" -> "rvlimit pages one page's history: the prop form refuses it"
  )

  "Every entry point of a module with a limit" should "send the limit max unless the params set one" in {
    val wrong = forms.flatMap { f =>
      val name = (if f.generator then "g" else "") + BindingSupport.wireName(f.meta, "limit")
      val limit = f.sent().collectFirst { case (`name`, value) => value }
      val expected = if Unsized.contains(f.label) then None else Some(Single("max"))
      Option.when(limit != expected)(s"${f.label}: $name is $limit, expected $expected")
    }
    wrong shouldBe empty
  }

  it should "be in the table above: every entry point of a module with a limit" in {
    val withLimit = BindingStyle
      .entryPoints(bindingObjects)
      .filter(e => BindingStyle.metaOf(bindingObject(e.objectName)).exists(hasLimit))
      .map(_.key)
      .toSet
    withLimit -- forms.map(_.label).toSet shouldBe empty
    forms.map(_.label).toSet -- withLimit shouldBe empty
    Unsized.keySet -- forms.map(_.label).toSet shouldBe empty
  }

  private def hasLimit(meta: ModuleMeta): Boolean = meta.parameters.exists(_.name == "limit")

  /** The binding objects, by the name of their file. */
  private lazy val bindingObjects: Vector[Class[?]] =
    BindingStyle.bindingObjects(bindingFiles, "ua.org.wikimedia.mediawiki4s.modules")

  private def bindingObject(name: String): Class[?] =
    bindingObjects.find(BindingStyle.simpleName(_) == name).get

  "No binding entry point" should "have a default argument: overloads instead" in {
    BindingStyle.defaultArguments(bindingObjects) shouldBe empty
  }

  "The entry points" should "take the selection first and the params second" in {
    typeCheckErrors(
      "Users(Users.identity, UsersParams().which(UsersParams.Which.Names(Seq(\"A\"))))"
    ) shouldBe empty
    typeCheckErrors(
      "UserContribs(UserContribs.ids, " +
        "UserContribsParams(UserContribsParams.By.Users(Seq(UserName(\"A\")))))"
    ) shouldBe empty
    def wants(params: String) = include(s"Required: ua.org.wikimedia.mediawiki4s.modules.$params")
    typeCheckErrors(
      "Users(UsersParams().which(UsersParams.Which.Names(Seq(\"A\"))), Users.identity)"
    ).head.message should
      wants("UsersParams")
    typeCheckErrors("LogEvents(LogEventsParams(), LogEvents.ids)").head.message should
      wants("LogEventsParams")
    typeCheckErrors("RecentChanges(RecentChangesParams(), RecentChanges.ids)").head.message should
      wants("RecentChangesParams")
    typeCheckErrors(
      "UserContribs(UserContribsParams(UserContribsParams.By.Users(Seq(UserName(\"A\")))), " +
        "UserContribs.ids)"
    ).head.message should wants("UserContribsParams")
    typeCheckErrors("Parse(ParseParams(), Parse.text)").head.message should
      wants("ParseParams")
    typeCheckErrors("Parse.page(Parse.text, \"A\")").head.message should
      include("Required: ua.org.wikimedia.mediawiki4s.query.Fields[N, V]")
    typeCheckErrors(
      "Compare(CompareParams().from(Compare.Side.Rev(RevisionId(1))), Compare.diff)"
    ).head.message should
      wants("CompareParams")
    typeCheckErrors("Compare.revisions(Compare.diff, 1L, 2L)").head.message should
      include("Required: ua.org.wikimedia.mediawiki4s.query.Fields[N, V]")
    typeCheckErrors(
      "ExpandTemplates(ExpandTemplatesParams(\"x\"), ExpandTemplates.ttl)"
    ).head.message should
      include("None of the overloaded alternatives of method apply in object ExpandTemplates")
    typeCheckErrors("Search(SearchParams(\"a\"), Search.page)").head.message should
      include("None of the overloaded alternatives of method apply in object Search")
  }

  they should "resolve each overload and keep the row type of the selection" in {
    val page = ujson.Obj()
    val batch = ApiResponse(ujson.Obj(), Nil, None, true)
    val links: Seq[Vector[PageLink]] = Seq(
      Links().decode(page),
      Links(LinksParams().namespace(Namespace.Main)).decode(page),
      Templates().decode(page),
      Templates(TemplatesParams()).decode(page)
    )
    val fileRows: Seq[Vector[FileTitle]] =
      Seq(Images().decode(page), Images(ImagesParams()).decode(page))
    val generators: Seq[GeneratorModule] = Seq(
      Links.generator(),
      Links.generator(LinksParams()),
      Templates.generator(),
      Templates.generator(TemplatesParams()),
      Images.generator(),
      Images.generator(ImagesParams()),
      Categories.generator(),
      Categories.generator(CategoriesParams()),
      Redirects.generator(),
      Redirects.generator(RedirectsParams())
    )
    val ids: Seq[Vector[Long]] = Seq(
      Revisions(Revisions.ids).decode(page).map(_.revid.value),
      Revisions(Revisions.ids, RevisionsParams()).decode(page).map(_.revid.value),
      Revisions.history(PageTitle("A"), Revisions.ids).decodeBatch(batch).map(_.revid.value),
      Revisions
        .history(PageTitle("A"), Revisions.ids, RevisionsParams())
        .decodeBatch(batch)
        .map(_.revid.value),
      Revisions.historyById(PageId(1L), Revisions.ids).decodeBatch(batch).map(_.revid.value),
      Revisions
        .historyById(PageId(1L), Revisions.ids, RevisionsParams())
        .decodeBatch(batch)
        .map(_.revid.value),
      AllUsers.active().decodeBatch(batch).map(_.user.userid.value),
      AllUsers.active(Users.editcount).decodeBatch(batch).map(_.user.editcount),
      AllUsers.active(Users.editcount, AllUsersParams()).decodeBatch(batch).map(_.user.editcount),
      UserContribs(UserContribs.ids, UserContribsParams(byExampleUser))
        .decodeBatch(batch)
        .map(_.revid.value)
    )
    val urls: Seq[Vector[Option[String]]] = Seq(
      ImageInfo(ImageInfo.url).decode(page).map(_.url),
      ImageInfo(ImageInfo.url, ImageInfoParams()).decode(page).map(_.url),
      ImageInfo.history(File("A.png"), ImageInfo.url).decodeBatch(batch).map(_.url),
      ImageInfo
        .history(File("A.png"), ImageInfo.url, ImageInfoParams())
        .decodeBatch(batch)
        .map(_.url)
    )
    val lookups = Users(Users.editcount, UsersParams()).decodeBatch(batch)
    (links ++ fileRows ++ ids ++ urls).foreach(_ shouldBe empty)
    lookups shouldBe empty
    generators.map(_.generatorParams.head).map((name, _) => name).distinct shouldBe Seq("generator")
  }
