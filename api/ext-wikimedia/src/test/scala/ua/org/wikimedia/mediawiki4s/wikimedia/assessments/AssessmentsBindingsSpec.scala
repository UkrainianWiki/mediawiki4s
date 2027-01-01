package ua.org.wikimedia.mediawiki4s.wikimedia.assessments

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.api.ApiResponse
import ua.org.wikimedia.mediawiki4s.api.ParamValue.{Flag, Multi, Single}
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.{
  BindingStyle,
  IdKeyCheck,
  ModuleUnavailable,
  PageProps,
  PagePropsParams,
  SetSnapshot
}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.testkit.*
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikimedia.model.{Assessment, ProjectPage}

/** The response sides of the assessments set, on hand-built answers whose keys follow
  * PageAssessments' `ApiQueryProjectPages` (master), and the checks of the set's bindings that
  * `WikimediaBindingsSpec` makes for the pack's own folder.
  */
class AssessmentsBindingsSpec extends AnyFlatSpec with Matchers:

  private val asked = Seq(
    "action" -> "query",
    "list" -> "projectpages",
    "wppprojects" -> "Physics",
    "wppassessments" -> "",
    "wpplimit" -> "max"
  )

  private def answered(steps: Step*) =
    val backend = ScriptedBackend.sync(steps*)
    val pages = Wiki(TestWiki.config, backend).pager(ProjectPages("Physics")).all
    backend.assertExhausted()
    pages

  "ProjectPages" should "read a project's pages with their ratings, over the parts of an answer" in {
    answered(
      Step.api(asked*)(
        Reply.json(
          """{"batchcomplete":true,"continue":{"wppcontinue":"7|103","continue":"-||"},
            |"query":{"projects":{"Physics":[
            |{"pageid":101,"ns":0,"title":"Atom","assessment":{"class":"B","importance":"Top"}},
            |{"pageid":102,"ns":0,"title":"Lens","assessment":{"class":"Stub","importance":""}}
            |]}}}""".stripMargin
        )
      ),
      Step.api((asked ++ Seq("wppcontinue" -> "7|103", "continue" -> "-||"))*)(
        Reply.json(
          """{"batchcomplete":true,"query":{"projects":{"Physics":[
            |{"pageid":103,"ns":14,"title":"Category:Optics"}]}}}""".stripMargin
        )
      )
    ) shouldBe Vector(
      ProjectPage(
        PageId(101),
        Namespace.Main,
        PageTitle("Atom"),
        Some(Assessment("B", "Top"))
      ),
      ProjectPage(PageId(102), Namespace.Main, PageTitle("Lens"), Some(Assessment("Stub", ""))),
      ProjectPage(PageId(103), Namespace.Category, PageTitle("Category:Optics"), None)
    )
  }

  it should "have no pages for a project that the wiki does not know" in {
    for projects <- Seq("{}", "[]") do
      answered(
        Step.api(asked*)(
          Reply.json(
            s"""{"batchcomplete":true,"warnings":[{"code":"apiwarn-pageassessments-badproject",
               |"text":"x","module":"query+projectpages"}],
               |"query":{"projects":$projects}}""".stripMargin
          )
        )
      ) shouldBe empty
  }

  it should "fail with ModuleUnavailable on a wiki without the extension" in {
    the[ModuleUnavailable] thrownBy answered(
      Step.api(asked*)(
        Reply.json(
          """{"batchcomplete":true,"warnings":[{"code":"unrecognizedvalues","text":"x",
            |"data":{"values":["projectpages"]},"module":"query"}],"query":{}}""".stripMargin
        )
      )
    ) shouldBe ModuleUnavailable("query+projectpages")
  }

  it should "ask for no ratings as a generator" in {
    ProjectPages("Physics").generatorParams shouldBe Vector(
      "generator" -> Single("projectpages"),
      "gwppprojects" -> Multi(Seq("Physics")),
      "gwpplimit" -> Single("max")
    )
    val backend = ScriptedBackend.sync(
      Step.api(
        "action" -> "query",
        "generator" -> "projectpages",
        "gwppprojects" -> "Physics",
        "gwpplimit" -> "max",
        "prop" -> "pageprops",
        "ppprop" -> "wikibase_item"
      )(
        Reply.json(
          """{"batchcomplete":true,"query":{"pages":[
            |{"pageid":101,"ns":0,"title":"Atom","pageprops":{"wikibase_item":"Q101"}}
            |]}}""".stripMargin
        )
      )
    )
    val found = Wiki(TestWiki.config, backend).query
      .generator(ProjectPages("Physics"))
      .prop(PageProps(PagePropsParams().prop("wikibase_item")))
      .pages
      .all
    found.collect { case Found(id, _, _, p, _) => id -> p.pageprops } shouldBe
      Vector(PageId(101) -> Map("wikibase_item" -> "Q101"))
    backend.assertExhausted()
  }

  it should "send a name with a separator as one project" in {
    ProjectPages("A|B").params should contain("wppprojects" -> Multi(Seq("A|B")))
  }

  it should "fail naming itself, the key and the row for a page without its id" in {
    val answer = """{"query":{"projects":{"Physics":[{"ns":0,"title":"Atom"}]}}}"""
    val thrown = the[IllegalArgumentException] thrownBy
      ProjectPages("Physics").decodeBatch(ApiResponse(ujson.read(answer), Nil, None, true))
    thrown.getMessage shouldBe
      """projectpages: key pageid is absent in {"ns":0,"title":"Atom"}"""
  }

  // Against the snapshot

  "The set's bindings" should "send only what the snapshot lists" in {
    val info = SetSnapshot("assessments").info("query+projectpages")
    ParamInfoOracle.violations("query", ProjectPages("Physics").params, Seq(info)) shouldBe empty
  }

  // The binding style, as BindingStyleSpec checks it for core

  private val files = BindingStyle.bindingFiles(
    BindingStyle.sourceDir(
      "api/ext-wikimedia",
      "src/main/scala/ua/org/wikimedia/mediawiki4s/wikimedia/assessments"
    )
  )

  private val objects =
    BindingStyle.bindingObjects(files, "ua.org.wikimedia.mediawiki4s.wikimedia.assessments")

  they should "read every id key as the kind id-keys.tsv gives it" in {
    val fields = IdKeyCheck.fields(objects)
    val modules = SetSnapshot("assessments").paths.toSet
    fields.map(_.key) shouldBe Vector("pageid", "ns", "title")
    IdKeyCheck.mismatches(fields, IdKeyCheck.lines, IdKeyCheck.LeftOut) shouldBe empty
    IdKeyCheck.unused(fields, IdKeyCheck.lines, modules, wildcards = false) shouldBe empty
  }

  they should "state their response tier once, on a line of its own" in {
    BindingStyle.statedTiers(files) shouldBe Map("ProjectPages" -> "fixed")
  }

  they should "have no default argument: overloads instead" in {
    BindingStyle.defaultArguments(objects) shouldBe empty
  }

  they should "send the limit max from every entry point" in {
    BindingStyle.entryPoints(objects).map(_.key) shouldBe Vector("ProjectPages.apply(String)")
    ProjectPages("Physics").params should contain("wpplimit" -> Single("max"))
    ProjectPages("Physics").params should contain("wppassessments" -> Flag)
  }
