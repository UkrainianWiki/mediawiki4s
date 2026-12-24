package ua.org.wikimedia.mediawiki4s.bots.topics.rule

import scala.annotation.tailrec

/** What a pattern of `REPLACE` may not hold: whatever can match nothing inside a text, where Jena
  * and `java.util.regex` replace differently, and inline flags, which change what the rest means. A
  * back-reference is among the first: with an atomic group or a possessive quantifier, `(?>$|())\1`
  * does not match the empty text and matches nothing inside another.
  */
private[rule] object ReplacePattern:

  /** Lookarounds, and the escapes of the boundaries and of the last match's end. */
  private val Lookarounds = Vector("(?=", "(?!", "(?<=", "(?<!")
  private val Boundaries = Set('b', 'B', 'G')

  /** The escapes of what a group matched before: `\1` to `\9` and `\k<name>`. */
  private val BackReferences = ('1' to '9').toSet + 'k'

  private val FlagStart = "(?"
  private val Flags = "idmsuxU-"

  private val QuoteStart = 'Q'
  private val QuoteEnd = "\\E"

  /** `\c` takes the character after it too. */
  private val Control = 'c'
  private val EscapeLength = 2
  private val ControlLength = 3

  /** The first such construct of `pattern`, which `java.util.regex` compiles; escapes, quoted parts
    * and character classes are stepped over.
    */
  def refused(pattern: String): Option[String] =
    @tailrec def from(at: Int, classes: Int): Option[String] =
      if at >= pattern.length then None
      else
        pattern.charAt(at) match
          case '\\' =>
            val next = pattern.lift(at + 1)
            next match
              case Some(c) if classes == 0 && (Boundaries ++ BackReferences).contains(c) =>
                Some(s"\\$c")
              case Some(QuoteStart) =>
                val end = pattern.indexOf(QuoteEnd, at + EscapeLength)
                if end < 0 then None else from(end + QuoteEnd.length, classes)
              case Some(Control) => from(at + ControlLength, classes)
              case _             => from(at + EscapeLength, classes)
          case '['                 => from(at + 1, classes + 1)
          case ']' if classes > 0  => from(at + 1, classes - 1)
          case '(' if classes == 0 =>
            group(at) match
              case None  => from(at + 1, classes)
              case found => found
          case _ => from(at + 1, classes)

    def group(at: Int): Option[String] =
      Lookarounds
        .find(pattern.startsWith(_, at))
        .orElse {
          pattern
            .lift(at + FlagStart.length)
            .filter(c => pattern.startsWith(FlagStart, at) && Flags.contains(c))
            .map(c => s"$FlagStart$c")
        }

    from(0, 0)
