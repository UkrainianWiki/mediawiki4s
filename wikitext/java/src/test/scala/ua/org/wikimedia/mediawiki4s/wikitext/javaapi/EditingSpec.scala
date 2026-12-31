package ua.org.wikimedia.mediawiki4s.wikitext.javaapi

import java.util.List as JavaList

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.{Failure, Random, Success, Try}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.{Args, Suite}

import ua.org.wikimedia.mediawiki4s.wikitext as own
import ua.org.wikimedia.mediawiki4s.wikitext.{
  Document,
  EditSpec,
  Generated,
  SwallowedSpec,
  Wikitext
}

/** A change of a page gives the same text to a program in Java as to one in Scala, or is refused
  * with the same words.
  */
class EditingSpec extends AnyFlatSpec with Matchers:

  private val wiki = Wiki.builder.namespace(10, "Шаблон").build

  /** One change of the call `n` of a page, `None` to remove the parameter. */
  private final case class Change(n: Int, name: String, value: Option[String], drops: Boolean):

    def of(page: Page): Edit =
      val call = page.templates.get(n)
      value match
        case Some(value) if drops => call.set(name, value, Swallowed.DROP)
        case Some(value)          => call.set(name, value)
        case None if drops        => call.remove(name, Swallowed.DROP)
        case None                 => call.remove(name)

    def of(document: Document): own.Edit =
      val call = document.templates(n)
      val swallowed = if drops then own.Swallowed.Drop else own.Swallowed.Refuse
      value.fold(call.remove(name, swallowed))(call.set(name, _, swallowed))

  /** A text, or the class and the words of what was thrown. */
  private def told(result: Try[Any]): String = result match
    case Success(value)  => s"gives $value"
    case Failure(thrown) => s"$thrown"

  /** Checks `changes`, each alone and with the next one, and tells how many were made. */
  private def same(source: String, changes: Vector[Change]): Int =
    val page = wiki.parse(source)
    val document = Wikitext.parse(source, wiki.syntax)
    val pairs = changes.map: change =>
      (Try(change.of(page)), Try(change.of(document)))
    pairs
      .zip(changes)
      .foreach { case ((ours, theirs), change) =>
        withClue(s"$source $change: ")(told(ours) shouldBe told(theirs))
      }
    val made = pairs.collect { case (Success(ours), Success(theirs)) => (ours, theirs) }
    val groups = made.map(Vector(_)) ++ made.zip(made.drop(1)).map((one, next) => Vector(one, next))
    groups.foreach: group =>
      val (ours, theirs) = group.unzip
      withClue(s"$source $theirs: "):
        told(Try(page.edited(ours.asJava))) shouldBe told(Try(document.edited(theirs)))
    made.size

  /** The pages that `spec` parses when it runs. */
  private def sourcesOf(spec: Suite, noted: mutable.Buffer[String]): Vector[String] =
    spec.run(None, Args(_ => ())).succeeds() shouldBe true
    noted.toVector.distinct

  /** What the parser's own specs set, and the names they set it for. */
  private val values = Vector(
    "",
    "9",
    "1",
    "2",
    "a=b",
    " z\n",
    "zz|b",
    "zz}}",
    "zz}",
    "{{zz",
    "[[zz",
    "-{zz",
    "<!--",
    "zz<!--b-->",
    "<nowiki>",
    "zz <ref name=b",
    "<ref",
    "</noinclude",
    "zz\n=b",
    "=",
    "{",
    "a]]",
    "[[b|c]]",
    "{{b|c=d}}",
    "<ref>b</ref>",
    "<ref name=b />",
    "<nowiki>|}}</nowiki>",
    "a<br>b",
    "a < b > c",
    "== b ==",
    "</REF >",
    "<pre>b</pre>",
    "</includeonly>",
    "<noinclude>",
    "b --> c",
    "b]]",
    "<ref>[[c]]</ref>",
    "{{Row|a=2}}",
    "😀"
  )
  private val names = Vector("a", "b", "1", "3", "new", "{{c}}", "a=b", " a", "<ref")

  /** Every change of `values` and `names` for the first and the last call of a page. */
  private def allChanges(source: String): Vector[Change] =
    val calls = wiki.parse(source).templates.size
    for
      n <- Vector(0, calls - 1).distinct.filter(_ >= 0)
      name <- names
      value <- None +: values.map(Some(_))
      drops <- Vector(false, true)
    yield Change(n, name, value, drops)

  private val Short = 1_000
  private val Seed = 20261231L

  "the pages of EditSpec" should "be changed the same" in {
    val noted = mutable.Buffer.empty[String]
    val spec = new EditSpec:
      override protected def parse(source: String): Document =
        noted += source
        super.parse(source)
    val (short, long) = sourcesOf(spec, noted).partition(_.length <= Short)
    short.size should be >= 100
    short.map(source => same(source, allChanges(source))).sum should be >= 1_000
    // Those with more brackets than MediaWiki opens.
    long.size should be >= 10
    val few = Vector(Some("2"), Some("[[c]]"), Some("{{c}}"), None)
    long.foreach: source =>
      val n = wiki.parse(source).templates.size - 1
      same(
        source,
        for { name <- Vector("a", "b", "1"); value <- few } yield Change(n, name, value, false)
      )
  }

  "the pages of SwallowedSpec" should "be changed the same" in {
    val noted = mutable.Buffer.empty[String]
    val spec = new SwallowedSpec:
      override protected def parse(source: String): Document =
        noted += source
        super.parse(source)
    val sources = sourcesOf(spec, noted)
    sources.size should be >= 60
    val changes =
      for
        name <- Vector("a", "c", "d")
        value <- None +: Vector("9", "b|c", "<ref>", "{{Row}}").map(Some(_))
        drops <- Vector(false, true)
      yield Change(0, name, value, drops)
    sources.map(same(_, changes)).sum should be >= 1_000
  }

  "made-up pages" should "be changed the same" in {
    val random = Random(Seed)
    def oneOf[A](all: Vector[A]): A = all(random.nextInt(all.size))
    val made = Generated
      .texts(Seed, 1_000)
      .map: source =>
        val calls = wiki.parse(source).templates.size
        val changes = Vector.fill(if calls == 0 then 0 else 20):
          val value = if random.nextInt(4) == 0 then None else Some(oneOf(values))
          Change(random.nextInt(calls), oneOf(names), value, random.nextBoolean())
        same(source, changes)
    made.sum should be >= 1_000
  }

  "Page.edited" should "take several edits, one after another or in a list, in any order" in {
    val page = wiki.parse("{{Card|name=Castle|year=1650}} {{card|year=1651|note=x}}")
    val cards = page.templates("Card")
    val edits = cards.asScala.map(_.set("year", "1652")).toVector :+ cards.get(1).remove("note")
    val changed = "{{Card|name=Castle|year=1652}} {{card|year=1652}}"
    page.edited(edits*) shouldBe changed
    page.edited(edits.reverse.asJava) shouldBe changed
    page.edited(edits.toSet.asJava) shouldBe changed
    page.edited() shouldBe page.source
    page.edited(JavaList.of()) shouldBe page.source
  }

  private def refusal(call: => Any): String =
    intercept[IllegalArgumentException](call).getMessage

  it should "refuse an edit of another page as Scala does" in {
    val source = "{{t|a=1}}"
    val (page, again) = (wiki.parse(source), wiki.parse(source))
    val (document, other) =
      (Wikitext.parse(source, wiki.syntax), Wikitext.parse(source, wiki.syntax))
    val message = refusal(page.edited(again.templates.get(0).set("a", "2")))
    message shouldBe refusal(document.edited(Vector(other.templates.head.set("a", "2"))))
    message shouldBe "an edit is of another page: a text that is parsed again is another one"
  }

  it should "refuse two edits of one parameter as Scala does" in {
    val page = wiki.parse("{{t|a=1}}")
    val call = page.templates.get(0)
    val document = Wikitext.parse(page.source, wiki.syntax)
    val theirs = document.templates.head
    refusal(page.edited(call.set("a", "2"), call.set("a", "3"))) shouldBe
      refusal(document.edited(Vector(theirs.set("a", "2"), theirs.set("a", "3"))))
  }

  "a page that is read as it is transcluded" should "refuse a change as Scala does" in {
    val call = wiki.parseTranscluded("{{t|a=1}}").templates.get(0)
    val theirs = Wikitext.parseTranscluded("{{t|a=1}}", wiki.syntax).templates.head
    refusal(call.set("a", "2")) shouldBe refusal(theirs.set("a", "2"))
    refusal(call.remove("a")) shouldBe refusal(theirs.remove("a"))
  }

  it should "tell why without words of the library's inside" in {
    val page = wiki.parse("{{t|a|b|c=1}}")
    val call = page.templates.get(0)
    val transcluded = wiki.parseTranscluded("{{t|a=1}}").templates.get(0)
    val messages = Vector(
      refusal(page.edited(call.remove("1"), call.remove("2"))),
      refusal(page.edited(call.set("n", "1"), call.set("n", "2"))),
      refusal(page.edited(wiki.parse("{{t|a=1}}").templates.get(0).remove("a"))),
      refusal(call.set("c", "a|b")),
      refusal(transcluded.set("a", "2"))
    )
    messages.foreach: message =>
      message should not include "requirement"
      message.toLowerCase should not include "document"
      message should not include "Wikitext"
  }

  it should "add parameters in the order of the edits" in {
    val page = wiki.parse("{{t|a=1}}")
    val call = page.templates.get(0)
    val (x, y) = (call.set("x", "1"), call.set("y", "2"))
    page.edited(x, y) shouldBe "{{t|a=1|x=1|y=2}}"
    page.edited(y, x) shouldBe "{{t|a=1|y=2|x=1}}"
  }

  "an empty name" should "be taken as Scala takes it" in
    Vector("{{t|=1}}", "{{t|a=1}}", "{{t}}").foreach: source =>
      same(source, Vector(Some("2"), None).map(Change(0, "", _, false)))

  "an edit" should "print nothing of the page or of the new value" in {
    val call = wiki.parse("{{t|a=1}}").templates.get(0)
    call.set("a", "2").toString shouldBe "Edit(1 change)"
    call.remove("b").toString shouldBe "Edit(0 changes)"
  }

  "null" should "be refused by the name of the argument" in {
    def named(name: String)(call: => Any) =
      intercept[NullPointerException](call).getMessage shouldBe name
    val none: String = Option.empty[String].orNull
    val page = wiki.parse("{{t|a=1}}")
    val call = page.templates.get(0)
    val swallowed = Option.empty[Swallowed].orNull
    named("name")(call.set(none, "a"))
    named("value")(call.set("a", none))
    named("name")(call.remove(none))
    named("swallowed")(call.set("a", "b", swallowed))
    named("swallowed")(call.remove("a", swallowed))
    named("edits")(page.edited(Option.empty[JavaList[Edit]].orNull))
    named("edits")(page.edited(Option.empty[Edit].orNull))
  }
