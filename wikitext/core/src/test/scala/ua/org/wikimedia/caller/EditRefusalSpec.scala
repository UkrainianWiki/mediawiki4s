package ua.org.wikimedia.caller

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.EditRefusal.*
import ua.org.wikimedia.mediawiki4s.wikitext.{
  Document,
  Edit,
  EditRefusal,
  EditRefusedException,
  Swallowed,
  TemplateCall,
  WikiSyntax,
  Wikitext
}

/** What a program can do about a change that is refused, by the reason alone. */
class EditRefusalSpec extends AnyFlatSpec with Matchers:

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  private def reason(change: => Any): EditRefusal =
    intercept[EditRefusedException](change).reason

  private def ofFirst(source: String)(change: TemplateCall => Edit): EditRefusal =
    withClue(s"${source.takeRight(99)}: ")(reason(change(parse(source).templates.head)))

  /** As many brackets as MediaWiki opens, where the page is transcluded. */
  private val full = s"<includeonly>${"{{b}}" * 5001}</includeonly>"

  "a refused change" should "tell that the name or the value does not fit" in {
    val values = Vector("b|c", "b}}", "[[b", "<ref>", "<!--b-->", " b ", "<noinclude>")
    values.foreach(value => ofFirst("{{t|a=1}}")(_.set("a", value)) shouldBe Value)
    ofFirst("{{t|a=1}}")(_.set("b=c", "1")) shouldBe Value
    ofFirst("<ref>{{t|a=1}}</ref>")(_.set("a", "</ref>")) shouldBe Value
  }

  it should "tell that the text of the page stands in the way" in {
    ofFirst("{{t|a=1<noinclude/>2}}")(_.set("a", "2")) shouldBe Page
    ofFirst("{{t|a=1<noinclude/>}}")(_.set("b", "2")) shouldBe Page
    ofFirst("{{t|a=1<noinclude/>}}")(_.remove("a")) shouldBe Page
    ofFirst("{{t|a| b }}")(_.remove("1")) shouldBe Page
    ofFirst("{{t|b=}|a=1}}")(_.remove("a")) shouldBe Page
    // The end of the tag is in the page's own comment, so no value helps.
    ofFirst("<nowiki><ref></nowiki>{{t|a=1<!--</ref>-->}}")(_.set("a", "2")) shouldBe Page
    ofFirst(s"$full{{t|a=1}}")(_.set("a", "[[b]]")) shouldBe Page
  }

  it should "tell that other calls of the template would go" in {
    val source = "{{t|a=<ref>}}\n{{t|a=2}}</ref>}}"
    ofFirst(source)(_.set("a", "3")) shouldBe OtherCalls
    ofFirst(source)(_.remove("a")) shouldBe OtherCalls
    noException should be thrownBy parse(source).templates.head.set("a", "3", Swallowed.Drop)
  }

  it should "tell that the call is of no template" in {
    ofFirst("{{#if:a|b}}")(_.set("1", "c")) shouldBe NotATemplate
    ofFirst("{{a[b|c}}")(_.remove("1")) shouldBe NotATemplate
  }

  it should "tell that two changes do not go together" in {
    val page = parse("{{t|a=1}}")
    val call = page.templates.head
    reason(page.edited(Vector(call.set("a", "2"), call.remove("a")))) shouldBe Overlap
    reason(page.edited(Vector(call.set("b", "2"), call.set("b", "3")))) shouldBe Overlap
  }

  "a mistake of the program" should "be no refused change" in {
    val edit = parse("{{t|a=1}}").templates.head.set("a", "2")
    val transcluded = Wikitext.parseTranscluded("{{t|a=1}}", syntax).templates.head
    Vector[() => Any](
      () => parse("{{t|a=1}}").edited(Vector(edit)),
      () => transcluded.set("a", "2")
    ).foreach: mistake =>
      intercept[IllegalArgumentException](mistake()) should not be an[EditRefusedException]
  }
