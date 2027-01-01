package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class PlaceholderSpec extends AnyFlatSpec with Matchers:

  private def path(text: String): FieldPath =
    FieldPath.parse(text).getOrElse(fail(s"not a path: $text"))

  "Template.parse" should "keep a placeholder whose closing brace is in a run literal" in {
    Template.parse("{name}}").plain shouldBe true
    Template.parse("{}}").plain shouldBe true
    Template.parse("{name}}").render(Map.empty, "") shouldBe "{name}}"
  }

  it should "read a whole placeholder and a field inside a value" in {
    Template.parse("{}").parts shouldBe Vector(Part.Whole)
    Template.parse("File:{name}").parts shouldBe
      Vector(Part.Literal("File:"), Part.Field(path("name")))
    Template.parse("{ns}:{title}").fields shouldBe Vector(path("ns"), path("title"))
  }

  it should "keep runs of braces, an escaped brace and a brace of no placeholder literal" in {
    Template.parse("{{Cite web|title={{{1}}}}}").plain shouldBe true
    Template.parse("{{Cite web|title={{{1}}}}}").render(Map.empty, "") shouldBe
      "{{Cite web|title={{{1}}}}}"
    Template.parse("""\{revid}""").plain shouldBe true
    Template.parse("""\{revid}""").render(Map.empty, "") shouldBe "{revid}"
    Template.parse("insource:/a{2}/").plain shouldBe true
    Template.parse("{ revid }").plain shouldBe true
    Template.parse("{revid").plain shouldBe true
    Template.parse("a}b").plain shouldBe true
  }

  it should "render a field and the whole line into the value" in {
    val template = Template.parse("File:{name}")
    template.render(Map(path("name") -> "A.jpg"), "") shouldBe "File:A.jpg"
    Template.parse("{}").render(Map.empty, "Kyiv") shouldBe "Kyiv"
    Template.parse("{}").whole shouldBe true
    template.whole shouldBe false
  }

  "FieldPath.parse" should "read segments, arrays and refuse what is no path" in {
    path("merged[].id").segments shouldBe
      Vector(FieldPath.Segment("merged", each = true), FieldPath.Segment("id", each = false))
    path("revisions[].revid").toString shouldBe "revisions[].revid"
    FieldPath.parse("2") shouldBe None
    FieldPath.parse("") shouldBe None
    FieldPath.parse("a..b") shouldBe None
    FieldPath.parse("a.") shouldBe None
    FieldPath.parse("a b") shouldBe None
    FieldPath.parse("old_revid").map(_.toString) shouldBe Some("old_revid")
  }

  "FieldPath.read" should "give each value of an array path and a number's digits" in {
    val row = ujson.read("""{"revisions":[{"revid":12},{"revid":13}],"ns":0,"minor":true}""")
    FieldPath.read(path("revisions[].revid"), row) shouldBe FieldValue.Values(Vector("12", "13"))
    FieldPath.read(path("ns"), row) shouldBe FieldValue.Values(Vector("0"))
    FieldPath.read(path("minor"), row) shouldBe FieldValue.Values(Vector("true"))
    FieldPath.read(path("title"), row) shouldBe FieldValue.Missing
    FieldPath.read(path("revisions"), row) shouldBe FieldValue.NotAValue
    FieldPath.read(path("revisions[].user"), row) shouldBe FieldValue.Missing
  }

  it should "read a string as it is and a large id without a fraction" in {
    val row = ujson.read("""{"title":"Kyiv","revid":1234567890123}""")
    FieldPath.read(path("title"), row) shouldBe FieldValue.Values(Vector("Kyiv"))
    FieldPath.read(path("revid"), row) shouldBe FieldValue.Values(Vector("1234567890123"))
  }
