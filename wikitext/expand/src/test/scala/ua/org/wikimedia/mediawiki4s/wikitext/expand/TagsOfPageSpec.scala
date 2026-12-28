package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.Span
import ua.org.wikimedia.mediawiki4s.wikitext.expand.TagsOfPageSpec.*

class TagsOfPageSpec extends AnyFlatSpec with Matchers:

  /** The texts of the `<ref>`s that the reader has heard of and not forgotten. */
  private def heard(page: String, templates: (String, String)*): Vector[String] =
    val reader = Recorded()
    expansion(reader, page, templates*): Unit
    reader.heard

  "A reader of tags" should "hear a tag that the page drops" in {
    heard("{{#if:<ref>a</ref>||}}<ref>b</ref>") shouldBe Vector("a", "b")
  }

  it should "hear a tag that #tag makes, with its attributes" in {
    heard("{{#tag:ref|a{{#tag:ref|b}}}}").size shouldBe 2
    heard("{{#tag:ref|a{{#tag:ref|b}}}}").head shouldBe "b"
  }

  it should "hear a tag of a template at each call" in {
    heard("{{R}}{{R}}", "R" -> "<ref>a</ref>") shouldBe Vector("a", "a")
    heard("{{O}}{{O}}", "O" -> "{{R}}", "R" -> "<ref>a</ref>") shouldBe Vector("a", "a")
  }

  it should "hear a tag that need not be made again once for all calls" in {
    val reader = Recorded(isVolatile = false)
    val page = expansion(reader, "{{R}}{{R}}", "R" -> "<ref>a</ref>")
    reader.heard shouldBe Vector("a")
    page.text shouldBe "<ref>a</ref><ref>a</ref>"
  }

  it should "forget the tags of a call that was given up" in {
    val page = "{{G}}<ref>b</ref>"
    heard(page, "G" -> "<ref>a</ref>{{NUMBEROFARTICLES}}") shouldBe Vector("b")
  }

  it should "expand the text of a tag without the arguments around it" in {
    val reader = Recorded(readsList = true)
    val templates = Vector("A" -> "<ref>{{{1|none}}} {{B}}</ref><references/>", "B" -> "c")
    expansion(reader, "{{A|x}}", templates*): Unit
    reader.lists shouldBe Vector(Vector("none c"))
  }

  it should "leave only the call that is not supported in the text of a tag" in {
    val reader = Recorded(readsList = true)
    val page = "{{R}}, <ref>b{{B}}</ref> {{L}}"
    val made = expansion(
      reader,
      page,
      "R" -> "<ref>a {{G|1}} c</ref>",
      "G" -> "<ref>lost</ref>{{NUMBEROFARTICLES}}",
      "B" -> "d",
      "L" -> "<references/>"
    )
    reader.lists shouldBe Vector(Vector("a {{G|1}} c", "bd"))
    reader.heard shouldBe empty
    made.pieces.map(_.isExpanded) shouldBe Vector(true, true)
    made.problems.map(_.call) shouldBe Vector(Span(0, "{{R}}".length))
  }

  it should "hear the tags in the text of a tag" in {
    val reader = Recorded(readsList = true)
    expansion(reader, "<ref>a{{B}}</ref><references/>", "B" -> "<ref>b</ref>"): Unit
    reader.heard shouldBe Vector("b")
  }

  it should "be told that the page is over, once" in {
    val reader = Recorded(readsAtEnd = true)
    val page = expansion(reader, "<ref>a {{B}}</ref>", "B" -> "b")
    reader.lists shouldBe Vector(Vector("a b"))
    page.text shouldBe "<ref>a {{B}}</ref>"
  }

object TagsOfPageSpec:

  private def expansion(
      reader: Recorded,
      page: String,
      templates: (String, String)*
  ): Expansion =
    val (made, _) = Expander(
      Expanding.site,
      Expanding.templates(templates*),
      Limits.Default,
      Scripting.None
    ).expand(Expanding.Page, page, Answers.saved.at, reader.begin)
    made

  /** Notes the `<ref>`s, and expands their texts at a `<references>` or at the page's end. */
  private final class Recorded(
      isVolatile: Boolean = true,
      readsList: Boolean = false,
      readsAtEnd: Boolean = false
  ):
    // scalafix:off DisableSyntax.var
    private var waiting = Vector.empty[Tag]
    var lists: Vector[Vector[String]] = Vector.empty
    // scalafix:on DisableSyntax.var

    def heard: Vector[String] = waiting.flatMap(_.content)

    def begin(page: TagPage): TagsOfPage = new TagsOfPage:
      private def list(): Unit =
        val tags = waiting
        waiting = Vector.empty
        lists :+= tags.map(tag => page.expanded(tag.content.getOrElse(""), _ => Some(tag)).text)

      def read(tag: Tag): Boolean =
        if tag.name == "ref" then waiting :+= tag
        else if readsList then list()
        isVolatile

      def undo(): () => Unit =
        val before = waiting
        () => waiting = before

      def ended(): Unit = if readsAtEnd then list()
