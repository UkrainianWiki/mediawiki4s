package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.lang.ref.WeakReference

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

  /** The texts of the `<ref>`s, each read where they stand. */
  private def read(page: String, templates: (String, String)*): Vector[String] =
    val reader = Placed(_.expanded(_, _ => None).text)
    expansion(_ => reader, page, templates*): Unit
    reader.texts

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

  "A tag of a call that was given up" should "not be held any longer" in {
    val held = Held(_ => TagsOfPage.Ignored)
    val page = "{{G}}" * 50 + "<ref>b</ref>"
    Expander(
      Expanding.site,
      Expanding.templates("G" -> "<ref>a</ref>{{NUMBEROFARTICLES}}"),
      Limits.Default,
      Scripting.None
    ).expand(Expanding.Page, page, Answers.saved.at, None, Purpose.Html, held.begin): Unit
    held.read shouldBe 51
    held.atEnd should be <= 2
  }

  "A reader" should "expand the text of a tag without the arguments around it" in {
    val reader = Recorded(readsList = true)
    val templates = Vector("A" -> "<ref>{{{1|none}}} {{B}}</ref><references/>", "B" -> "c")
    expansion(reader, "{{A|x}}", templates*): Unit
    reader.lists shouldBe Vector(Vector("none c"))
  }

  "The place of a tag" should "give the arguments of the template in which the tag stands" in {
    val templates =
      Vector("A" -> "<ref>{{{1|none}}} {{{2|none}}} {{B|{{{1}}}}}</ref>", "B" -> "b{{{1}}}")
    read("{{A|x}}", templates*) shouldBe Vector("x none bx")
    read("<ref>{{{1|none}}}</ref>") shouldBe Vector("none")
    read("{{A|x}}", "A" -> "{{B|<ref>{{{1}}}</ref>}}", "B" -> "{{{1}}}") shouldBe Vector("x")
  }

  it should "not let a template call itself" in {
    read("{{A}}", "A" -> "<ref>a{{A}}</ref>").map(_.contains("error")) shouldBe Vector(true)
  }

  it should "have marks for the tags in the attributes that #tag gave" in {
    val reader = Placed((place, _) => place.attributes.map((_, value) => value).mkString)
    val made = expansion(_ => reader, "{{#tag:ref||text=a<nowiki>b</nowiki>}}")
    made.tags.map(_.attributes) should contain(Vector("text" -> "a<nowiki>b</nowiki>"))
    reader.texts shouldBe Vector(s"a${Marks.Prefix}-nowiki-00000000${Marks.Suffix}")
  }

  "A reader of a text" should "leave only the call that is not supported in it" in {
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
  ): Expansion = expansion(reader.begin, page, templates*)

  private def expansion(
      reader: TagPage => TagsOfPage,
      page: String,
      templates: (String, String)*
  ): Expansion =
    val (made, _) = Expander(
      Expanding.site,
      Expanding.templates(templates*),
      Limits.Default,
      Scripting.None
    ).expand(Expanding.Page, page, Answers.saved.at, None, Purpose.Html, reader)
    made

  /** Counts the tags that are read, and those that anything still holds at the end of the page. */
  final class Held(reader: TagPage => TagsOfPage):
    // scalafix:off DisableSyntax.var
    private var tags = Vector.empty[WeakReference[Tag]]
    var atEnd: Int = 0
    // scalafix:on DisableSyntax.var

    def read: Int = tags.size

    def begin(page: TagPage): TagsOfPage =
      val inner = reader(page)
      new TagsOfPage:
        def read(tag: Tag, place: TagPlace): Boolean =
          tags :+= WeakReference(tag)
          inner.read(tag, place)
        def nowiki(tag: Tag): Option[String] = None
        def undo(): () => Unit = inner.undo()
        def ended(): Unit =
          System.gc()
          atEnd = tags.count(one => Option(one.get).isDefined)
          inner.ended()

  /** Notes what `text` gives for each `<ref>` where it stands. */
  private final class Placed(text: (TagPlace, String) => String) extends TagsOfPage:
    var texts: Vector[String] = Vector.empty // scalafix:ok DisableSyntax.var

    def read(tag: Tag, place: TagPlace): Boolean =
      if tag.name == "ref" then texts :+= text(place, tag.content.getOrElse(""))
      false
    def nowiki(tag: Tag): Option[String] = None
    def undo(): () => Unit = () => ()
    def ended(): Unit = ()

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

      def read(tag: Tag, place: TagPlace): Boolean =
        if tag.name == "ref" then waiting :+= tag
        else if readsList then list()
        isVolatile

      def nowiki(tag: Tag): Option[String] = None
      def undo(): () => Unit =
        val before = waiting
        () => waiting = before

      def ended(): Unit = if readsAtEnd then list()
