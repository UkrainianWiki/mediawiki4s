package ua.org.wikimedia.mediawiki4s.wikitext

import java.util.regex.Pattern

/** Patterns that find any of many words. A word is tried only where a character stands by which one
  * of them begins, since trying each word at each character would be most of the work on a page.
  */
private[wikitext] object AnyOf:

  /** Finds the first of `words` that stands at a place. */
  def apply(words: Vector[String]): String =
    if words.isEmpty then "(?!)"
    else s"${startOf(words)}(?:${words.map(Pattern.quote).mkString("|")})"

  /** Looks ahead for a character by which one of `words` begins. */
  def startOf(words: Vector[String]): String =
    if words.isEmpty then "(?!)"
    else if words.exists(_.isEmpty) then ""
    else
      val first = words.map(word => Character.toString(word.codePointAt(0))).distinct
      s"(?=[${first.map(Pattern.quote).mkString}])"
