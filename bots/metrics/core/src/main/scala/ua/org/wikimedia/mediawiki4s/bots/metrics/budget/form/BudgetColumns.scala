package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.CellAmount
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.{SheetFormulas, SheetView}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{NotRead, Reason}

/** The columns of one sort of sums: in the fund's currency, and in local money with the rate by
  * which the two are compared; `isOneMoney` where the local money is the fund's currency too.
  */
private[budget] final case class SumColumns(
    own: Option[Int],
    local: Option[Int],
    rate: Option[BigDecimal],
    isOneMoney: Boolean
)

/** What is told of the money above a table: `own` the currency by a cell for it or by the title,
  * and `local` by a cell for the local money.
  */
private[budget] final case class MoneyAbove(own: Option[String], local: Option[String])

/** Where a table has what. `names` are the columns of texts in the order in which one is taken for
  * the name; `quantities` those of the numbers and prices of units; `side` and `sideSpent` the
  * totals that stand beside the lines in a column of their own.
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
    sideSpent: Vector[CellAmount],
    notRead: Vector[NotRead],
    told: Vector[String]
):

  /** Those whose formulas tell what a row adds up. */
  val sums: Vector[Int] =
    Vector(budgeted.own, budgeted.local, spent.own, spent.local).flatten

private[budget] object BudgetColumns:

  import ColumnRole.*

  /** Of the table that has these `rows` below its `head`. */
  def of(
      sheet: SheetView,
      formulas: SheetFormulas,
      head: BudgetHead,
      rows: Vector[Int],
      above: MoneyAbove
  ): BudgetColumns =
    val sums = Sums.of(sheet, formulas, head, rows)
    val money = Money.of(head, sums.budgeted.lines ++ sums.spent.lines, above)
    val budgeted = money.columns(sums.budgeted.lines)
    val spent = money.columns(sums.spent.lines)
    def side(of: Vector[Heading]): Vector[CellAmount] =
      money.ofFund(of).flatMap(amounts(sheet, _, rows))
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
      side = side(sums.budgeted.side) ++ labelled(sheet, head, rows),
      sideSpent = side(sums.spent.side),
      notRead = (budgeted.several ++ spent.several)
        .map(at => NotRead(place(at), Reason.SameMeaning)) ++
        unknown(sheet, head, rows).map(at => NotRead(place(at), Reason.ColumnUnknown)),
      told = head.headings
        .filter(_.isRateUnclear)
        .map(of => s"${place(of.at)}: it cannot be told what rate this is") ++
        money.told.map(why => s"${place(head.headings.map(_.at).min)}: $why") ++
        unknownLocal(sheet, budgeted.columns, money, rows)
          .map(at => s"${place(at)}: which money the local one is, is not told") ++
        (budgeted.foreign ++ spent.foreign).map(of =>
          s"${place(of.at)}: the sums are in ${of.currency.getOrElse("")} alone, and are not read"
        )
    )

  /** The column of local money of which no code is known, where its sums are others. */
  private def unknownLocal(
      sheet: SheetView,
      of: SumColumns,
      money: Money,
      rows: Vector[Int]
  ): Option[Int] =
    def sum(at: Int, row: Int): Option[BigDecimal] =
      CellAmount.of(sheet, CellRef(at, row), money.currency).sum
    for
      own <- of.own
      local <- of.local
      if money.local.isEmpty && !of.isOneMoney && rows.exists(row =>
        sum(own, row) != sum(local, row)
      )
    yield local

  private def amounts(sheet: SheetView, of: Heading, rows: Vector[Int]): Vector[CellAmount] =
    rows
      .map(row => CellAmount.of(sheet, CellRef(of.at, row), of.currency))
      .filter(_.sum.exists(_.signum != 0))

  /** The columns of one sort of sums: `lines` those of the lines, `side` those that have one total
    * beside them.
    */
  private final case class Beside(lines: Vector[Heading], side: Vector[Heading])

  private final case class Sums(budgeted: Beside, spent: Beside)

  private object Sums:

    def of(
        sheet: SheetView,
        formulas: SheetFormulas,
        head: BudgetHead,
        rows: Vector[Int]
    ): Sums =
      val budgeted = budgetedOf(sheet, head, rows)
      val (totals, spent) = head
        .of(Spent)
        .partition(of =>
          budgeted.lines.nonEmpty && BudgetWords.hasTotal(of.text) &&
            isBeside(sheet, formulas, head, of, rows)
        )
      // What a template's lines have is spent in its report, and so is the total beside them.
      if spent.isEmpty then
        Sums(budgeted.copy(side = budgeted.side ++ totals), Beside(Vector.empty, Vector.empty))
      else Sums(budgeted, Beside(spent, totals))

    /** Whether a column has one sum at most, that of a whole other column. */
    private def isBeside(
        sheet: SheetView,
        formulas: SheetFormulas,
        head: BudgetHead,
        of: Heading,
        rows: Vector[Int]
    ): Boolean =
      def isOfOthers = rows
        .flatMap(row => formulas.of(CellRef(of.at, row)))
        .exists(sum => sum.plus.sizeIs > 1 && sum.plus.forall(_.column != of.at))
      amounts(sheet, of, rows).sizeIs <= 1 && (head.form == BudgetForm.FundTemplate || isOfOthers)

    private def budgetedOf(sheet: SheetView, head: BudgetHead, rows: Vector[Int]): Beside =
      val all = head.of(Budgeted, Total)
      val (many, few) = all.partition(of => amounts(sheet, of, rows).sizeIs > 1)
      // Where all have one sum at most, the first of a currency is that of the lines.
      val lines = if many.nonEmpty then many else all.distinctBy(of => of.currency -> of.isLocal)
      val others = few.filterNot(lines.contains)
      val (foreign, side) = others.partition(of =>
        of.currency.isDefined && !lines.exists(line =>
          line.currency.isEmpty || line.currency == of.currency
        )
      )
      Beside((lines ++ foreign).sortBy(_.at), side)

  /** What the headings tell of the currencies. */
  private final case class Money(
      currency: Option[String],
      local: Option[String],
      rate: Option[BigDecimal],
      isUnsure: Boolean,
      isOneMoney: Boolean,
      told: Vector[String]
  ):

    /** Those of the fund's currency; of local money only where there are no others. */
    def ofFund(of: Vector[Heading]): Vector[Heading] =
      val own = of.filter(_.currency.forall(currency.contains))
      if own.forall(_.isLocal) then own else own.filterNot(_.isLocal)

    /** Of one sort of sums, those `of` the headings. */
    def columns(of: Vector[Heading]): Sorted =
      val exact = of.filter(heading => currency.exists(heading.currency.contains))
      val inLocal = if of.forall(_.isLocal) then Vector.empty else of.filter(_.isLocal)
      val plain = of.filter(heading => heading.currency.isEmpty && !inLocal.contains(heading))
      val own =
        if isUnsure then plain
        else if exact.nonEmpty then exact ++ plain
        else plain
      val others = of.filter(heading => heading.currency.isDefined && !own.contains(heading))
      val rates = of.flatMap(_.rate).map(_.rate).distinct
      Sorted(
        SumColumns(
          one(own).map(_.at),
          one(others.filter(_.currency == local))
            .filter(_ => local.isDefined)
            .orElse(one(inLocal))
            .map(_.at),
          one(rates).orElse(rate),
          isOneMoney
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

    def of(head: BudgetHead, sums: Vector[Heading], above: MoneyAbove): Money =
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
        .orElse(above.own.filter(code => codes.isEmpty || codes.contains(code)))
      val isUnsure = currency.isEmpty && codes.nonEmpty
      val hasLocal = sums.exists(_.isLocal)
      val told = above.local.orElse(above.own).filter(_ => hasLocal)
      val local = one(rates.map(_.local).distinct)
        .orElse(one(codes.filterNot(currency.contains)))
        .orElse(told.filterNot(currency.contains))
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
      Money(
        currency,
        local,
        rate,
        isUnsure,
        isOneMoney = currency.isDefined && above.local == currency,
        unsure.toVector ++ differing
      )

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
    val headed = head.headings.map(of => of.at -> of.role).toMap
    columnsOf(sheet, rows).filter(_ <= head.edge).filter { at =>
      val cells = rows.map(CellRef(at, _)).filterNot(sheet.isBlank)
      val hasSums = cells.exists(cell => CellAmount.of(sheet, cell, None).sum.isDefined)
      headed.get(at) match
        case Some(None)    => !names.contains(at) && (hasSums || (at < head.last && cells.nonEmpty))
        case Some(Some(_)) => false
        case None          => !names.contains(at) && at < head.last && hasSums
    }

  /** The sums right of a cell beside the table that says "Total". */
  private def labelled(
      sheet: SheetView,
      head: BudgetHead,
      rows: Vector[Int]
  ): Vector[CellAmount] =
    val own = rows.toSet
    for
      (row, columns) <- sheet.rows
      if own(row)
      beside = columns.filter(_ > head.last).map(CellRef(_, row)).filterNot(sheet.isBlank)
      (label, sum) <- beside.zip(beside.drop(1))
      if BudgetWords.isOverall(sheet.text(label))
    yield CellAmount.of(sheet, sum, None)
