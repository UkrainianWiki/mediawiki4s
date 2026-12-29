package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.concurrent.{Callable, Executors}
import java.util.concurrent.atomic.AtomicReference

import scala.jdk.CollectionConverters.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{CategoryName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.Span

import Expanding.*

class ExpanderSpec extends AnyFlatSpec with Matchers:

  "An expander" should "tell the categories that templates add" in {
    val source = templates("A" -> "[[Category:X|{{{1}}}]]<noinclude>[[Category:Y]]</noinclude>")
    val categories = expand("{{A|k}} [[Категорія:Z]]", source).categories
    categories.map(_.name) shouldBe Vector(CategoryName("X"), CategoryName("Z"))
    categories.map(_.sortKey) shouldBe Vector(Some("k"), None)
  }

  it should "keep a call as written in a heading that stands in another" in {
    val text = "== -{x\n== {{#invoke:A|b}} ==\n}- =="
    val made = expand(text, templates())
    made.text shouldBe text
    made.problems should have size 1
  }

  it should "tell which pages it has used" in {
    val used = expand("{{R}}{{N}}", templates("R" -> "#REDIRECT [[Шаблон:A]]", "A" -> "a")).used
    used.pages shouldBe Map(PageTitle("Шаблон:R") -> None, PageTitle("Шаблон:A") -> None)
    used.missing shouldBe Set(PageTitle("Шаблон:N"))
    used.readsTime shouldBe false
  }

  it should "tell the revisions that the source gives" in {
    val source = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles.map(_ -> PageAnswer.Found("a", Some(RevisionId(7001)))).toMap
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    expand("{{A}}", source).used.pages shouldBe
      Map(PageTitle("Шаблон:A") -> Some(RevisionId(7001)))
  }

  it should "tell where the text of each outermost call stands" in {
    val expansion = expand("a{{A|{{A}}}}b{{{x|y}}}{{#nosuch}}", templates("A" -> "[{{{1|}}}]"))
    expansion.marked shouldBe "a[[]]by{{#nosuch}}"
    expansion.pieces shouldBe Vector(
      Piece(Span(1, 12), Span(1, 5), isExpanded = true),
      Piece(Span(13, 22), Span(6, 7), isExpanded = true),
      Piece(Span(22, 33), Span(7, 18), isExpanded = true)
    )
  }

  it should "tell which of them are not expanded" in {
    expand("{{#invoke:A|b}}{{#if:a|b}}").pieces.map(_.isExpanded) shouldBe Vector(false, true)
  }

  it should "keep tags apart and write them out" in {
    val expansion = expand("<ref name=a>{{A}}</ref>{{A}}", templates("A" -> "<REF />"))
    expansion.text shouldBe "<ref name=a>{{A}}</ref><REF />"
    expansion.marked should include("UNIQ--ref-00000000-QINU")
    expansion.tags shouldBe Vector(
      Tag("ref", " name=a", Vector.empty, Some("{{A}}"), "</ref>"),
      Tag("REF", " ", Vector.empty, None, "")
    )
  }

  it should "take no mark from a page" in {
    val written = "\u007f'\"`UNIQ--ref-00000000-QINU`\"'\u007f"
    expand(s"<ref>a</ref>$written{{A}}", templates("A" -> written)).text shouldBe
      s"<ref>a</ref>${written.replace('\u007f', '?') * 2}"
  }

  it should "read a template anew when its text has changed" in {
    val text = AtomicReference("a")
    val source = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles.map(_ -> PageAnswer.Found(text.get, None)).toMap
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    val expander = Expander(site, source)
    expander.expand(Page, "{{A}}", Answers.saved.at).text shouldBe "a"
    text.set("b")
    expander.expand(Page, "{{A}}", Answers.saved.at).text shouldBe "b"
  }

  it should "pass on what its source throws" in {
    val failure = IllegalStateException("the source is closed")
    val source = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = throw failure
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = throw failure
    the[IllegalStateException] thrownBy expand("{{A}}", source) should be theSameInstanceAs failure
  }

  it should "serve several threads at once" in {
    val source = templates("A" -> "{{B|{{{1}}}}}<ref>{{{1}}}</ref>", "B" -> "[{{{1}}}]")
    val expander = Expander(site, source)
    val text = "{{A|a}}{{A|b}}{{B|{{A|c}}}}" * 50
    val pool = Executors.newFixedThreadPool(8)
    try
      val task: Callable[String] = () => expander.expand(Page, text, Answers.saved.at).text
      val texts = pool.invokeAll(Vector.fill(64)(task).asJava).asScala.map(_.get).toSet
      texts shouldBe Set(expand(text, source).text)
    finally pool.shutdown()
  }
