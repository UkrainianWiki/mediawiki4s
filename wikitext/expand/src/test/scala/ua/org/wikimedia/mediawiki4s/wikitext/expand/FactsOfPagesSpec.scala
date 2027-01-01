package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.Instant
import java.util.Locale

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, SiteInfo}
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

import Problem.Kind

/** Protections, last revisions and the numbers of the wiki: what is asked of the source, and what
  * is told when it does not know.
  */
class FactsOfPagesSpec extends AnyFlatSpec with Matchers:

  private val at = Answers.saved.at
  private val Made = LastRevision(
    Instant.parse("2025-07-03T21:30:05Z"),
    Some(UserTarget.Name(UserName("ExampleUser")))
  )

  /** Knows all of the page `A`, and keeps what it is asked. */
  private final class Facts(ends: Option[Instant] = None) extends PageSource:
    val asked: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
    private val texts = PageSource.of(Map(PageTitle("A") -> "text"))
    export texts.{exist, pages}
    override def protections(
        titles: Vector[PageTitle]
    ): Map[PageTitle, Vector[OwnProtection]] =
      asked += s"protections ${titles.mkString("|")}"
      titles.map(_ -> Vector(OwnProtection("edit", "sysop", ends))).toMap
    override def revisions(titles: Vector[PageTitle]): Map[PageTitle, LastRevision] =
      asked += s"revisions ${titles.mkString("|")}"
      titles.filter(_.value == "A").map(_ -> Made).toMap
    override def numbers: Option[SiteInfo.Numbers] =
      asked += "numbers"
      Some(SiteInfo.Numbers(1, 2, 3, 4, 5, 6, 7, Map("user" -> 5, "bot" -> 8)))

    override def categorySizes(titles: Vector[PageTitle]): Map[PageTitle, CategorySize] =
      asked += s"categories ${titles.mkString("|")}"
      titles.map(_ -> CategorySize(12, 3, 4)).toMap

  private def expand(
      text: String,
      source: PageSource = Facts(),
      state: Option[PageState] = None
  ): Expansion =
    val expander = Expander(Answers.saved.site, source)
    state.fold(expander.expand(Expanding.Page, text, at))(
      expander.expand(Expanding.Page, text, at, _)
    )

  private def isProblem(done: Expansion, text: String, kind: Kind) =
    done.text shouldBe text
    done.problems.map(_.kind) shouldBe Vector(kind)

  "The protection of a page" should "be a problem when the source does not know it" in {
    val text = "{{PROTECTIONLEVEL:edit|A}}"
    isProblem(expand(text, Expanding.templates()), text, Kind.PageNotKnown(PageTitle("A")))
  }

  it should "be asked for once" in {
    val source = Facts()
    val done = expand(
      "{{PROTECTIONLEVEL:edit|A}} {{PROTECTIONEXPIRY:edit|a}} {{PROTECTIONLEVEL:move|A}}",
      source
    )
    done.text shouldBe "sysop infinity "
    source.asked shouldBe Vector("protections A")
    done.used.guarded shouldBe Set(PageTitle("A"))
  }

  it should "make a page depend on the time only when it ends" in {
    val text = "{{PROTECTIONLEVEL:edit|A}}"
    expand(text).used.readsTime shouldBe false
    val later = expand(text, Facts(Some(at.plusSeconds(1))))
    later.text shouldBe "sysop"
    later.used.readsTime shouldBe true
    val over = expand(text, Facts(Some(at)))
    over.text shouldBe ""
    over.used.readsTime shouldBe true
  }

  "The last revision of a page" should "be a problem when the source does not know it" in {
    val text = "{{REVISIONUSER:A}}"
    isProblem(
      expand(text, PageSource.of(Map(PageTitle("A") -> "text"))),
      text,
      Kind.PageNotKnown(PageTitle("A"))
    )
  }

  it should "be asked for once" in {
    val source = Facts()
    val done = expand("{{REVISIONUSER:A}} {{REVISIONYEAR:A}} {{REVISIONDAY:A}}", source)
    done.text shouldBe "ExampleUser 2025 3"
    source.asked shouldBe Vector("revisions A")
  }

  "The revision of the page itself" should "be a problem for a text of which nothing is told" in {
    for name <- Vector("REVISIONUSER", "REVISIONDAY", "REVISIONTIMESTAMP") do
      val kind = Kind.NoVariable(name.toLowerCase(Locale.ROOT))
      isProblem(expand(s"{{$name}}"), s"{{$name}}", kind)
      isProblem(
        expand(s"{{$name}}", state = Some(PageState.Saved(RevisionId(7)))),
        s"{{$name}}",
        kind
      )
  }

  it should "be of now in a text that is not saved, by nobody known" in {
    val state = Some(PageState.Unsaved)
    val year = expand("{{REVISIONYEAR}}", state = state)
    year.text shouldBe "2026"
    year.used.readsTime shouldBe true
    isProblem(
      expand("{{REVISIONUSER}}", state = state),
      "{{REVISIONUSER}}",
      Kind.NoVariable("revisionuser")
    )
  }

  it should "be of the revision that is shown, without a question" in {
    val source = Facts()
    val old = Made.copy(at = Instant.parse("2019-02-01T00:00:00Z"), user = None)
    val state = Some(PageState.Saved(RevisionId(7), made = Some(old)))
    val done = expand("{{REVISIONYEAR}}[{{REVISIONUSER}}]", source, state)
    done.text shouldBe "2019[]"
    done.used.readsTime shouldBe false
    source.asked shouldBe empty
  }

  "The time of a revision" should "make the page depend on how the wiki's clock is set" in {
    val saved = Some(PageState.Saved(RevisionId(7), made = Some(Made)))
    val offset = Expanding.site.zone.getRules.getOffset(at)
    for text <- Vector("{{REVISIONDAY}}", "{{REVISIONDAY:A}}") do
      expand(text, Facts(), saved).used.clockOffset shouldBe Some(offset)
    for text <- Vector("{{REVISIONUSER}}", "{{REVISIONUSER:A}}", "{{#time:Y|2020-3-1}}") do
      expand(text, Facts(), saved).used.clockOffset shouldBe None
  }

  "The members of a group" should "be none of the group of all accounts, for which the API tells them" in {
    expand("{{NUMBERINGROUP:bot}} {{NUMBERINGROUP:user}} {{NUMBERINGROUP:User}}").text shouldBe
      "8 0 0"
  }

  "The size of a category" should "be a problem when the source does not know it" in {
    for text <- Vector("{{PAGESINCATEGORY:A}}", "{{PAGESINCATEGORY:A|files|R}}") do
      val done = expand(text, Expanding.templates())
      isProblem(done, text, Kind.NoFunction("pagesincategory"))
      done.used.notKnown shouldBe Set(PageTitle("Категорія:A"))
  }

  it should "count once for a category that the source does not know" in {
    val expander =
      Expander(Answers.saved.site, Expanding.templates(), Limits.Default.copy(expensive = 1))
    val text = "{{PAGESINCATEGORY:A}} {{PAGESINCATEGORY:A|files}}"
    val done = expander.expand(Expanding.Page, text, at)
    done.text shouldBe text
    done.problems.map(_.kind).distinct shouldBe Vector(Kind.NoFunction("pagesincategory"))
  }

  it should "be asked for once, and only when it is needed" in {
    val source = Facts()
    expand("{{#if:|{{PAGESINCATEGORY:A}}}}", source).used.categories shouldBe empty
    source.asked shouldBe empty
    val done = expand(
      "{{PAGESINCATEGORY:A}} {{PAGESINCATEGORY:a|pages}} {{PAGESINCATEGORY:_A#b|subcats|R}} " +
        "{{PAGESINCATEGORY:A|R|files}}",
      source
    )
    done.text shouldBe "12 5 3 4"
    done.used.categories shouldBe Set(PageTitle("Категорія:A"))
    source.asked shouldBe Vector("categories Категорія:A")
  }

  it should "be 0 for what is no title, without a question" in {
    val source = Facts()
    val done = expand("{{PAGESINCATEGORY:}} {{PAGESINCATEGORY:A[b}} {{PAGESINCATEGORY::A}}", source)
    done.text shouldBe "0 0 0"
    done.problems shouldBe empty
    source.asked shouldBe empty
  }

  it should "be 0 past the limit, without a question" in {
    val source = Facts()
    val expander = Expander(Answers.saved.site, source, Limits.Default.copy(expensive = 1))
    val text =
      "{{PAGESINCATEGORY:A}} {{PAGESINCATEGORY:B}} {{PAGESINCATEGORY:A|pages}} {{PAGESINCATEGORY:B}}"
    val done = expander.expand(Expanding.Page, text, at)
    done.text shouldBe "12 0 5 0"
    done.problems.map(problem => problem.kind -> problem.call.start) shouldBe
      Vector(22, 72).map(Kind.OverLimit("expensive") -> _)
    source.asked shouldBe Vector("categories Категорія:A")
  }

  it should "tell of the limit in a call behind one that was given up" in {
    val expander = Expander(Answers.saved.site, Facts(), Limits.Default.copy(expensive = 0))
    val givenUp = "{{#if:{{PAGESINCATEGORY:A}}|{{CASCADINGSOURCES:B}}}}"
    val text = s"$givenUp {{PAGESINCATEGORY:A}}"
    val done = expander.expand(Expanding.Page, text, at)
    done.text shouldBe s"$givenUp 0"
    done.problems.map(problem => problem.kind -> problem.call.in(text)) should contain(
      Kind.OverLimit("expensive") -> "{{PAGESINCATEGORY:A}}"
    )
  }

  "The numbers of a wiki" should "be a problem when the source does not know them" in {
    val none = Expanding.templates()
    isProblem(
      expand("{{NUMBEROFARTICLES}}", none),
      "{{NUMBEROFARTICLES}}",
      Kind.NoVariable("numberofarticles")
    )
    isProblem(
      expand("{{NUMBERINGROUP:bot}}", none),
      "{{NUMBERINGROUP:bot}}",
      Kind.NoFunction("numberingroup")
    )
  }

  it should "be asked for once, and only when they are needed" in {
    val source = Facts()
    expand("{{#if:|{{NUMBEROFARTICLES}}}}", source).used.readsNumbers shouldBe false
    source.asked shouldBe empty
    val done = expand("{{NUMBEROFARTICLES}} {{NUMBEROFEDITS:R}} {{NUMBERINGROUP:bot}}", source)
    done.text shouldBe "2 3 8"
    done.used.readsNumbers shouldBe true
    source.asked shouldBe Vector("numbers")
  }
