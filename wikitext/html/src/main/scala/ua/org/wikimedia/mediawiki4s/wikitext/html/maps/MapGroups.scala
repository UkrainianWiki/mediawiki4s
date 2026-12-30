package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import ua.org.wikimedia.mediawiki4s.wikitext.expand.Php

/** Reads the names of groups of maps (`MapTagArgumentValidator::parseGroups`). */
private[maps] object MapGroups:

  /** `value` when it is the name of a group. */
  def name(value: String): Option[String] = Option.when(isName(value))(value)

  /** The names in `value`, none for one that is empty or `0`; `None` when it is no list of names.
    */
  def list(value: String): Option[Vector[String]] =
    if value.isEmpty then Some(Vector.empty)
    else
      val parts = value.split(",", -1).toVector
      val last = parts.size - 1
      val areNames = parts.zipWithIndex.forall: (part, n) =>
        val begun = if n == 0 then part else part.dropWhile(isBlank)
        isName(if n == last then begun else withoutBlanksAtEnd(begun))
      Option.when(areNames)(if value == "0" then Vector.empty else parts.map(Php.trimmed))

  /** A space may stand in a name, other blanks only beside a comma. */
  private def withoutBlanksAtEnd(text: String): String =
    val end = text.lastIndexWhere(!isBlank(_)) + 1
    // One that is all spaces is a name still.
    if end == 0 then text.takeWhile(_ == ' ') else text.take(end)

  private def isName(text: String): Boolean = Name.matches(text)

  private def isBlank(char: Char): Boolean = Blank.matches(char.toString)

  /** `\w` and `\s` of PCRE for texts of Unicode. */
  private val Name = "[\\p{L}\\p{N}_ ]++".r
  private val Blank = "[\\s\\x{85}\\p{Z}]".r
