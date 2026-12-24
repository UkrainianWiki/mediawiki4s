package ua.org.wikimedia.mediawiki4s.tables.json

import java.io.StringWriter

import scala.collection.mutable

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell, Column, Columns}

class JsonSpec extends AnyFlatSpec with Matchers:

  private final case class Row(title: String, views: Long, share: Option[BigDecimal])

  private val columns = Columns[Row](
    Column.text("title")(_.title),
    Column.long("views")(_.views),
    Column.optionalDecimal("share")(_.share)
  )

  "JsonLines" should "write typed rows with numbers exact and empties as null" in {
    JsonLines.text(
      columns,
      Vector(Row("A \"q\"", Long.MaxValue, Some(BigDecimal("0.125"))), Row("B", 1, None))
    ) shouldBe
      "{\"title\":\"A \\\"q\\\"\",\"views\":9223372036854775807,\"share\":0.125}\n" +
      "{\"title\":\"B\",\"views\":1,\"share\":null}\n"
  }

  it should "write a link as its label, a number staying a number" in {
    JsonLines.text(
      Columns[Row](
        Column.cell[Row]("gallery", Align.Right)(row =>
          Cell.PageLink(Namespace.Main, PageTitle(row.title), Some(Cell.Whole(row.views)))
        )
      ),
      Vector(Row("G", 12, None))
    ) shouldBe "{\"gallery\":12}\n"
  }

  "JsonArray" should "write one array a row to a line, [] for none" in {
    JsonArray.text(columns, Vector(Row("A", 1, None), Row("B", 2, None))) shouldBe
      "[\n{\"title\":\"A\",\"views\":1,\"share\":null},\n{\"title\":\"B\",\"views\":2,\"share\":null}\n]\n"
    JsonArray.text(columns, Vector.empty) shouldBe "[]\n"
  }

  "values" should "write JSON values unchanged and count each as it is written" in {
    val out = StringWriter()
    val counted = mutable.ArrayBuffer.empty[String]
    val sink = JsonArray.values(out, () => counted += out.toString)
    sink.emit(ujson.read("""{"a":[1]}"""))
    counted shouldBe empty
    sink.emit(ujson.Str("x"))
    counted.size shouldBe 1
    sink.finish()
    counted.size shouldBe 2
    out.toString shouldBe "[\n{\"a\":[1]},\n\"x\"\n]\n"
    val lines = StringWriter()
    val lineSink = JsonLines.values(lines, () => ())
    lineSink.emit(ujson.read("""{"a": 1}"""))
    lineSink.finish()
    lines.toString shouldBe "{\"a\":1}\n"
  }
