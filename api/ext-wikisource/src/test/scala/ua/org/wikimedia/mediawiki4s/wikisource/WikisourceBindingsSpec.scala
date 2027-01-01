package ua.org.wikimedia.mediawiki4s.wikisource

import java.nio.file.Path

import scala.compiletime.testing.typeCheckErrors

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ParamValue
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Single
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.{
  BindingStyle,
  DeclaredKeyUses,
  IdKeyCheck,
  ModuleUnavailable,
  SetSnapshot
}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikisource.model.{PageStatus, ProofreadSetup}
import ua.org.wikimedia.mediawiki4s.{DecodeError, Wiki}

/** The response sides of the Wikisource pack, scripted on answers whose keys follow ProofreadPage's
  * PHP source (`ApiQueryProofread`, `ApiQueryPagesInIndex`, `ApiQueryProofreadInfo`).
  */
class WikisourceBindingsSpec extends AnyFlatSpec with Matchers:

  private val snapshot = SetSnapshot("wikisource")
  private val work = PageTitle("Index:Example.djvu")

  private def query(params: (String, String)*)(answer: String): Step =
    Step.api(("action" -> "query") +: params*)(Reply.json(answer.stripMargin))

  private def on[A](steps: Step*)(use: Wiki[Identity] => A): A =
    val backend = ScriptedBackend.sync(steps*)
    val result = use(Wiki(TestWiki.config, backend))
    backend.assertExhausted()
    result

  private def unrecognized(module: String): String =
    s"""{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
       |"data":{"values":["$module"]},"module":"query"}]}"""

  // Proofread

  private val titles = Seq(PageTitle("Page:Example.djvu/1"), PageTitle("Example"))

  private def status(answer: String): Step =
    query("titles" -> "Page:Example.djvu/1|Example", "prop" -> "proofread")(answer)

  "Proofread" should "give a scanned page's level and category, and none for another page" in {
    on(
      status(
        """{"batchcomplete":true,"query":{"pages":[
          |{"pageid":101,"ns":104,"title":"Page:Example.djvu/1",
          |"proofread":{"quality":3,"quality_text":"Proofread"}},
          |{"pageid":102,"ns":0,"title":"Example"}]}}"""
      )
    )(_.query.titles(titles).prop(Proofread()).pages.all).collect {
      case PageResult.Found(id, _, _, props, _) => id -> props.proofread
    } shouldBe Vector(
      PageId(101) -> Some(PageStatus(PageLevel.Proofread, CategoryName("Proofread"))),
      PageId(102) -> None
    )
  }

  it should "give the status in the fragments of the answers too" in {
    on(
      status(
        """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":104,
          |"title":"Page:Example.djvu/1","proofread":{"quality":0,"quality_text":"Without text"}},
          |{"pageid":102,"ns":0,"title":"Example"}]}}"""
      )
    )(_.query.titles(titles).prop(Proofread(ProofreadParams())).fragments.all).map(_.page).collect {
      case PageResult.Found(_, _, _, props, _) => props.proofread.map(_.level)
    } shouldBe Vector(Some(PageLevel.WithoutText), None)
  }

  it should "fail for a level it does not know, naming the number" in {
    val e = the[DecodeError] thrownBy on(
      status(
        """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":104,
          |"title":"Page:Example.djvu/1","proofread":{"quality":5,"quality_text":"Example"}}]}}"""
      )
    )(_.query.titles(titles).prop(Proofread()).pages.all)
    e.getMessage should include("5 is not the number of a page's level")
  }

  it should "fail naming itself, the key and the row for a status without its text" in {
    val e = the[DecodeError] thrownBy on(
      status(
        """{"batchcomplete":true,"query":{"pages":[{"pageid":101,"ns":104,
          |"title":"Page:Example.djvu/1","proofread":{"quality":4}}]}}"""
      )
    )(_.query.titles(titles).prop(Proofread()).pages.all)
    e.getMessage should
      include("""proofread: key proofread.quality_text is absent in {"quality":4}""")
  }

  it should "be unavailable on a wiki without the extension" in {
    the[ModuleUnavailable] thrownBy on(status(unrecognized("proofread")))(
      _.query.titles(titles).prop(Proofread()).pages.all
    ) should have(Symbol("path")("query+proofread"))
  }

  // ProofreadPagesInIndex

  private def pagesOf(more: (String, String)*)(answer: String): Step =
    query(
      Seq("list" -> "proofreadpagesinindex", "prppiititle" -> "Index:Example.djvu") ++ more*
    )(answer)

  "ProofreadPagesInIndex" should "give a work's pages in order, one not begun without an id" in {
    val rows = on(
      pagesOf("prppiiprop" -> "ids|title")(
        """{"batchcomplete":true,"query":{"proofreadpagesinindex":[
          |{"pageoffset":1,"pageid":101,"title":"Page:Example.djvu/1"},
          |{"pageoffset":2,"pageid":0,"title":"Page:Example.djvu/2"}]}}"""
      )
    )(_.pager(ProofreadPagesInIndex(work)).all)
    rows.map(r => (r.pageoffset, r.pageid, r.title)) shouldBe Vector(
      (1, Some(PageId(101)), PageTitle("Page:Example.djvu/1")),
      (2, None, PageTitle("Page:Example.djvu/2"))
    )
  }

  it should "give only the selected fields, by the values the wiki has now" in {
    val rows = on(
      pagesOf("prppiiprop" -> "formattedpagenumber")(
        """{"batchcomplete":true,"query":{"proofreadpagesinindex":[
          |{"pageoffset":1,"formattedPageNumber":"Cover"},{"pageoffset":2,"formattedPageNumber":"12<sup>r</sup>"}]}}"""
      )
    )(_.pager(ProofreadPagesInIndex(work, ProofreadPagesInIndex.pageNumber)).all)
    rows.map(_.formattedPageNumber) shouldBe Vector("Cover", "12<sup>r</sup>")
    typeCheckErrors(
      """ProofreadPagesInIndex(work, ProofreadPagesInIndex.pageNumber).decodeBatch(???).map(_.formattedPageNumber)"""
    ) shouldBe empty
    typeCheckErrors(
      """ProofreadPagesInIndex(work, ProofreadPagesInIndex.pageNumber).decodeBatch(???).map(_.pageid)"""
    ) should not be empty
  }

  it should "take the work by its page id" in {
    val rows = on(
      query(
        "list" -> "proofreadpagesinindex",
        "prppiipageid" -> "100",
        "prppiiprop" -> "ids"
      )(
        """{"batchcomplete":true,"query":{"proofreadpagesinindex":[{"pageoffset":1,"pageid":101}]}}"""
      )
    )(
      _.pager(
        ProofreadPagesInIndex(
          ProofreadPagesInIndex.ids,
          ProofreadPagesInIndexParams().pageid(PageId(100))
        )
      ).all
    )
    rows.map(_.pageid) shouldBe Vector(Some(PageId(101)))
  }

  it should "give no pages of a work that is not there, as the wiki does" in {
    on(
      pagesOf("prppiiprop" -> "ids|title")(
        """{"batchcomplete":true,"query":{"proofreadpagesinindex":[]}}"""
      )
    )(_.pager(ProofreadPagesInIndex(work)).all) shouldBe empty
  }

  it should "fail for a list that the wiki cuts, since it would give the same pages again" in {
    val cut =
      """{"continue":{"prppiicontinue":2,"continue":"-||"},"query":{"proofreadpagesinindex":[
        |{"pageoffset":1,"pageid":101,"title":"Page:Example.djvu/1"}]}}"""
    val again = Seq("prppiiprop" -> "ids|title", "prppiicontinue" -> "2", "continue" -> "-||")
    val e = the[DecodeError] thrownBy on(
      pagesOf("prppiiprop" -> "ids|title")(cut),
      pagesOf(again*)(cut)
    )(_.pager(ProofreadPagesInIndex(work)).all)
    e.getMessage should include("does not advance")
  }

  it should "be unavailable on a wiki without the extension" in {
    the[ModuleUnavailable] thrownBy on(
      pagesOf("prppiiprop" -> "ids|title")(unrecognized("proofreadpagesinindex"))
    )(_.pager(ProofreadPagesInIndex(work)).all) should have(
      Symbol("path")("query+proofreadpagesinindex")
    )
  }

  it should "be a page set without the selection and without a limit" in {
    ProofreadPagesInIndex(work).generatorParams shouldBe Vector(
      "generator" -> Single("proofreadpagesinindex"),
      "gprppiititle" -> Single("Index:Example.djvu")
    )
    val own = ProofreadPagesInIndexParams()
      .pageid(PageId(100))
      .prop(ProofreadPagesInIndexParams.Prop.Title)
    ProofreadPagesInIndex(ProofreadPagesInIndex.ids, own).generatorParams shouldBe Vector(
      "generator" -> Single("proofreadpagesinindex"),
      "gprppiipageid" -> Single("100")
    )
  }

  it should "give a work's pages with their levels in one query" in {
    on(
      query(
        "generator" -> "proofreadpagesinindex",
        "gprppiititle" -> "Index:Example.djvu",
        "prop" -> "proofread"
      )(
        """{"batchcomplete":true,"query":{"pages":[
          |{"ns":104,"title":"Page:Example.djvu/2","missing":true},
          |{"pageid":101,"ns":104,"title":"Page:Example.djvu/1",
          |"proofread":{"quality":4,"quality_text":"Validated"}}]}}"""
      )
    )(
      _.query.generator(ProofreadPagesInIndex(work)).prop(Proofread()).pages.all
    ).collect { case PageResult.Found(id, _, _, props, _) =>
      id -> props.proofread.map(_.level)
    } shouldBe Vector(PageId(101) -> Some(PageLevel.Validated))
  }

  // ProofreadInfo

  private def info(answer: String): Step =
    query("meta" -> "proofreadinfo", "prpiprop" -> "namespaces|qualitylevels")(answer)

  "ProofreadInfo" should "give the namespaces and the categories of the levels" in {
    on(
      info(
        """{"batchcomplete":true,"query":{
          |"proofreadnamespaces":{"index":{"id":252},"page":{"id":250}},
          |"proofreadqualitylevels":[{"id":0,"category":"Without text"},
          |{"id":4,"category":"Validated"}]}}"""
      )
    )(_.call(ProofreadInfo())) shouldBe ProofreadSetup(
      pageNamespace = Namespace(250),
      workNamespace = Namespace(252),
      categories = Map(
        PageLevel.WithoutText -> CategoryName("Without text"),
        PageLevel.Validated -> CategoryName("Validated")
      )
    )
  }

  it should "fail naming itself, the key and the row for a namespace without its id" in {
    val e = the[DecodeError] thrownBy on(
      info(
        """{"batchcomplete":true,"query":{"proofreadqualitylevels":[],
          |"proofreadnamespaces":{"index":{"id":252},"page":{}}}}"""
      )
    )(_.call(ProofreadInfo()))
    e.getMessage should
      include("proofreadinfo: key proofreadnamespaces.page.id is absent in {}")
  }

  it should "be unavailable on a wiki without the extension" in {
    the[ModuleUnavailable] thrownBy on(info(unrecognized("proofreadinfo")))(
      _.call(ProofreadInfo())
    ) should have(Symbol("path")("query+proofreadinfo"))
  }

  // The requests against the snapshot

  "The bindings" should "send only what the snapshot lists" in {
    import ProofreadPagesInIndex.{default, pageNumber}
    val list = ProofreadPagesInIndex(work, default ++ pageNumber)
    def check(path: String, params: Vector[(String, ParamValue)]) =
      withClue(path)(
        ParamInfoOracle.violations("query", params, Seq(snapshot.info(path))) shouldBe empty
      )
    check("query+proofreadpagesinindex", list.params)
    check("query+proofread", Proofread().params)
    check(
      "query+proofreadinfo",
      ProofreadInfo().request.params.filterNot((name, _) => name == "meta")
    )
    // As a generator: core's snapshot, whose query names the generators, knows none of a pack's.
    snapshot.info("query+proofreadpagesinindex").generator shouldBe true
    check(
      "query+proofreadpagesinindex",
      list.generatorParams.collect {
        case (name, value) if name != "generator" => name.stripPrefix("g") -> value
      }
    )
  }

  // The binding style, as BindingStyleSpec checks it for core

  private val files: Vector[Path] = BindingStyle.bindingFiles(
    BindingStyle
      .sourceDir("api/ext-wikisource", "src/main/scala/ua/org/wikimedia/mediawiki4s/wikisource")
  )

  private val objects: Vector[Class[?]] =
    BindingStyle.bindingObjects(files, "ua.org.wikimedia.mediawiki4s.wikisource")

  "Each binding of the pack" should "state its response tier once, on a line of its own" in {
    BindingStyle.statedTiers(files) shouldBe Map(
      "Proofread" -> "fixed",
      "ProofreadInfo" -> "fixed",
      "ProofreadPagesInIndex" -> "selected"
    )
  }

  it should "have no default argument: overloads instead" in {
    BindingStyle.defaultArguments(objects) shouldBe empty
  }

  it should "have these entry points, none of a module with a limit" in {
    objects.flatMap(BindingStyle.metaOf).filter(_.parameters.exists(_.name == "limit")) shouldBe
      empty
    BindingStyle.entryPoints(objects).map(_.key).toSet shouldBe Set(
      "Proofread.apply()",
      "Proofread.apply(ProofreadParams)",
      "ProofreadInfo.apply()",
      "ProofreadPagesInIndex.apply(String)",
      "ProofreadPagesInIndex.apply(String, Fields)",
      "ProofreadPagesInIndex.apply(Fields, ProofreadPagesInIndexParams)"
    )
  }

  it should "read every id key as the kind id-keys.tsv gives it" in {
    val fields = IdKeyCheck.fields(objects)
    fields.map(_.module).toSet should not be empty
    val modules = snapshot.paths.toSet
    IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
    IdKeyCheck.unused(fields, IdKeyCheck.lines, modules, wildcards = false) shouldBe empty
    IdKeyCheck.staleLeftOut(fields, IdKeyCheck.LeftOut, modules) shouldBe empty
  }

  it should "read no key that it does not declare, the pack's models too" in {
    DeclaredKeyUses.problems(
      Seq(
        BindingStyle
          .sourceDir("api/ext-wikisource", "src/main/scala/ua/org/wikimedia/mediawiki4s/wikisource")
      ),
      objects
    ) shouldBe empty
  }
