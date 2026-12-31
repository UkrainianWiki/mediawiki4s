package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{CellAmount, LineNumber}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{NotRead, Reason}

/** What the tables of one fund give. */
private[budget] final case class FundRead(
    fund: ReadFund,
    notRead: Vector[NotRead],
    told: Vector[String]
)

/** Reads the `tables` of one fund as one, those of `headings` with their titles as the headings of
  * their lines. `sheet` is told as the place.
  */
private[budget] final class BudgetFund(
    sheet: String,
    name: String,
    tables: Vector[BudgetTable],
    headings: Vector[Title]
):

  import BudgetFund.*

  def read: FundRead =
    val rows = tables.map(rowsOf)
    val settled = LineNumber.settled(rows.flatten).map(row => row.row -> row).toMap
    val parts =
      tables.zip(rows).flatMap((table, own) => table.parts(own.map(of => settled(of.row))))
    val revenues = section(parts.filter(_.section.contains(Section.Revenues)))
    val expenses = section(parts.filterNot(_.section.contains(Section.Revenues)))
    val budgeted = totalOf(expenses.total.flatMap(_.budgeted.sum), tables.flatMap(_.columns.side))
    val spent = totalOf(expenses.total.flatMap(_.spent.sum), tables.flatMap(_.columns.sideSpent))
    val rates = tables.flatMap(_.columns.rate).distinct
    // What stands below the last total without a name is no line, such as a check of it.
    val end = Option.when(expenses.isTotalLast)(expenses.total).flatten
    val nameless = tables.flatMap(table =>
      table.nameless.filter(row => end.forall(row.row < _.row)).map(Nameless(table, _))
    )
    FundRead(
      ReadFund(
        name = name,
        currency = tables.flatMap(_.columns.currency).headOption,
        local = tables.flatMap(_.columns.local).headOption,
        rate = Option(rates).collect { case Vector(one) => one },
        revenues = revenues.placed.lines,
        lines = expenses.placed.lines,
        budgeted = budgeted.sum,
        spent = spent.sum
      ),
      notRead = tables.flatMap(_.columns.notRead) ++
        nameless
          .filter(_.row.hasSum)
          .map(of => NotRead(of.table.nameOf(of.row), Reason.Nameless)) ++
        rows.flatten.flatMap(_.notRead),
      told = tables.flatMap(_.told) ++
        Option.when(rates.sizeIs > 1)(s"$sheet: the tables of $name have several rates") ++
        unheaded(parts) ++ rows.flatten.flatMap(_.told) ++ nameless.flatMap(_.row.told) ++
        revenues.told ++ expenses.told ++ (budgeted.told ++ spent.told).toVector.distinct ++
        unequal("budgeted", _.budgeted, revenues, revenues.total.flatMap(_.budgeted.sum)) ++
        unequal("budgeted", _.budgeted, expenses, budgeted.sum) ++
        unequal("spent", _.spent, revenues, revenues.total.flatMap(_.spent.sum)) ++
        unequal("spent", _.spent, expenses, spent.sum)
    )

  /** What is told of a total that is another than the sum of the lines under none. */
  private def unequal(
      sort: String,
      sumOf: PlacedLines => Option[BigDecimal],
      of: SectionRead,
      total: Option[BigDecimal]
  ): Option[String] =
    for
      sum <- total
      lines <- sumOf(of.placed)
      why <- BudgetTree.differing(sort, sum, lines)
    yield
      val place = of.total.fold("beside the lines")(row => s"row ${row.at}")
      s"$sheet: $place: $why"

  private def rowsOf(table: BudgetTable): Vector[BudgetRow] =
    table.title.filter(headings.contains).map(of => BudgetRow.ofTitle(of.row, of.text)).toVector ++
      table.named

  /** The total of the lines: in a row, or beside them. */
  private def totalOf(below: Option[BigDecimal], side: Vector[CellAmount]): Total =
    // Where a fund has several tables, what stands beside one is that of this one.
    val beside = if below.isDefined && tables.count(_.hasExpenses) > 1 then Vector.empty else side
    val all = below.toVector ++ beside.flatMap(_.sum)
    all.headOption match
      case Some(one) if all.forall(other => (other - one).abs < BudgetRows.Tolerance) =>
        Total(Some(one), None)
      case None => Total(None, None)
      case _    =>
        Total(None, Some(s"$sheet: it has several totals, and which is right is not known"))

  private def unheaded(parts: Vector[Part]): Option[String] =
    parts match
      case first +: rest
          if first.section.isEmpty && first.rows.exists(_.hasSum) &&
            rest.exists(_.section.contains(Section.Expenses)) =>
        Some(
          s"$sheet: ${numbers(first.rows)}: above the heading of the expenses, and read as expenses"
        )
      case _ => None

  private def section(parts: Vector[Part]): SectionRead =
    val rows = parts.flatMap(_.rows)
    val overall = rows.filter(row => BudgetWords.isOverall(row.name) && row.tellsSum)
    val total = overall
      .findLast(row => BudgetWords.isGrand(row.name))
      .orElse(overall.lastOption.filter(isOfAll(rows, overall, _)))
      .orElse(closing(rows, overall))
      .orElse(parts.flatMap(_.heading).lastOption.filter(_ => overall.isEmpty))
    val (above, below) = total.fold((rows, Vector.empty))(of =>
      (rows.filter(_.row < of.row), rows.filter(_.row > of.row))
    )
    // A total may stand above its lines too.
    val isLast = above.exists(_.isNamed)
    val (own, others) = if isLast then (above, below) else (below, Vector.empty)
    val placed = BudgetTree.of(own, total)
    val left = others.filter(_.hasSum)
    SectionRead(
      placed,
      total,
      isLast,
      placed.told.map(why => s"$sheet: $why") ++ Option.when(left.nonEmpty)(
        s"$sheet: ${numbers(left)}: below the total, and not read"
      ) ++ Option.when(total.isEmpty && overall.nonEmpty)(
        s"$sheet: ${numbers(overall)}: totals of which none adds up the others, so the fund has none"
      )
    )

  /** Whether the last total is that of the others above it too, by its formula or by the sums. */
  private def isOfAll(
      rows: Vector[BudgetRow],
      overall: Vector[BudgetRow],
      last: BudgetRow
  ): Boolean =
    val others = overall.filter(_.row < last.row)
    others.isEmpty || takesAll(rows, last, others) ||
    last.sum.exists(isNear(_, BudgetTree.of(rows.filter(_.row < last.row), None).sum))

  /** The row below several totals that adds them up, whatever it is called: `Expenses in USD`. */
  private def closing(rows: Vector[BudgetRow], overall: Vector[BudgetRow]): Option[BudgetRow] =
    val totals = if overall.nonEmpty then overall else rows.filter(row => row.isTotal && row.hasSum)
    totals.lastOption.filter(_ => totals.sizeIs > 1).flatMap { last =>
      val (above, below) = rows.partition(_.row <= last.row)
      val sum = BudgetTree.of(above, None).sum
      // Lines without a total may stand between.
      val sums = below.scanLeft(sum)((sum, row) => sum + row.sum.getOrElse(0))
      below
        .zip(sums)
        .collectFirst {
          case (row, sum)
              if row.number.isEmpty && row.typed.isEmpty && row.hasSum &&
                (takesAll(rows, row, totals) || row.sum.exists(isNear(_, sum))) =>
            row
        }
    }

  private def isNear(one: BigDecimal, other: BigDecimal): Boolean =
    (one - other).abs < BudgetRows.Tolerance

private[budget] object BudgetFund:

  private final case class SectionRead(
      placed: PlacedLines,
      total: Option[BudgetRow],
      isTotalLast: Boolean,
      told: Vector[String]
  )

  private final case class Nameless(table: BudgetTable, row: BudgetRow)

  private final case class Total(sum: Option[BigDecimal], told: Option[String])

  private def numbers(rows: Vector[BudgetRow]): String = BudgetTree.rowsOf(rows.map(_.at))

  /** Whether the formula of a row takes all of the others, or sums that take them. */
  private def takesAll(
      rows: Vector[BudgetRow],
      row: BudgetRow,
      others: Vector[BudgetRow]
  ): Boolean =
    val takes = rows.map(of => of.row -> of.takes).toMap
    @tailrec
    def reached(next: Set[Int], before: Set[Int]): Set[Int] =
      val all = before ++ next
      val more = next.flatMap(takes.getOrElse(_, Set.empty)) -- all
      if more.isEmpty then all else reached(more, all)
    val all = reached(row.takes, Set.empty)
    others.forall(of => all(of.row))
