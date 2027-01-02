package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Titles
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlCases

/** What MediaWiki makes of index pages is in `html/scans.jsonl`; here is what it is made of. */
class IndexPageSpec extends AnyFlatSpec with Matchers:

  private val site = HtmlCases.scans.wiki.site
  private val titles = Titles.of(site)
  private def fields(text: String) = IndexPage.fields(text, site.syntax).toVector
  private def chapters(text: String) =
    IndexPage.chapters(text, titles).map(one => one.title.text.value -> one.label)

  "The fields of an index page" should "be the named arguments of its templates" in {
    fields("{{Any|Title=[[A]]|b|C= x\n}}{{Other|D=1}}") shouldBe
      Vector("Title" -> "[[A]]", "C" -> " x", "D" -> "1")
  }

  they should "be there once each, with the last value" in {
    fields("{{Any|A=1|B=2|A=3}}") shouldBe Vector("A" -> "3", "B" -> "2")
  }

  they should "be found in a line that only looks like a heading" in {
    fields("<!-- a -->== {{Any|Title=a}} ==\n{{Any|B=1}}") shouldBe Vector(
      "Title" -> "a",
      "B" -> "1"
    )
  }

  they should "be those of a page in JSON" in {
    fields("""{"fields": {"Title": "a", "Year": "1900"}, "pages": []}""") shouldBe
      Vector("Title" -> "a", "Year" -> "1900")
  }

  they should "not be there in a redirect" in {
    fields("#REDIRECT [[Index:Other]]\n{{Any|Title=a}}") shouldBe empty
  }

  "The chapters of a work" should "be the links to the main namespace" in {
    chapters("* [[A]], [[Talk:B]], [[C|c]]\n[[D\n]] [[E|]] [[F]") shouldBe
      Vector("A" -> "A", "C" -> "c", "E" -> "E")
  }

  they should "have the last part of their names for a label" in {
    chapters("[[Book/One/Two]] [[Book/Three|3]]") shouldBe
      Vector("Book/One/Two" -> "Two", "Book/Three" -> "3")
  }

  they should "keep a bar in a label" in {
    chapters("[[A|b|c]]") shouldBe Vector("A" -> "b|c")
  }

  they should "be found at once in a text of brackets alone" in {
    chapters("[[" * 1_000_000) shouldBe empty
    chapters("[[a|" * 1_000_000) shouldBe empty
  }

  "The fields of a wiki" should "have what an index page does not say" in {
    val all =
      IndexFields.ofJson("""{"Title": {"header": true, "default": "none"}}""", "above", "below")
    all.ofHeader(IndexPage.fields("{{Any|title=mine}}", site.syntax)) shouldBe
      Vector("title" -> "mine", "header" -> "above", "footer" -> "below")
    all.ofHeader(IndexPage.fields("{{Any|title= }}", site.syntax)).toMap.get("title") shouldBe
      Some("none")
  }

  they should "be those of the messages on a wiki without a page for them" in {
    val all =
      IndexFields.ofMessages("Author\nTitle|The title\nYear", "Title Width", "", "<references/>")
    all.ofHeader(IndexPage.fields("{{Any|Title=a|Year=1}}", site.syntax)) shouldBe
      Vector("title" -> "a", "width" -> "", "header" -> "", "footer" -> "<references/>")
  }
