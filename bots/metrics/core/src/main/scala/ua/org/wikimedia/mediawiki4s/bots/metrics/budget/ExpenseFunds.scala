package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

/** The funds that a column of a table names. */
private[budget] object ExpenseFunds:

  /** A note where the `cells` of a column, those of rows with money, name more than one fund. They
    * are compared as the names of the funds are; a word for a total is none.
    */
  def several(heading: String, cells: Vector[ExpenseCell]): Option[ExpenseNote] =
    val names = cells
      .filterNot(cell => cell.isUnclear || ExpenseWords.hasTotal(cell.text))
      .map(cell => WrittenLine(cell.text))
      .filterNot(_.isNothing)
      .map(_.key)
      .distinct
    Option.when(names.sizeIs > 1)(ExpenseNote.SeveralFunds(heading, names.size))
