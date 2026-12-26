package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Decisions, InputFile}
import ua.org.wikimedia.mediawiki4s.tables.{ReadError, Record}

/** The texts of the tables that a person may edit in a spreadsheet program. Some of these put a
  * cell with a comma or a quotation mark in quotation marks, each one inside it doubled, so a cell
  * is read without them; and one that begins with a mark of its own is written in them.
  */
private[published] object KeptCell:

  private val Mark = "\""
  private val Doubled = Mark + Mark

  /** What starts a comment line, where the cell is the first of its row. */
  private val Comment = "#"

  /** `text` on one line, a tab or a line break in it a space. */
  def written(text: String): String =
    val line = Decisions.onOneLine(text)
    if line.startsWith(Mark) || line.startsWith(Comment) then
      Mark + line.replace(Mark, Doubled) + Mark
    else line

  def read(record: Record, column: String): String =
    val cell = InputFile.cell(record, column)
    val inside = cell.stripPrefix(Mark).stripSuffix(Mark)
    val isQuoted = cell.length == inside.length + Doubled.length &&
      !inside.replace(Doubled, "").contains(Mark)
    if isQuoted then inside.replace(Doubled, Mark).trim else cell

  /** A cell that must not be empty. */
  def filled(record: Record, column: String): Either[ReadError, String] =
    Some(read(record, column))
      .filter(_.nonEmpty)
      .toRight(InputFile.problem(record, column, s"no $column"))
