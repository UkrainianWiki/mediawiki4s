package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

/** What each column of a table may be, by the words of its heading and by its values. */
private[budget] object ExpenseProposals:

  import ExpenseColumn.*

  /** The rows from which it is told what a column looks like. */
  private val Looked = 1000

  private val MostExamples = 3

  private final class Column(
      val of: NamedColumn,
      val cells: Vector[ExpenseCell],
      val look: Option[ExpenseLook]
  ):

    val word: Option[ExpenseColumn] = ExpenseWords.column(of.heading)

  /** Where nobody told of a `head` and none is known, the columns by their letters. */
  def of(
      file: String,
      grid: ExpenseGrid,
      head: Option[HeadRow]
  ): Either[ExpenseProblem, ExpenseHeadings] =
    head match
      case Some(told) =>
        ExpenseHead
          .told(file, grid, told)
          .map(of => ExpenseHeadings(head, grid.separator, headings(grid, of)))
      case None =>
        val known = ExpenseHead.known(grid)
        Right(
          ExpenseHeadings(
            known.flatMap(_.row).map(HeadRow.At(_)),
            grid.separator,
            headings(grid, known.getOrElse(ExpenseHead.lettered(grid)))
          )
        )

  private def headings(grid: ExpenseGrid, head: ExpenseHead): Vector[ExpenseHeading] =
    val lines = grid.lines.filter(head.hasBelow)
    val columns = head.columns.map { of =>
      val cells = lines.map(_.cell(of.at))
      Column(of, cells, lookOf(cells))
    }
    val proposed = proposals(columns)
    // One column alone has the payments: where it is known, nothing is asked of another.
    val paid = proposed.collectFirst { case (at, Amount) => at }
    def mayBePaid(at: Int): Boolean = paid.fold(!proposed.contains(at))(_ == at)
    columns.map { column =>
      val proposal = proposed.get(column.of.at)
      ExpenseHeading(
        column.of.name,
        proposal,
        examples(column, proposal),
        asked(column, mayBePaid(column.of.at))
      )
    }

  /** What half of the cells at least look like: a table may have remarks, totals and balances. */
  private def lookOf(cells: Vector[ExpenseCell]): Option[ExpenseLook] =
    val some = cells.iterator.filterNot(_.isBlank).take(Looked).map(ExpenseLook.of).toVector
    ExpenseLook.values.find { look =>
      val same = some.count(_.contains(look))
      same > 0 && same + same >= some.size
    }

  /** By a column's place: the first that has the word and the values for it; a day or an amount
    * without a word where one column alone looks like it. Of several with a word for amounts none
    * is proposed: a bank tells one in the currency of the payment, and one in that of the account.
    */
  private def proposals(columns: Vector[Column]): Map[Int, ExpenseColumn] =
    def withWord(role: ExpenseColumn): Vector[Column] =
      columns.filter(column =>
        column.word.contains(role) && lookFor(role).forall(column.look.contains)
      )
    val byWord = ExpenseColumn.values.toVector
      .flatMap(role =>
        withWord(role).headOption
          .filterNot(_ => role == Amount && withWord(role).sizeIs > 1)
          .map(_.of.at -> role)
      )
      .toMap
    val byLook = Vector(Date, Amount)
      .filter(withWord(_).isEmpty)
      .flatMap(role =>
        columns
          .filter(column => column.look == lookFor(role) && !byWord.contains(column.of.at)) match
          case Vector(one) => Some(one.of.at -> role)
          case _           => None
      )
    byWord ++ byLook

  private def lookFor(role: ExpenseColumn): Option[ExpenseLook] = role match
    case Date                       => Some(ExpenseLook.Date)
    case Amount | InFund | Received => Some(ExpenseLook.Amount)
    case Currency                   => Some(ExpenseLook.Currency)
    case Year                       => Some(ExpenseLook.Year)
    case Line | Fund                => None

  /** Of a column that looks like something only the cells that do: another may hold a name. */
  private def examples(column: Column, proposal: Option[ExpenseColumn]): Vector[String] =
    val isShown = proposal.exists(lookFor(_).isEmpty)
    column.cells.iterator
      .filterNot(_.text.isEmpty)
      .filter(cell => isShown || (column.look.isDefined && ExpenseLook.of(cell) == column.look))
      .map(_.shown)
      .distinct
      .take(MostExamples)
      .toVector

  private def asked(column: Column, mayBePaid: Boolean): Vector[ExpenseQuestion] =
    column.look match
      case Some(ExpenseLook.Date) =>
        DateSeries(column.of.name, column.cells, None, None).asked
      case Some(ExpenseLook.Amount) =>
        val amounts = AmountSeries(column.of.name, column.cells, None)
        amounts.asked ++
          Option.when(mayBePaid)(column.cells.indices.toVector).flatMap(amounts.askedOfSigns)
      case _ => Vector.empty
