package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** The tags of HTML that a page's source has. */
class TagReaderSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def page(text: String): Document = Wikitext.parse(text, syntax)

  /** The source of each tag, behind one that has an end the number of that among them. */
  private def found(text: String): Vector[String] = found(page(text))

  private def found(read: Document): Vector[String] =
    read.tags.map: tag =>
      tag.isEnd shouldBe read.text(tag.span).startsWith("</")
      read.text(tag.span) + tag.end.fold("")(end => s" ${read.tags.indexWhere(_ eq end)}")

  private def attributes(text: String): Map[String, String] = page(text).tags.head.attributes

  "A tag" should "have its name and those of its attributes in small letters" in {
    val tags = page("a <SPAN CLASS=x>b</Span>").tags
    tags.map(_.name) shouldBe Vector("span", "span")
    tags.map(_.attributes) shouldBe Vector(Map("class" -> "x"), Map.empty)
    found("a <SPAN CLASS=x>b</Span>") shouldBe Vector("<SPAN CLASS=x> 1", "</Span>")
  }

  it should "have the values that MediaWiki reads" in {
    attributes("<span class=\"a\" class=\"b\">") shouldBe Map("class" -> "b")
    attributes("<span title=\"a &amp; b&#33;\">") shouldBe Map("title" -> "a & b!")
    attributes("<span title=' a  b\n c'>") shouldBe Map("title" -> "a b c")
    attributes("<span title=\"a>b\">") shouldBe Map("title" -> "a")
    attributes("<td hidden>") shouldBe Map("hidden" -> "")
    attributes("<span id=a\"b>") shouldBe Map("id" -> "a\"b")
    attributes("<span id=\"a\"title=b>") shouldBe Map("id" -> "a", "title" -> "b")
    attributes("<span title=a/>") shouldBe Map("title" -> "a")
    attributes("<span onclick=\"a\" style=\"b:url(c)\">") shouldBe
      Map("onclick" -> "a", "style" -> "b:url(c)")
    attributes("<span title=\"[[a|b]]\">") shouldBe Map("title" -> "[[a|b]]")
  }

  it should "have calls in its values as they are written, and none as a name" in {
    attributes("<span {{a}} id=b>") shouldBe Map("id" -> "b")
    attributes("<span {{a}}=c id{{a}}=d id=b>") shouldBe Map("id" -> "b")
    attributes("<span style=\"{{a|b=\"c\"}};&amp; {{{d}}}\">") shouldBe
      Map("style" -> "{{a|b=\"c\"}};& {{{d}}}")
    attributes("<span title=\"<pre>a</pre>\ufffc\">") shouldBe Map("title" -> "<pre>a</pre>\ufffc")
  }

  it should "have what stands in <nowiki> as if it stood in the tag" in {
    attributes("<span title=\"<nowiki>[[a]]  &amp; <b></nowiki>{{c}}\ufffc\">") shouldBe
      Map("title" -> "[[a]] & <b>{{c}}\ufffc")
    attributes("<span title=\"<nowiki>a\" id=\"b</nowiki>\">") shouldBe Map(
      "title" -> "a",
      "id" -> "b"
    )
    attributes("<span <NOWIKI>title</NOWIKI>=a<nowiki/>b>") shouldBe Map("title" -> "ab")
    attributes("<span title=a<nowiki>></nowiki>b id=c<nowiki><b></nowiki>>") shouldBe
      Map("title" -> "a>b", "id" -> "c<b>")
  }

  it should "have the | of {{!}} in its values" in {
    attributes("<span title=\"a{{!}}b\">") shouldBe Map("title" -> "a|b")
  }

  it should "be one that MediaWiki allows" in {
    found("<foo>a</foo><menu><script><a href=\"b\">< b></ b><b <ref>c</ref>") shouldBe empty
    found("<nowiki><b></nowiki><pre><i></pre><!--<u>-->") shouldBe empty
    found("<meta itemprop=\"a\" content=\"b\"><link itemprop=\"c\" href=\"d\">") shouldBe empty
  }

  it should "have the comments and ends of lines in it" in {
    found("<sp<!--a-->an<!--b-->>c</span\n>") shouldBe
      Vector("<sp<!--a-->an<!--b-->> 1", "</span\n>")
    attributes("<span\ntitle=\"<!--a-->b\"\n>") shouldBe Map("title" -> "b")
  }

  it should "have any blank behind its name" in {
    found("<div\r\nid=a>b</div\f><br\r/>") shouldBe
      Vector("<div\r\nid=a> 1", "</div\f>", "<br\r/>")
    attributes("<div\r\nid=a>") shouldBe Map("id" -> "a")
  }

  it should "be found at any depth, in the order of the text" in {
    found("<b>{{a|<i>c</i>}}</b> <ref><u>d</u></ref>\n== <s>e</s> ==\n[[a|<q>f</q>]]") shouldBe
      Vector("<b> 3", "<i> 2", "</i>", "</b>", "<u> 5", "</u>") ++
      Vector("<s> 7", "</s>", "<q> 9", "</q>")
    found("{{#if:<b>|a=<i>}}{{{a|<u>|<s>}}}") shouldBe Vector("<b>", "<i>", "<u>")
  }

  it should "be cut by the name of an argument" in {
    found("{{a|<span title=\"b\">c</span>}}") shouldBe Vector("</span>")
    found("{{a|1=<span title=\"b\">c</span>}}") shouldBe Vector("<span title=\"b\"> 1", "</span>")
  }

  it should "be found in a template's own text" in {
    found(Wikitext.parseTranscluded("<b><noinclude><i></noinclude></b>", syntax)) shouldBe
      Vector("<b> 1", "</b>")
  }

  "The end of a tag" should "be the next one of its name that no later tag takes" in {
    found("<div><div>a</div>b</div>") shouldBe Vector("<div> 3", "<div> 2", "</div>", "</div>")
    found("<div><div>a</div>b") shouldBe Vector("<div>", "<div> 2", "</div>")
    found("<b>a<i>b</b>c</i>") shouldBe Vector("<b> 2", "<i> 3", "</b>", "</i>")
    found("</b>a<b>") shouldBe Vector("</b>", "<b>")
    found("<h2>a</h3>") shouldBe Vector("<h2>", "</h3>")
  }

  it should "be none for an element that is empty" in {
    found("<br>a</br><hr/><wbr><li/>b</li>") shouldBe
      Vector("<br>", "</br>", "<hr/>", "<wbr>", "<li/>", "</li>")
    found("<div/>a</div>") shouldBe Vector("<div/> 1", "</div>")
  }

  it should "not be behind the end of what is around a tag that needs none" in {
    found("<ul><li>a<ul><li>b</ul></li></ul>") shouldBe
      Vector("<ul> 6", "<li> 5", "<ul> 4", "<li>", "</ul>", "</li>", "</ul>")
    found("<table><tr><td>a<td>b</td></table></tr>") shouldBe
      Vector("<table> 5", "<tr>", "<td>", "<td> 4", "</td>", "</table>", "</tr>")
  }

  it should "stand in the same cell" in {
    found("{|\n| <div>a\n| b</div>\n|}") shouldBe Vector("<div>", "</div>")
    found("<div>\n{|\n| a</div>\n|}\n</div>") shouldBe Vector("<div> 2", "</div>", "</div>")
    found("{|\n| <b>a</b> || <i title=\"||\">b</i>\n|}") shouldBe
      Vector("<b> 1", "</b>", "<i title=\"||\"> 3", "</i>")
    found("<table><tr><td><b>a<td></b></table>") shouldBe
      Vector("<table> 6", "<tr>", "<td>", "<b>", "<td>", "</b>", "</table>")
  }

  it should "be found across the brackets of a link, and not of a call" in {
    found("<b>[[a|b</b>c]]") shouldBe Vector("<b> 1", "</b>")
    found("{{a|<div>}}b</div>") shouldBe Vector("<div>", "</div>")
  }
