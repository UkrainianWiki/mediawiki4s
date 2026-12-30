package ua.org.wikimedia.mediawiki4s.wikitext.expand

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

import Problem.Kind

class SizesSpec extends AnyFlatSpec with Matchers:

  /** Tells the sizes of its pages, and keeps what it was asked. */
  private final class Source(sizes: Map[String, Long], texts: Map[String, String])
      extends PageSource:
    val asked: mutable.ArrayBuffer[PageTitle] = mutable.ArrayBuffer.empty
    private val known = sizes.map((name, size) => PageTitle(name) -> size)
    private val pages = PageSource.of(texts.map((name, text) => PageTitle(name) -> text))
    export pages.exist
    def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = pages.pages(titles)
    override def sizes(titles: Vector[PageTitle]): Map[PageTitle, Long] =
      asked ++= titles
      known.filter((title, _) => titles.contains(title))

  private def source = Source(Map("Є" -> 1500L, "Немає" -> 0L), Map("Шаблон:T" -> "абв"))

  private def expand(text: String, from: PageSource, limits: Limits = Limits.Default): Expansion =
    Expanding.expand(text, from, limits)

  "{{PAGESIZE:}}" should "be what the source tells, asked once for a page" in {
    val from = source
    expand("{{PAGESIZE:Є|R}} {{PAGESIZE:Є|R}} {{PAGESIZE:Немає}}", from).text shouldBe "1500 1500 0"
    from.asked shouldBe Vector("Є", "Немає").map(PageTitle(_))
  }

  it should "ask nothing about a page that was put in" in {
    val from = source
    expand("{{T}}{{PAGESIZE:Шаблон:T}}", from).text shouldBe "абв6"
    from.asked shouldBe empty
  }

  it should "tell which pages it was asked about" in {
    val from = source
    val used = expand("{{PAGESIZE:Є}}{{PAGESIZE:Немає}}{{PAGESIZE:Special:A}}", from).used
    used.sized shouldBe Set("Є", "Немає", "Спеціальна:A").map(PageTitle(_))
    from.asked.size shouldBe 2
    used.pages shouldBe empty
    used.missing shouldBe empty
  }

  it should "stay as it is written for a page that the source does not know about" in {
    val expansion = expand("{{PAGESIZE:Хтозна}}", source)
    expansion.text shouldBe "{{PAGESIZE:Хтозна}}"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(PageTitle("Хтозна")))
    expansion.used.notKnown shouldBe Set(PageTitle("Хтозна"))
  }

  it should "be 0 for the pages past the limit, and tell so" in {
    val limits = Limits.Default.copy(expensive = 1)
    val expansion = expand("{{PAGESIZE:Є|R}} {{PAGESIZE:Немає}} {{PAGESIZE:Є|R}}", source, limits)
    expansion.text shouldBe "1500 0 1500"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("expensive"))
  }

  "A source of texts" should "tell their sizes in bytes, and nothing of a page it does not know" in {
    val pages = PageSource.of(Map(PageTitle("Є") -> "абв"))
    pages.sizes(Vector(PageTitle("Є"), PageTitle("Немає"))) shouldBe
      Map(PageTitle("Є") -> 6L, PageTitle("Немає") -> 0L)
    val nothing = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    nothing.sizes(Vector(PageTitle("Є"))) shouldBe empty
  }

  "{{REVISIONSIZE}}" should "be the bytes of a text that is saved, in its templates too" in {
    val expander = Expander(Expanding.site, Expanding.templates("S" -> "{{REVISIONSIZE}}"))
    val saved = PageState.Saved(RevisionId(1))
    val text = "ю{{S}}"
    expander.expand(Expanding.Page, text, Answers.saved.at, saved).text shouldBe "ю7"
    expander.expand(Expanding.Page, text, Answers.saved.at, PageState.Unsaved).text shouldBe "ю0"
  }

  it should "be the bytes of every text that is made into HTML" in {
    val expander = Expander(Expanding.site, Expanding.templates())
    for state <- Vector(None, Some(PageState.Unsaved)) do
      expander
        .expansionOf(Expanding.Page, "ю{{REVISIONSIZE}}", Answers.saved.at, state, Purpose.Html)
        .text shouldBe "ю18"
  }
