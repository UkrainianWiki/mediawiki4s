package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{Span, Table, WikiSyntax, Wikitext}

/** What code outside the library can do with a page's tables. */
class ReadTablesSpec extends AnyFlatSpec with Matchers:

  private val page = Wikitext.parse(
    "== Results ==\n{| class=\"wikitable\"\n|+ Best\n! Name !! Edits\n|-\n| [[A|One]] || 1\n|-\n| Two || 2\n|}",
    WikiSyntax.wikimedia(TitleCodec(Vector.empty))
  )

  private val table: Table = page.tables.head

  "A caller" should "read the third row, a column and the records" in {
    table.rows(2).cells.map(_.text) shouldBe Vector("Two", "2")
    table.column("Name").map(_.map(_.words)) shouldBe Some(Vector("One", "Two"))
    table.records.map(_.map(_("Edits").text)) shouldBe Some(Vector("1", "2"))
    table.caption.map(_.text) shouldBe Some("Best")
    table.section.map(_.level) shouldBe Some(2)
    table.grid.rows.map(_.map(_.isCovered)).flatten should contain only false
    table.loose shouldBe Vector.empty[Span]
    page.links.filter(table.rows(1).cells.head.contains) should have size 1
  }
