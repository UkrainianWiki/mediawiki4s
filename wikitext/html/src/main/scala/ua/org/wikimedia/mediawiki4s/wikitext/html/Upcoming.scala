package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.{Matcher, Pattern}

/** Finds the next place of something in a text for places that never go back, each stretch of the
  * text looked at once.
  */
final private[html] class Upcoming(matcher: Matcher, length: Int):

  private var last = -1 // scalafix:ok DisableSyntax.var

  /** The first one from `from` on, the end of the text for none. */
  def from(from: Int): Int =
    if last < from then last = if matcher.find(from) then matcher.start else length
    last

private[html] object Upcoming:

  def of(text: String, pattern: String): Upcoming =
    Upcoming(Pattern.compile(pattern).matcher(text), text.length)
