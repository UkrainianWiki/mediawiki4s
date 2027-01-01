package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ParamValue

class StepTemplateSpec extends AnyFlatSpec with Matchers:

  private def words(texts: String*): Vector[Word] = texts.toVector.map(Word.of)

  private def step(action: String, texts: String*): StepTemplate =
    StepTemplate
      .of(action, words(texts*), Facts.default, Map.empty, unknown = false)
      .fold(error => fail(error.toString), identity)

  private def path(text: String): FieldPath =
    FieldPath.parse(text).getOrElse(fail(s"not a path: $text"))

  private def json(text: String, number: Int): Row = Row.Json(ujson.read(text), number)

  "StepTemplate.of" should "find a multi-value hole and a single-value hole" in {
    val revisions = step("query", "prop=revisions", "revids={revid}")
    revisions.holes.map(hole => (hole.param, hole.multi)) shouldBe Vector(("revids", true))
    revisions.perRow shouldBe false
    step("compare", "fromrev={old_revid}", "torev={revid}").perRow shouldBe true
  }

  it should "find no hole in a plain read" in {
    step("query", "list=allpages").holes shouldBe empty
  }

  it should "send a text parameter's braces as written beside a hole" in {
    val parse = step("parse", "text={{Cite web|title={x}}}", "title={}")
    parse.holes.map(_.param) shouldBe Vector("title")
    parse.request(Vector(Filled(Vector("Example")))).params should contain(
      ("text", ParamValue.Single("{{Cite web|title={x}}}"))
    )
  }

  it should "refuse {} and a field in one step" in {
    StepTemplate
      .of(
        "query",
        words("prop=info", "titles={}", "pageids={pageid}"),
        Facts.default,
        Map.empty,
        false
      )
      .isLeft shouldBe true
  }

  "StepTemplate.request" should "send a value holding | as one value" in {
    val info = step("query", "prop=info", "titles={}")
    val filled = info.fill(Row.Line("A|B", 1)).fold(problem => fail(problem.toString), identity)
    info.request(filled).params should contain(("titles", ParamValue.Multi(Vector("A|B"))))
  }

  it should "send a batch's values once each, beside the literal values of the parameter" in {
    val info = step("query", "prop=info", "titles=Kyiv|File:{name}")
    val units = Vector(
      Filled(Vector("File:A.jpg")),
      Filled(Vector("File:B.jpg")),
      Filled(Vector("File:A.jpg"))
    )
    info.request(units).params should contain(
      ("titles", ParamValue.Multi(Vector("Kyiv", "File:A.jpg", "File:B.jpg")))
    )
  }

  "StepTemplate.fill" should "render a field into its value, and the whole line into {}" in {
    step("query", "prop=info", "titles=File:{name}").fill(json("""{"name":"A.jpg"}""", 1)) shouldBe
      Right(Vector(Filled(Vector("File:A.jpg"))))
    step("query", "prop=info", "titles=User:{}").fill(Row.Line("ExampleUser", 1)) shouldBe
      Right(Vector(Filled(Vector("User:ExampleUser"))))
  }

  it should "give one filled unit per value of an array path and name a missing field" in {
    val info = step("query", "prop=info", "pageids={revisions[].revid}")
    info.fill(json("""{"revisions":[{"revid":1},{"revid":2}]}""", 1)).map(_.size) shouldBe Right(2)
    info.fill(json("""{"title":"A"}""", 7)) shouldBe
      Left(RowProblem.NoField(7, path("revisions[].revid")))
    info.fill(json("""{"revisions":[]}""", 8)) shouldBe Right(Vector.empty)
  }

  it should "repeat a single value beside each value of an array path" in {
    val compare = step("compare", "fromrev={parent}", "torev={revisions[].revid}")
    compare.fill(json("""{"parent":5,"revisions":[{"revid":6},{"revid":7}]}""", 1)) shouldBe
      Right(Vector(Filled(Vector("5", "6")), Filled(Vector("5", "7"))))
  }

  it should "refuse two array paths in one row, and a field that holds no value" in {
    val compare = step("compare", "fromrev={a[].x}", "torev={b[].y}")
    compare.fill(json("""{"a":[{"x":1},{"x":2}],"b":[{"y":3},{"y":4}]}""", 3)) shouldBe
      Left(RowProblem.ManyArrays(3, Vector(path("a[].x"), path("b[].y"))))
    step("query", "prop=info", "pageids={revisions}").fill(json("""{"revisions":[]}""", 4)) shouldBe
      Left(RowProblem.NotAValue(4, path("revisions")))
  }

  it should "say that a line of stdin is no JSON for a field" in {
    step("query", "prop=info", "pageids={pageid}").fill(Row.Line("not json", 2)) shouldBe
      Left(RowProblem.NotJson(2))
  }
