package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.Held
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Limits, Marks, Notices, Tag}

/** The HTML that was set aside behind marks, so that no step of the parser reads it (`StripState`).
  * It is put back in two times: that of `<nowiki>` last. `known` has that of the tags that were
  * read while the page was expanded.
  */
final private[html] class SetAside(
    marks: Marks,
    limits: Limits,
    notices: Notices,
    attributes: AttributeFilter,
    known: Tag => Option[String]
):

  private val core = CoreTags(attributes, marks.replaced(_)(_ => Some("")), marks.source)
  private val limitsPassed = mutable.LinkedHashSet.empty[String]
  private val made = mutable.HashMap.empty[Tag, TagHtml]

  /** How much has been put back. */
  private var bytes = 0L // scalafix:ok DisableSyntax.var

  /** The limits that were passed, by their names in [[Limits]]. */
  def passed: Vector[String] = limitsPassed.toVector

  /** `text` with all but the insides of `<nowiki>` put back. */
  def general(text: String): String = putBack(text, isLast = false, 0)

  def nowiki(text: String): String = putBack(text, isLast = true, 0)

  def all(text: String): String = nowiki(general(text))

  /** Like MediaWiki it stops at what is too deep in one another, or too much together. */
  private def putBack(text: String, isLast: Boolean, depth: Int): String =
    marks.replaced(text): held =>
      Some(htmlOf(held))
        .filter(_.isLast == isLast)
        .map: found =>
          if depth >= limits.unstripDepth then
            notice("unstrip-depth-warning", limits.unstripDepth.toLong, "unstripDepth")
          else if bytes > limits.unstripBytes then tooMuch
          else
            bytes += Escaping.bytes(found.html)
            if bytes > limits.unstripBytes then tooMuch
            else putBack(found.html, isLast, depth + 1)

  /** What is too much once stays so: nothing after that is measured. */
  private def tooMuch: String = notice("unstrip-size-warning", limits.unstripBytes, "unstripBytes")

  private def htmlOf(held: Held): TagHtml = held match
    case Held.OfTag(tag)   => htmlOf(tag)
    case Held.OfItem(html) => TagHtml(html, isLast = false)

  private def htmlOf(tag: Tag): TagHtml =
    known(tag) match
      case Some(html) => TagHtml(html, isLast = false)
      case None       => made.getOrElseUpdate(tag, core.html(tag))

  private def notice(key: String, limit: Long, name: String): String =
    limitsPassed += name
    s"<span class=\"error\">${notices.text(key, limit.toString)}</span>"
