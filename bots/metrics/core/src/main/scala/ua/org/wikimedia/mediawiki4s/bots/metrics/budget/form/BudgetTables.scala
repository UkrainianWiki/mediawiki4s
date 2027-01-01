package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import scala.math.BigDecimal.RoundingMode

/** The tables of one fund; `isUnsure` tells that its revenues may be those of the fund above. */
private[budget] final case class FundTables(tables: Vector[BudgetTable], isUnsure: Boolean)

/** Finds which tables of a sheet are one fund's. A sum below that adds up lines of several makes
  * them one, as programmes that have a table each; else a fund has its revenues and then its
  * expenses, up to their total.
  */
private[budget] object BudgetTables:

  def funds(tables: Vector[BudgetTable]): Vector[FundTables] =
    val linked = linkedToAbove(tables)
    val lastExpenses = tables.lastIndexWhere(_.hasExpenses)
    tables.zipWithIndex.foldLeft(Vector.empty[FundTables]) { case (before, (next, at)) =>
      val isLast = at > lastExpenses
      before.lastOption
        .filter(fund => isOne(fund.tables, next, linked(at), isLast))
        .fold {
          val isUnsure = before.nonEmpty && !next.hasExpenses && !next.isNamed && !isLast &&
            isOneMoney(before.last.tables, next)
          before :+ FundTables(Vector(next), isUnsure)
        }(fund => before.init :+ fund.copy(tables = fund.tables :+ next))
    }

  /** Whether a table is of the same fund as those above it. */
  private def isOne(
      above: Vector[BudgetTable],
      next: BudgetTable,
      isLinked: Boolean,
      isLast: Boolean
  ): Boolean =
    val hasTotal = above.exists(_.hasTotal)
    val isContinued =
      if !above.exists(_.hasExpenses) then next.hasExpenses || !next.isNamed
      else !next.isNamed && (!hasTotal || (!next.hasExpenses && isLast))
    isOneMoney(above, next) && (isLinked || isContinued)

  private def isOneMoney(above: Vector[BudgetTable], next: BudgetTable): Boolean =
    next.columns.currency.forall(code => above.flatMap(_.columns.currency).forall(_ == code))

  /** Two tables that are one fund's, with all between them. */
  private final case class Link(first: Int, last: Int)

  /** Whether some link holds each table and the one above it. A table whose heading of the names is
    * a name itself is a fund.
    */
  private def linkedToAbove(tables: Vector[BudgetTable]): Vector[Boolean] =
    val ends = (byFormulas(tables) ++ bySums(tables) ++ byHeads(tables))
      .groupMapReduce(_.first)(_.last)(_ max _)
    val reached = tables.indices.scanLeft(-1)((end, at) => end.max(ends.getOrElse(at, -1)))
    tables.zipWithIndex.zip(reached).map { case ((table, at), end) =>
      end >= at && table.head.ownName.isEmpty
    }

  private def byFormulas(tables: Vector[BudgetTable]): Vector[Link] =
    val tableOf = tables.zipWithIndex.flatMap((table, at) => table.named.map(_.row -> at)).toMap
    for
      (table, at) <- tables.zipWithIndex
      row <- table.named ++ table.nameless
      if row.takes.sizeIs > 1
      first <- row.takes.flatMap(tableOf.get).minOption
      if first < at
    yield Link(first, at)

  /** By a row below the last total of a table that is the sum of this total and of those above. */
  private def bySums(tables: Vector[BudgetTable]): Vector[Link] =
    val ends = tables.map(_.totals.lastOption)
    val sums = ends
      .scanLeft(BigDecimal(0))((sum, total) => sum + total.flatMap(_.sum).getOrElse(0))
      .map(rounded)
    // Of tables that begin with sums of nothing any will do.
    val starts = sums.zipWithIndex.reverse.toMap
    for
      ((table, end), at) <- tables.zip(ends).zipWithIndex
      total <- end.toVector
      row <- table.named
      if row.row > total.row && row.hasSum
      sum <- row.sum
      first <- starts.get(rounded(sums(at + 1) - sum))
      if first < at
    yield Link(first, at)

  /** By a heading that one table has from another. */
  private def byHeads(tables: Vector[BudgetTable]): Vector[Link] =
    val tableOf = tables.zipWithIndex.map((table, at) => table.head.row -> at).toMap
    for
      (table, at) <- tables.zipWithIndex
      other <- table.head.borrowedFrom.flatMap(tableOf.get)
    yield Link(at.min(other), at.max(other))

  /** The digits of a sum after its point. */
  private val Cents = 2

  /** To the cent, since files keep `0.1` and `0.2` as something close to them. */
  private def rounded(sum: BigDecimal): BigDecimal = sum.setScale(Cents, RoundingMode.HALF_UP)
