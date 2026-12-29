package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.CharacterReferences
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Escaping
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.{Attribute, Attributes, HtmlAttributes}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.tidy.{Element, Tidy}

/** Writes the headings of a page whose tags are repaired as a reader gets them: one that was
  * wikitext in a `<div>`, with the place of its link for editing after it, one that was HTML with a
  * class (`HandleSectionLinks`).
  */
private[html] object HeadingTags:

  def read(html: String): String =
    val start = Start.matcher(html)
    val end = End.matcher(html)
    val divs = Divs(html)
    val out = StringBuilder()
    @tailrec def from(at: Int): String =
      if start.find(at) && end.find(start.end) then
        out ++= html.substring(at, start.start)
        val attributes =
          if isOuter(html, start.end, end.start) then
            lastClosed(Tidy.tree(html.substring(start.start, end.end)))
          else Attributes.read(start.group("attributes"))
        attributes.find(_.name == HeadingAnchors.Anchor) match
          case None    => out ++= safe(html.substring(start.start, end.end))
          case Some(_) =>
            val inside = html.substring(start.end, end.start)
            val isInDiv = divs.isOpenAt(start.start)
            out ++= written(start.group("level"), attributes, inside, isInDiv)
        from(end.end)
      else out.append(html.substring(at)).toString
    from(0)

  /** Whether another heading begins between `start` and `end`. */
  private def isOuter(html: String, start: Int, end: Int): Boolean =
    Inner.matcher(html).region(start, end).find()

  /** The attributes of the heading that is closed last, which MediaWiki takes for those of the
    * first: an outer one, or the last of several.
    */
  private def lastClosed(root: Element): Vector[Attribute] =
    /** `todo` has elements with the outermost heading around each. */
    @tailrec def from(
        todo: List[(Element, Option[Element])],
        last: Option[Element]
    ): Option[Element] =
      todo match
        case Nil                      => last
        case (element, outer) :: rest =>
          val isHeading = Name.matches(element.tag.name)
          val around = outer.orElse(Option.when(isHeading)(element))
          val inside = element.children.collect { case inner: Element => inner -> around }.toList
          from(inside ::: rest, if isHeading then around else last)

    from(List(root -> None), None).toVector
      .flatMap(_.attributes)
      .map(one => Attribute(one.name, CharacterReferences.decoded(one.value)))

  private val Inner = Pattern.compile("(?i)<h[1-6]")
  private val Name = "h[1-6]".r

  private val Start =
    Pattern.compile("""(?i)<h(?<level>[1-6])(?<attributes>(?:[^'">]++|"[^"]*+"|'[^']*+')*+)>""")
  private val End = Pattern.compile("(?i)</h[1-6] *+>")

  private def written(
      level: String,
      attributes: Vector[Attribute],
      inside: String,
      isInDiv: Boolean
  ): String =
    def valueOf(name: String) = attributes.find(_.name == name).map(_.value)
    val isWikitext = valueOf(Headings.Mark).isDefined
    val own = attributes.filterNot(one => Added(one.name))
    val shown = if isWikitext then own else withClass(own)
    val anchor = valueOf(HeadingAnchors.Anchor).filter(_ => valueOf("id").isEmpty)
    val old = valueOf(HeadingAnchors.OldAnchor)
      .fold("")(name => s"<span${id(name)}></span>")
    val all = anchor.fold("")(id) + HtmlAttributes.written(shown)
    val (text, link) = EditLinks.apart(inside)
    val heading = s"<h$level$all>$old$text</h$level>$link"
    if isWikitext && !isInDiv then s"""<div class="mw-heading mw-heading$level">$heading</div>"""
    else heading

  /** Written with its apostrophes. */
  private def id(name: String): String =
    s""" id="${safe(Escaping.html(name))}""""

  /** The stroke that would join the `>` before it is written as a code. */
  private def safe(html: String): String = html.replace("\u0338", "&#x338;")

  private val Added = Set(HeadingAnchors.Anchor, HeadingAnchors.OldAnchor, Headings.Mark)
  private val HtmlHeading = "mw-html-heading"

  private def withClass(attributes: Vector[Attribute]): Vector[Attribute] =
    if attributes.exists(_.name == "class") then
      attributes.map: one =>
        if one.name == "class" then one.copy(value = s"${one.value} $HtmlHeading") else one
    else attributes :+ Attribute("class", HtmlHeading)

  /** Tells whether a place stands in a `<div>` of a heading that the page wrote itself. */
  final private class Divs(html: String):

    // scalafix:off DisableSyntax.var
    /** The next such `<div>`, -1 for none. */
    private var next = if HasClass.matcher(html).find() then html.indexOf(Div) else -1

    /** The end of the last one before the place asked for: the first `</div>` after it. */
    private var end = -1
    // scalafix:on DisableSyntax.var

    /** `at` is never less than the time before. */
    @tailrec def isOpenAt(at: Int): Boolean =
      if next < 0 || next + Div.length > at then end >= at
      else
        if end < next then
          val close = html.indexOf(DivEnd, next)
          end = if close < 0 then html.length else close
        next = html.indexOf(Div, next + 1)
        isOpenAt(at)

  private val DivEnd = "</div>"
  private val Div = "<div class=\"mw-heading"
  private val HasClass = Pattern.compile("class=\"[^\"]*\\bmw-heading\\b[^\"]*\"")
