package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{CellRef, NotRead, Reason, SheetView}

/** The columns of one sort of sums: in the fund's currency, and in local money with the rate by
  * which the two are compared.
  */
private[budget] final case class SumColumns(
    own: Option[Int],
    local: Option[Int],
    rate: Option[BigDecimal]
)

/** Where a table has what. `names` are the columns of texts in the order in which one is taken for
  * the name; `quantities` those of the numbers and prices of units; `side` the totals that stand
  * beside the lines in a column of their own.
  */
private[budget] final case class BudgetColumns(
    names: Vector[Int],
    typed: Option[Int],
    unit: Vector[Int],
    quantities: Vector[Int],
    notes: Vector[Int],
    budgeted: SumColumns,
    spent: SumColumns,
    currency: Option[String],
    local: Option[String],
    rate: Option[BigDecimal],
    side: Vector[CellAmount],
    notRead: Vector[NotRead],
    told: Vector[String]
):

  /** Those whose formulas tell what a row adds up. */
  val sums: Vector[Int] =
    Vector(budgeted.own, budgeted.local, spent.own, spent.local).flatten

private[budget] object BudgetColumns:

  import ColumnRole.*

  /** Of the table that has these `rows` below its `head`. */
  def of(sheet: SheetView, head: BudgetHead, rows: Vector[Int]): BudgetColumns =
    val sums = Sums.of(sheet, head, rows)
    val money = Money.of(head, sums.lines ++ head.of(Spent))
    val budgeted = money.columns(sums.lines)
    val spent = money.columns(head.of(Spent))
    def place(at: Int): String = sheet.place(CellRef(at, head.row))
    BudgetColumns(
      names = namesOf(sheet, head, rows),
      typed = head.of(Type).headOption.map(_.at),
      unit = head.of(Unit).map(_.at),
      quantities = head.of(Units, Price).map(_.at),
      notes = head.of(Notes).map(_.at),
      budgeted = budgeted.columns,
      spent = spent.columns,
      currency = money.currency,
      local = money.local,
      rate = money.rate,
      side = sums.side.flatMap(of => amounts(sheet, of, rows)) ++ labelled(sheet, head, rows),
      notRead = (budgeted.several ++ spent.several)
        .map(at => NotRead(place(at), Reason.SameMeaning)) ++
        unknown(sheet, head, rows).map(at => NotRead(place(at), Reason.ColumnUnknown)),
      told = head.headings
        .filter(_.isRateUnclear)
        .map(of => s"${place(of.at)}: it cannot be told what rate this is") ++
        money.told.map(why => s"${place(head.headings.map(_.at).min)}: $why") ++
        (budgeted.foreign ++ spent.foreign).map(of =>
          s"${place(of.at)}: the sums are in ${of.currency.getOrElse("")} alone, and are not read"
        )
    )

  private def amounts(sheet: SheetView, of: Heading, rows: Vector[Int]): Vector[CellAmount] =
    rows
      .map(row => CellAmount.of(sheet, CellRef(of.at, row), of.currency))
      .filter(_.sum.exists(_.signum != 0))

  /** The columns of sums budgeted: `lines` those of the lines, `side` those that have one total
    * beside them.
    */
  private final case class Sums(lines: Vector[Heading], side: Vector[Heading])

  private object Sums:

    def of(sheet: SheetView, head: BudgetHead, rows: Vector[Int]): Sums =
      val all = head.of(Budgeted, Total)
      val (many, few) = all.partition(of => amounts(sheet, of, rows).sizeIs > 1)
      // Where all have one sum at most, the first of a currency is that of the lines.
      val lines = if many.nonEmpty then many else all.distinctBy(_.currency)
      val others = few.filterNot(lines.contains)
      val (foreign, side) = others.partition(of =>
        of.currency.isDefined && !lines.exists(line =>
          line.currency.isEmpty || line.currency == of.currency
        )
      )
      Sums((lines ++ foreign).sortBy(_.at), side)

  /** What the headings tell of the currencies. */
  private final case class Money(
      currency: Option[String],
      local: Option[String],
      rate: Option[BigDecimal],
      isUnsure: Boolean,
      told: Vector[String]
  ):

    /** Of one sort of sums, those `of` the headings. */
    def columns(of: Vector[Heading]): Sorted =
      val exact = of.filter(heading => currency.exists(heading.currency.contains))
      val plain = of.filter(_.currency.isEmpty)
      val own =
        if isUnsure then plain
        else if exact.nonEmpty then exact ++ plain
        else plain
      val others = of.filter(heading => heading.currency.isDefined && !own.contains(heading))
      val rates = of.flatMap(_.rate).map(_.rate).distinct
      Sorted(
        SumColumns(
          one(own).map(_.at),
          one(others.filter(_.currency == local)).filter(_ => local.isDefined).map(_.at),
          one(rates).orElse(rate)
        ),
        several = if own.sizeIs > 1 then own.map(_.at) else Vector.empty,
        foreign = if own.isEmpty && !isUnsure then others else Vector.empty
      )

  private final case class Sorted(
      columns: SumColumns,
      several: Vector[Int],
      foreign: Vector[Heading]
  )

  private object Money:

    def of(head: BudgetHead, sums: Vector[Heading]): Money =
      val rates = head.headings.flatMap(_.rate).distinct
      val codes = sums.flatMap(_.currency).distinct
      val budgeted = sums.filterNot(_.role.contains(Spent)).flatMap(_.currency).distinct
      val candidates = Vector(
        rates.map(_.currency).distinct,
        codes,
        budgeted
      )
      val currency = candidates
        .flatMap(one)
        .headOption
        .orElse(one(head.headings.flatMap(_.currency).distinct).filter(_ => codes.isEmpty))
      val isUnsure = currency.isEmpty && codes.nonEmpty
      val local = one(rates.map(_.local).distinct)
        .orElse(one(codes.filterNot(currency.contains)))
        .filter(_ => currency.isDefined)
      // The sums spent went by the rate that their own heading has.
      val rate = one(rates.map(_.rate).distinct)
        .orElse(one(sums.filter(_.role.contains(Spent)).flatMap(_.rate).map(_.rate).distinct))
        .filter(_ => currency.isDefined)
      val unsure = Option.when(isUnsure)(
        s"it cannot be told which currency is the fund's (${codes.mkString(", ")}), so no sum is read"
      )
      val differing = Option.when(currency.isDefined && rates.sizeIs > 1)(
        s"the headings have several rates (${rates.map(_.rate.bigDecimal.toPlainString).mkString(", ")})"
      )
      Money(currency, local, rate, isUnsure, unsure.toVector ++ differing)

  private def one[A](of: Vector[A]): Option[A] = Option(of).collect { case Vector(only) => only }

  /** The columns of the lines' names and numbers: those that are called so, then those left of the
    * figures that are called nothing, or that no name is known for where none is called so.
    */
  private def namesOf(sheet: SheetView, head: BudgetHead, rows: Vector[Int]): Vector[Int] =
    val called = head.of(Name) ++ head.of(Details) ++ head.of(Number)
    val first = head.of(BudgetHead.Figures*).map(_.at).minOption.getOrElse(0)
    val headed = head.headings.map(of => of.at -> of.role).toMap
    val others = columnsOf(sheet, rows).filter(at =>
      at < first && (headed.get(at) match
        case None       => true
        case Some(role) => role.isEmpty && head.of(Name, Details).isEmpty)
    )
    called.map(_.at) ++ others

  private def columnsOf(sheet: SheetView, rows: Vector[Int]): Vector[Int] =
    val own = rows.toSet
    sheet.rows.filter((row, _) => own(row)).flatMap((_, columns) => columns).distinct.sorted

  /** Columns with sums, or among those that are known, whose heading is not. What stands beside a
    * table without a sum, as a list to choose from, is none of it.
    */
  private def unknown(sheet: SheetView, head: BudgetHead, rows: Vector[Int]): Vector[Int] =
    val names = namesOf(sheet, head, rows)
    val last = head.headings.filter(_.role.isDefined).map(_.at).maxOption.getOrElse(0)
    val headed = head.headings.map(of => of.at -> of.role).toMap
    columnsOf(sheet, rows).filter { at =>
      val cells = rows.map(CellRef(at, _)).filterNot(sheet.isBlank)
      val hasSums = cells.exists(cell => CellAmount.of(sheet, cell, None).sum.isDefined)
      headed.get(at) match
        case Some(None)    => !names.contains(at) && (hasSums || (at < last && cells.nonEmpty))
        case Some(Some(_)) => false
        case None          => !names.contains(at) && at < last && hasSums
    }

  /** The sums right of a cell beside the table that says "Total". */
  private def labelled(
      sheet: SheetView,
      head: BudgetHead,
      rows: Vector[Int]
  ): Vector[CellAmount] =
    val last = head.headings.filter(_.role.isDefined).map(_.at).maxOption.getOrElse(0)
    val own = rows.toSet
    for
      (row, columns) <- sheet.rows
      if own(row)
      beside = columns.filter(_ > last).map(CellRef(_, row)).filterNot(sheet.isBlank)
      (label, sum) <- beside.zip(beside.drop(1))
      if BudgetWords.isOverall(sheet.text(label))
    yield CellAmount.of(sheet, sum, None)
