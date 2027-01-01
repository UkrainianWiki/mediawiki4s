package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.CellAmount
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.{SheetFormulas, SheetView}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{NotRead, PublishedText, Reason}

/** What one sheet gives as a budget. */
private[budget] final case class BudgetSheet(
    name: String,
    form: BudgetForm,
    hasPrices: Boolean,
    funds: Vector[ReadFund],
    notRead: Vector[NotRead],
    notes: Vector[String]
):

  /** Whether it has only sums that the `other` sheet has too, under the same names. */
  def repeats(other: BudgetSheet): Boolean =
    val lines = other.funds.flatMap(BudgetSheet.linesOf).groupMap(of => key(of.name))(_.budgeted)
    form == BudgetForm.Plan && other.form == BudgetForm.Plan && !hasPrices && other.hasPrices &&
    funds
      .flatMap(BudgetSheet.linesOf)
      .forall(line =>
        lines
          .get(key(line.name))
          .exists(sums => line.budgeted.isEmpty || sums.flatten.exists(isSame(line.budgeted, _)))
      ) &&
    funds
      .flatMap(_.budgeted)
      .forall(sum =>
        other.funds.flatMap(_.budgeted) match
          case Vector() => true
          case totals   => totals.exists(isSame(Some(sum), _))
      )

  private def key(name: String): String = PublishedText.name(name)

  private def isSame(one: Option[BigDecimal], other: BigDecimal): Boolean =
    one.exists(sum => (sum - other).abs < BudgetRows.Tolerance)

