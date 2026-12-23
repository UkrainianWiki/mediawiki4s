package ua.org.wikimedia.mediawiki4s.tables.json

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.tables.{Align, Cell}

class JsonColumnsSpec extends AnyFlatSpec with Matchers:

  "JsonColumns.fromFirst" should "take the first row's scalar fields, nested values as compact JSON" in {
    val columns =
      JsonColumns.fromFirst(ujson.read("""{"pageid":1,"title":"A","revisions":[{"revid":10}]}"""))
    columns.headers shouldBe Vector("pageid", "title")
    columns.columns.map(_.cell(ujson.read("""{"pageid":22,"title":{"x":1}}"""))) shouldBe
      Vector(Cell.Text("22"), Cell.Text("{\"x\":1}"))
    columns.columns.map(_.align).distinct shouldBe Vector(Align.Left)
  }

  it should "take every field when none is scalar, and read null as empty" in {
    val columns = JsonColumns.fromFirst(ujson.read("""{"a":[1],"b":{}}"""))
    columns.headers shouldBe Vector("a", "b")
    columns.columns.map(_.cell(ujson.read("""{"a":null}"""))) shouldBe
      Vector(Cell.Empty, Cell.Empty)
  }

  it should "show a row that is not an object in the first column" in {
    JsonColumns.fromFirst(ujson.Str("a")).headers shouldBe Vector(JsonColumns.ValueColumn)
    JsonColumns.fromFirst(ujson.Str("a")).columns.map(_.cell(ujson.Num(2))) shouldBe
      Vector(Cell.Text("2"))
    val objects = JsonColumns.fromFirst(ujson.read("""{"a":1,"b":2}"""))
    objects.columns.map(_.cell(ujson.Num(2))) shouldBe Vector(Cell.Text("2"), Cell.Empty)
  }

  it should "take at most 20 columns, and none of an object without fields" in {
    JsonColumns
      .fromFirst(ujson.Obj.from((1 to 25).map(n => s"c$n" -> ujson.Num(n))))
      .headers
      .size shouldBe JsonColumns.MaxColumns
    JsonColumns.fromFirst(ujson.Obj()).isEmpty shouldBe true
  }
