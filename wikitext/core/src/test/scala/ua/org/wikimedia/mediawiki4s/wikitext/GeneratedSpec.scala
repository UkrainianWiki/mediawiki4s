package ua.org.wikimedia.mediawiki4s.wikitext

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.title.TitleCodec

import Node.*

class GeneratedSpec extends AnyFlatSpec with Matchers:

  private val Seed = 1L
  private val Texts = 3_000

  private val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))

  private lazy val pages = Generated.texts(Seed, Texts).map(Wikitext.parse(_, syntax))

  /** What holds other nodes in the preprocessor's tree, and what it may hold. */
  private val containers = Vector("template", "parameter", "heading", "tag")
  private val contents = containers ++ Vector("comment", "ignored")

  private def kind(node: Node): Option[String] = node match
    case _: Template                => Some("template")
    case _: Parameter               => Some("parameter")
    case _: Heading                 => Some("heading")
    case _: Extension               => Some("tag")
    case _: Comment                 => Some("comment")
    case _: Ignored                 => Some("ignored")
    case _: (Node.Text | Node.Link) => None

  /** Which kind stands inside which in `page`, at any depth. */
  private def nestings(page: Document): Set[(String, String)] =
    val nodes = page.all.flatMap(node => kind(node).map(_ -> node.span)).toVector
    val pairs =
      for
        (outer, around) <- nodes
        if containers.contains(outer)
        (inner, span) <- nodes
        if span != around && around.start <= span.start && span.end <= around.end
      yield (outer, inner)
    pairs.toSet

  behavior of "Generated"

  it should "give the same texts for the same seed, and others for another" in {
    Generated.texts(Seed, 100) shouldBe Generated.texts(Seed, 100)
    Generated.texts(Seed + 1, 100) should not be Generated.texts(Seed, 100)
  }

  it should "give texts that mostly hold a whole template" in {
    pages.count(_.templates.nonEmpty) should be >= 2_000
  }

  it should "put every kind inside every kind that can hold it" in {
    val wanted =
      for
        outer <- containers
        inner <- contents
      yield (outer, inner)
    wanted.toSet.diff(pages.flatMap(nestings).toSet) shouldBe empty
  }

  it should "give texts of whole characters" in {
    Generated.texts(Seed, Texts).filter(hasLoneSurrogate) shouldBe empty
  }

  private def hasLoneSurrogate(text: String): Boolean =
    text.codePoints.anyMatch(point =>
      point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE
    )
