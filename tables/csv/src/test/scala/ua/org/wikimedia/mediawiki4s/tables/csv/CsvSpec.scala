package ua.org.wikimedia.mediawiki4s.tables.csv

import java.io.{StringReader, StringWriter}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.tables.{Column, Columns, Field, ReadOptions}

class CsvSpec extends AnyFlatSpec with Matchers:

  private final case class Row(rank: Int, name: String, views: Long)

  private val columns = Columns[Row](
    Column.int("rank")(_.rank),
    Column.text("name")(_.name),
    Column.long("views")(_.views)
  )

  "Csv" should "quote only where needed, CRLF for files" in {
    Csv(Csv.Options.Files).text(columns, Vector(Row(1, "B, \"q\"", 5), Row(2, "#x", -3))) shouldBe
      "rank,name,views\r\n1,\"B, \"\"q\"\"\",5\r\n2,#x,-3\r\n"
  }

  it should "end lines with LF when asked and neutralise text cells only" in {
    Csv(Csv.Options(LineEnd.Lf, true)).text(columns, Vector(Row(1, "=SUM(A1)", -3))) shouldBe
      "rank,name,views\n1,'=SUM(A1),-3\n"
  }

  it should "count a row once its record is in the writer" in {
    val out = StringWriter()
    val sink = Csv(Csv.Options.Files).sink(
      columns,
      out,
      () => out.toString should endWith("1,a,1\r\n")
    )
    sink.emit(Row(1, "a", 1))
    sink.finish()
  }

  it should "read back what it wrote, by header, skipping comments and a BOM" in {
    val name = Field.text("name")
    val views = Field.long("views")
    val text = "\uFEFF# a note\r\n" +
      Csv(Csv.Options.Files).text(columns, Vector(Row(1, "B, \"q\"", 5)))
    Csv.records(StringReader(text), "c.csv", Vector(name, views), ReadOptions(Some('#'), true))(
      _.map(record => (record.line, record(name), record(views))).toVector
    ) shouldBe Right(Vector((3L, Right("B, \"q\""), Right(5L))))
  }

  it should "skip lines of blanks as blank lines, before the header and between rows" in {
    val title = Field.text("title")
    Csv.records(
      StringReader("\uFEFF# c\r\n\r\n  \r\ntitle,leave_out\r\nX\r\n , \r\nY\r\n"),
      "f.csv",
      Vector(title),
      ReadOptions(Some('#'), true)
    )(_.map(record => record(title).map(_ -> record.line)).toVector) shouldBe
      Right(Vector(Right("X" -> 5L), Right("Y" -> 7L)))
  }

  it should "keep a record of quoted blanks while skipping lines of blanks" in {
    val title = Field.text("title")
    Csv.records(
      StringReader("title\n\" \"\n  \nX\n"),
      "c.csv",
      Vector(title),
      ReadOptions(None, true)
    )(
      _.map(_(title)).toVector
    ) shouldBe Right(Vector(Right(" "), Right("X")))
  }

  it should "refuse a header that names a column twice" in {
    val name = Field.text("name")
    Csv
      .records(StringReader("name,name\nA,B\n"), "c.csv", Vector(name), ReadOptions.Default)(
        _.toVector
      )
      .left
      .map(_.text) shouldBe Left("c.csv: the header has two name columns")
  }

  it should "neutralise a header as it does a text cell" in {
    Csv(Csv.Options(LineEnd.Lf, true))
      .text(Columns[Row](Column.text("=cmd")(_.name)), Vector(Row(1, "a", 1))) shouldBe "'=cmd\na\n"
  }

  it should "find a header name with blanks around it" in {
    val name = Field.text("name")
    Csv.records(StringReader(" name ,b\nA,1\n"), "c.csv", Vector(name), ReadOptions.Default)(
      _.map(_(name)).toVector
    ) shouldBe Right(Vector(Right("A")))
  }

  it should "name a missing column" in {
    Csv
      .records(
        StringReader("a,b\r\n1,2\r\n"),
        "c.csv",
        Vector(Field.text("name")),
        ReadOptions.Default
      )(
        _.size
      )
      .left
      .map(_.text) shouldBe Left("c.csv: the header has no name column")
  }

  it should "read a short row's cell as empty and give no records without a header" in {
    val b = Field.optionalText("b")
    Csv.records(StringReader("a,b\n1\n"), "c.csv", Vector(b), ReadOptions.Default)(
      _.map(_(b)).toVector
    ) shouldBe Right(Vector(Right(None)))
    Csv.records(StringReader(""), "c.csv", Vector(b), ReadOptions.Default)(_.size) shouldBe
      Right(0)
  }

  it should "name the line of a file it cannot parse" in {
    val error = Csv
      .records(StringReader("a\n\"open\n"), "c.csv", Vector(Field.text("a")), ReadOptions.Default)(
        _.size
      )
      .left
      .toOption
      .get
    error.file shouldBe "c.csv"
    error.line shouldBe Some(2L)
  }
