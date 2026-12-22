package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.lang.Character.UnicodeScript

/** The OpenType script of each character of a text, as the JDK's shaper splits a text into runs: a
  * character of no script of its own (a space, a digit, punctuation, a combining mark) joins the
  * run before it, or the first run after it at the start of a text. A font's kerning is looked up
  * per script and never crosses a change of script.
  */
object ScriptRuns:

  /** The tag of a text of no script, and of a script the measured fonts have no lookups for. */
  val Default: String = "DFLT"

  private val Tags: Map[UnicodeScript, String] = Map(
    UnicodeScript.CYRILLIC -> "cyrl",
    UnicodeScript.LATIN -> "latn",
    UnicodeScript.GREEK -> "grek"
  )

  private val NoScript: Set[UnicodeScript] = Set(UnicodeScript.COMMON, UnicodeScript.INHERITED)

  /** One tag per code point of the text. */
  def tags(codePoints: Vector[Int]): Vector[String] =
    val own = codePoints.map { codePoint =>
      val script = UnicodeScript.of(codePoint)
      Option.unless(NoScript(script))(Tags.getOrElse(script, Default))
    }
    val before = own.scanLeft(Option.empty[String])((previous, tag) => tag.orElse(previous)).tail
    val after = own.scanRight(Option.empty[String])((tag, next) => tag.orElse(next)).init
    before.zip(after).map((previous, next) => previous.orElse(next).getOrElse(Default))
