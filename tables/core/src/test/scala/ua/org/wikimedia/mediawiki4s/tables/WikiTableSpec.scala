package ua.org.wikimedia.mediawiki4s.tables

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class WikiTableSpec extends AnyFlatSpec with Matchers:

  private final case class Row(rank: Int, title: String, readers: Long, note: String)

  private val columns = Columns[Row](
    Column.int("#")(_.rank),
    Column.page("Article")(_.title),
    Column.long("Readers")(_.readers),
    Column.text("Note")(_.note)
  )

  private val options = WikiTable.Options("wikitable sortable", None, Set("Readers"))

  "WikiTable" should "write the popular list's form" in {
    WikiTable(options).text(columns, Vector(Row(1, "One", 100, "x"))) shouldBe
      """{| class="wikitable sortable"
        |! # !! Article !! Readers !! Note
        ||-
        || 1 || [[One]] || {{formatnum:100}} || x
        ||}
        |""".stripMargin
  }

  it should "keep a plain cell from changing the table" in {
    val line = WikiTable(options)
      .text(columns, Vector(Row(1, "One", 1, "a || b\n|} [[X]] {{t}}")))
      .linesIterator
      .toVector(3)
    line shouldBe
      "| 1 || [[One]] || {{formatnum:1}} || <nowiki>a &#124;&#124; b &#124;} [[X]] {{t}}</nowiki>"
  }

  it should "escape a closing nowiki inside a wrapped cell" in {
    WikiTable(options).text(columns, Vector(Row(1, "One", 1, "<b></nowiki>"))) should
      include("|| <nowiki>&lt;b>&lt;/nowiki></nowiki>")
  }

  it should "escape a header's ! and leave an apostrophe alone" in {
    WikiTable(WikiTable.Options.Default)
      .text(Columns[Row](Column.text("Readers' views!!")(_.note)), Vector.empty) should
      include("! Readers' views&#33;&#33;")
  }

  it should "write a markup column as given and link a namespaced title with a colon" in {
    val withMarkup = Columns[Row](
      Column.markup[Row]("Gallery", row => Cell.Whole(row.readers))(row =>
        s"[[${row.title}|${row.readers}]]"
      ),
      Column.page("Page")(_ => "Category:Example")
    )
    WikiTable(WikiTable.Options.Default).text(withMarkup, Vector(Row(1, "G", 12, ""))) should
      include("| [[G|12]] || [[:Category:Example]]")
  }

  it should "write a link's label by the plain rules" in {
    val labelled = Columns[Row](
      Column.cell[Row]("Page", Align.Left)(row => Cell.PageLink(row.title, Some(Cell.Text("a|b"))))
    )
    WikiTable(WikiTable.Options.Default).text(labelled, Vector(Row(1, "One", 1, ""))) should
      include("| [[One|a&#124;b]]")
  }

  it should "write a caption and the frame for no rows" in {
    WikiTable(WikiTable.Options("wikitable", Some("Top"), Set.empty))
      .text(Columns[Row](Column.text("t")(_.note)), Vector.empty) shouldBe
      "{| class=\"wikitable\"\n|+ Top\n! t\n|}\n"
  }
