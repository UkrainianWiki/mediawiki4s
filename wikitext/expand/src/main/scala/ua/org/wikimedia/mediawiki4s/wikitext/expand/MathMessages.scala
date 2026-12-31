package ua.org.wikimedia.mediawiki4s.wikitext.expand

/** The messages of MediaWiki's extension Math 1.47 about formulas that it cannot read, in English,
  * taken from its `i18n/en.json`; the extension is under GPL-2.0-or-later.
  */
private[wikitext] object MathMessages:

  /** What each error begins with. */
  val Failure: String = "math_failure"
  val Syntax: String = "math_syntax_error"
  val UnknownFunction: String = "math_unknown_function"
  val Other: String = "math_other_error"

  val English: Map[String, String] = Map(
    Failure -> "Failed to parse",
    Syntax -> "syntax error",
    UnknownFunction -> "unknown function \"$1\"",
    Other -> "Other error: $1"
  )

  val Keys: Vector[String] = English.keys.toVector
