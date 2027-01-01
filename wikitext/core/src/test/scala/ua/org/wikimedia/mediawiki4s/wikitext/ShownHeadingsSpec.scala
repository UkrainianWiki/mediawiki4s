package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** Headings that MediaWiki shows and its preprocessor does not find. The levels are those of the
  * HTML that MediaWiki 1.47 made of these texts.
  */
class ShownHeadingsSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  /** The level, the number and the source of each heading, at any depth. */
  private def headings(text: String): Vector[(Int, Option[Int], String)] =
    val page = Wikitext.parse(text, syntax)
    page.all.collect { case Node.Heading(span, level, number, _) =>
      (level, number, page.text(span))
    }.toVector

  "A heading behind what is taken out" should "be one without a number" in {
    headings("<!--a-->== b ==") shouldBe Vector((2, None, "== b =="))
    headings("x\n<!--a--><!--c-->=== b ===  \ny") shouldBe Vector((3, None, "=== b ===  "))
    headings("<noinclude>== b ==</noinclude>") shouldBe Vector((2, None, "== b ==</noinclude>"))
    headings("<includeonly>a\n</includeonly>= b =") shouldBe Vector((1, None, "= b ="))
    headings("x\n<!--a\n-->== b ==<!--c-->") shouldBe Vector((2, None, "== b ==<!--c-->"))
  }

  it should "leave the numbers of the others" in {
    headings("== a ==\n<!--x-->== b ==\n== c ==") shouldBe
      Vector((2, Some(1), "== a =="), (2, None, "== b =="), (2, Some(2), "== c =="))
  }

  it should "have the smaller number of = at its two ends" in {
    headings("<!--a-->=== b ==") shouldBe Vector((2, None, "=== b =="))
    headings("<!--a-->=<!--c-->= b ==") shouldBe Vector((2, None, "=<!--c-->= b =="))
    headings("<!--a-->===") shouldBe Vector((1, None, "==="))
    headings("<!--a-->======= b =======").map((level, _, _) => level) shouldBe Vector(6)
  }

  it should "be none in another line" in {
    for text <- Vector(
        "x<!--a-->== b ==",
        "<!--a--> == b ==",
        "<!--a-->== b == c",
        "<!--a-->== b\n==",
        "<!--a-->==",
        "{{t}}<!--a-->== b ==",
        "{{t|<!--a-->== b ==}}",
        "<ref><!--a-->== b ==</ref>",
        "<!--a-->== {{t|\n}}"
      )
    do withClue(text)(headings(text) shouldBe empty)
  }

  it should "hold the calls and links of its line, and no link that leaves it" in {
    val page = Wikitext.parse("<!--a-->== {{b}} [[c]] [[d ==\n]]", syntax)
    page.nodes.map(node => page.text(node.span)) shouldBe
      Vector("<!--a-->", "== {{b}} [[c]] [[d ==", "\n]]")
    page.links.map(link => page.text(link.span)) shouldBe Vector("[[c]]")
    page.templates should have size 1
  }

  it should "be the section of a table under it" in {
    val page = Wikitext.parse("== a ==\n<!--x-->== b ==\n{|\n| c\n|}", syntax)
    page.tables.flatMap(_.section).map(one => page.text(one.span)) shouldBe Vector("== b ==")
  }
