package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.{SheetFormulas, SheetView}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef

/** A text alone in its row, above the headings of a table. */
private[budget] final case class Title(row: Int, text: String):

  /** Whether it names something, and does not only say that revenues or expenses follow. */
  def isName: Boolean = BudgetWords.sectionOfHeading(text).isEmpty

/** The rows of one section, `heading` the row that names it where this has the sum. */
private[budget] final case class Part(
    section: Option[Section],
    rows: Vector[BudgetRow],
    heading: Option[BudgetRow]
)

/** One table of a sheet: a `head` with these `rows` below it and its `title` above. */
private[budget] final class BudgetTable(
    sheet: SheetView,
    formulas: SheetFormulas,
    val head: BudgetHead,
    rows: Vector[Int],
    val title: Option[Title],
    above: MoneyAbove
):

  val columns: BudgetColumns = BudgetColumns.of(sheet, formulas, head, rows, above)

  private val reader = BudgetRows(sheet, columns, formulas)

  private val all: Vector[BudgetRow] = rows.map(reader.read)

  private val explained: Option[BudgetRow] =
    val some = all.filterNot(_.isEmpty)
    some.headOption.filter(isExplanation(_, some.lift(1)))

  /** The rows that have a name, a number or a type. */
  val named: Vector[BudgetRow] = all
    .filter(row => row.isNamed || row.typed.isDefined)
    .filterNot(row => explained.exists(_.row == row.row))

  /** Those that have none, and something that is to be told. */
  val nameless: Vector[BudgetRow] = all
    .filter(row => !row.isNamed && row.typed.isEmpty && (row.hasSum || row.told.nonEmpty))
    .filterNot(row => explained.exists(_.row == row.row))

  /** The place of a row's name. */
  def nameOf(row: BudgetRow): String = reader.nameOf(row.row)

  /** What is told of the table but for its lines. */
  val told: Vector[String] = columns.told ++ explained
    .filterNot(isPlainly)
    .map(row =>
      s"${sheet.name}: row ${row.at}: without a figure, and taken for one that explains the headings"
    )

  /** The sections of its `rows`, which are the named ones. After the total of the revenues the
    * expenses begin, also without a heading.
    */
  def parts(rows: Vector[BudgetRow]): Vector[Part] =
    val names = head.of(ColumnRole.Name).map(_.text) ++ title.map(_.text)
    val first = Part(names.flatMap(BudgetWords.sectionOfHeading).headOption, Vector.empty, None)
    rows
      .foldLeft(Vector(first)) { (before, row) =>
        val part = before.last
        // With a sum `Expenses in USD` may be the total of all.
        val named =
          if row.isAlone then BudgetWords.sectionOfHeading(row.name)
          else BudgetWords.section(row.name)
        val own = named.filter(_ => row.typed.isEmpty)
        val isOfRevenues = BudgetWords.isOverall(row.name) && part.rows.nonEmpty &&
          BudgetWords
            .sectionOfTotal(row.name)
            .orElse(part.section)
            .contains(Section.Revenues)
        val more = part.copy(rows = part.rows :+ row)
        if own.isDefined then before :+ Part(own, Vector.empty, Some(row).filter(_.hasSum))
        else if isOfRevenues then
          before.init ++ Vector(
            more.copy(section = Some(Section.Revenues)),
            Part(None, Vector.empty, None)
          )
        else before.init :+ more
      }
      .filter(part => part.rows.nonEmpty || part.heading.isDefined)

  private val own: Vector[Part] = parts(named)

  val isEmpty: Boolean = own.forall(_.rows.isEmpty)

  private val expenses: Vector[Part] = own.filterNot(_.section.contains(Section.Revenues))

  val hasExpenses: Boolean = expenses.exists(_.rows.nonEmpty)

  /** The totals of its expenses. */
  val totals: Vector[BudgetRow] =
    expenses.flatMap(_.rows).filter(row => BudgetWords.isOverall(row.name) && row.tellsSum)

  val hasTotal: Boolean = totals.nonEmpty || expenses.exists(_.heading.isDefined)

  /** Whether it has a name of its own, as each of several funds. */
  val isNamed: Boolean = head.ownName.isDefined || title.exists(_.isName)

  /** Whether the first row says what belongs in the columns. A line has some figure; in a template
    * a first row without any is an explanation too, unless the row below has its type from it.
    */
  private def isExplanation(first: BudgetRow, next: Option[BudgetRow]): Boolean =
    val isOfTemplate = first.typed.isDefined && first.isNamed && next.forall(_.typed.isDefined)
    !first.hasFigure && columns.quantities.nonEmpty &&
    (first.hasWords || (isTemplate && isOfTemplate))

  private def isTemplate: Boolean = head.form == BudgetForm.FundTemplate

  /** Whether an explanation cannot be a line: a template's has words for all figures, and a type
    * that stands nowhere else, among those to choose from neither.
    */
  private def isPlainly(row: BudgetRow): Boolean =
    isTemplate && row.isExplained && row.typed.exists { typed =>
      sheet.rows.iterator
        .flatMap((at, columns) => columns.iterator.map(CellRef(_, at)))
        .filter(_.row != row.row)
        .forall(at => sheet.text(at).trim != typed)
    }
