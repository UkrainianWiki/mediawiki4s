package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

/** Finds its way through a pattern that `java.util.regex` compiles, as Java 21 reads it: what an
  * escape, a quoted part or a character class takes, and what stands after it.
  */
private[rule] final class RegexText(pattern: String):
  import RegexText.*

  /** The place after the escape that starts at `at`, the whole of a part quoted by `\Q`. */
  def afterEscape(at: Int): Int =
    pattern.lift(at + 1) match
      case Some('Q')                                   => after(QuoteEnd, at + EscapeLength)
      case Some('c')                                   => at + ControlLength
      case _ if pattern.startsWith(GraphemeBounds, at) => at + GraphemeBounds.length
      case Some(c) if Braced(c) && braceAfter(at)      => after("}", at)
      case _                                           => at + EscapeLength

  /** The place after the character class that starts at `at`, and after those in it. */
  def afterClass(at: Int): Int =
    @tailrec def from(at: Int, depth: Int): Int =
      if depth == 0 || at >= pattern.length then at
      else
        pattern.charAt(at) match
          case '\\' => from(afterEscape(at), depth)
          case '['  => from(inside(at), depth + 1)
          case ']'  => from(at + 1, depth - 1)
          case _    => from(at + 1, depth)
    from(inside(at), 1)

  /** Where the class that starts at `at` can first end: a `]` right after `[` or `[^` is one of its
    * characters, also after a quoted part with nothing in it.
    */
  private def inside(at: Int): Int =
    @tailrec def first(at: Int): Int =
      if pattern.startsWith(EmptyQuote, at) then first(at + EmptyQuote.length)
      else if pattern.lift(at).contains(']') then at + 1
      else at
    first(if pattern.startsWith(Negated, at) then at + Negated.length else at + 1)

  private def braceAfter(at: Int): Boolean = pattern.lift(at + EscapeLength).contains('{')

  private def after(mark: String, at: Int): Int =
    val found = pattern.indexOf(mark, at)
    if found < 0 then pattern.length else found + mark.length

private[rule] object RegexText:

  private val QuoteEnd = "\\E"

  /** A quoted part that is empty matches nothing. */
  val EmptyQuote: String = "\\Q\\E"

  /** The boundary of what a reader takes for one character. */
  val GraphemeBounds: String = "\\b{g}"

  /** How a class of all but its characters starts. */
  private val Negated = "[^"

  /** The escapes that may name something in braces, as `\x{61}` does. */
  private val Braced = Set('x', 'p', 'P', 'N')

  private val EscapeLength = 2

  /** `\c` takes the character after it too. */
  private val ControlLength = 3
