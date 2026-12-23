package ua.org.wikimedia.mediawiki4s.tables.csv

/** A spreadsheet's formulas kept out of a CSV text cell, as wlxjury's exports do: a text that a
  * spreadsheet would read as a formula gets a leading `'`, which shows it as text.
  */
object Formulas:

  /** A text starting with one of these is a formula to a spreadsheet. */
  val Starts: Set[Char] = Set('=', '+', '-', '@', '\t', '\r')

  private val AfterBlanks = Set('=', '+', '-', '@')
  private val Numeric = "-?\\d+(\\.\\d+)?".r
  private val Quote = "'"

  /** `text` with a `'` before it when a spreadsheet would read it as a formula: it starts with one
    * of [[Starts]], or with blanks and then `=`, `+`, `-` or `@`; a number (`-5`, `3.25`) is kept
    * as it is.
    */
  def neutralised(text: String): String =
    val formula = text.headOption.exists(Starts) ||
      text.dropWhile(_.isWhitespace).headOption.exists(AfterBlanks)
    if formula && !Numeric.matches(text) then Quote + text else text
