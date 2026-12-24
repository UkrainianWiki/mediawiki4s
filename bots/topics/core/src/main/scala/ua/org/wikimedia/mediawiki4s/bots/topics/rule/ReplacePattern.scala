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

  /** The first such construct of `pattern`, which `java.util.regex` compiles; escapes, quoted parts
    * and character classes are stepped over.
    */
  def refused(pattern: String): Option[String] =
    val text = RegexText(pattern)
    @tailrec def from(at: Int): Option[String] =
      if at >= pattern.length then None
      else
        pattern.charAt(at) match
          case '\\' =>
            pattern.lift(at + 1).filter((Boundaries ++ BackReferences).contains) match
              case Some(c) => Some(s"\\$c")
              case None    => from(text.afterEscape(at))
          case '[' => from(text.afterClass(at))
          case '(' =>
            group(at) match
              case None  => from(at + 1)
              case found => found
          case _ => from(at + 1)

    def group(at: Int): Option[String] =
      Lookarounds
        .find(pattern.startsWith(_, at))
        .orElse {
          pattern
            .lift(at + FlagStart.length)
            .filter(c => pattern.startsWith(FlagStart, at) && Flags.contains(c))
            .map(c => s"$FlagStart$c")
        }

    from(0)
