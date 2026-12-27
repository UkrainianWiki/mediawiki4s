package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.CellRef

/** A column by the name that a person chooses it by. */
private[budget] final case class NamedColumn(at: Int, name: String, heading: String)

/** The row of a table that names its columns. `line` is its place among the lines of the grid. */
private[budget] final class ExpenseHead(
    val line: Int,
    val columns: Vector[NamedColumn]
):

  /** The column of this name, only where there is no doubt which it is. */
  def find(file: String, name: String): Either[ExpenseProblem, Int] =
    columns.filter(_.name == name) match
      case Vector(one)                                    => Right(one.at)
      case Vector() if !columns.exists(_.heading == name) =>
        Left(ExpenseProblem.NoHeading(file, name))
      case _ => Left(ExpenseProblem.HeadingTwice(file, name))

  /** How many of these columns it has by a heading of their own. */
  private def count(names: Vector[String]): Int =
    columns.count(column => column.heading.nonEmpty && names.contains(column.name))

/** How much some rows look like a table: the words of its headings that are known, and how many
  * headings it has.
  */
private[budget] final case class HeadScore(words: Int, width: Int)

private[budget] object HeadScore:

  given Ordering[HeadScore] = Ordering.by(score => (score.words, score.width))

private[budget] object ExpenseHead:

  /** How far down the headings are looked for. */
  val MostAbove: Int = 50

  /** The row that has the most words for columns, two at least; else the first without a figure
    * that is at least half as wide as the widest; else the first.
    */
  def of(grid: ExpenseGrid): ExpenseHead = at(grid, best(grid.lines.take(MostAbove)))

  /** The first row that has the most of these columns; the one that looks like headings where none
    * has any.
    */
  def having(grid: ExpenseGrid, names: Vector[String]): ExpenseHead =
    grid.lines
      .take(MostAbove)
      .indices
      .map(at(grid, _))
      .maxByOption(_.count(names))
      .filter(_.count(names) > 0)
      .getOrElse(of(grid))

  def score(lines: Vector[ExpenseLine]): HeadScore =
    lines.lift(best(lines)).fold(HeadScore(0, 0))(line => HeadScore(words(line), line.cells.size))

  private val FewestWords = 2

  private def best(lines: Vector[ExpenseLine]): Int =
    val known = lines.map(words)
    val most = known.maxOption.getOrElse(0)
    if most >= FewestWords then known.indexOf(most)
    else
      val widest = lines.map(_.cells.size).maxOption.getOrElse(0)
      lines
        .indexWhere(line => line.cells.size + line.cells.size >= widest && !hasFigure(line))
        .max(0)

  private def words(line: ExpenseLine): Int =
    line.cells.values.flatMap(cell => ExpenseWords.column(cell.text)).toSet.size

  private def hasFigure(line: ExpenseLine): Boolean =
    line.cells.values.exists(cell => ExpenseLook.of(cell).isDefined)

  private def at(grid: ExpenseGrid, line: Int): ExpenseHead =
    val headings = grid.columns.map(at => at -> grid.lines(line).cell(at).text)
    val repeated = headings
      .groupMap((_, heading) => heading)((at, _) => at)
      .filter((_, places) => places.sizeIs > 1)
    ExpenseHead(
      line,
      headings.map { (at, heading) =>
        val name =
          if heading.isEmpty then letter(at)
          else
            repeated
              .get(heading)
              .fold(heading)(places => s"$heading (${(places.indexOf(at) + 1).toString})")
        NamedColumn(at, name, heading)
      }
    )

  private def letter(column: Int): String = CellRef(column, 0).text.dropRight(1)
