package ua.org.wikimedia.mediawiki4s.wikitext

import scala.collection.immutable.SeqMap

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The cases of legacy scalawiki, and those that a call inside another one and a name add. */
class TemplateParserSpec extends AnyFlatSpec with Matchers:

  private def one(wikitext: String): Option[(String, Map[String, String])] =
    TemplateParser.parseOne(wikitext).map(call => (call.templateName, call.params))

  "TemplateParser" should "parse empty" in {
    one("{{TemplateName}}") shouldBe Some(("TemplateName", Map.empty))
  }

  it should "parse empty trimmed" in {
    one("{{ TemplateName }}") shouldBe Some(("TemplateName", Map.empty))
  }

  it should "parse positional parameter" in {
    one("{{TemplateName|param1}}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse positional parameter article link" in {
    one("{{TemplateName | [[ article | link ]] }}") shouldBe Some(
      ("TemplateName", Map("1" -> "[[ article | link ]]"))
    )
  }

  it should "parse positional parameter article two article links" in {
    one("{{TemplateName | [[ article1 | link1 ]], [[ article2 | link2 ]] }}") shouldBe Some(
      ("TemplateName", Map("1" -> "[[ article1 | link1 ]], [[ article2 | link2 ]]"))
    )
  }

  it should "parse positional parameter template" in {
    one("{{TemplateName | {{child}} }}") shouldBe Some(("TemplateName", Map("1" -> "{{child}}")))
  }

  it should "parse positional parameter template with param" in {
    one("{{TemplateName | {{child|param}} }}") shouldBe Some(
      ("TemplateName", Map("1" -> "{{child|param}}"))
    )
  }

  it should "parse positional parameter newline" in {
    one("{{TemplateName\n|param1\n}}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse two positional parameters" in {
    one("{{TemplateName|param1|param2}}") shouldBe Some(
      ("TemplateName", Map("1" -> "param1", "2" -> "param2"))
    )
  }

  it should "parse two positional parameters newline" in {
    one("{{TemplateName\n|param1\n|param2\n}}") shouldBe Some(
      ("TemplateName", Map("1" -> "param1", "2" -> "param2"))
    )
  }

  it should "parse positional parameter trimmed" in {
    one("{{ TemplateName | param1 }}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse positional parameter trimmed newlines" in {
    one("{{ TemplateName\n| param1\n}}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse named positional parameter" in {
    one("{{TemplateName|1=param1}}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse named positional parameter newline" in {
    one("{{TemplateName\n|1=param1\n}}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse named positional parameter trimmed" in {
    one("{{ TemplateName | 1 = param1 }}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse named positional parameter trimmed newline" in {
    one("{{ TemplateName\n| 1 = param1\n}}") shouldBe Some(("TemplateName", Map("1" -> "param1")))
  }

  it should "parse two named positional parameters" in {
    one("{{TemplateName|1=param1|2=param2}}") shouldBe Some(
      ("TemplateName", Map("1" -> "param1", "2" -> "param2"))
    )
  }

  it should "parse two named positional parameters newline" in {
    one("{{TemplateName\n|1=param1\n|2=param2\n}}") shouldBe Some(
      ("TemplateName", Map("1" -> "param1", "2" -> "param2"))
    )
  }

  it should "parse named parameter" in {
    one("{{TemplateName|name=value}}") shouldBe Some(("TemplateName", Map("name" -> "value")))
  }

  it should "parse named parameter newline" in {
    one("{{TemplateName\n|name=value\n}}") shouldBe Some(("TemplateName", Map("name" -> "value")))
  }

  it should "parse named parameter trimmed" in {
    one("{{ TemplateName | name = value }}") shouldBe Some(("TemplateName", Map("name" -> "value")))
  }

  it should "parse named parameter trimmed newline" in {
    one("{{ TemplateName\n| name = value\n}}") shouldBe Some(
      ("TemplateName", Map("name" -> "value"))
    )
  }

  it should "count only the parameters without a name when it numbers them" in {
    one("{{TemplateName|name=value|first|second}}").map((_, params) => params) shouldBe
      Some(Map("name" -> "value", "1" -> "first", "2" -> "second"))
  }

  it should "keep the parameters' order, and the last value of one given twice" in {
    val call = TemplateParser.parseOne("{{T|b=1|a=2|d=3|c=4|e=5|b=6}}")
    call.map(_.params) shouldBe Some(
      SeqMap("b" -> "6", "a" -> "2", "d" -> "3", "c" -> "4", "e" -> "5")
    )
    call.map(_.params.keys.toVector) shouldBe Some(Vector("b", "a", "d", "c", "e"))
    call.flatMap(_.getParamOpt("a")) shouldBe Some("2")
    call.flatMap(_.getParamOpt("x")) shouldBe None
  }

  it should "find a template by any way to write its name" in {
    Seq(
      "{{example name|x}}",
      "{{Example_name|x}}",
      "{{ Example  name\n|x}}",
      "{{Template:example name|x}}",
      "{{ template : Example_name <!-- why --> |x}}"
    ).foreach { text =>
      withClue(text)(
        TemplateParser.parse(text, "Example name").map(_.params) shouldBe Vector(Map("1" -> "x"))
      )
      withClue(text)(TemplateParser.parse(text, "example_name") should have size 1)
    }
    TemplateParser.parse("{{Example names|x}} {{Example Name|x}}", "Example name") shouldBe empty
  }

  it should "find the templates inside a template's parameters, at any depth and once" in {
    val text = "{{Box|{{Row|1|sub={{Row|2}}}}}} {{Other|a=[[Link|{{Row|3}}]]}} {{Row|4}}"
    TemplateParser.parse(text, "Row").flatMap(_.getParamOpt("1")) shouldBe Vector(
      "1",
      "2",
      "3",
      "4"
    )
    TemplateParser.parseOne(text, "row").flatMap(_.getParamOpt("sub")) shouldBe Some("{{Row|2}}")
    TemplateParser.parseOne(text, "Absent") shouldBe None
  }

  it should "tell which of some names a page calls, each as it was given" in {
    val page = TemplateParser.parsePage("{{first_name}} {{Box|{{Second}}}}")
    TemplateParser.collectTemplateNames(page, Set("First name", "second", "Third")) shouldBe
      Set("First name", "second")
  }

  it should "find no template where the wiki shows none" in {
    Seq("", "plain", "<!-- {{T}} -->", "<nowiki>{{T}}</nowiki>", "{{T|a=1", "{T}").foreach { text =>
      withClue(text)(TemplateParser.parseOne(text) shouldBe None)
    }
  }

  it should "drop the comments of names and values, and none inside nowiki" in {
    one("{{T<!-- c -->|<!-- c -->a<!-- d -->=1 <!-- e -->|x<nowiki><!-- y --></nowiki>}}") shouldBe
      Some(("T", Map("a" -> "1", "1" -> "x<nowiki><!-- y --></nowiki>")))
  }

  it should "find the templates in a reference and in a parameter's name" in {
    TemplateParser
      .parse("x<ref name=\"a\">{{cite web|url=u}}</ref><ref name=\"a\" />", "cite web")
      .flatMap(_.getParamOpt("url")) shouldBe Vector("u")
    TemplateParser.parse("{{Box|a=<Ref>{{Cite web|url=u}}</Ref>}}", "cite web") should have size 1
    TemplateParser.parse("{{A|{{T}}=1}}", "T") should have size 1
  }

  it should "read a parser function as a call with its first argument in the name" in {
    TemplateParser.parseOne("{{#if:x|{{T}}}}").map(_.templateName) shouldBe Some("#if:x")
    TemplateParser.parse("{{#if:x|{{T}}}}", "T") should have size 1
  }
