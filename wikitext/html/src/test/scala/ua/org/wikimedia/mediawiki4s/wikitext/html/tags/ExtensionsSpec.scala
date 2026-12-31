package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.WikiSyntax
import ua.org.wikimedia.mediawiki4s.wikitext.expand.*
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes
import ua.org.wikimedia.mediawiki4s.wikitext.html.*
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.{Part, Passage}

/** What holds for every extension, by a made-up one that only this file knows. */
class ExtensionsSpec extends AnyFlatSpec with Matchers:
  import ExtensionsSpec.*

  private val wiki = HtmlCases.footnotes.wiki

  private def render(
      text: String,
      extension: TagExtension = Counted(),
      templates: Map[String, String] = Map.empty,
      limits: Limits = Limits.Default
  ): Rendered =
    val words = wiki.site.syntax.words
    val withTag = words.copy(extensionTags = words.extensionTags ++ extension.names)
    val site = wiki.site.copy(syntax = WikiSyntax.of(wiki.site.syntax.titles, withTag))
    val rules =
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    val known = PageCase("", Page, text, templates).source(site.syntax)
    val source = new PageSource:
      export known.{exist, pages}
      override def files(names: Vector[FileName]): Map[FileName, FileAnswer] =
        askedFor += names
        names.map(_ -> FileAnswer.Missing).toMap
    HtmlRenderer(site, rules, source, limits, Scripting.None, Vector(extension))
      .render(PageTitle(Page), text, wiki.at)

  /** The files of each question. */
  private val askedFor = mutable.ArrayBuffer.empty[Vector[FileName]]

  "A tag of an extension" should "be read, written and counted" in {
    val page = render("<counted>a</counted> <counted>''b''</counted>")
    page.html shouldBe "<p><b>1 of 2: a</b> <b>2 of 2: <i>b</i></b>\n</p>"
    page.problems shouldBe empty
  }

  it should "be asked about once, when all of the page is read" in {
    val extension = Counted()
    render("<counted>a</counted><ref><counted>b</counted></ref>", extension): Unit
    extension.askedAt.toVector shouldBe Vector(2)
  }

  it should "have its files asked about with those of the page" in {
    askedFor.clear()
    render("[[Файл:A.jpg]]<counted file=\"B.jpg\">a</counted>"): Unit
    askedFor.map(_.map(_.value).toSet).toVector shouldBe Vector(Set("A.jpg", "B.jpg"))
  }

  it should "be told of the special page that its picture leads to" in {
    val page = render("<counted file=\"B.jpg\" link=\"Special:Nosuch page\">a</counted>")
    page.problems.map(_.kind) shouldBe Vector(Problem.Kind.SpecialPage("Nosuch page"))
  }

  it should "be read in lower case" in {
    render("<Counted>a</COUNTED>").html should include("<b>1 of 1: a</b>")
  }

  "What an extension remembers" should "be set back when a call is given up" in {
    val templates = Map("Шаблон:G" -> "<counted>a</counted>{{NUMBEROFARTICLES}}")
    val page = render("{{G}}<counted>b</counted>", templates = templates)
    page.html should (include("{{G}}") and include("<b>1 of 1: b</b>"))
  }

  "A tag with too much text" should "stay as it is written, and not count" in {
    val long = s"<counted>${"c" * 1_000}</counted>"
    val text = s"<counted>a</counted>$long<counted>b</counted>"
    val page = render(text, limits = Limits.Default.copy(includeBytes = 20))
    page.html should (include("1 of 2: a") and include("2 of 2: b"))
    page.html should include("&lt;counted&gt;ccc")
    page.problems.map(_.kind) shouldBe Vector(Problem.Kind.OverLimit("includeBytes"))
    page.problems.map(_.call.in(text)) shouldBe Vector(long)
  }

  /** Whether two footnotes of one name are told to differ. By `#tag`: those written with `<ref>`
    * are compared by their wikitext, and no print is asked for.
    */
  private def differ(one: String, other: String, print: (Int, Passage) => Print): Boolean =
    def note(text: String) = s"{{#tag:ref|$text|name=a}}"
    render(s"${note(one)}${note(other)}<references/>", Counted(print)).html.contains("cite-error")

  "Two footnotes of one name" should "be told apart by the print of their tags" in {
    val (a, b) = ("<counted>a</counted>", "<counted>b</counted>")
    val source = (_: Int, _: Passage) => Print.Source
    differ(a, a, source) shouldBe false
    differ(a, b, source) shouldBe true
    differ(a, a, (number, _) => Print.SourceAnd(() => number.toString)) shouldBe true
    val more = (_: Int, _: Passage) => Print.SourceAnd(() => "c")
    differ(a, a, more) shouldBe false
    differ(a, b, more) shouldBe true
    val shown = (_: Int, inside: Passage) => Print.Shown("c", inside)
    differ(a, "<counted d=\"e\">a</counted>", shown) shouldBe false
    differ(a, b, shown) shouldBe true
    differ(a, a, (number, inside) => Print.Shown(number.toString, inside)) shouldBe true
  }

  "What an extension may ask of a page" should "be refused once the page is expanded" in {
    for ask <- Vector[(PageOfTags, Tag) => Any](_.text(_, "a"), (page, _) => page.formulas) do
      an[IllegalStateException] should be thrownBy render("<counted>a</counted>", Late(ask))
  }

  "A name" should "belong to one extension" in {
    val names = Vector(
      "counted",
      "ref",
      "references",
      "gallery",
      "templatestyles",
      "indicator",
      "nowiki",
      "pre"
    )
    for name <- names do
      withClue(name):
        an[IllegalArgumentException] should be thrownBy
          Extensions.checked(Vector(Counted(), Named(Set(name))))
    an[IllegalArgumentException] should be thrownBy
      Extensions.checked(Vector(Named(Set("Counted"))))
    Extensions.checked(Vector(Counted(), Named(Set("other")))) should have size 2
  }

  it should "be looked at when a renderer is made" in {
    val rules =
      PageRules(wiki.links, ReferenceRules.Default, HtmlCases.Files, StyleRules.Default)
    val twice = Vector(Counted(), Counted())
    an[IllegalArgumentException] should be thrownBy HtmlRenderer(
      wiki.site,
      rules,
      PageSource.of(Map.empty),
      Limits.Default,
      Scripting.None,
      twice
    )
  }

