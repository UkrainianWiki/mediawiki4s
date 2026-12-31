package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Soon
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.PlainTree

/** HTML that wants the text to take for ever, all the memory or all the stack. */
class HostileTextSpec extends AnyFlatSpec with Matchers:

  /** What the text may take of the processor's time beside the reading of the HTML. Each takes less
    * than one second but the page of codes, which has 400,000 of them.
    */
  private val Most = 3.seconds

  /** The most characters of text for one of HTML. */
  private val MostGrowth = 8

  private val Many = 100_000

  private val pages = Vector(
    "nested spans" -> ("<span>" * Many + "a" + "</span>" * Many),
    "nested spans with text" -> ("<span>a" * Many + "</span>b" * Many),
    "nested <div>" -> ("<div>a\n" * Many + "</div>" * Many),
    "tables in tables" -> ("<table><tr><td>a" * 1_000 + "</td></tr></table>" * 1_000),
    "one line" -> ("слово " * 350_000),
    "one word" -> ("a" * 2_000_000),
    "blanks" -> ("a" + " " * 2_000_000 + "b"),
    "breaks" -> ("<p>a" + "\n" * 2_000_000 + "b</p>"),
    "codes" -> ("&#160;&lt;" * 200_000),
    "nested lists" -> ("<ul><li>a" * Many + "</li></ul>" * Many),
    "nested definitions" -> ("<dl><dd>a" * Many + "</dd></dl>" * Many),
    "a long list" -> ("<ol start=\"999999999\">" + "<li>a</li>" * Many + "</ol>"),
    "lists of one" -> ("<ol reversed=\"\"><li>a</li></ol>" * Many),
    "headings" -> ("<h2>a</h2>" * Many),
    "headings with levels" -> Vector
      .tabulate(Many)(n => s"<h${n % 6 + 1}>a</h${n % 6 + 1}>")
      .mkString,
    "headings in spans" -> ("<h2><span>a" * 1_000),
    "breaks of lines" -> ("a<br />" + "<br />" * Many + "b"),
    "classes" -> (s"<p class=\"${"a " * 1_000_000}\">b</p>"),
    "elements with classes" -> ("<b class=\"a b c d e f\">a</b>" * Many),
    "empty cells" -> ("<table><tr>" + "<td></td>" * Many + "<td>a</td></tr></table>"),
    "wide cells" -> ("<table>" + "<tr><td colspan=\"1000\">a</td><td>b</td></tr>" * 20_000),
    "high and wide cells" -> ("<table><tr><td colspan=\"1000\" rowspan=\"65534\">a</td></tr>" +
      "<tr><td>b</td></tr>" * Many),
    "high cells" -> ("<table>" + "<tr><td rowspan=\"65534\">a</td></tr>" * 20_000),
    "powers" -> ("<sup>1" * Many),
    "powers beside each other" -> ("<sup>1</sup>" * Many),
    "readings" -> ("<ruby><rt>a" * 10_000),
    "styles" -> ("<i style=\"display: " + " " * 1_000_000 + "none\">a</i>"),
    "preformatted" -> ("<pre>" + "a\n\n\n   " * Many + "</pre>")
  )

  private val rules = Vector(
    "Extract" -> TextRules.Extract,
    "Extract with all" -> TextRules.Extract.keeping("table", "div").withCaptions,
    "Reading" -> TextRules.Reading,
    "Reading with all" -> TextRules.Reading.withTables.withCaptions
  )

  for (name, html) <- pages do
    s"A page of $name" should "have its text soon, and no more than it has" in {
      val tree = Soon.within(20.seconds)(PlainTree.of(html))
      for (of, one) <- rules do
        withClue(s"$of: "):
          val text = Soon.within(Most)(TextWriter.written(tree, one))
          text.text.length should be <= (html.length * MostGrowth + TableGrid.MostCovered)
    }
