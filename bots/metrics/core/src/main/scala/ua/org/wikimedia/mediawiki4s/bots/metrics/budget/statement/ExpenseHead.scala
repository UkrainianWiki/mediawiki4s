package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef

/** A column by the name that a person chooses it by; its `heading` is empty where it has none. */
private[budget] final case class NamedColumn(at: Int, name: String, heading: String)

/** The columns of a table. `row` has their headings, `None` where there are none. */
private[budget] final class ExpenseHead(val row: Option[Int], val columns: Vector[NamedColumn]):

  /** The column of this name, only where there is no doubt which it is. */
  def find(file: String, name: String): Either[ExpenseProblem, Int] =
    columns.filter(_.name == name) match
      case Vector(one)                                    => Right(one.at)
      case Vector() if !columns.exists(_.heading == name) =>
        Left(ExpenseProblem.NoHeading(file, name))
      case _ => Left(ExpenseProblem.HeadingTwice(file, name))

  /** Whether a line stands below the headings. */
  def hasBelow(line: ExpenseLine): Boolean = row.forall(line.at > _)

private[budget] object ExpenseHead:

  /** How far down the headings are looked for. */
  val MostAbove: Int = 50

  /** That a row has to have to be known for the headings. */
  val FewestWords: Int = 2
  private val Second = 2

  /** The row where a person says that the headings are; none that may be a payment. */
  def told(file: String, grid: ExpenseGrid, head: HeadRow): Either[ExpenseProblem, ExpenseHead] =
    head match
      case HeadRow.Nowhere => Right(lettered(grid))
      case HeadRow.At(row) =>
        for
          line <- grid.lines.find(_.at == row).toRight(ExpenseProblem.NoRow(file, row))
          _ <- Either.cond(!hasFigure(line), (), ExpenseProblem.PaymentRow(file, row))
        yield of(grid, line)

  /** The first of the rows with the most words for columns, two at least, and no date or amount:
    * nothing else is taken for headings, since it may be a payment, or name somebody.
    */
  def known(grid: ExpenseGrid): Option[ExpenseHead] =
    grid.lines
      .take(MostAbove)
      .filterNot(hasFigure)
      .maxByOption(words)
      .filter(words(_) >= FewestWords)
      .map(of(grid, _))

  /** The first of the rows with the most of these columns by a heading of their own, and no date or
    * amount; the one that is [[known]] where none has any.
    */
  def having(grid: ExpenseGrid, names: Vector[String]): Option[ExpenseHead] =
    grid.lines
      .take(MostAbove)
      .filterNot(hasFigure)
      .map(of(grid, _))
      .maxByOption(countIn(_, names))
      .filter(countIn(_, names) > 0)
      .orElse(known(grid))

  /** All columns by their letters. */
  def lettered(grid: ExpenseGrid): ExpenseHead =
    ExpenseHead(None, grid.columns.map(at => NamedColumn(at, letter(at), "")))

  /** How many of these columns a line has as they are written. */
  def count(line: ExpenseLine, names: Vector[String]): Int =
    line.cells.values.count(cell => names.contains(cell.text))

  /** How many sorts of columns the words of a line tell. */
  def words(line: ExpenseLine): Int =
    line.cells.values.flatMap(cell => ExpenseWords.column(cell.text)).toSet.size

  private def countIn(head: ExpenseHead, names: Vector[String]): Int =
    head.columns.count(column => column.heading.nonEmpty && names.contains(column.name))

  /** Whether one of the `names` of columns is a day or a sum, so that all may be a payment's. */
  def areOfPayment(names: Vector[String]): Boolean =
    names.exists(name => isFigure(ExpenseCell.ofText(Placed.replaceFirstIn(name, ""))))

  /** What [[free]] puts after a heading. */
  private val Placed = """ \([0-9]+\)$""".r

  private def hasFigure(line: ExpenseLine): Boolean = line.cells.values.exists(isFigure)

  private def isFigure(cell: ExpenseCell): Boolean =
    ExpenseLook.of(cell).exists(look => look == ExpenseLook.Date || look == ExpenseLook.Amount)

  private def of(grid: ExpenseGrid, line: ExpenseLine): ExpenseHead =
    val headings = grid.columns.map(at => NamedColumn(at, "", line.cell(at).text))
    val once = headings
      .groupBy(_.heading)
      .collect { case (heading, Vector(_)) if heading.nonEmpty => heading }
      .toSet
    val named = headings.foldLeft(Vector.empty[NamedColumn]) { (before, column) =>
      val taken = once ++ before.map(_.name)
      val name =
        if once(column.heading) then column.heading
        else if column.heading.nonEmpty then free(column.heading, 1, taken)
        else
          Some(letter(column.at)).filterNot(taken).getOrElse(free(letter(column.at), Second, taken))
      before :+ column.copy(name = name)
    }
    ExpenseHead(Some(line.at), named)

  /** A name with its place, or the next one where a heading is written so itself. */
  @tailrec
  private def free(name: String, place: Int, taken: Set[String]): String =
    val placed = s"$name (${place.toString})"
    if taken(placed) then free(name, place + 1, taken) else placed

  private def letter(column: Int): String = CellRef(column, 0).text.dropRight(1)
