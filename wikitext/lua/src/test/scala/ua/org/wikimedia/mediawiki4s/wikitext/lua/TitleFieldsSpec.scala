package ua.org.wikimedia.mediawiki4s.wikitext.lua

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Problem.Kind

/** The fields that extensions add to a title of `mw.title`. */
class TitleFieldsSpec extends AnyFlatSpec with Matchers:

  private lazy val WithSwitch = SavedModules.disambiguation
  private lazy val WithoutSwitch = SavedModules.answers

  private def read(field: String, wiki: Answers, source: PageSource => PageSource): Expansion =
    val module = s"return { f = function() return tostring(mw.title.new('A')['$field']) end }"
    val pages = PageSource.of(Map(PageTitle("Модуль:M") -> module, PageTitle("A") -> "a"))
    Expander(wiki.site, source(pages), Limits.Default, LuaModules())
      .expand(PageTitle("B"), "{{#invoke:M|f}}", wiki.at)

  private def shown(field: String, wiki: Answers): String = read(field, wiki, identity).text

  private def problemsOf(field: String, wiki: Answers): Vector[Kind] =
    val made = read(field, wiki, identity)
    made.text shouldBe "{{#invoke:M|f}}"
    made.problems.map(_.kind)

  "A field that an extension adds to a title" should "be a problem when it is not here" in {
    for field <- Vector("pageImage", "pageAssessments") do
      problemsOf(field, WithSwitch) shouldBe Vector(Kind.NoLuaFunction(s"mw.title.$field"))
  }

  it should "be a problem when the source does not know the page" in {
    problemsOf("isDisambiguationPage", WithSwitch) shouldBe
      Vector(Kind.PageNotKnown(PageTitle("A")))
  }

  it should "be nil, and ask for nothing, in a wiki without the extension" in {
    shown("isDisambiguationPage", WithoutSwitch) shouldBe "nil"
  }

  it should "count the page among those that were asked about, not among its templates" in {
    val made = read(
      "isDisambiguationPage",
      WithSwitch,
      all =>
        new PageSource:
          export all.{exist, pages}
          override def disambiguations(titles: Vector[PageTitle]): Map[PageTitle, Boolean] =
            titles.map(_ -> true).toMap
    )
    made.text shouldBe "true"
    made.used.disambiguations shouldBe Set(PageTitle("A"))
    made.used.pages.keySet shouldBe Set(PageTitle("Модуль:M"))
  }

  "Any other field" should "be nil" in {
    shown("nosuchfield", WithSwitch) shouldBe "nil"
  }
