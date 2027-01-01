package ua.org.wikimedia.mediawiki4s.wikitext.html

import java.util.regex.Pattern

/** Keeps the blanks of French punctuation, as in `a ?` and `« a »`, from breaking a line. */
private[html] object FrenchSpaces:

  /** `text` with codes of such blanks (`Sanitizer::armorFrenchSpaces`). */
  def armoured(text: String): String =
    if text.indexOf(' ') < 0 || !text.exists(isMark) then text
    else
      val before = Before.matcher(text).replaceAll(Code)
      After.matcher(before).replaceAll("$1" + Code)

  private def isMark(char: Char): Boolean = "?:;!%»›«‹".indexOf(char) >= 0

  private val Code = "&#160;"
  private val Before = Pattern.compile(" (?=[?:;!%»›](?![\\p{L}\\p{N}_]))")
  private val After = Pattern.compile("(?<![\\p{L}\\p{N}_])([«‹]) ")
