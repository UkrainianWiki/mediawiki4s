package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.w3c.dom.Element

class SvgSpec extends AnyFlatSpec with Matchers:

  private val face = Face("Example Sans", Weight.Bold)

  private def parses(document: String) =
    DocumentBuilderFactory.newInstance
      .newDocumentBuilder()
      .parse(ByteArrayInputStream(document.getBytes(UTF_8)))

  "fragment" should "escape what XML reserves, in a text and in an attribute" in {
    Svg.fragment(Svg.text("A&B", 0, 0, "AT&T <\"x\">", face, 10, "#000", Anchor.Start)) should
      (include("id=\"A&amp;B\"") and include(">AT&amp;T &lt;\"x\"&gt;</text>"))
  }

  "document" should "parse with every element" in {
    val body = Vector(
      Svg.rect(Some("#bar.1"), 1, 2, 3, 4, 2, "#fff", 1),
      Svg.rect(None, 0, 0, 10, 10, 0, "#004aad", 1),
      Svg.text("#name.1", 5, 6, "AT&T <x>", face, 24, "#000", Anchor.Start),
      Svg.image("#logo.1", 0, 0, 10, 10, Array[Byte](1, 2, 3)),
      Svg.line(0, 0, 10, 10, "#fff", 0.06)
    )
    val parsed = parses(Svg.document(1080, 1080, body))
    parsed.getDocumentElement.getAttribute("width") shouldBe "1080"
    parsed.getElementsByTagName("text").item(0).getTextContent shouldBe "AT&T <x>"
  }

  "outlined" should "keep the drawn text as the path's label" in {
    val parsed = parses(
      Svg.document(10, 10, Vector(Svg.outlined("#name.1", "M0 0Z", "AT&T \"x\"", "#000", 1)))
    )
    val path = parsed.getElementsByTagName("path").item(0).asInstanceOf[Element]
    path.getAttribute("aria-label") shouldBe "AT&T \"x\""
    path.getAttribute("d") shouldBe "M0 0Z"
  }

  "image" should "give its address in both the SVG 2 and the XLink attribute" in {
    val image = Svg.fragment(Svg.image("#logo.1", 0, 0, 10, 10, Array[Byte](1, 2, 3)))
    image should (include(" href=\"data:image/png;base64,AQID\"") and
      include("xlink:href=\"data:image/png;base64,AQID\""))
    Svg.document(10, 10, Vector(Svg.image("#logo.1", 0, 0, 10, 10, Array[Byte](1, 2, 3)))) should
      include("xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
  }

  it should "drop the characters XML forbids, so the file stays well-formed" in {
    val name = "a\u0001b\ud800c\ufffed"
    val parsed = parses(
      Svg.document(10, 10, Vector(Svg.text("#t", 0, 0, name, face, 10, "#000", Anchor.Start)))
    )
    parsed.getElementsByTagName("text").item(0).getTextContent shouldBe "abcd"
  }

  "text" should "name the family and the weight" in {
    Svg.fragment(Svg.text("#t", 0, 0, "x", face, 10, "#000", Anchor.End)) should
      (include("font-family=\"Example Sans\"") and include("font-weight=\"700\"") and
        include("text-anchor=\"end\""))
    Svg.fragment(
      Svg.text("#t", 0, 0, "x", Face("Example Sans", Weight.Italic), 10, "#000", Anchor.Start)
    ) should
      include("font-style=\"italic\"")
    Svg.fragment(
      Svg.text("#t", 0, 0, "x", Face("Example Sans", Weight.Medium), 10, "#000", Anchor.Start)
    ) should
      include("font-weight=\"500\"")
  }

  it should "write a medium italic as weight 500 in italic" in {
    Svg.fragment(
      Svg.text("#t", 0, 0, "x", Face("Example Sans", Weight.MediumItalic), 10, "#000", Anchor.Start)
    ) should (include("font-weight=\"500\"") and include("font-style=\"italic\""))
  }

  "numbers" should "use a full stop whatever the default locale" in {
    val before = Locale.getDefault
    Locale.setDefault(Locale.forLanguageTag("uk"))
    try
      Svg.fragment(Svg.rect(None, 1.5, 2.25, 3.125, 4, 0, "#fff", 1)) should include(
        "x=\"1.5\" y=\"2.25\""
      )
    finally Locale.setDefault(before)
  }
