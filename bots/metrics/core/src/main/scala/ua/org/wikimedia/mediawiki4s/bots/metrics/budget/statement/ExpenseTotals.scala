package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

/** A row that may be an expense, its sum in the fund's currency as it is written, by which a
  * spreadsheet adds it up. `inPlaceOfDay` is what it has where its day should be, `None` for a day,
  * also one that cannot be read; `isLineless` is whether nothing at all stands for its line; and
  * one that `isAside` is no part of the table unless it is a total.
  */
private[budget] final case class MaybeExpense(
    row: ExpenseRow,
    inPlaceOfDay: Option[String],
    isLineless: Boolean,
    isAside: Boolean
):

  /** Whether a word says that it is a total. */
  def isCalledTotal: Boolean =
    inPlaceOfDay.exists(text => Vector(row.written, text).exists(ExpenseWords.hasTotal))

/** The rows of a table; `places` is where each stood among all of them, and `aside` the numbers of
  * those that are no part of it.
  */
private[budget] final case class ExpenseTotals(
    rows: Vector[ExpenseRow],
    places: Vector[Int],
    totals: Vector[ExpenseTotal],
    aside: Vector[Int]
)

/** Finds the rows that add up others: without a day, and with a word for a total, or without a line
  * and with the sum of the rows above, all or those since the total before.
  */
private[budget] object ExpenseTotals:

  /** Less than a cent, since programs keep `0.1` and `0.2` as something close to them. */
  private val Tolerance = BigDecimal("0.005")

  /** Of some rows: their sums, and the number of the first. */
  private final case class Sums(amount: BigDecimal, inFund: BigDecimal, from: Option[Int]):

    def +(row: ExpenseRow): Sums =
      Sums(
        amount + row.amount.getOrElse(0),
        inFund + row.inFund.known.getOrElse(0),
        from.orElse(Some(row.at))
      )

    /** The first of the rows, where these add up to the `row`. */
    def of(row: ExpenseRow): Option[Int] =
      // Where the fund's column is empty, its sum of nothing is that of no row.
      from.filter(_ =>
        row.amount.exists(isNear(_, amount)) ||
          row.inFund.known.exists(sum => sum.signum != 0 && isNear(sum, inFund))
      )

  private val Nothing = Sums(0, 0, None)

  private final case class Found(read: ExpenseTotals, all: Sums, sinceTotal: Sums)

  def of(all: Vector[MaybeExpense]): ExpenseTotals =
    val none = ExpenseTotals(Vector.empty, Vector.empty, Vector.empty, Vector.empty)
    all.zipWithIndex
      .foldLeft(Found(none, Nothing, Nothing)) { case (found, (maybe, at)) =>
        val row = maybe.row
        val from = found.sinceTotal.of(row).orElse(found.all.of(row))
        val isTotal = maybe.isCalledTotal ||
          (maybe.inPlaceOfDay.isDefined && maybe.isLineless && from.isDefined)
        val read = found.read
        if isTotal then
          val total = ExpenseTotal(row.at, row.amount.orElse(row.inFund.known), from)
          found.copy(read = read.copy(totals = read.totals :+ total), sinceTotal = Nothing)
        else if maybe.isAside then found.copy(read = read.copy(aside = read.aside :+ row.at))
        else
          Found(
            read.copy(rows = read.rows :+ row, places = read.places :+ at),
            found.all + row,
            found.sinceTotal + row
          )
      }
      .read

  private def isNear(one: BigDecimal, other: BigDecimal): Boolean = (one - other).abs < Tolerance
