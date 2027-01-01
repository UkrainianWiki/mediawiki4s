package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import Problem.Kind

class RevisionIdSpec extends AnyFlatSpec with Matchers:

  private val Page = PageTitle("Приклад")
  private val Talk = PageTitle("Обговорення:Приклад")
  private val Saved = PageState.Saved(RevisionId(101))

  /** Has pages with a revision, one whose revision it does not tell, and no others. */
  private object Source extends PageSource:
    private val known = Map(
      Page -> PageAnswer.Found("p", Some(RevisionId(99))),
      PageTitle("Інша") -> PageAnswer.Found("o", Some(RevisionId(7))),
      PageTitle("Без числа") -> PageAnswer.Found("n", None),
      PageTitle("Немає") -> PageAnswer.Missing,
      PageTitle("Шаблон:T") -> PageAnswer.Found("{{REVISIONID}}", None)
    )
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
      known.filter((title, _) => titles.contains(title))
    def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty

  private def wiki(isMiser: Boolean): ExpansionSite =
    val site = Expanding.site
    site.copy(general = site.general.copy(miserMode = isMiser))

  private def expand(
      text: String,
      state: PageState,
      isMiser: Boolean,
      title: PageTitle = Page,
      limits: Limits = Limits.Default
  ): Expansion =
    Expander(wiki(isMiser), Source, limits).expand(title, text, Answers.saved.at, state)

  "{{REVISIONID}}" should "be a dash on a wiki that spares its database, but a number on a talk page" in {
    expand("{{REVISIONID}}", Saved, isMiser = true).text shouldBe "-"
    expand("{{REVISIONID}}", Saved, isMiser = true, Talk).text shouldBe "101"
    expand("{{REVISIONID}}", Saved, isMiser = false).text shouldBe "101"
  }

  it should "be nothing for a page that is not saved" in {
    for isMiser <- Vector(true, false); title <- Vector(Page, Talk) do
      expand("a{{REVISIONID}}b", PageState.Unsaved, isMiser, title).text shouldBe "ab"
  }

  it should "be that of the page in a template" in {
    expand("{{T}}", Saved, isMiser = false).text shouldBe "101"
  }

  it should "stay as it is written when nobody tells whether the page is saved" in {
    val expansion =
      Expander(wiki(isMiser = true), Source).expand(Page, "{{REVISIONID}}", Answers.saved.at)
    expansion.text shouldBe "{{REVISIONID}}"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.NoVariable("revisionid"))
  }

  it should "be the newest revision of a page that it names" in {
    expand("{{REVISIONID:Інша}}", PageState.Unsaved, isMiser = true).text shouldBe "7"
    expand("{{REVISIONID:Немає}}", Saved, isMiser = true).text shouldBe ""
    expand("{{REVISIONID:Приклад}}", Saved, isMiser = false).text shouldBe "99"
    expand("{{REVISIONID:Приклад}}", Saved, isMiser = true).text shouldBe "-"
    expand("{{REVISIONID:meatball:A}}{{REVISIONID:[}}", Saved, isMiser = true).text shouldBe ""
  }

  it should "stay as it is written when the source does not tell the revision" in {
    val expansion = expand("{{REVISIONID:Без числа}}{{REVISIONID:Хтозна}}", Saved, isMiser = true)
    expansion.text shouldBe "{{REVISIONID:Без числа}}{{REVISIONID:Хтозна}}"
    expansion.problems.map(_.kind) shouldBe
      Vector(PageTitle("Без числа"), PageTitle("Хтозна")).map(Kind.PageNotKnown(_))
  }

  it should "count as a question that costs much, once for a page" in {
    val expansion = expand(
      "{{REVISIONID:Інша}}{{REVISIONID:Інша}}{{REVISIONID:Немає}}",
      Saved,
      isMiser = true,
      limits = Limits.Default.copy(expensive = 1)
    )
    expansion.text shouldBe "77"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("expensive"))
  }
