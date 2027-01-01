package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.{Namespace, NamespaceInfo, TitleCodec}

class TranscludedSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(
    TitleCodec(
      Vector(
        NamespaceInfo(
          Namespace.Category,
          "Категорія",
          Some("Category"),
          NamespaceInfo.Case.FirstLetter,
          content = false,
          subpages = false
        )
      )
    )
  )

  private val source =
    "<noinclude>{{Doc}}[[Category:Rows]]</noinclude>" +
      "<includeonly>{{Box|a=<noinclude>x</noinclude>1}}[[b]]</includeonly>"

  "Wikitext.parseTranscluded" should "have the calls and links that the calling page gets" in {
    val page = Wikitext.parseTranscluded(source, syntax)
    page.templates.map(_.name) shouldBe Vector("Box")
    page.templates.head.value("a") shouldBe Some("1")
    page.links.map(link => page.text(link.target.span)) shouldBe Vector("b")
    page.categories shouldBe empty
  }

  it should "leave Wikitext.parse the page as it is viewed" in {
    val page = Wikitext.parse(source, syntax)
    page.templates.map(_.name) shouldBe Vector("Doc")
    page.categories.map(_.name.value) shouldBe Vector("Rows")
  }

  it should "read a name through a part that is left out" in {
    val page = Wikitext.parseTranscluded("[[a<noinclude>x</noinclude>b]]", syntax)
    page.links.map(link => page.kept(link.target)) shouldBe Vector("ab")
  }

  it should "give one node for a page that gives nothing" in {
    val page = Wikitext.parseTranscluded("<noinclude>{{a}}[[b]]</noinclude>", syntax)
    page.nodes shouldBe Vector(Node.Ignored(Span(0, page.source.length)))
    page.templates shouldBe empty
  }

  it should "refuse changes, which are made on the page as it is viewed" in {
    val call = Wikitext.parseTranscluded("{{a|b=1}}", syntax).templates.head
    val changes: Vector[() => Edit] = Vector(
      () => call.set("b", "2"),
      () => call.set("b", "2", Swallowed.Drop),
      () => call.remove("b"),
      () => call.remove("c", Swallowed.Drop)
    )
    changes.foreach: change =>
      val refusal = intercept[IllegalArgumentException](change())
      refusal.getMessage should include("as it is viewed")
  }
