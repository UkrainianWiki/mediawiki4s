package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import java.util.Locale

/** Text for a terminal. What comes from a wiki, a rulebook or the command line may hold characters
  * that move the cursor or turn the direction of writing, so that a line reads as what it is not:
  * control, format, separator, private-use, unassigned and lone-surrogate code points are written
  * as `\\u001b`, a supplementary one as its two units. A backslash stays as it is, since the text
  * may be a command to copy.
  */
private[cli] object Shown:

  private val LineBreak = '\n'

  /** `text`, which may be of several lines. */
  def lines(text: String): String = escaped(text, cp => cp != LineBreak && hidden(cp))

  /** `text` as a part of a line: its line breaks are escaped too. */
  def line(text: String): String = escaped(text, hidden)

  private def escaped(text: String, hides: Int => Boolean): String =
    if !text.codePoints().anyMatch(cp => hides(cp)) then text
    else
      val out = StringBuilder()
      text.codePoints().forEach { cp =>
        val units = Character.toString(cp)
        if hides(cp) then units.foreach(c => out ++= escape(c)) else out ++= units
      }
      out.toString

  private def escape(unit: Char): String = "\\u%04x".formatLocal(Locale.ROOT, unit.toInt)

  private def hidden(cp: Int): Boolean =
    Character.getType(cp) match
      case Character.CONTROL | Character.FORMAT | Character.LINE_SEPARATOR |
          Character.PARAGRAPH_SEPARATOR | Character.UNASSIGNED | Character.PRIVATE_USE |
          Character.SURROGATE =>
        true
      case _ => false
