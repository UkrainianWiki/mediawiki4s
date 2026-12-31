package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.util.Locale

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree

class TextSelectorSpec extends AnyFlatSpec with Matchers:

  private val Html =
    """<p id="a" class="b c">1</p><P class="C">2</P><span class="b">3</span><b id="b">4</b>"""

  /** The numbers of the elements that `selector` finds. */
  private def found(selector: String): String =
    val selection = Selectors(Vector(TextSelector.read(selector)))
    PlainTree.elements(PlainTree.of(Html)).filter(selection.matches).map(PlainTree.text).mkString

  "A selector" should "find elements by tag, class, id, and tag with class" in {
    found("p") shouldBe "12"
    found("SPAN") shouldBe "3"
    found(".b") shouldBe "13"
    found(".c") shouldBe "1"
    found("#a") shouldBe "1"
    found("#b") shouldBe "4"
    found("p.b") shouldBe "1"
    found("b.b") shouldBe ""
    found("i") shouldBe ""
  }

  it should "know tags in capitals on a computer set to Turkish" in {
    val before = Locale.getDefault
    Locale.setDefault(Locale.of("tr", "TR"))
    try TextSelector.read("DIV") shouldBe TextSelector.OfTag("div")
    finally Locale.setDefault(before)
  }

  it should "read a character behind a stroke as itself" in {
    TextSelector.read("mw\\:editsection") shouldBe TextSelector.OfTag("mw:editsection")
    TextSelector.read(".a\\.b") shouldBe TextSelector.OfClass("a.b")
    TextSelector.read(".шапка-2_а") shouldBe TextSelector.OfClass("шапка-2_а")
  }

  it should "be written as it is read" in {
    for one <- Vector("mw\\:editsection", ".a\\.b", "#c", "p.шапка", ".a\\\\b") do
      TextSelector.read(one).toString shouldBe one
  }

  it should "be refused in any other form, by its name" in {
    val wrong = Vector(
      "",
      " ",
      ".",
      "#",
      "a.",
      "a b",
      "a > b",
      "a, b",
      "a#b",
      ".a.b",
      "a.b.c",
      "a:hover",
      "[title]",
      "a[href]",
      "*",
      " a",
      "a ",
      "a\\",
      ".a#b"
    )
    for one <- wrong do
      withClue(s"[$one]"):
        val error = the[IllegalArgumentException] thrownBy TextRules.Extract.without(one)
        error.getMessage should include(s"\"$one\"")
        an[IllegalArgumentException] should be thrownBy TextRules.Extract.keeping(one)
  }
