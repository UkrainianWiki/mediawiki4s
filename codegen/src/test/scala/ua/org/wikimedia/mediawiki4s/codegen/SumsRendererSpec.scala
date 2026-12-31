package ua.org.wikimedia.mediawiki4s.codegen

import org.scalatest.LoneElement
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import TestModules.{action, flat, param}

/** How the renderer writes a group's sum, over the samples of `TestModules.Sums`. */
class SumsRendererSpec extends AnyFlatSpec with Matchers with LoneElement:

  private val names = ModuleNames.parse("")

  private def render(m: SnapshotModule, table: String = TestModules.Sums.table): Rendered =
    val model = TestModules.Sums.model(m)
    Renderer.render(
      "sample",
      "example.generated",
      model,
      names,
      _ => None,
      Sums.resolve(model, SumParams.parse(table))
    )

  private def source(m: SnapshotModule, table: String = TestModules.Sums.table): String =
    flat(render(m, table).source)

  private def failure(m: SnapshotModule, table: String): String =
    (the[GenerationError] thrownBy render(m, table)).getMessage

  "An only group" should "be one argument of apply" in {
    val page = source(TestModules.Sums.page)
    page should include(
      "def apply(page: PageRef[PageTitle]): SamplepageParams = new SamplepageParams( pagePairs(page) )"
    )
    page should include(
      "case PageRef.Title(title) => Vector(\"title\" -> ParamValue.Single(title.value))"
    )
    page should include(
      "case PageRef.Id(id) => Vector(\"pageid\" -> ParamValue.Single(id.value.toString))"
    )
    page should include("import ua.org.wikimedia.mediawiki4s.title.{PageRef, PageTitle}")
    page should include("def text(value: String): SamplepageParams")
    page should not include "def title("
    page should not include "def pageid("
  }

  it should "take the place of its first member among the arguments" in {
    val snapshot = action(
      "samplepage",
      param(0, "before").copy(required = true),
      param(1, "title"),
      param(2, "pageid", "integer"),
      param(3, "after").copy(required = true)
    )
    val page = source(snapshot)
    page should include(
      "def apply(before: String, page: PageRef[PageTitle], after: String): SamplepageParams"
    )
    page should include(
      "new SamplepageParams( Vector( \"before\" -> ParamValue.Single(before) ) ++ " +
        "pagePairs(page) ++ Vector( \"after\" -> ParamValue.Single(after) ) )"
    )
    render(snapshot).example shouldBe
      "SamplepageParams(\"x\", PageRef.Title(PageTitle(\"x\")), \"x\")"
  }

  "A max group" should "be one setter that takes out every member, with no setter of a member" in {
    val revisions = source(TestModules.Sums.revisions)
    revisions should include(
      "def diffto(value: DiffTo): SamplerevisionsParams = new SamplerevisionsParams(" +
        "ParamsSupport.dropAll(underlying, Vector(\"diffto\")) ++ " +
        "SamplerevisionsParams.difftoPairs(value))"
    )
    revisions should include(
      "case DiffTo.Revision(id) => Vector(\"diffto\" -> " +
        "ParamValue.Single(id.value.toString))"
    )
    revisions should include(
      "case DiffTo.Prev => Vector(\"diffto\" -> ParamValue.Single(\"prev\"))"
    )
    revisions should include("import ua.org.wikimedia.mediawiki4s.modules.{DiffTo, ")
    val compare = source(TestModules.Sums.compare)
    compare should include(
      "def from(value: Compare.Side.Title | Compare.Side.Id | Compare.Side.Rev): SamplecompareParams"
    )
    compare should include("def to(value: Compare.Side): SamplecompareParams")
    compare should include(
      "case Compare.Side.Relative(to) => Vector(\"torelative\" -> ParamValue.Single(to.wire))"
    )
    Vector("fromtitle", "fromid", "fromrev", "totitle", "toid", "torev", "torelative").foreach {
      member => compare should not include s"def $member("
    }
    compare should include("def fromslots(values: String*)")
  }

  it should "be a deprecated setter when every member is deprecated, also for an only group" in {
    val old = render(TestModules.Sums.old)
    flat(old.source) should include(
      "@deprecated(\"Deprecated in the MediaWiki API.\", \"\") def page(value: PageRef[PageTitle])"
    )
    old.exampleDeprecated shouldBe true
    old.example shouldBe "SampleoldParams().page(PageRef.Title(PageTitle(\"x\")))"
  }

  "An own sum" should "be an enum of the companion" in {
    val block = source(TestModules.Sums.block)
    block should include("def apply(target: SampleblockParams.Target): SampleblockParams")
    block should include(
      "enum Target: /** Sends `user`, `reblock`. */ case Again(user: String) " +
        "/** Sends `user`, `newblock`. */ case Anew(user: String) " +
        "/** Sends `id`. The block's id, as list=blocks gives it. */ case ById(id: BlockId) " +
        "/** Sends `user`. */ case User(user: String)"
    )
    block should include(
      "case c: Target.ById => Vector(\"id\" -> ParamValue.Single(c.id.value.toString))"
    )
    val delete = source(TestModules.Sums.delete)
    delete should include("import java.time.Instant")
    delete should include("case Archived(ids: Seq[Instant], target: PageTitle)")
    delete should include("case Revisions(ids: Seq[RevisionId], target: Option[PageTitle])")
    delete should include(
      "case c: Items.Archived => Vector(\"type\" -> ParamValue.Single(\"archive\"), " +
        "\"ids\" -> ParamValue.Multi(c.ids.map(v => ParamsSupport.archiveTimestamp(v))), " +
        "\"target\" -> ParamValue.Single(c.target.value))"
    )
    delete should include(
      "\"ids\" -> ParamValue.Multi(c.ids.map(v => v.value.toString))) ++ " +
        "c.target.map(x => \"target\" -> ParamValue.Single(x.value)).toVector"
    )
  }

  it should "send a fixed boolean member as a flag" in {
    val block = source(TestModules.Sums.block)
    block should include(
      "case c: Target.Again => Vector(\"user\" -> ParamValue.Single(c.user), " +
        "\"reblock\" -> ParamValue.Flag)"
    )
    block should not include "def reblock("
    block should not include "private def without("
  }

  it should "write a case with only fixed members as a case without fields" in {
    val notification = source(TestModules.Sums.notification)
    notification should include("enum Pages: /** Sends `entirewatchlist`. */ case All ")
    notification should include("case Pages.All => Vector(\"entirewatchlist\" -> ParamValue.Flag)")
    notification should include("case c: Pages.One => pagesOnePairs(c.page)")
    val fixed = TestModules.Sums.table.linesIterator
      .map(l =>
        if l.startsWith("sampledelete\titems\tcase\tLogging") then
          "sampledelete\titems\tcase\tEvery type=logging\t-"
        else l
      )
      .mkString("", "\n", "\n")
    val delete = source(TestModules.Sums.delete, fixed)
    delete should include("/** Sends `type`. */ case Every ")
    delete should include("case Items.Every => Vector(\"type\" -> ParamValue.Single(\"logging\"))")
  }

  "The examples" should "have one extra example for each case beyond the first" in {
    val block = render(TestModules.Sums.block)
    block.example shouldBe "SampleblockParams(SampleblockParams.Target.Again(\"x\"))"
    block.extraExamples shouldBe Vector(
      "SampleblockParams(SampleblockParams.Target.Anew(\"x\"))",
      "SampleblockParams(SampleblockParams.Target.ById(BlockId(7)))",
      "SampleblockParams(SampleblockParams.Target.User(\"x\"))"
    )
    block.uncased shouldBe Vector("userid")
    val compare = render(TestModules.Sums.compare)
    compare.extraExamples should have size 5
    compare.extraExamples.last shouldBe
      "SamplecompareParams().from(Compare.Side.Title(PageTitle(\"x\"))).fromtext(\"x\")" +
      ".fromslots(\"x\").to(Compare.Side.Relative(Compare.Relative.Prev))"
  }

  it should "give a case that holds a shared sum one example for each of that sum's cases" in {
    render(TestModules.Sums.notification).extraExamples shouldBe Vector(
      "SamplenotifyParams().pages(SamplenotifyParams.Pages.One(PageRef.Title(PageTitle(\"x\"))))",
      "SamplenotifyParams().pages(SamplenotifyParams.Pages.One(PageRef.Id(PageId(7))))"
    )
  }

  it should "call a setter with its first case, then its last, and expect only the last" in {
    val revisions = render(TestModules.Sums.revisions)
    val diffto = revisions.sums.loneElement
    diffto.only shouldBe false
    diffto.twice shouldBe
      "SamplerevisionsParams().diffto(DiffTo.Revision(RevisionId(7))).diffto(DiffTo.Cur)"
    diffto.second shouldBe Vector("diffto" -> "ParamValue.Single(\"cur\")")
    val items = render(TestModules.Sums.delete).sums.loneElement
    items.only shouldBe true
    items.members shouldBe Vector("type", "ids", "target")
    items.twice shouldBe
      "SampledeleteParams(SampledeleteParams.Items.Revisions(Seq(RevisionId(7)), " +
      "Some(PageTitle(\"x\"))))"
    items.second shouldBe Vector(
      "type" -> "ParamValue.Single(\"revision\")",
      "ids" -> "ParamValue.Multi(Seq(\"7\"))",
      "target" -> "ParamValue.Single(\"x\")"
    )
    render(TestModules.Sums.delete).extraExamples.head shouldBe
      "SampledeleteParams(SampledeleteParams.Items.Logging(Seq(LogId(7))))"
  }

  "A sum" should "stop the generation when its setter has the name of another member" in {
    val table = "samplepage\ttext\tgroup\tPageRef title,pageid\t-\n"
    failure(TestModules.Sums.page, table) shouldBe
      "samplepage: the member `text` comes from parameter \"text\" and from the sum text"
  }

  it should "stop the generation when its enum has the name of another enum" in {
    val table = TestModules.Sums.table.linesIterator
      .filter(_.startsWith("sampledelete"))
      .map(_.replace("\titems\t", "\ttype\t"))
      .mkString("", "\n", "\n")
    failure(TestModules.Sums.delete, table) shouldBe
      "sampledelete: the companion member `Type` comes from the enum of parameter \"type\" and " +
      "from the sum type"
  }

  "A UserFilter" should "take the members' union and send each case as its member" in {
    val users = source(TestModules.Sums.users)
    users should include(
      "def users(value: UserFilter[UserName | UserTarget.Actor | UserTarget.Id]): SampleusersParams"
    )
    users should include(
      "case UserFilter.Except(user) => Vector(\"excludeuser\" -> " +
        "ParamValue.Single(UserTarget.wire(user)))"
    )
    render(TestModules.Sums.users).example shouldBe
      "SampleusersParams().users(UserFilter.Only(UserName(\"x\")))"
  }

  "A PageSelection" should "send the values of its case as one multi-value member" in {
    val query = source(TestModules.Sums.query)
    query should include("def pages(value: PageSelection): SamplequeryParams")
    query should include(
      "case PageSelection.Titles(titles) => Vector(\"titles\" -> " +
        "ParamValue.Multi(titles.map(v => v.value)))"
    )
    query should include(
      "case PageSelection.Revisions(ids) => Vector(\"revids\" -> " +
        "ParamValue.Multi(ids.map(v => v.value.toString)))"
    )
    render(TestModules.Sums.query).example shouldBe
      "SamplequeryParams().pages(PageSelection.Titles(Seq(PageTitle(\"x\"))))"
  }

  "A compare side" should "take the union of its cases when it has no relative member" in {
    val compare = source(TestModules.Sums.compare)
    val from = "Compare.Side.Title | Compare.Side.Id | Compare.Side.Rev"
    compare should include(s"def from(value: $from): SamplecompareParams")
    compare should include(s"private def fromPairs(value: $from): Vector[(String, ParamValue)]")
    compare should include("def to(value: Compare.Side): SamplecompareParams")
  }
