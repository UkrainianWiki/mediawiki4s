package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import java.time.{LocalDate, YearMonth}

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*

/** What was spent of one `category`, or `None` for all that a person gave none. */
final case class CategorySum(category: Option[CategoryKey], sum: BigDecimal)

object CategorySum:

  /** Those of one category together, by their keys, the payments without one last. */
  private[budget] def added(all: Vector[CategorySum]): Vector[CategorySum] =
    all
      .groupMapReduce(_.category)(_.sum)(_ + _)
      .toVector
      .sortBy((category, _) => (category.isEmpty, category.fold("")(_.value)))
      .map(CategorySum(_, _))

  /** Of these rows. */
  private[budget] def of(spent: Vector[Spent]): Vector[CategorySum] =
    added(spent.map(row => CategorySum(row.category, row.amount)))

/** What was moved and spent of a line, or of a whole fund, with all that stands under it. `change`
  * is what the moves make, 0 without any, and `None` where they are not known; it is shown as
  * `moved` where the fund has moves. `moves` are the line's own. The `categories` make what was
  * spent.
  */
private[budget] final case class OfLine(
    change: Option[BigDecimal],
    moved: Option[BigDecimal],
    spent: Option[BigDecimal],
    months: Vector[(YearMonth, BigDecimal)],
    moves: Vector[Move],
    categories: Vector[CategorySum]
):

  /** What is left of what was `granted`, where all that it is made of is known. */
  def left(granted: Option[BigDecimal]): Option[BigDecimal] =
    for
      had <- granted
      more <- change
      used <- spent
    yield had + more - used

private[budget] object OfLine:
  val Nothing: OfLine = OfLine(None, None, None, Vector.empty, Vector.empty, Vector.empty)

/** The money moved and spent of one fund, or of one of its years: the `moves` and the `rows` by
  * line, each `None` where it is not known. The others are as [[FundView]] has them.
  */
private[budget] final case class Outlay(
    moves: Option[Vector[Move]],
    rows: Option[Map[LineKey, Vector[Spent]]],
    since: Option[LocalDate],
    until: Option[LocalDate],
    beginLate: Boolean,
    isAtLeast: Boolean,
    notCompared: Option[SpentNotCompared]
):

  /** Of the line of this `key` with those `under` it. */
  def of(key: LineKey, under: Vector[LineView]): OfLine =
    val own = moves.getOrElse(Vector.empty).filter(move => move.from == key || move.to == key)
    val change = own.map(move => if move.to == key then move.amount else -move.amount).sum
    summed(own, change, rows.flatMap(_.get(key)).getOrElse(Vector.empty), under)

  /** Of all the `lines` that stand under none. */
  def ofAll(lines: Vector[LineView]): OfLine =
    summed(Vector.empty, BigDecimal(0), Vector.empty, lines)

  private def summed(
      own: Vector[Move],
      change: BigDecimal,
      spent: Vector[Spent],
      under: Vector[LineView]
  ): OfLine =
    val all = moves.map(_ => change + under.flatMap(_.figures.moved).sum)
    val months = spent.map(row => YearMonth.from(row.date) -> row.amount) ++
      under.flatMap(_.months)
    OfLine(
      all,
      all.filter(_ => moves.exists(_.nonEmpty)),
      rows.map(_ => spent.map(_.amount).sum + under.flatMap(_.figures.spent).sum),
      months
        .groupMapReduce((month, _) => month)((_, sum) => sum)(_ + _)
        .toVector
        .sortBy((month, _) => month),
      own,
      CategorySum.added(CategorySum.of(spent) ++ under.flatMap(_.categories))
    )

private[budget] object Outlay:

  /** Of a `fund` as it is shown in a `year`. */
  def of(
      fund: Fund,
      year: Int,
      moves: Option[Vector[Move]],
      spending: Option[Spending]
  ): Outlay =
    val own = Option.when(fund.byYear)(year)
    val rows = spending
      .filter(_.until(fund, own).isDefined)
      .map(_.placed.spent.collect { case (LineAt(fund.id, `own`, key), same) => key -> same })
    val beginLate = spending.exists(_.beginLate(fund, own))
    val isAtLeast =
      beginLate || spending.exists(of => of.lacksTable(fund.id, own) || of.lacksRows(fund, own))
    Outlay(
      moves.map(_.filter(move => move.fund == fund.id && move.year == own)),
      rows,
      spending.flatMap(_.since(fund, own)),
      spending.flatMap(_.until(fund, own)),
      beginLate,
      isAtLeast,
      spending
        .filter(_.hasTable(fund, own))
        .flatMap(notCompared(_, fund, own, Spending.lastDay(fund, own)))
    )

  private def notCompared(
      spending: Spending,
      fund: Fund,
      year: Option[Int],
      last: LocalDate
  ): Option[SpentNotCompared] =
    if !last.isBefore(spending.today) then Some(SpentNotCompared.YearNotOver)
    else if spending.lacksTable(fund.id, year) then Some(SpentNotCompared.NotRead)
    else if spending.lacksRows(fund, year) then Some(SpentNotCompared.Unused)
    else
      spending.until(fund, year) match
        case None                                      => Some(SpentNotCompared.NoRows)
        case Some(_) if spending.beginLate(fund, year) => Some(SpentNotCompared.NotFromTheStart)
        // Nobody pays on the last day for certain, but in the last month something is paid: by a
        // payment of the year that was made after it, the tables need not reach that month.
        case Some(day) =>
          Option.when(
            YearMonth.from(day).isBefore(YearMonth.from(last)) || spending.endEarly(fund, year)
          )(SpentNotCompared.NotToTheEnd)
