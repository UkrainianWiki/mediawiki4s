package ua.org.wikimedia.mediawiki4s.tables

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.PageTitle

class HtmlTableSpec extends AnyFlatSpec with Matchers:

  private final case class Row(rank: Int, title: String, readers: Long, note: String)

  "HtmlTable" should "escape every text and link a page under the base" in {
    val html = HtmlTable(
      HtmlTable.Options("wikitable", Some("A & B"), Some("https://example.org/wiki/"))
    ).text(
      Columns[Row](Column.page("Page")(row => PageTitle(row.title)), Column.text("Note")(_.note)),
      Vector(Row(1, "Example Page/Sub", 1, "<b>\"x\" & 'y'</b>"))
    )
    html shouldBe
      """<table class="wikitable">
        |<caption>A &amp; B</caption>
        |<thead>
        |<tr><th scope="col">Page</th><th scope="col">Note</th></tr>
        |</thead>
        |<tbody>
        |<tr><td><a href="https://example.org/wiki/Example_Page/Sub">Example Page/Sub</a></td><td>&lt;b&gt;&quot;x&quot; &amp; &#39;y&#39;&lt;/b&gt;</td></tr>
        |</tbody>
        |</table>
        |""".stripMargin
  }

  it should "write a markup column's plain form and a link without a base as text" in {
    val columns = Columns[Row](
      Column.markup[Row]("G", row => Cell.Whole(row.readers))(_ => "[[G|12]]"),
      Column.page("P")(row => PageTitle(row.title))
    )
    HtmlTable(HtmlTable.Options.Default).text(columns, Vector(Row(1, "A", 12, ""))) should
      include("<tr><td>12</td><td>A</td></tr>")
  }

  it should "encode a title's characters in the address" in {
    HtmlTable(HtmlTable.Options("t", None, Some("https://example.org/wiki/")))
      .text(
        Columns[Row](Column.page("P")(row => PageTitle(row.title))),
        Vector(Row(1, "Café \"x\"?", 1, ""))
      ) should
      include("<a href=\"https://example.org/wiki/Caf%C3%A9_%22x%22%3F\">Café &quot;x&quot;?</a>")
  }
