package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger

import scala.concurrent.duration.*

import org.scalatest.compatible.Assertion
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{FileName, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikitext.Span

import Expanding.*
import Problem.Kind

/** What a page may ask for on purpose or by accident: much text of little, or what is not told. */
class BoundsSpec extends AnyFlatSpec with Matchers:

  private def soon(body: => Assertion): Assertion = Soon.within(10.seconds)(body)

  private def nested(times: Int, before: String, inside: String, after: String): String =
    before * times + inside + after * times

  "Tags in the attributes of tags" should "not double the work at each level" in soon {
    val source = templates("D" -> "{{#tag:ref||a={{{1}}}{{{1}}}}}")
    val expansion = expand(nested(24, "{{D|", "q", "}}"), source)
    expansion.text should include("5000000")
    expansion.problems.map(_.kind) should contain(Kind.OverLimit("unstripBytes"))
  }

  "An expansion" should "not hold what was used to make it" in {
    // The pages are asked for by the run, which has them all in its memory.
    def made: (Expansion, WeakReference[PageSource]) =
      val source = templates("A" -> "<ref>a</ref>{{{1}}}")
      expand("{{A|b}}", source) -> WeakReference(source)
    val (expansion, source) = made
    val isGone = Iterator
      .continually:
        System.gc()
        Thread.sleep(20)
        source.get == null // scalafix:ok DisableSyntax.null
      .take(50)
      .exists(identity)
    expansion.tags should have size 1
    isGone shouldBe true
  }

  "A function" should "expand each of its arguments once" in soon {
    expand("{{#rel2abs:./a|<ref>x</ref>}}<ref>y</ref>").tags should have size 2
    val path = expand(nested(22, "{{#rel2abs:./a|", "b", "}}"))
    path.text shouldBe "b" + "/a" * 22
    path.problems shouldBe empty
  }

  it should "expand also an argument that it does not use, as MediaWiki does" in {
    expand("{{#expr:1|<ref>x</ref>}}").tags should have size 1
  }

  "#ifexist" should "ask for a file by its name, and tell when nobody knows" in {
    val page = "{{#ifexist:Media:a.jpg|y|n}}"
    val unknown = expand(page)
    unknown.text shouldBe page
    unknown.problems.map(_.kind) shouldBe Vector(Kind.PageNotKnown(PageTitle("Медіа:A.jpg")))
    val files = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
      override def filesExist(names: Vector[FileName]): Map[FileName, Boolean] =
        names.map(name => name -> (name == FileName("A.jpg"))).toMap
    expand("{{#ifexist:Media:a.jpg|y|n}}{{#ifexist:Media:b.jpg|y|n}}", files).text shouldBe "yn"
  }

  it should "not count a page that the expansion knows already" in {
    val calls = (0 until 100).map(n => s"{{N$n}}{{#ifexist:Шаблон:N$n|y|n}}").mkString
    val expansion = expand(s"$calls{{#ifexist:Шаблон:A|y|n}}", templates("A" -> "a"))
    expansion.text should endWith("y")
    expansion.problems shouldBe empty
  }

  "A text that grows at each call" should "be left out without being held" in soon {
    val source = templates("X" -> "{{{1}}}" * 4000)
    expand(nested(2, "{{X|", "a" * 500, "}}"), source).text should include("template omitted")
  }

  it should "leave its call as it is written when no template gives it" in soon {
    val source = templates("X" -> "{{#if:{{{1}}}|a}}".replace("{{{1}}}", "{{{1}}}" * 4000))
    val page = s"{{X|${"a" * 500_000}}}"
    val expansion = expand(page, source)
    expansion.text shouldBe page
    expansion.problems.map(_.kind) should contain(Kind.OverLimit("includeBytes"))
  }

  it should "be as short as the limits say, also where it is written out" in {
    val limits = Limits.Default.copy(includeBytes = 10)
    val within = s"{{#if:${"a" * 196}|y|n}}"
    expand(within, templates(), limits).text shouldBe "y"
    for name <- Vector("a" * 201, "{{{x|" + "a" * 201 + "}}}", "[[" + "a" * 201 + "]]") do
      val page = s"{{#if:$name|y|n}}"
      val expansion = expand(page, templates(), limits)
      expansion.text shouldBe page
      expansion.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("includeBytes"))
    expand("a" * 201, templates(), limits).text shouldBe "a" * 201
  }

  "#switch" should "not expand a name that it skips" in {
    val source = templates("A" -> "{{#switch:a|a|{{#language:1}}=x|b=y}}")
    expand("{{A}}", source).text shouldBe "x"
    expand("{{#switch:a|a|<ref>q</ref>=x}}").tags shouldBe empty
  }

  "A problem of a limit" should "name the tag at which it was passed" in {
    val limits = Limits.Default.copy(nodes = 6)
    val page = "{{A}}<ref>a</ref><ref>b</ref>"
    val expansion = expand(page, templates("A" -> "a"), limits)
    expansion.problems.map(_.call.start).distinct shouldBe Vector(5, 17)
  }

  it should "name the page when it is passed there" in {
    val expansion = expand("x", templates(), Limits.Default.copy(nodes = 0))
    expansion.problems.map(_.call) shouldBe Vector(Span(0, 1))
  }

  "A page" should "be asked for once in an expansion" in {
    val asked = AtomicInteger()
    val changing = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] =
        titles
          .map: title =>
            if title == PageTitle("Шаблон:R") then
              title -> PageAnswer.Found("#REDIRECT [[Шаблон:A]]", None)
            else
              val time = asked.incrementAndGet()
              title -> PageAnswer.Found(s"$time", Some(RevisionId(time)))
          .toMap
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    val expansion = expand("{{R}}{{A}}", changing)
    expansion.text shouldBe "11"
    expansion.used.pages(PageTitle("Шаблон:A")) shouldBe Some(RevisionId(1))
  }

  "What was used" should "name the pages that the source does not know" in {
    val knowsNothing = new PageSource:
      def pages(titles: Vector[PageTitle]): Map[PageTitle, PageAnswer] = Map.empty
      def exist(titles: Vector[PageTitle]): Map[PageTitle, Boolean] = Map.empty
    expand("{{A}}{{#ifexist:B|y|n}}", knowsNothing).used.notKnown shouldBe
      Set(PageTitle("Шаблон:A"), PageTitle("B"))
  }

  "#ifexist" should "not count a question about the page itself" in {
    val limits = Limits.Default.copy(expensive = 0)
    val text = s"{{#ifexist:${Page.value}|y|n}}{{#ifexist:${Page.value}#a|y|n}}{{#ifexist:B|y|n}}"
    val expansion = expand(text, PageSource.of(Map(Page -> text, PageTitle("B") -> "")), limits)
    expansion.text shouldBe "yyn"
    expansion.problems.map(_.kind) shouldBe Vector(Kind.OverLimit("expensive"))
  }

  "The marks of templates left out" should "have the numbers of MediaWiki's marks" in {
    val source = templates("A" -> "aaaa")
    val limits = Limits.Default.copy(includeBytes = 3)
    val marked = expand("{{A}}<ref>b</ref>{{A|1}}{{A|2}}", source, limits).marked
    "-item-(\\d+)-".r.findAllMatchIn(marked).map(_.group(1)).toVector shouldBe Vector("0", "2", "3")
  }

  "An error's text" should "keep an & at its end" in {
    Escaping.htmlOnce("a&b &amp; c&") shouldBe "a&amp;b &amp; c&amp;"
  }