private object ExtensionsSpec:

  private val Page = "Приклад"

  /** Shows its text with its number and how many there are. */
  final class Counted(print: (Int, Passage) => Print = (_, _) => Print.Source) extends TagExtension:

    /** How many tags were read each time that it was told to ask. */
    val askedAt: mutable.ArrayBuffer[Int] = mutable.ArrayBuffer.empty

    def names: Set[String] = Set("counted")

    def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
      private val count = page.cell(0)

      def read(tag: Tag, place: TagPlace): ReadTag =
        count.set(count.value + 1)
        val number = count.value
        val text = tag.content.getOrElse("")
        page.holdBeside(text.length.toLong)
        val inside = page.text(tag, text)
        val made = new OwnMade:
          private def written(name: String): Vector[String] =
            Attributes.of(tag).filter(_.name == name).map(_.value)
          def files(writing: PageWriting): Vector[FileName] = written("file").map(FileName(_))
          def html(writing: PageWriting): MadeHtml =
            val words = writing.html(Vector(Part.Of(inside)))
            val options = written("link").map(page => s"link=$page").mkString
            val pictures = files(writing).flatMap(writing.pictures.html(_, options)).mkString
            MadeHtml(s"<b>$number of ${count.value}: $words$pictures</b>", Vector.empty)
        ReadTag(Vector(page.keep(made)), print(number, inside))

      def ask(): Unit = askedAt += count.value: Unit

  /** Asks for something when its HTML is written. */
  final class Late(ask: (PageOfTags, Tag) => Any) extends TagExtension:
    def names: Set[String] = Set("counted")

    def onPage(page: PageOfTags): TagsOnPage = new TagsOnPage:
      def read(tag: Tag, place: TagPlace): ReadTag =
        val made = new OwnMade:
          def files(writing: PageWriting): Vector[FileName] = Vector.empty
          def html(writing: PageWriting): MadeHtml =
            Late.this.ask(page, tag): Unit
            MadeHtml("", Vector.empty)
        ReadTag(Vector(page.keep(made)), Print.Source)

      def ask(): Unit = ()

  final class Named(val names: Set[String]) extends TagExtension:
    def onPage(page: PageOfTags): TagsOnPage = Late((_, _) => ()).onPage(page)
