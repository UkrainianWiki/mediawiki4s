package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

/** The rows of a table without its totals; `places` is where each stood among all of them. */
private[budget] final case class ExpenseTotals(
    rows: Vector[ExpenseRow],
    places: Vector[Int],
    totals: Vector[ExpenseTotal]
)

/** Finds the rows that add up others: without a day, and with a word for a total, or without a line
  * and with the sum of the rows above, all or those since the total before.
  */
private[budget] object ExpenseTotals:

  /** Less than a cent, since programs keep `0.1` and `0.2` as something close to them. */
  private val Tolerance = BigDecimal("0.005")

  /** Of some rows: their sums, and how many they are. */
  private final case class Sums(amount: BigDecimal, inFund: BigDecimal, rows: Int):

    def +(row: ExpenseRow): Sums =
      Sums(amount + row.amount.getOrElse(0), inFund + row.inFund.getOrElse(0), rows + 1)

    def isOf(row: ExpenseRow): Boolean =
      // Where the fund's column is empty, its sum of nothing is that of no row.
      rows > 0 && (row.amount.exists(isNear(_, amount)) ||
        row.inFund.exists(sum => sum.signum != 0 && isNear(sum, inFund)))

  private val Nothing = Sums(0, 0, 0)

  private final case class Found(read: ExpenseTotals, all: Sums, sinceTotal: Sums)

  /** `inPlaceOfDay` is what the row at a place has where its day should be, `None` for a day, also
    * one that cannot be read.
    */
  def of(all: Vector[ExpenseRow], inPlaceOfDay: Int => Option[String]): ExpenseTotals =
    val none = Found(ExpenseTotals(Vector.empty, Vector.empty, Vector.empty), Nothing, Nothing)
    all.zipWithIndex
      .foldLeft(none) { case (found, (row, at)) =>
        val isSum = found.sinceTotal.isOf(row) || found.all.isOf(row)
        val isTotal = inPlaceOfDay(at).exists(text =>
          Vector(row.written, text).exists(ExpenseWords.hasTotal) || (row.written.isEmpty && isSum)
        )
        val read = found.read
        if isTotal then
          val total = ExpenseTotal(row.at, row.amount.orElse(row.inFund), isSum)
          found.copy(read = read.copy(totals = read.totals :+ total), sinceTotal = Nothing)
        else
          Found(
            read.copy(rows = read.rows :+ row, places = read.places :+ at),
            found.all + row,
            found.sinceTotal + row
          )
      }
      .read

  private def isNear(one: BigDecimal, other: BigDecimal): Boolean = (one - other).abs < Tolerance
