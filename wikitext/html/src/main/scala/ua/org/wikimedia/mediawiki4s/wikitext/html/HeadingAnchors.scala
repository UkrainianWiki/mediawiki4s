package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.Blanks
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Anchors
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.HeadingMark
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes, HtmlAttributes}

/** The page with an anchor at each heading, and its headings. */
final private[html] case class Anchored(text: String, headings: Vector[AnchoredHeading])

/** Gives each heading of a page the anchor by which addresses name it, and one that begins a
  * section the place of its link for editing (`Parser::finalizeHeadings`).
  *
  * @param links
  *   where the links for editing are, `None` on a page without them
  * @param markAt
  *   the mark that a text begins with, and its length
  * @param unmarked
  *   puts back what was set aside
  * @param named
  *   puts the words of formulas in the places of these
  */
final private[html] class HeadingAnchors(
    switches: Set[String],
    links: Option[EditLinks.Places],
    markAt: String => Option[(HeadingMark, Int)],
    unmarked: String => String,
    named: String => String
):

  import HeadingAnchors.*

  def read(text: String): Anchored =
    val found = headingsIn(text)
    if found.isEmpty then Anchored(text, Vector.empty)
    else
      val names = Names()
      val out = StringBuilder(text.substring(0, found.head.start))
      if hasContents(found.size) then out ++= s"${Switches.PlaceOfContents}\n": Unit
      val ends = found.drop(1).map(_.start) :+ text.length
      val headings = found
        .zip(ends)
        .map: (one, next) =>
          val marked = markAt(one.inside)
          val inside = marked.fold(one.inside): (_, length) =>
            one.inside.substring(length).dropWhile(Blanks.isBlank)
          val line = ContentsLine.of(unmarked(inside))
          val words = named(line.text)
          val own =
            Attributes.read(one.attributes).find(_.name == "id").map(one => named(one.value))
          val id = own.filter(_.nonEmpty).getOrElse(Anchors.section(words))
          val (anchor, inAddress, old) = names.of(id)
          val places = Attribute(Anchor, anchor) +: old.map(Attribute(OldAnchor, _)).toVector
          out ++= s"<h${one.level}${HtmlAttributes.written(places)}${one.attributes}>"
          val mark = marked.map((mark, _) => mark)
          val link = links.zip(mark).fold("")(_.of(_, words))
          out ++= s"$inside$link</h${one.level}>${text.substring(one.end, next)}"
          AnchoredHeading(Heading(one.level, line.html, anchor), inAddress, mark)
      Anchored(out.toString, headings)

  /** Whether the page has a contents box: its place decides where paragraphs begin. */
  private def hasContents(headings: Int): Boolean =
    !switches("toc") &&
      (switches("forcetoc") || !switches("notoc") && headings >= HeadingsForContents)

private[html] object HeadingAnchors:

  /** The attributes in which the anchors stand until the page is whole. */
  val Anchor: String = "data-mw-anchor"
  val OldAnchor: String = "data-mw-fallback-anchor"

  private val HeadingsForContents = 4

  final private case class Found(
      start: Int,
      end: Int,
      level: Int,
      attributes: String,
      inside: String
  )

  private val Start = Pattern.compile("(?i)<h(?<level>[1-6])(?<attributes>[^>\\n]*+)>")
  private val End = Pattern.compile("(?i)</h[1-6] *+>")

  private def headingsIn(text: String): Vector[Found] =
    val start = Start.matcher(text)
    val end = End.matcher(text)
    val found = Vector.newBuilder[Found]
    @tailrec def from(at: Int): Unit =
      if start.find(at) && end.find(start.end) then
        val written = text.substring(start.end, end.start)
        val level = start.group("level").toInt
        found += Found(start.start, end.end, level, start.group("attributes"), written)
        from(end.end)
    from(0)
    found.result()

  /** Gives each heading names of its own, compared without regard to capitals. */
  final private class Names:
    private val taken = mutable.HashSet.empty[String]
    private val next = mutable.HashMap.empty[String, Int]

    /** The anchor for `id`, the same as it stands in an address, and the one that it had before
      * HTML 5 when that is another.
      */
    def of(id: String): (String, String, Option[String]) =
      val old = Some(Anchors.legacyAttribute(id)).filter(_ != Anchors.attribute(id))
      val number = numberOf(Anchors.attribute(id))
      val second = old.map(name => name + numberOf(name))
      // PHP takes the missing name for `0`, so a later heading `0` is the second one.
      if second.isEmpty then taken += "0"
      (Anchors.attribute(id) + number, Anchors.id(id) + number, second)

    /** What makes `name` another one than those before it. */
    private def numberOf(name: String): String =
      val key = Attributes.lowered(name)
      if taken.add(key) then ""
      else
        val number = Iterator
          .from(next.getOrElse(key, FirstCopy))
          .find(number => taken.add(s"${key}_$number"))
          .getOrElse(FirstCopy)
        next(key) = number + 1
        s"_$number"

  private val FirstCopy = 2
