package ua.org.wikimedia.mediawiki4s.modules

import scala.compiletime.testing.typeCheckErrors

import ua.org.wikimedia.mediawiki4s.api.{ApiRequest, ParamValue}
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.id.{
  AbuseFilterId,
  AbuseLogId,
  BlockId,
  FileArchiveId,
  LogId,
  PageId,
  RecentChangeId,
  RevisionId
}
import ua.org.wikimedia.mediawiki4s.modules.generated.{ModuleRegistry, ModuleRegistryExamples}
import ua.org.wikimedia.mediawiki4s.title.{
  Category,
  CategoryName,
  File,
  FileName,
  Namespace,
  PageRef,
  PageTitle
}

/** Every generated class of the core set, checked against the snapshot it was generated from: the
  * cases every set shares (`GeneratedSetBehaviours`), and those that name a core module or its
  * size.
  */
class GeneratedParamsSpec
    extends GeneratedSetBehaviours(
      "core",
      ModuleRegistry,
      ModuleRegistryExamples.all,
      GeneratedParamsSpec.WriteActions
    ):

  "ModuleRegistry" should "list a hundred modules or more" in {
    CoreSnapshot.generatedPaths.size should be > 100
    ModuleRegistryExamples.all.count(_.request().isDefined) should be > 30
  }

  "an id or namespace setter" should "refuse a plain number and take the typed value" in {
    typeCheckErrors("generated.QueryParams().pages(PageSelection.Ids(Seq(1L)))") should not be empty
    typeCheckErrors("generated.QueryParams().pages(PageSelection.Ids(Seq(1)))") should not be empty
    typeCheckErrors(
      "generated.RevisionsParams().start(generated.RevisionsParams.Start.From(1L))"
    ) should not be empty
    typeCheckErrors("generated.LogEventsParams().ids(1L)") should not be empty
    typeCheckErrors(
      "generated.CategoryMembersParams(PageRef.Id(PageId(1))).namespace(6)"
    ) should not be empty
    generated.QueryParams().pages(PageSelection.Ids(Seq(PageId(1), PageId(2)))).toParams shouldBe
      Vector("pageids" -> ParamValue.Multi(Vector("1", "2")))
    generated
      .RevisionsParams()
      .start(generated.RevisionsParams.Start.From(RevisionId(5)))
      .toParams shouldBe
      Vector("rvstartid" -> Single("5"))
    generated.LogEventsParams().ids(LogId(9)).toParams shouldBe
      Vector("leids" -> ParamValue.Multi(Vector("9")))
    generated
      .CategoryMembersParams(PageRef.Id(PageId(1)))
      .namespace(Namespace.File)
      .toParams shouldBe
      Vector("cmpageid" -> Single("1"), "cmnamespace" -> ParamValue.Multi(Vector("6")))
  }

  "a setter of the later id kinds" should "refuse a plain number and take the typed value" in {
    typeCheckErrors(
      "generated.PatrolParams(generated.PatrolParams.Target.RecentChange(1L))"
    ) should not be empty
    typeCheckErrors("generated.BlocksParams().ids(1L)") should not be empty
    typeCheckErrors("generated.UndeleteParams(\"Example\").fileids(1L)") should not be empty
    generated
      .PatrolParams(generated.PatrolParams.Target.RecentChange(RecentChangeId(5)))
      .toParams shouldBe Vector("rcid" -> Single("5"))
    generated.BlocksParams().ids(BlockId(1), BlockId(2)).toParams shouldBe
      Vector("bkids" -> ParamValue.Multi(Vector("1", "2")))
    generated
      .UnblockParams(generated.UnblockParams.Target.Change(BlockId(3)))
      .toParams shouldBe Vector("id" -> Single("3"))
    generated
      .UndeleteParams(PageTitle("Example"))
      .fileids(FileArchiveId(4))
      .toParams should contain(
      "fileids" -> ParamValue.Multi(Vector("4"))
    )
    typeCheckErrors("generated.TagParams().rcid(AbuseLogId(1))") should not be empty
    typeCheckErrors("generated.BlocksParams().ids(AbuseFilterId(1))") should not be empty
  }

  "the core snapshot" should "be recorded with its help" in {
    CoreSnapshot.hasHelp shouldBe true
  }

  "a session action" should "take its token as the caller gives it, never from the session" in {
    val logout = generated.LogoutParams("x")
    logout.toParams shouldBe Vector("token" -> Single("x"))
    logout.toRequest.token shouldBe None
    logout.toRequest.write shouldBe false
    CoreSnapshot.info("logout").parameters.find(_.name == "token").map(_.required) shouldBe
      Some(true)
    generated.LogoutParams.meta.parameters.map(p => (p.wireName, p.required)) shouldBe
      Vector("global" -> false, "token" -> true)
    // paraminfo says login and logout need write rights; the pipeline treats them as session actions
    CoreSnapshot.info("login").writerights shouldBe true
    CoreSnapshot.info("logout").writerights shouldBe true
    generated.LoginParams().toRequest.write shouldBe false
    generated.LoginParams().toRequest.token shouldBe None
    val sent = generated.LogoutParams.meta.request(Vector("token" -> Single("x")))
    sent.write shouldBe false
    sent.token shouldBe None
    // login's password is marked sensitive: a secret to the pipeline, and its request a POST
    CoreSnapshot
      .info("login")
      .parameters
      .filter(_.sensitive)
      .map(p => "lg" + p.name) should contain("lgpassword")
    ApiRequest.isSecret("lgpassword") shouldBe true
    generated.LoginParams().toRequest.post shouldBe true
  }

  /** The module at `path` with `open` of its parameter `wireName` turned the other way. */
  private def flipped(path: String, wireName: String): ModuleMeta =
    val m = ModuleRegistry.get(path).get
    m.parameters.exists(_.wireName == wireName) shouldBe true
    m.copy(parameters = m.parameters.map { p =>
      if p.wireName == wireName then p.copy(open = !p.open) else p
    })

  "a link filter" should "take its titles typed and send them with their prefixes" in {
    generated.TemplatesParams().templates(PageTitle("Template:Example_one")).toParams shouldBe
      Vector("tltemplates" -> ParamValue.Multi(Vector("Template:Example one")))
    generated.ImagesParams().images(File("Example.jpg"), File("Other.png")).toParams shouldBe
      Vector("imimages" -> ParamValue.Multi(Vector("File:Example.jpg", "File:Other.png")))
    generated.ImagesParams().images(FileName("Other.png")).toParams shouldBe
      Vector("imimages" -> ParamValue.Multi(Vector("File:Other.png")))
    generated.CategoriesParams().categories(Category("Example")).toParams shouldBe
      Vector("clcategories" -> ParamValue.Multi(Vector("Category:Example")))
    generated.CategoriesParams().categories(CategoryName("Other")).toParams shouldBe
      Vector("clcategories" -> ParamValue.Multi(Vector("Category:Other")))
    typeCheckErrors("""generated.CategoriesParams().categories("Category:Example")""") should
      not be empty
  }

  "an interwiki title" should "go out as written, underscores kept, since the wiki compares it so" in {
    val back = generated.IwBacklinksParams().prefix("wikibooks").title("Main_Page").toParams
    back should contain("iwbltitle" -> Single("Main_Page"))
    val links = generated.IwLinksParams().prefix("wikibooks").title("Main_Page").toParams
    links should contain("iwtitle" -> Single("Main_Page"))
  }

  "a sum setter" should "remove a member set through param, sending only its case" in {
    generated
      .CompareParams()
      .param("fromtitle", Single("Example"))
      .param("fromid", Single("3"))
      .from(Compare.Side.Rev(RevisionId(5)))
      .toParams shouldBe Vector("fromrev" -> Single("5"))
    generated
      .CompareParams()
      .param("torelative", Single("prev"))
      .to(Compare.Side.Title(PageTitle("Example")))
      .toParams shouldBe Vector("totitle" -> Single("Example"))
  }

  "a sum's members" should "be prefixed as a generator's" in {
    generated.CategoryMembersParams(PageRef.Id(PageId(7))).toGeneratorParams shouldBe
      Vector("generator" -> Single("categorymembers"), "gcmpageid" -> Single("7"))
    generated.BacklinksParams(PageRef.page(PageTitle("Example"))).toGeneratorParams shouldBe
      Vector("generator" -> Single("backlinks"), "gbltitle" -> Single("Example"))
  }

  "mergehistory's from and to" should "each be sent as its own pair" in {
    generated
      .MergeHistoryParams(PageRef.page(PageTitle("Old")), PageRef.Id(PageId(9)))
      .toParams shouldBe
      Vector("from" -> Single("Old"), "toid" -> Single("9"))
    generated
      .MergeHistoryParams(PageRef.Id(PageId(8)), PageRef.page(PageTitle("New")))
      .toParams shouldBe
      Vector("fromid" -> Single("8"), "to" -> Single("New"))
  }

  "ParamMeta.open" should "fail the pin when a closed enumeration is generated open" in {
    val mismatches = GeneratedSetBehaviours.openMismatches(
      Seq(flipped("query+categorymembers", "cmtype")),
      CoreSnapshot.info
    )
    mismatches shouldBe Vector(
      "query+categorymembers cmtype: generated open, the rule gives closed"
    )
  }

  it should "fail the pin when open-enums.tsv or a submodule list opens an enumeration generated closed" in {
    GeneratedSetBehaviours.openMismatches(
      Seq(flipped("edit", "contentmodel"), flipped("query", "prop")),
      CoreSnapshot.info
    ) shouldBe Vector(
      "edit contentmodel: generated closed, the rule gives open",
      "query prop: generated closed, the rule gives open"
    )
  }

