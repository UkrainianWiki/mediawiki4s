package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.{Random, Try}

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** Sets made-up values in made-up pages, both full of marks that do not match, and reads the pages
  * again.
  */
class EditPropertySpec extends AnyFlatSpec with Matchers:

  private val Pages = 5_000
  private val Seed = 20261226L

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def parse(source: String): Document = Wikitext.parse(source, syntax)

  /** What pages and values are made of, besides calls. */
  private val pieces = Vector(
    "x",
    "y z",
    " ",
    "\n",
    "=",
    "\n== h ==\n",
    "\n=",
    "[[b|c]]",
    "[[",
    "]]",
    "[",
    "{",
    "}",
    "{{",
    "}}",
    "|",
    "-{",
    "}-",
    "<!--c-->",
    "\n<!--c-->\n",
    "<!--",
    "-->",
    "<ref>r</ref>",
    "<ref>",
    "</ref>",
    "<ref ",
    "<ref",
    "<pre>",
    "</pre>",
    "<nowiki>|}}</nowiki>",
    "<nowiki />",
    ">",
    "/>",
    "<noinclude>",
    "</noinclude",
    "<INCLUDEONLY>",
    "</includeonly>",
    "<br>",
    "😀"
  )

  private val plain = Vector("x", "y z", "1", "[[b|c]]", "{{b|c=d}}", "{{b|1}}", "", "<!--c-->")

  private final class Maker(random: Random):

    def oneOf[A](from: Vector[A]): A = from(random.nextInt(from.size))

    private def some(most: Int)(make: => String): String =
      Vector.fill(random.nextInt(most + 1))(make).mkString

    /** Mostly plain, so that most calls are whole. */
    private def piece: String = if random.nextInt(8) == 0 then oneOf(pieces) else oneOf(plain)

    private def blank: String = oneOf(Vector("", "", " ", "\n", "\n  ", "<!--c-->", "\n<!--c-->\n"))

    def name: String = oneOf(Vector("a", "bb", "1", "2", "3", "ccc"))

    private def argument(depth: Int): String =
      val content = if depth > 0 && random.nextInt(4) == 0 then call(depth - 1) else some(2)(piece)
      val value = s"$blank$content$blank"
      if random.nextBoolean() then s"|$blank$name$blank=$value" else s"|$value"

    private def call(depth: Int): String = s"{{t$blank${some(4)(argument(depth))}}}"

    def page: String =
      val calls = s"${some(2)(oneOf(pieces))}${call(2)}${some(2)(oneOf(pieces))}${call(1)}"
      if random.nextInt(4) == 0 then s"<ref>$calls</ref>" else calls

    def value: String = random.nextInt(3) match
      case 0 => oneOf(plain)
      case 1 => oneOf(pieces)
      case _ => some(4)(oneOf(pieces))

  /** A value to set in the call `n` of a page. */
  private final case class Setting(n: Int, name: String, value: String)

  private final case class Counts(set: Int, refused: Int):
    def add(done: Boolean): Counts =
      if done then copy(set = set + 1) else copy(refused = refused + 1)

  /** Where a place of a page that is in no change stands after `changes`. */
  private def moved(at: Int, changes: Vector[Edit.Change]): Int =
    at + changes.filter(_.span.end <= at).map(change => change.text.length - size(change.span)).sum

  private def size(span: Span): Int = span.end - span.start

  private def touches(span: Span, changes: Vector[Edit.Change]): Boolean =
    changes.exists(change => change.span.start < span.end && span.start < change.span.end)

  /** The calls of `page` that begin in none of `spans`. */
  private def callsOutside(page: Document, spans: Vector[Span]): Vector[TemplateCall] =
    page.templates.filterNot: call =>
      spans.exists(span => span.start <= call.node.span.start && call.node.span.start < span.end)

  /** The places of the new texts. */
  private def written(changes: Vector[Edit.Change]): Vector[Span] =
    val sorted = changes.sortBy(change => (change.span.start, change.span.end))
    val grown = sorted.scanLeft(0)((sum, change) => sum + change.text.length - size(change.span))
    sorted
      .zip(grown)
      .map: (change, by) =>
        Span(change.span.start + by, change.span.start + by + change.text.length)

  /** Checks that the calls outside the changes are the same, and so is each of their parameters
    * that holds no change.
    */
  private def othersAreSame(
      before: Document,
      after: Document,
      changes: Vector[Edit.Change],
      isSet: (TemplateCall, String) => Boolean
  ): Unit =
    val old = callsOutside(before, changes.map(_.span))
    val now = callsOutside(after, written(changes))
    now.map(_.node.span.start) shouldBe old.map(call => moved(call.node.span.start, changes))
    old
      .zip(now)
      .foreach: (was, is) =>
        is.isFunction shouldBe was.isFunction
        if !touches(was.node.name.span, changes) then is.name shouldBe was.name
        val added = changes.count(_.span == endOf(was))
        is.parameters.size shouldBe was.parameters.size + added
        was.parameters.zipWithIndex.foreach: (parameter, n) =>
          if !parameter.argument.name.exists(part => touches(part.span, changes)) then
            is.parameters(n).name shouldBe parameter.name
          if !isSet(was, parameter.name) && !touches(parameter.argument.value.span, changes) then
            is.valueAt(n) shouldBe was.valueAt(n)

  /** Where a parameter is added to `call`. */
  private def endOf(call: TemplateCall): Span =
    val at = call.node.span.end - 2
    Span(at, at)

  /** Makes the settings in one go and checks the page, or tells that they were refused. */
  private def check(source: String, settings: Vector[Setting]): Boolean =
    val page = parse(source)
    val calls = page.templates
    def edits = settings.map(setting => calls(setting.n).set(setting.name, setting.value))
    val done = Try(edits).flatMap(edits => Try((edits, page.edited(edits))))
    done.failed.foreach(_ shouldBe an[IllegalArgumentException])
    done.foreach: (edits, changed) =>
      val changes = edits.flatMap(_.changes)
      val after = parse(changed)
      settings.foreach: setting =>
        val start = moved(calls(setting.n).node.span.start, changes)
        after.templates.find(_.node.span.start == start).flatMap(_.value(setting.name)) shouldBe
          Some(setting.value)
      val set = settings.map(setting => (calls(setting.n).node.span, setting.name)).toSet
      othersAreSame(page, after, changes, (call, name) => set((call.node.span, name)))
      outsideIsSame(source, changed, settings.map(setting => calls(setting.n).node.span))
    done.isSuccess

  /** Whether what stands before the first and after the last of the changed calls is the same. */
  private def outsideIsSame(source: String, changed: String, calls: Vector[Span]): Unit =
    val start = calls.map(_.start).min
    val end = calls.map(_.end).max
    changed.startsWith(source.take(start)) shouldBe true
    changed.endsWith(source.drop(end)) shouldBe true
    ()

  private def run(settingsOfOne: Int): Counts =
    val random = Random(Seed + settingsOfOne)
    val maker = Maker(random)
    Iterator
      .fill(Pages)(maker.page)
      .map(source => (source, parse(source).templates.size))
      .filter((_, calls) => calls > 0)
      .foldLeft(Counts(0, 0)):
        case (counts, (source, calls)) =>
          val settings = Vector
            .fill(settingsOfOne)(Setting(random.nextInt(calls), maker.name, maker.value))
            .distinctBy(setting => (setting.n, setting.name))
          withClue(s"$source\n$settings\n")(counts.add(check(source, settings)))

  behavior of "TemplateCall.set"

  it should "give the value set and leave the rest of any page, or refuse" in {
    val counts = run(1)
    counts.set should be > Pages / 5
    counts.refused should be > Pages / 5
  }

  it should "do so for several edits made in one go" in {
    val counts = run(3)
    counts.set should be > Pages / 50
    counts.refused should be > Pages / 5
  }
