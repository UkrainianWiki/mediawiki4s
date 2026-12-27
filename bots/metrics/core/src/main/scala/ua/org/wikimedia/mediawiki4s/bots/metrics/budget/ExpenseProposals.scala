package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

/** What each column of a table may be, by the words of its heading and by its values. */
private[budget] object ExpenseProposals:

  import ExpenseColumn.*

  /** The rows from which it is told what a column looks like. */
  private val Looked = 1000

  /** Of five cells four at least: a table may have remarks and totals. */
  private val Share = 5

  private val MostExamples = 3

  private final class Column(
      val of: NamedColumn,
      val cells: Vector[ExpenseCell],
      val look: Option[ExpenseLook]
  ):

    val word: Option[ExpenseColumn] = ExpenseWords.column(of.heading)

  def of(grid: ExpenseGrid): Vector[ExpenseHeading] =
    val head = ExpenseHead.of(grid)
    val lines = grid.lines.drop(head.line + 1)
    val columns = head.columns.map { of =>
      val cells = lines.map(_.cell(of.at))
      Column(of, cells, lookOf(cells))
    }
    val proposed = proposals(columns)
    columns.map { column =>
      val proposal = proposed.get(column.of.at)
      ExpenseHeading(
        column.of.name,
        proposal,
        examples(column, proposal),
        asked(column)
      )
    }

  private def lookOf(cells: Vector[ExpenseCell]): Option[ExpenseLook] =
    val some = cells.iterator.filterNot(_.isEmpty).take(Looked).map(ExpenseLook.of).toVector
    ExpenseLook.values.find { look =>
      val others = some.count(!_.contains(look))
      others < some.size && others * Share <= some.size
    }

  /** By a column's place: the first that has the word and the values for it; a day or an amount
    * without a word where one column alone looks like it.
    */
  private def proposals(columns: Vector[Column]): Map[Int, ExpenseColumn] =
    val byWord = ExpenseColumn.values.toVector
      .flatMap(role =>
        columns
          .find(column => column.word.contains(role) && lookFor(role).forall(column.look.contains))
          .map(_.of.at -> role)
      )
      .toMap
    val byLook = Vector(Date, Amount)
      .filterNot(role => byWord.valuesIterator.contains(role))
      .flatMap(role =>
        columns
          .filter(column => column.look == lookFor(role) && !byWord.contains(column.of.at)) match
          case Vector(one) => Some(one.of.at -> role)
          case _           => None
      )
    byWord ++ byLook

  private def lookFor(role: ExpenseColumn): Option[ExpenseLook] = role match
    case Date            => Some(ExpenseLook.Date)
    case Amount | InFund => Some(ExpenseLook.Amount)
    case Currency        => Some(ExpenseLook.Currency)
    case Year            => Some(ExpenseLook.Year)
    case Line | Fund     => None

  /** Of a column that looks like something only the cells that do: another may hold a name. */
  private def examples(column: Column, proposal: Option[ExpenseColumn]): Vector[String] =
    val isShown = proposal.exists(lookFor(_).isEmpty)
    column.cells.iterator
      .filterNot(_.isEmpty)
      .filter(cell => isShown || (column.look.isDefined && ExpenseLook.of(cell) == column.look))
      .map(_.shown)
      .distinct
      .take(MostExamples)
      .toVector

  private def asked(column: Column): Vector[ExpenseQuestion] =
    val name = column.of.name
    column.look match
      case Some(ExpenseLook.Date) =>
        ExpenseRows.askedOfDates(
          name,
          column.cells,
          ColumnReading(column.cells.map(ExpenseDates.read), None)
        )
      case Some(ExpenseLook.Amount) =>
        val readings = column.cells.map(ExpenseAmounts.read(_, None))
        ExpenseRows.askedOfAmounts(name, column.cells, ColumnReading(readings, None)) ++
          ExpenseRows.askedOfSigns(name, column.cells, readings.map(ExpenseAmounts.sign))
      case _ => Vector.empty
