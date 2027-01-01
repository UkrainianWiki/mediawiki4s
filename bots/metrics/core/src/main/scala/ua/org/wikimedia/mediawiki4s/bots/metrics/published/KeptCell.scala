package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Decisions, InputFile}

/** The texts of the tables that a person may edit in a spreadsheet program, which
  * [[InputFile.kept]] reads.
  */
private[metrics] object KeptCell:

  /** `text` as a cell gives it back: on one line, a tab or a line break in it a space. */
  def line(text: String): String = Decisions.onOneLine(text)

  /** The [[line]] of a `text`. One that begins with a quotation mark is written in such marks,
    * since a reader takes away a pair around a cell.
    */
  def written(text: String): String =
    val line = KeptCell.line(text)
    if line.startsWith("\"") then InputFile.quoted(line) else line

  /** A published name as it is compared: in any case, with any spaces, and without quotation marks
    * around it, since a program that saves a table may have taken them away.
    */
  def key(name: String): String = PublishedText.name(InputFile.unquoted(name))
