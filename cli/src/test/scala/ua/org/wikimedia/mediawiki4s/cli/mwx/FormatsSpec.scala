package ua.org.wikimedia.mediawiki4s.cli.mwx

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FormatsSpec extends AnyFlatSpec with Matchers:

  /** Stdout recorded; stdin empty. */
  private final class Recorded(val terminal: Boolean, val width: Int) extends Io:
    val lines: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
    def out(line: String): Unit = lines += line
    val errors: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
    def err(line: String): Unit = errors += line
    def stdin: Iterator[String] = Iterator.empty

  private def written(output: Output, rows: Vector[String], width: Int = 100): Vector[String] =
    val io = Recorded(terminal = false, width)
    Formats.write(output, rows.iterator.map(ujson.read(_)), io) shouldBe rows.size
    io.errors shouldBe empty
    io.lines.toVector

  private val pages = Vector(
    """{"pageid":1,"ns":0,"title":"A","revisions":[{"revid":10}]}""",
    """{"pageid":2,"ns":0,"title":"B, \"quoted\"","missing":true}"""
  )

  "Formats" should "print nothing but [] for no rows, in every format" in {
    Output.values.foreach { output =>
      written(output, Vector.empty) shouldBe (if output == Output.Json then Vector("[]")
                                              else Vector.empty)
    }
  }

  it should "write JSON lines one compact row to a line" in {
    written(Output.Jsonl, pages) shouldBe pages.map(row => ujson.write(ujson.read(row)))
  }

  it should "write JSON as one array, a row to a line" in {
    val lines = written(Output.Json, pages)
    lines shouldBe Vector(
      "[",
      ujson.write(ujson.read(pages.head)) + ",",
      ujson.write(ujson.read(pages(1))),
      "]"
    )
    ujson.read(lines.mkString("\n")) shouldBe ujson.Arr.from(pages.map(ujson.read(_)))
  }

  it should "make a table of the first row's scalar fields, nested values as compact JSON" in {
    written(
      Output.Table,
      Vector(
        """{"pageid":1,"title":"A","revisions":[{"revid":10}]}""",
        """{"pageid":22,"title":{"x":1}}"""
      )
    ) shouldBe Vector(
      "pageid  title",
      "------  -------",
      "1       A",
      "22      {\"x\":1}"
    )
  }

  it should "cut a table's cells to the width, the header aligned with the rows" in {
    val lines = written(
      Output.Table,
      Vector(
        """{"pageid":1,"ns":0,"title":"A long title that does not fit in forty columns at all"}""",
        """{"pageid":123,"ns":14,"title":"Short"}"""
      ),
      width = 40
    )
    lines shouldBe Vector(
      "pageid  ns  title",
      "------  --  ----------------------------",
      "1       0   A long title that does not …",
      "123     14  Short"
    )
    lines.foreach(line => line.length should be <= 40)
  }

  it should "put a line break of a cell on one line" in {
    written(Output.Table, Vector("""{"text":"a\nb"}""")) shouldBe Vector("text", "----", "a b")
  }

  it should "take at most 20 columns" in {
    val wide = (1 to 25).map(n => s""""c$n":$n""").mkString("{", ",", "}")
    written(Output.Csv, Vector(wide)).head shouldBe (1 to 20).map(n => s"c$n").mkString(",")
  }

  it should "write CSV with the table's columns, quoting a comma and a quote" in {
    written(Output.Csv, pages) shouldBe Vector(
      "pageid,ns,title",
      "1,0,A",
      "2,0,\"B, \"\"quoted\"\"\""
    )
  }

  it should "show a row that is not an object in one column" in {
    written(Output.Csv, Vector("\"a\"", "2")) shouldBe Vector("value", "a", "2")
  }

  it should "choose a table in a terminal, else JSON lines, unless -o says" in {
    Formats.chosen(None, Recorded(terminal = true, 80)) shouldBe Output.Table
    Formats.chosen(None, Recorded(terminal = false, 80)) shouldBe Output.Jsonl
    Formats.chosen(Some(Output.Csv), Recorded(terminal = true, 80)) shouldBe Output.Csv
  }

  "Formats.fitted" should "keep narrow columns and share the rest" in {
    Formats.fitted(Vector(6, 2, 55), 36) shouldBe Vector(6, 2, 28)
    Formats.fitted(Vector(3, 4), 10) shouldBe Vector(3, 4)
    Formats.fitted(Vector(30, 30), 20) shouldBe Vector(10, 10)
    Formats.fitted(Vector(5, 5, 5), 1) shouldBe Vector(1, 1, 1)
  }

  "Formats.cut" should "mark a cut with an ellipsis and keep a code point whole" in {
    Formats.cut("abcdef", 4) shouldBe "abc…"
    Formats.cut("abc", 3) shouldBe "abc"
    Formats.cut("a\uD83D\uDE00bc", 3) shouldBe "a\uD83D\uDE00…"
  }

  "A table or CSV" should "print nothing when the first row has no field, and say so once" in {
    Vector(Output.Table, Output.Csv).foreach { output =>
      val io = Recorded(terminal = false, 80)
      val rows = Vector(ujson.Obj(), ujson.Obj("a" -> 1))
      Formats.write(output, rows.iterator, io) shouldBe 2
      io.lines shouldBe empty
      io.errors.toVector shouldBe Vector(Formats.NoColumns)
    }
  }
