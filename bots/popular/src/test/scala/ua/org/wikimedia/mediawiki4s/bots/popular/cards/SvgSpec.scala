package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SvgSpec extends AnyFlatSpec with Matchers:

  private val face = Face("Example Sans", Weight.Bold)

  private def parses(document: String) =
    DocumentBuilderFactory.newInstance
      .newDocumentBuilder()
      .parse(ByteArrayInputStream(document.getBytes(UTF_8)))

  "escape" should "replace the characters XML reserves" in {
    Svg.escape("AT&T <\"x\">") shouldBe "AT&amp;T &lt;&quot;x&quot;&gt;"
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

  "image" should "give its address in both the SVG 2 and the XLink attribute" in {
    val image = Svg.image("#logo.1", 0, 0, 10, 10, Array[Byte](1, 2, 3))
    image should (include(" href=\"data:image/png;base64,AQID\"") and
      include("xlink:href=\"data:image/png;base64,AQID\""))
    Svg.document(10, 10, Vector(image)) should
      include("xmlns:xlink=\"http://www.w3.org/1999/xlink\"")
  }

  "text" should "name the family and the weight" in {
    Svg.text("#t", 0, 0, "x", face, 10, "#000", Anchor.End) should
      (include("font-family=\"Example Sans\"") and include("font-weight=\"700\"") and
        include("text-anchor=\"end\""))
    Svg.text("#t", 0, 0, "x", Face("Example Sans", Weight.Italic), 10, "#000", Anchor.Start) should
      include("font-style=\"italic\"")
    Svg.text("#t", 0, 0, "x", Face("Example Sans", Weight.Medium), 10, "#000", Anchor.Start) should
      include("font-weight=\"500\"")
  }

  "numbers" should "use a full stop whatever the default locale" in {
    val before = Locale.getDefault
    Locale.setDefault(Locale.forLanguageTag("uk"))
    try Svg.rect(None, 1.5, 2.25, 3.125, 4, 0, "#fff", 1) should include("x=\"1.5\" y=\"2.25\"")
    finally Locale.setDefault(before)
  }
