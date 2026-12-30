package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import Outline.Block

/** What [[Outline]] reads from pages that MediaWiki made, against what a person reads there. */
class OutlineSpec extends AnyFlatSpec with Matchers:

  private def saved(cases: HtmlCases, id: String): Vector[Block] =
    cases.pages.filter(_.page.id == id).flatMap(one => Outline.ofHtml(one.html))

  private def leaf(kind: String, words: String): Block = Block(kind, words, Vector.empty)
  private def of(kind: String, children: Block*): Block = Block(kind, "", children.toVector)

  "The outline of a page" should "have the rows, the headers and the cells of a table" in {
    saved(HtmlCases.tables, "basic-3") shouldBe Vector(
      of(
        "table",
        of("tr", leaf("th", "a"), leaf("th", "b")),
        of("tr", leaf("td", "c"), leaf("td", "d"))
      )
    )
    saved(HtmlCases.tables, "caption-3") shouldBe
      Vector(of("table", leaf("caption", "a goes on"), of("tr", leaf("td", "b"))))
  }

  it should "have a table in the cell in which it stands" in {
    saved(HtmlCases.tables, "nested-2") shouldBe Vector(
      of(
        "table",
        of(
          "tr",
          Block(
            "td",
            "a d",
            Vector(of("table", of("tr", leaf("td", "b")), of("tr", leaf("td", "c"))))
          )
        ),
        of("tr", leaf("td", "e"))
      )
    )
  }

  it should "leave out the marks of footnotes" in {
    saved(HtmlCases.tables, "texts-11").take(1) shouldBe
      Vector(of("table", of("tr", leaf("td", "a"), leaf("td", "c"))))
  }

  it should "leave out files" in {
    saved(HtmlCases.tables, "texts-9") shouldBe
      Vector(of("table", of("tr", leaf("td", ""), leaf("td", "c"))))
  }

  it should "have the items of lists and the lists under them" in {
    saved(HtmlCases.lists, "deep-10") shouldBe Vector(
      of(
        "ul",
        Block(
          "li",
          "a",
          Vector(of("ul", Block("li", "b", Vector(of("ul", leaf("li", "c")))), leaf("li", "d")))
        ),
        leaf("li", "e")
      )
    )
    saved(HtmlCases.lists, "terms-1") shouldBe
      Vector(of("dl", leaf("dt", "a"), leaf("dd", "b")))
  }