private[budget] object BudgetSheet:

  private def linesOf(fund: ReadFund): Vector[ReadLine] = fund.revenues ++ fund.lines

  /** `None` for a sheet that is no budget, or one that nobody has filled in. */
  def read(sheet: SheetView, year: Int): Option[BudgetSheet] =
    val heads = BudgetHead.all(sheet)
    val formulas = SheetFormulas(sheet)
    val tops = heads.zip(-1 +: heads.map(_.row)).map { case (head, above) =>
      Top(head, title(sheet, above, head))
    }
    val own = heads.headOption.flatMap(titleOf(sheet, _))
    val money = heads.headOption.flatMap(BudgetMoney.of(sheet, _))
    val ends = tops.drop(1).map(of => of.title.fold(of.head.row)(_.row)) :+ Int.MaxValue
    val tables = tops.zip(ends).map { case (top, end) =>
      val rows = sheet.rows.map((row, _) => row).filter(row => row > top.head.row && row < end)
      val title = top.title.orElse(own).flatMap(of => BudgetMoney.inTitle(of.text))
      val above = MoneyAbove(
        own = money
          .filterNot(_.isLocal)
          .map(_.code)
          .orElse(title)
          .orElse(own.flatMap(of => BudgetMoney.inTitle(of.text))),
        local = money.filter(_.isLocal).map(_.code)
      )
      BudgetTable(sheet, formulas, top.head, rows, top.title, above)
    }
    val (empty, filled) = tables.partition(_.isEmpty)
    val groups = BudgetTables.funds(filled)
    val funds = groups.zipWithIndex.map((of, at) => fund(sheet, of, own, at, groups.size))
    val nameless = for
      table <- empty
      row <- table.nameless
      if row.hasSum
    yield NotRead(table.nameOf(row), Reason.Nameless)
    val notRead = funds.flatMap(_.notRead) ++ nameless ++
      Option.when(formulas.isSpent)(NotRead(sheet.name, Reason.ManyFormulas))
    val told = funds.flatMap(_.told)
    val hasSums = funds.exists(of =>
      linesOf(of.fund).exists(line => line.budgeted.isDefined || line.spent.isDefined)
    )
    Option.when(funds.nonEmpty && (hasSums || notRead.nonEmpty || told.nonEmpty))(
      BudgetSheet(
        sheet.name,
        formOf(heads),
        heads.exists(_.hasPrices),
        funds.map(_.fund),
        notRead,
        otherYear(sheet, tops, year).toVector ++
          apart(sheet, groups, funds.map(_.fund.name), own) ++ told
      )
    )

  /** What is told of several funds: that some may be the parts of one, and that none has the
    * workbook's title.
    */
  private def apart(
      sheet: SheetView,
      funds: Vector[FundTables],
      names: Vector[String],
      own: Option[Title]
  ): Vector[String] =
    // A fund for certain is one that the heading of the names tells, or with revenues of its own.
    val unsure = funds.zipWithIndex.collect {
      case (of, at)
          if of.tables
            .forall(_.head.ownName.isEmpty) && (at == 0 || of.tables.forall(_.hasExpenses)) =>
        of
    }
    val currencies = unsure.map(_.tables.flatMap(_.columns.currency).headOption)
    val isOneMoney = currencies.distinct.sizeIs < currencies.size ||
      (currencies.sizeIs > 1 && currencies.contains(None))
    Option
      .when(isOneMoney)(
        s"${sheet.name}: read as ${funds.size} funds, since no line adds up the totals of its tables"
      )
      .toVector ++ own
      .filter(title => funds.sizeIs > 1 && !names.contains(title.text))
      .map(title =>
        s"${sheet.name}: row ${title.row + 1}: the title of the workbook, which is that of none " +
          "of the funds"
      )

  private final case class Top(head: BudgetHead, title: Option[Title])

  /** Reads the fund that stands `at` among `count` ones, `own` the title of the workbook. The only
    * one is called by this title; tables that each have a title are the parts of a fund, called by
    * theirs.
    */
  private def fund(
      sheet: SheetView,
      of: FundTables,
      own: Option[Title],
      at: Int,
      count: Int
  ): FundRead =
    val expenses = of.tables.filter(_.hasExpenses)
    val titled = expenses.filter(_.title.exists(of => of.isName && !own.contains(of)))
    val isInParts =
      titled.sizeIs > 1 || titled.exists(table => !expenses.headOption.contains(table))
    val headings = if isInParts then titled.flatMap(_.title) else Vector.empty
    val title = of.tables.flatMap(_.title).filter(_.isName).filterNot(headings.contains).headOption
    val names = if count == 1 then own.orElse(title) else title.orElse(own.filter(_ => at == 0))
    val ownName = of.tables.flatMap(_.head.ownName).headOption
    val read = BudgetFund(
      sheet.name,
      ownName.orElse(names.map(_.text)).getOrElse(sheet.name),
      of.tables,
      headings
    ).read
    val left = of.tables
      .flatMap(_.title)
      .filter(title => title.isName && !headings.contains(title) && !own.contains(title))
      .filterNot(title => ownName.isDefined || names.contains(title))
      .map(title =>
        s"${sheet.name}: row ${title.row + 1}: a text above the headings, which is no line"
      )
    val unsure = Option.when(of.isUnsure)(
      s"${sheet.name}: row ${of.tables.map(_.head.row).min + 1}: revenues between two tables of " +
        "expenses, read as those of the lower one"
    )
    read.copy(told = left ++ unsure ++ read.told)

  private def formOf(heads: Vector[BudgetHead]): BudgetForm =
    val forms = heads.map(_.form)
    Vector(BudgetForm.FundTemplate, BudgetForm.ExpenseReport)
      .find(forms.contains)
      .getOrElse(BudgetForm.Plan)

  /** The nearest title between a row and a head: a short text alone in its row, below all figures.
    */
  private def title(sheet: SheetView, after: Int, head: BudgetHead): Option[Title] =
    sheet.rows
      .filter((row, _) => row > after && row < head.row)
      .reverse
      .map((row, columns) => cells(sheet, head, row, columns))
      .takeWhile(cells =>
        after < 0 || !cells.exists(at => CellAmount.of(sheet, at, None).sum.isDefined)
      )
      .collectFirst(Function.unlift(alone(sheet, _)))

  /** The title of the workbook above its first head: one that says so, before all one that tells
    * the money or the year.
    */
  private def titleOf(sheet: SheetView, head: BudgetHead): Option[Title] =
    val all = sheet.rows
      .takeWhile((row, _) => row < head.row)
      .map((row, columns) => cells(sheet, head, row, columns))
      .collect(Function.unlift(alone(sheet, _)))
      .filter(of => of.isName && OfBudget.findFirstIn(PublishedText.name(of.text)).isDefined)
    all
      .find(of => BudgetMoney.inTitle(of.text).isDefined)
      .orElse(all.find(of => PublishedText.years(of.text).nonEmpty))
      .orElse(all.headOption)

  private def alone(sheet: SheetView, cells: Vector[CellRef]): Option[Title] =
    Option(cells).collect {
      case Vector(one) if isTitle(sheet.cell(one).fold("")(_.value)) =>
        Title(one.row, PublishedText.line(sheet.text(one)))
    }

  private def cells(
      sheet: SheetView,
      head: BudgetHead,
      row: Int,
      columns: Vector[Int]
  ): Vector[CellRef] =
    columns.filter(_ <= head.edge).map(CellRef(_, row)).filterNot(sheet.isBlank)

  private val LongestTitle = 100

  private val Sentence = """[.!?;](?:\s|$)""".r

  /** Whether a text may be a title, and no remark: on one line, and no sentences. */
  private def isTitle(text: String): Boolean =
    val own = text.trim
    own.length <= LongestTitle && !own.contains('\n') && Sentence.findFirstIn(own).isEmpty &&
    own.exists(_.isLetter)

  /** What a title that says a year is of; anything else may have the year of something else. */
  private val OfBudget =
    ("""\b(?:budget|plan|report|grant|fund|application|proposal|expenses|revenues)\b|бюджет|""" +
      """кошторис|план|звіт|грант|заявк|витрат""").r

  /** The note that the sheet's name, a title or a heading names another year. A budget is often
    * made from that of the year before, so this decides nothing.
    */
  private def otherYear(sheet: SheetView, tops: Vector[Top], year: Int): Option[String] =
    val first = tops.headOption.fold(0)(_.head.row)
    val above = for
      (row, columns) <- sheet.rows
      if row < first
      column <- columns
      text = sheet.cell(CellRef(column, row)).fold("")(_.value)
      if isTitle(text) && OfBudget.findFirstIn(PublishedText.name(text)).isDefined
    yield text
    val titles = tops.drop(1).flatMap(_.title).map(_.text)
    val headings = tops.flatMap(_.head.headings.map(_.text))
    val others = (sheet.name +: (above ++ titles ++ headings))
      .map(PublishedText.years)
      .filter(named => named.nonEmpty && (named.min > year || named.max < year))
      .flatten
    Option.when(others.nonEmpty)(
      s"${sheet.name}: its title names ${others.distinct.sorted.mkString(", ")}; read as $year"
    )
