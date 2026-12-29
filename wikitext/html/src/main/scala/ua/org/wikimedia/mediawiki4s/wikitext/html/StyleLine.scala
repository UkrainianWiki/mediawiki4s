package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.wikitext.expand.filter.Attributes

/** A line of nothing but `<style>…</style>` and `<link>`, which stands in no paragraph and ends
  * none.
  */
private[html] object StyleLine:

  def matches(line: String): Boolean =
    val first = afterLinks(line, 0)
    if first == line.length then line.nonEmpty
    else
      val style = Style.matcher(line).region(first, line.length)
      // A style may hold what looks like its end, so the last one counts.
      val end = Attributes.lowered(line).lastIndexOf(StyleEnd)
      style.lookingAt() && end >= style.end &&
      afterLinks(line, afterBlanks(line, end + StyleEnd.length)) == line.length

  private val StyleEnd = "</style>"
  private val Style = Pattern.compile("(?i)<style\\b[^>]*+>")
  private val Link = Pattern.compile("(?i)<link\\b[^>]*+>\\s*+")

  /** Where the links that stand in a row from `at` end. */
  private def afterLinks(line: String, at: Int): Int =
    val link = Link.matcher(line)
    @tailrec def from(place: Int): Int =
      if link.region(place, line.length).lookingAt() then from(link.end) else place
    from(at)

  @tailrec private def afterBlanks(line: String, at: Int): Int =
    if at < line.length && " \t\n\u000b\f\r".indexOf(line.charAt(at)) >= 0 then
      afterBlanks(line, at + 1)
    else at
