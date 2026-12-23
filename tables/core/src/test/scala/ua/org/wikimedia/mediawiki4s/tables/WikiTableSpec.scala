package ua.org.wikimedia.mediawiki4s.tables

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import scala.compiletime.testing.typeCheckErrors
import ua.org.wikimedia.mediawiki4s.title.Namespace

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

  it should "keep an external link and a bare address in a plain cell as text" in {
    val texts = Columns[String](Column.text("[x]")(identity))
    val lines = WikiTable(WikiTable.Options.Default)
      .text(texts, Vector("[https://example.org label]", "see https://example.org"))
      .linesIterator
      .toVector
    lines(1) shouldBe "! <nowiki>[x]</nowiki>"
    lines(3) shouldBe "| <nowiki>[https://example.org label]</nowiki>"
    lines(5) shouldBe "| <nowiki>see https://example.org</nowiki>"
  }

  it should "write a link whose title no page can have as a plain text" in {
    val links = Columns[String](Column.page("P")(identity))
    val table = WikiTable(WikiTable.Options.Default)
    table.text(links, Vector("a|b||c!!d\ne")).linesIterator.toVector(3) shouldBe
      "| a&#124;b&#124;&#124;c!!d e"
    table.text(links, Vector("x [[y]] {{z}}")).linesIterator.toVector(3) shouldBe
      "| <nowiki>x [[y]] {{z}}</nowiki>"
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

  it should "write a markup column as given" in {
    val withMarkup = Columns[Row](
      Column.markup[Row]("Gallery", row => Cell.Whole(row.readers))(row =>
        s"[[${row.title}|${row.readers}]]"
      ),
      Column.page("Page")(_.title)
    )
    WikiTable(WikiTable.Options.Default).text(withMarkup, Vector(Row(1, "G", 12, ""))) should
      include("| [[G|12]] || [[G]]")
  }

  it should "put a colon before the title of a file or a category only" in {
    final case class Link(namespace: Namespace, title: String)
    val links = Columns[Link](Column.pageIn[Link]("P")(_.namespace, _.title))
    def written(link: Link) =
      WikiTable(WikiTable.Options.Default).text(links, Vector(link)).linesIterator.toVector(3)
    written(Link(Namespace.Main, "Star Wars: Episode IV")) shouldBe "| [[Star Wars: Episode IV]]"
    written(Link(Namespace.Template, "Template:Example")) shouldBe "| [[Template:Example]]"
    written(Link(Namespace.Category, "Category:Example")) shouldBe "| [[:Category:Example]]"
    written(Link(Namespace.File, "Файл:Example.jpg")) shouldBe "| [[:Файл:Example.jpg]]"
    written(Link(Namespace(100), "Lexeme:Example")) shouldBe "| [[Lexeme:Example]]"
    typeCheckErrors("Cell.PageLink(6, \"File:X\", None)") should not be empty
    WikiTable(WikiTable.Options.Default)
      .text(Columns[String](Column.page("P")(identity)), Vector("Star Wars: Episode IV")) should
      include("| [[Star Wars: Episode IV]]")
  }

  it should "write a link's label by the plain rules" in {
    val labelled = Columns[Row](
      Column.cell[Row]("Page", Align.Left)(row =>
        Cell.PageLink(Namespace.Main, row.title, Some(Cell.Text("a|b")))
      )
    )
    WikiTable(WikiTable.Options.Default).text(labelled, Vector(Row(1, "One", 1, ""))) should
      include("| [[One|a&#124;b]]")
  }

  it should "write a caption and the frame for no rows" in {
    WikiTable(WikiTable.Options("wikitable", Some("Top"), Set.empty))
      .text(Columns[Row](Column.text("t")(_.note)), Vector.empty) shouldBe
      "{| class=\"wikitable\"\n|+ Top\n! t\n|}\n"
  }
