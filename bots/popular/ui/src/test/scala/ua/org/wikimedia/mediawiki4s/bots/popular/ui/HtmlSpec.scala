package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class HtmlSpec extends AnyFlatSpec with Matchers:

  private val title = """A & B <i>"q" 'r'</i>"""

  "html" should "escape every interpolated text" in {
    html"<p>$title</p>".text shouldBe
      "<p>A &amp; B &lt;i&gt;&quot;q&quot; &#39;r&#39;&lt;/i&gt;</p>"
  }

  it should "put an Html part in as it is" in {
    val part = html"<b>$title</b>"
    html"<p>$part</p>".text shouldBe s"<p>${part.text}</p>"
  }

  it should "join several parts of markup" in {
    val items = Vector("<a>", "b").map(item => html"<li>$item</li>")
    html"<ul>$items</ul>".text shouldBe "<ul><li>&lt;a&gt;</li><li>b</li></ul>"
    html"<ul>${Vector.empty[Html]}</ul>".text shouldBe "<ul></ul>"
    Html.join(items).text shouldBe "<li>&lt;a&gt;</li><li>b</li>"
  }

  it should "write an Int and a Long as digits" in {
    html"<p>${1234567} ${-9000000000L}</p>".text shouldBe "<p>1234567 -9000000000</p>"
  }

  it should "keep text beyond ASCII as it is, a supplementary character whole" in {
    val text = "Київ — 東京 \uD83D\uDE00 \uD835\uDC00 <é>"
    html"<p>$text</p>".text shouldBe
      "<p>Київ — 東京 \uD83D\uDE00 \uD835\uDC00 &lt;é&gt;</p>"
    html"<p>$text</p>".text.codePoints.toArray should contain(0x1f600)
    html"<p>Київ \uD83D\uDE00</p>".text shouldBe "<p>Київ \uD83D\uDE00</p>"
  }

  it should "keep a TAB and a newline of a text" in {
    html"<pre>${"a\tb\nc"}</pre>".text shouldBe "<pre>a\tb\nc</pre>"
  }

  it should "read the escapes of its own text as s does" in {
    html"a\tb\n".text shouldBe "a\tb\n"
  }

  it should "be read back as the text it was given" in {
    val page =
      html"""<!DOCTYPE html><html><body><p id="t" title="$title">$title</p></body></html>"""
    val paragraph = Markup.parse(page.text).byId("t")
    paragraph.map(_.getTextContent) shouldBe Some(title)
    paragraph.map(_.getAttribute("title")) shouldBe Some(title)
    Markup.parse(html"""<input id="f" value="$title"/><br/>""".text).byId("f") should not be empty
  }

  "Html" should "be equal by its text" in {
    val one = html"<p>${"a"}</p>"
    val other = html"<p>a</p>"
    one shouldBe other
    one.hashCode shouldBe other.hashCode
    one should not be html"<p>b</p>"
  }
