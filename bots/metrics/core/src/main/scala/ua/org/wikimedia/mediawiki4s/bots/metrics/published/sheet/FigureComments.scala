package ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.KeptCell
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.{CellRef, SheetCell}

/** What is written beside the figures of a sheet: each text on one line, put so once, and all of
  * them together within bounds, since a long one on a heading is given to each figure below it.
  */
private[published] final class FigureComments(sheet: SheetView, head: SheetHead):

  private val lines = mutable.HashMap.empty[CellRef, Option[String]]

  // The state of one reading.
  private var left = FigureComments.MostLetters // scalafix:ok DisableSyntax.var

  /** Whether some are left out. */
  def isSpent: Boolean = left < 0

  /** The comments of a cell and its row's name, what the sheet's own comments say on the row, and
    * the comment of the column's heading.
    */
  def of(at: CellRef): Option[String] =
    val own = head.comments.map(column => CellRef(column, at.row)).filterNot(sheet.isBlank)
    val all = (line(at, _.comment).toVector ++
      line(at.copy(column = head.names), _.comment) ++
      own.flatMap(line(_, cell => Some(cell.value))) ++
      line(at.copy(row = head.row), _.comment)).distinct
    // Nothing is taken away once they are spent, however many follow.
    if !isSpent then left -= all.map(_.length).sum
    Option.when(!isSpent && all.nonEmpty)(all.mkString(" "))

  private def line(at: CellRef, text: SheetCell => Option[String]): Option[String] =
    lines.getOrElseUpdate(
      at,
      sheet.cell(at).flatMap(text).map(KeptCell.line).filterNot(_.isBlank)
    )

private[published] object FigureComments:

  private val MostLetters = 10_000_000
