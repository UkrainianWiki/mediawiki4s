package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import java.util.List as JavaList
import java.util.concurrent.{Callable, Executors}

import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.wikitext.SmallStack

class PageSpec extends AnyFlatSpec with Matchers:

  private val source =
    "{{card|name=Castle|year= 1650 |x|name=Tower}} [[a|b]] [[Category:Example files|key]] " +
      "{{#if:a|b}} {{a[b}} <ref>{{Card}}</ref>"

  private val page = Wiki.english.parse(source)

  "a page" should "give its source and the text of a node" in {
    page.source shouldBe source
    page.text(page.links.get(0).span) shouldBe "[[a|b]]"
    page.text(Span(2, 6)) shouldBe "card"
    an[IndexOutOfBoundsException] should be thrownBy page.text(Span(0, source.length + 1))
  }

  it should "give the calls of a template by its name as the wiki compares names" in {
    page.templates.size shouldBe 4
    page.templates("Template:card").asScala.map(_.name) shouldBe Seq("card", "Card")
    page.templates("a[b").size shouldBe 0
  }

  it should "give the values of a call" in {
    val card = page.templates("Card").get(0)
    card.title.toScala shouldBe Some("Template:Card")
    card.value("year").toScala shouldBe Some("1650")
    card.value("name").toScala shouldBe Some("Tower")
    card.value("none").toScala shouldBe None
    card.values.asScala.toVector shouldBe Vector("name" -> "Tower", "year" -> "1650", "1" -> "x")
  }

  it should "tell functions and names that no page can have" in {
    val (function, impossible) = (page.templates.get(1), page.templates.get(2))
    (function.isFunction, function.isCallable, function.title.isPresent) shouldBe
      (true, true, false)
    (impossible.isFunction, impossible.isCallable) shouldBe (false, false)
  }

  it should "give its categories with their sort keys" in {
    val category = page.categories.get(0)
    category.name shouldBe "Example files"
    category.sortKey.toScala shouldBe Some("key")
    category.link shouldBe page.links.get(1)
    page.target(category.link) shouldBe "Category:Example files"
    page.categories shouldBe Wiki.english.parse(source).categories.asScala.map(_ => category).asJava
    category should not be Wiki.english.parse(source).categories.get(0)
    category.hashCode shouldBe category.link.hashCode
    category.toString shouldBe "Category[start=54, end=84]"
  }

  it should "give the target of a redirect as a category, and none of a gallery's captions" in {
    val redirect = Wiki.english.parse("#REDIRECT [[Category:Example files]]")
    redirect.categories.asScala.map(_.name) shouldBe Seq("Example files")
    val gallery = "<gallery>\nExample.jpg|[[Category:Example files]]\n</gallery>"
    Wiki.english.parse(gallery).categories.size shouldBe 0
  }

  it should "refuse a link of another page" in {
    val other = Wiki.english.parse(source).links.get(0)
    the[IllegalArgumentException].thrownBy(page.target(other)).getMessage should
      include("another page")
  }

  "nodes" should "be equal when they stand at one place of one page" in {
    val twice = Vector.fill(2)(page.all.toList)
    twice.head shouldBe twice.last
    twice.head.hashCode shouldBe twice.last.hashCode
    page.all.distinct.count shouldBe page.all.count
    page.nodes.get(0) shouldBe page.templates.get(0).node
    page.nodes should not be Wiki.english.parse(source).nodes
    page.templates("Card").get(0) shouldBe page.templates.get(0)
    page.templates("Card").get(0).hashCode shouldBe page.templates.get(0).hashCode
    page.templates.get(0) should not be Wiki.english.parse(source).templates.get(0)
    val part = page.templates.get(0).node.name
    part shouldBe page.nodes.get(0).asInstanceOf[Node.Call].name
    part should not be part.nodes.get(0)
  }

  it should "print their kind and place, and nothing of the page" in {
    page.links.get(0).toString shouldBe "Link[start=46, end=53]"
    page.templates.get(0).toString shouldBe "Template[start=0, end=45]"
    page.templates.get(0).node.arguments.get(0).toString shouldBe "Argument[start=7, end=18]"
    page.toString should not include "Castle"
  }

  "lists and maps" should "refuse to be changed" in {
    val card = page.templates.get(0)
    val lists = Vector[JavaList[?]](
      page.nodes,
      page.templates,
      page.templates("Card"),
      page.links,
      page.categories,
      page.links.get(0).parts,
      page.links.get(0).target.nodes,
      card.node.arguments,
      card.node.name.nodes
    )
    lists.foreach(list => an[UnsupportedOperationException] should be thrownBy list.remove(0))
    an[UnsupportedOperationException] should be thrownBy card.values.put("a", "b")
    an[UnsupportedOperationException] should be thrownBy card.values.remove("year")
  }

  it should "be made once" in {
    page.nodes should be theSameInstanceAs page.nodes
    page.templates should be theSameInstanceAs page.templates
    page.links should be theSameInstanceAs page.links
    page.links.get(0).target.nodes should be theSameInstanceAs page.links.get(0).target.nodes
  }

  "a page" should "be read by many threads at once" in {
    val Threads = 4
    (1 to 50).foreach: _ =>
      val shared = Wiki.english.parse(source)
      val read: Callable[Vector[String]] = () => Faces.of(shared)
      Using.resource(Executors.newFixedThreadPool(Threads)): pool =>
        val all = pool.invokeAll(JavaList.of(read, read, read, read)).asScala.map(_.get)
        all.distinct shouldBe Seq(Faces.of(page))
  }

  "null" should "be refused by the name of the argument" in {
    def named(name: String)(call: => Any) =
      intercept[NullPointerException](call).getMessage shouldBe name
    val none: String = Option.empty[String].orNull
    named("wikitext")(Wiki.english.parse(none))
    named("wikitext")(Wiki.english.parseTranscluded(none))
    named("name")(page.templates(none))
    named("name")(page.templates.get(0).value(none))
    named("span")(page.text(Option.empty[Span].orNull))
    named("link")(page.target(Option.empty[Node.Link].orNull))
  }

  /** Pages of about 2 MB with 50,000 openings in one another. */
  private val hostile =
    val deep = 50_000
    val rest = "a line of text\n" * 100_000
    Vector(
      "calls" -> ("{{a|b=" * deep + "c" + "}}" * deep + rest),
      "braces" -> ("{" * deep + "a" + "}" * deep + rest),
      "calls that never end" -> ("{{a|" * deep + rest),
      "links" -> ("[[a|" * deep + "b" + "]]" * deep + rest)
    )

  "a hostile page" should "take no stack for its depth" in hostile.foreach: (what, text) =>
    withClue(s"$what: "):
      val (page, again) = (Wiki.english.parse(text), Wiki.english.parse(text))
      val read = SmallStack:
        val nodes = page.all.toList
        val sum = nodes.hashCode + page.nodes.hashCode + page.templates.hashCode
        val shown = nodes.toString.length + page.nodes.toString.length + page.toString.length
        val same = nodes == page.all.toList && page.nodes == page.nodes
        (nodes.size, sum + shown, same, page.nodes == again.nodes)
      val (size, _, same, others) = read
      size should be > 0
      same shouldBe true
      others shouldBe false
