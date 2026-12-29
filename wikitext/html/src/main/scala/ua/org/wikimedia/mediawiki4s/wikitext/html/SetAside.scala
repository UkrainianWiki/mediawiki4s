package ua.org.wikimedia.mediawiki4s.wikitext.html

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.Held
import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.AttributeFilter
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Escaping, Limits, Marks, Notices, Tag}

/** The HTML that was set aside behind marks, so that no step of the parser reads it (`StripState`).
  * It is put back in two times: that of `<nowiki>` last. `known` has that of the tags that were
  * read while the page was expanded, which may be long and is made only where it is put.
  */
final private[html] class SetAside(
    marks: Marks,
    limits: Limits,
    notices: Notices,
    attributes: AttributeFilter,
    known: Tag => Option[() => String]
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
      htmlOf(held, isLast)
        .map: made =>
          if depth >= limits.unstripDepth then
            notice("unstrip-depth-warning", limits.unstripDepth.toLong, "unstripDepth")
          else if bytes > limits.unstripBytes then tooMuch
          else
            val html = made()
            bytes += Escaping.bytes(html)
            if bytes > limits.unstripBytes then tooMuch
            else putBack(html, isLast, depth + 1)

  /** What is too much once stays so: nothing after that is measured. */
  private def tooMuch: String = notice("unstrip-size-warning", limits.unstripBytes, "unstripBytes")

  /** What gives the HTML of `held`, when it is put back at this time. */
  private def htmlOf(held: Held, isLast: Boolean): Option[() => String] = held match
    case Held.OfItem(html, comesLast) => Option.when(comesLast == isLast)(() => html)
    case Held.OfHeading(_)            => Option.unless(isLast)(() => "")
    case Held.OfTag(tag)              =>
      known(tag) match
        case Some(html) => Option.unless(isLast)(html)
        case None       =>
          val found = made.getOrElseUpdate(tag, core.html(tag))
          Option.when(found.isLast == isLast)(() => found.html)

  private def notice(key: String, limit: Long, name: String): String =
    limitsPassed += name
    s"<span class=\"error\">${notices.text(key, limit.toString)}</span>"