object GeneratedParamsSpec:

  /** Every action of the core set whose request is a write, with the token type its `toRequest`
    * carries. Kept by hand on purpose: a write is paced, skipped under dry run and needs a login,
    * and the session fills the token, so a snapshot refresh that flips `writerights` or drops a
    * token type changes what the library does without changing a line of hand-written code. Such a
    * refresh must edit this list in a reviewed commit. The session actions (`login`, `clientlogin`,
    * `logout`), which paraminfo also marks as needing write rights, are not writes to the pipeline.
    */
  val WriteActions: Map[String, Option[String]] = Map(
    "acquiretempusername" -> None,
    "block" -> Some("csrf"),
    "changeauthenticationdata" -> None,
    "changecontentmodel" -> Some("csrf"),
    "clearhasmsg" -> None,
    "createaccount" -> None,
    "delete" -> Some("csrf"),
    "edit" -> Some("csrf"),
    "emailuser" -> Some("csrf"),
    "filerevert" -> Some("csrf"),
    "imagerotate" -> Some("csrf"),
    "import" -> Some("csrf"),
    "linkaccount" -> None,
    "managetags" -> Some("csrf"),
    "mergehistory" -> Some("csrf"),
    "move" -> Some("csrf"),
    "options" -> Some("csrf"),
    "patrol" -> Some("patrol"),
    "protect" -> Some("csrf"),
    "purge" -> None,
    "removeauthenticationdata" -> Some("csrf"),
    "resetpassword" -> Some("csrf"),
    "revisiondelete" -> Some("csrf"),
    "rollback" -> Some("rollback"),
    "setnotificationtimestamp" -> Some("csrf"),
    "setpagelanguage" -> Some("csrf"),
    "tag" -> Some("csrf"),
    "unblock" -> Some("csrf"),
    "undelete" -> Some("csrf"),
    "unlinkaccount" -> Some("csrf"),
    "upload" -> Some("csrf"),
    "userrights" -> Some("userrights"),
    "watch" -> Some("watch")
  )
