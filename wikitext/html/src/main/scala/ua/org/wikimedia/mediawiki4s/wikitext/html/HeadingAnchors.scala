package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.Blanks
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Anchors

/** The page with an anchor at each heading, and its headings. */
final private[html] case class Anchored(text: String, headings: Vector[Heading])

/** Gives each heading of a page the anchor by which addresses name it (`Parser::finalizeHeadings`).
  * `unmarked` puts back what was set aside.
  */
final private[html] class HeadingAnchors(switches: Set[String], unmarked: String => String):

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
          val line = ContentsLine.of(unmarked(one.inside))
          val own = Attributes.read(one.attributes).find(_.name == "id").map(_.value)
          val id = own.filter(_.nonEmpty).getOrElse(Anchors.section(line.text))
          val (anchor, old) = names.of(id)
          val places = Attribute(Anchor, anchor) +: old.map(Attribute(OldAnchor, _)).toVector
          out ++= s"<h${one.level}${HtmlAttributes.written(places)}${one.attributes}>"
          out ++= s"${one.inside}</h${one.level}>${text.substring(one.end, next)}"
          Heading(one.level, line.html, anchor)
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
        val attributes = start.group("attributes")
        val isWikitext = attributes.contains(Headings.Mark)
        val inside = if isWikitext then written.dropWhile(Blanks.isBlank) else written
        found += Found(start.start, end.end, start.group("level").toInt, attributes, inside)
        from(end.end)
    from(0)
    found.result()

  /** Gives each heading names of its own, compared without regard to capitals. */
  final private class Names:
    private val taken = mutable.HashSet.empty[String]
    private val next = mutable.HashMap.empty[String, Int]

    /** The anchor for `id`, and the one that it had before HTML 5 when that is another. */
    def of(id: String): (String, Option[String]) =
      val old = Some(Anchors.legacyAttribute(id)).filter(_ != Anchors.attribute(id))
      val anchor = single(Anchors.attribute(id))
      val second = old.map(single)
      // PHP takes the missing name for `0`, so a later heading `0` is the second one.
      if second.isEmpty then taken += "0"
      (anchor, second)

    private def single(name: String): String =
      val key = Attributes.lowered(name)
      if taken.add(key) then name
      else
        val number = Iterator
          .from(next.getOrElse(key, FirstCopy))
          .find(number => taken.add(s"${key}_$number"))
          .getOrElse(FirstCopy)
        next(key) = number + 1
        s"${name}_$number"

  private val FirstCopy = 2
