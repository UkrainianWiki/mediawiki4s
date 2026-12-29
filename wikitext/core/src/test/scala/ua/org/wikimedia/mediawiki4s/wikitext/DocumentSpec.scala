package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

import Node.*

class DocumentSpec extends AnyFlatSpec with Matchers:

  private val Times = 100_000

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  private def templates(page: Document): Vector[String] =
    page.all.collect { case Template(_, name, _) => page.text(name.span) }.toVector

  private def extensions(page: Document): Vector[Extension] =
    page.all.collect { case extension: Extension => extension }.toVector

  behavior of "Wikitext.parse"

  it should "give the source, its nodes and the syntax" in {
    val page = parse("a{{b}}")
    page.source shouldBe "a{{b}}"
    page.syntax shouldBe syntax
    page.nodes.map(_.span) shouldBe Vector(Span(0, 1), Span(1, 6))
    page.text(Span(1, 6)) shouldBe "{{b}}"
  }

  it should "read the content of <ref> with spans in the page" in {
    val page = parse("a<ref>{{b}}</ref>")
    page.all.collect { case template: Template => template.span }.toVector shouldBe
      Vector(Span(6, 11))
  }

  it should "read the content of every tag that holds wikitext" in
    WikiSyntax.WikitextTags.foreach: tag =>
      withClue(s"$tag: "):
        templates(parse(s"<$tag>{{a}}</$tag>")) shouldBe Vector("a")

  it should "not join a bracket inside <ref> with one after it" in {
    templates(parse("{{a|<ref>{{b</ref>}}")) shouldBe Vector("a")
  }

  it should "give no children for a tag whose content is not wikitext" in {
    val page = parse("<nowiki>{{a}}</nowiki><gallery>{{b}}</gallery><pre>{{c}}</pre><ref />")
    extensions(page).map(_.tag) shouldBe Vector("nowiki", "gallery", "pre", "ref")
    extensions(page).flatMap(_.children) shouldBe empty
    templates(page) shouldBe empty
  }

  it should "read a heading at the start of a <ref>" in {
    val children = extensions(parse("<ref>== a ==</ref>")).flatMap(_.children)
    children.collect { case Heading(span, level, _, _) => (span, level) } shouldBe
      Vector(Span(5, 12) -> 2)
  }

  it should "number the headings that begin sections, and count those in calls" in {
    val page = parse("== a ==\n{{T|\n== b ==\n}}\n=== c ===\n{{T|\n== d ==\n<ref>\n== e ==\n</ref>")
    def numbers(nodes: Iterator[Node]) = nodes.collect { case Heading(_, _, number, _) => number }
    numbers(page.nodes.iterator).toVector shouldBe Vector(Some(1), Some(3), Some(4))
    numbers(page.all).toVector shouldBe Vector(Some(1), None, Some(3), Some(4), Some(1))
  }

  it should "read a tag inside a tag that holds wikitext" in {
    templates(parse("<poem><ref>{{a}}</ref></poem>")) shouldBe Vector("a")
  }

  behavior of "Document.all"

  it should "give the calls in the order of the text" in {
    val page = parse("{{a|{{b}}|c={{{d|{{e}}}}}}}<ref>{{f}}</ref>")
    templates(page) shouldBe Vector("a", "b", "e", "f")
  }

  it should "give every node at any depth, a parent before its children" in {
    val source = "== {{a|b={{{c|d}}}}} ==\n<ref>e<!--f--></ref>"
    val page = parse(source)
    page.all.map(node => page.text(node.span)).toVector shouldBe Vector(
      "== {{a|b={{{c|d}}}}} ==",
      "== ",
      "{{a|b={{{c|d}}}}}",
      "a",
      "b",
      "{{{c|d}}}",
      "c",
      "d",
      " ==",
      "\n",
      "<ref>e<!--f--></ref>",
      "e",
      "<!--f-->"
    )
  }

  it should "give a link's target and then its parts" in {
    val files = TitleCodec(
      Vector(
        NamespaceInfo(Namespace.File, "Файл", Some("File"), NamespaceInfo.Case.FirstLetter)
      )
    )
    val source = "[[File:a|b|c]]"
    val page = Wikitext.parse(source, WikiSyntax.wikimedia(files))
    page.all.map(node => page.text(node.span)).toVector shouldBe Vector(source, "File:a", "b", "c")
  }

  it should "start anew each time" in {
    val page = parse("{{a}}")
    page.all.size shouldBe 2
    page.all.size shouldBe 2
  }

  it should s"walk $Times nested calls {{a|…}} on a small stack" in {
    // MediaWiki opens no more than 5,000 brackets of a kind, so the others are text.
    val source = "{{a|" * Times + "}}" * Times
    SmallStack(templates(parse(source)).size) shouldBe 5000
  }

  it should s"walk a tree $Times deep on a small stack" in {
    // One run of braces is one bracket, so there is no limit to what it nests.
    val source = "{" * (3 * Times) + "}" * (3 * Times)
    val parameters = SmallStack(parse(source).all.count {
      case _: Parameter => true
      case _            => false
    })
    parameters shouldBe Times
  }
