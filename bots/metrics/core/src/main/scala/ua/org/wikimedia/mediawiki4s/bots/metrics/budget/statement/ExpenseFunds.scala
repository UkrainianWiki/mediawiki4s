package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending.WrittenLine

/** The funds that a column of a table names. */
private[budget] object ExpenseFunds:

  /** A note where the `cells` of a column, those of rows with money, name more than one fund, or
    * one beside cells without any, which are one more. They are compared as the names of the funds
    * are; a word for a total is left out.
    */
  def several(heading: String, cells: Vector[ExpenseCell]): Option[ExpenseNote] =
    val (nothing, named) = cells
      .filterNot(cell => cell.isUnclear || ExpenseWords.hasTotal(cell.text))
      .map(cell => WrittenLine(cell.text))
      .partition(_.isNothing)
    val names = named.map(_.key).distinct
    val several = if nothing.isEmpty then names.size else names.size + 1
    Option.when(names.nonEmpty && several > 1)(ExpenseNote.SeveralFunds(heading, several))
