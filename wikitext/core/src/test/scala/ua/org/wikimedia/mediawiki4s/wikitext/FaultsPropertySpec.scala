package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

/** What `set` and `remove` refuse since other calls would go is told by `Document.faults`. The
  * pages are rows, none of which has another one in it until ends of tags are taken away.
  */
class FaultsPropertySpec extends AnyFlatSpec with Matchers:

  import FaultsPropertySpec.*

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private def page(text: String): Document = Wikitext.parse(text, syntax)

  /** The arguments of `page` that cannot be changed, each with the rows that would go. */
  private def refused(page: Document): Vector[Refused] =
    for
      call <- page.templates
      parameter <- call.parameters
      if isRefused(call.set(parameter.name, "new")) || isRefused(call.remove(parameter.name))
    yield
      val argument = parameter.argument
      val span = Span(argument.name.getOrElse(argument.value).span.start, argument.value.span.end)
      val inside = s"\\{\\{${call.name}\\b".r.findAllMatchIn(page.text(span))
      Refused(parameter.name, inside.map(_.start + span.start).toSet)

  private def isRefused(change: => Edit): Boolean =
    try
      change: Unit
      false
    catch case refused: EditRefusedException => refused.reason == EditRefusal.OtherCalls

  private def swallowed(page: Document): Set[Int] =
    page.faults
      .filter(_.kind == FaultKind.SwallowedCalls)
      .flatMap(_.related)
      .map(_.start)
      .toSet

  behavior of "Document.faults"

  it should "be empty for whole pages, and no change of them be refused" in {
    val random = Random(Seed)
    (1 to Pages).foreach: _ =>
      val text = Made(random).page.mkString
      withClue(s"$text: "):
        page(text).faults shouldBe empty
        refused(page(text)) shouldBe empty
  }

  it should "have each call that a change would take away when one tag lacks its end" in {
    val random = Random(Seed + 1)
    val counted = (1 to Pages).map: _ =>
      val made = Made(random)
      val broken = page(made.broken(made.page, 1).mkString)
      val found = refused(broken)
      withClue(s"${broken.source}: "):
        found.foreach(one => one.calls.diff(swallowed(broken)) shouldBe empty)
      found.size
    counted.count(_ > 0) should be > Pages / 20
  }

  it should "have something wherever a change is refused when several tags lack their ends" in {
    val random = Random(Seed + 2)
    (1 to Pages).foreach: _ =>
      val made = Made(random)
      val broken = page(made.broken(made.page, 2 + random.nextInt(3)).mkString)
      withClue(s"${broken.source}: "):
        if refused(broken).nonEmpty then swallowed(broken) should not be empty
  }

private object FaultsPropertySpec:

  private val Seed = 20270101
  private val Pages = 5_000

  private final case class Refused(name: String, calls: Set[Int])

  /** Pages in pieces, of which those in [[Ends]] can be taken away. */
  private final class Made(random: Random):

    def page: Vector[String] =
      Vector.fill(2 + random.nextInt(3))(row :+ "\n").flatten

    private def row: Vector[String] =
      "{{Row" +: names(1 + random.nextInt(3)).flatMap(name => s"|$name=" +: value(2)) :+ "}}"

    private def names(count: Int): Vector[String] = Vector("a", "b", "c").take(count)

    private def value(depth: Int): Vector[String] =
      Vector.fill(random.nextInt(3))(piece(depth)).flatten

    private def piece(depth: Int): Vector[String] =
      val name = one("x", "y", "z")
      one(
        Vector("text "),
        Vector("[[a|b]]"),
        Vector("<br>"),
        Vector("<ref name=", "\"", name, "\"", ">", "c", "</ref>"),
        Vector("<ref name=", "\"", name, "\"", "/", ">"),
        Vector("<ref", ">", "{{cite|t=", "d", "}}", "</ref>"),
        without(one("math", "nowiki", "pre", "gallery", "syntaxhighlight")),
        if depth == 0 then Vector("e") else inCall(depth),
        if depth < 2 then Vector("f") else Vector("<poem", ">") ++ value(depth - 1) :+ "</poem>"
      )

    private def without(tag: String): Vector[String] = Vector(s"<$tag", ">", "g", s"</$tag>")

    private def inCall(depth: Int): Vector[String] =
      s"{{c$depth|t=" +: value(depth - 1) :+ "}}"

    private def one[A](values: A*): A = values(random.nextInt(values.size))

    /** `pieces` without `count` of the ends of tags. */
    def broken(pieces: Vector[String], count: Int): Vector[String] =
      val ends = random.shuffle(pieces.indices.filter(n => isEnd(pieces(n)))).take(count).toSet
      pieces.indices.filterNot(ends).map(pieces).toVector

    private def isEnd(piece: String): Boolean =
      piece == ">" || piece == "/" || piece == "\"" || piece.startsWith("</")
