package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  NotRead,
  Reason,
  SheetFormulas,
  SheetView
}

/** What one table of a sheet gives: a fund, or the revenues of one alone. */
private[budget] final case class BlockRead(
    fund: ReadFund,
    isNamed: Boolean,
    hasTotal: Boolean,
    notRead: Vector[NotRead],
    told: Vector[String]
):

  /** With the table below it, where the two are one fund's: one of them has the revenues alone, or
    * the headings are repeated in the middle of a table.
    */
  def joined(next: BlockRead): Option[BlockRead] =
    val isOneMoney = next.fund.currency.isEmpty || fund.currency.forall(next.fund.currency.contains)
    val isApart = fund.lines.nonEmpty && next.fund.lines.nonEmpty
    val isContinued = isApart && !hasTotal && !next.isNamed
    Option.when(isOneMoney && (!isApart || isContinued)) {
      val main = if next.fund.lines.nonEmpty then next else this
      BlockRead(
        main.fund.copy(
          name = fund.name,
          revenues = fund.revenues ++ next.fund.revenues,
          lines = fund.lines ++ next.fund.lines
        ),
        isNamed,
        main.hasTotal,
        notRead ++ next.notRead,
        told ++ next.told
      )
    }

/** Reads the table of a `head` that has these `rows` below it, `title` the text above it. */
private[budget] final class BudgetBlock(
    sheet: SheetView,
    formulas: SheetFormulas,
    head: BudgetHead,
    rows: Vector[Int],
    title: Option[String]
):

  import BudgetBlock.*

  private val columns = BudgetColumns.of(sheet, head, rows)
  private val reader = BudgetRows(sheet, columns, formulas)

  def read: BlockRead =
    val all = rows.map(reader.read).filterNot(_.isEmpty)
    val explained = all.headOption.filter(isExplanation(_, all.lift(1)))
    val (nameless, named) = all
      .drop(explained.size)
      .partition(row => !row.isNamed && row.typed.isEmpty)
    val parts = sections(LineNumber.settled(named))
    val revenues = read(parts.filter(_.section.contains(Section.Revenues)))
    val expenses = read(parts.filterNot(_.section.contains(Section.Revenues)))
    val total = totalOf(expenses.total)
    BlockRead(
      ReadFund(
        name = head.ownName.orElse(title).getOrElse(sheet.name),
        currency = columns.currency,
        local = columns.local,
        rate = columns.rate,
        revenues = revenues.lines,
        lines = expenses.lines,
        budgeted = total.sum,
        spent = expenses.total.flatMap(_.spent.sum)
      ),
      isNamed = head.ownName.orElse(title).isDefined,
      hasTotal = expenses.total.isDefined,
      notRead = columns.notRead ++ nameless.map(row =>
        NotRead(reader.nameOf(row.row), Reason.Nameless)
      ) ++ named.flatMap(_.notRead),
      told = columns.told ++ explained
        .filterNot(row => row.hasWords && head.form == BudgetForm.FundTemplate)
        .map(row =>
          s"${sheet.name}: row ${row.at}: without a figure, and taken for one that explains the headings"
        ) ++
        unheaded(parts) ++ named.flatMap(_.told) ++ revenues.told ++ expenses.told ++ total.told
    )

  /** Whether the first row says what belongs in the columns. A line has some figure; in a template
    * a first row without any is an explanation too, unless the row below has its type from it.
    */
  private def isExplanation(first: BudgetRow, next: Option[BudgetRow]): Boolean =
    val isOfTemplate = first.typed.isDefined && first.isNamed && next.forall(_.typed.isDefined)
    !first.hasFigure && columns.quantities.nonEmpty &&
    (first.hasWords || (head.form == BudgetForm.FundTemplate && isOfTemplate))

  /** The total of the lines: in a row, or beside them. */
  private def totalOf(row: Option[BudgetRow]): Total =
    val below = row.flatMap(_.budgeted.sum)
    val all = below.toVector ++ columns.side.flatMap(_.sum)
    all.headOption match
      case Some(one) if all.forall(other => (other - one).abs < BudgetRows.Tolerance) =>
        Total(Some(one), None)
      case None => Total(None, None)
      case _    =>
        Total(None, Some(s"${sheet.name}: it has several totals, and which is right is not known"))

  private def unheaded(parts: Vector[Part]): Option[String] =
    parts match
      case first +: rest
          if first.section.isEmpty && first.rows.exists(_.hasSum) &&
            rest.exists(_.section.contains(Section.Expenses)) =>
        Some(
          s"${sheet.name}: ${numbers(first.rows)}: above the heading of the expenses, and read as " +
            "expenses"
        )
      case _ => None

  /** The rows by the headings of the revenues and of the expenses. After the total of the revenues
    * the expenses begin, also without a heading.
    */
  private def sections(rows: Vector[BudgetRow]): Vector[Part] =
    val named = head.of(ColumnRole.Name).map(_.text) ++ title
    val first = Part(named.flatMap(BudgetWords.section).headOption, Vector.empty, None)
    rows
      .foldLeft(Vector(first)) { (before, row) =>
        val part = before.last
        val own = BudgetWords.section(row.name).filter(_ => row.typed.isEmpty)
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

  private def read(parts: Vector[Part]): SectionRead =
    val rows = parts.flatMap(_.rows)
    val overall = rows.filter(row => BudgetWords.isOverall(row.name) && row.hasSum)
    val total = overall
      .findLast(row => BudgetWords.isGrand(row.name))
      .orElse(overall.lastOption)
      .orElse(parts.flatMap(_.heading).lastOption)
    val (above, below) = total.fold((rows, Vector.empty))(of =>
      (rows.filter(_.row < of.row), rows.filter(_.row > of.row))
    )
    // A total may stand above its lines too.
    val (own, others) = if above.exists(_.isNamed) then (above, below) else (below, Vector.empty)
    val placed = BudgetTree.of(own, total.fold(Set.empty)(_.takes))
    val left = others.filter(_.hasSum)
    SectionRead(
      placed.lines,
      total,
      placed.told.map(why => s"${sheet.name}: $why") ++ Option.when(left.nonEmpty)(
        s"${sheet.name}: ${numbers(left)}: below the total, and not read"
      )
    )

private[budget] object BudgetBlock:

  /** Rows of one section, `heading` the row that names it where this has the sum. */
  private final case class Part(
      section: Option[Section],
      rows: Vector[BudgetRow],
      heading: Option[BudgetRow]
  )

  private final case class SectionRead(
      lines: Vector[ReadLine],
      total: Option[BudgetRow],
      told: Vector[String]
  )

  private final case class Total(sum: Option[BigDecimal], told: Option[String])

  private def numbers(rows: Vector[BudgetRow]): String = BudgetTree.rowsOf(rows.map(_.at))
