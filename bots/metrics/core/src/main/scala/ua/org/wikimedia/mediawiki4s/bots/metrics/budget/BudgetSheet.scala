package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*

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
      Top(head, title(sheet, above, head.row))
    }
    val ends = tops.drop(1).map(of => of.title.fold(of.head.row)(_.row)) :+ Int.MaxValue
    val blocks = tops.zip(ends).map { case (top, end) =>
      val rows = sheet.rows.map((row, _) => row).filter(row => row > top.head.row && row < end)
      BudgetBlock(sheet, formulas, top.head, rows, top.title.map(_.text)).read
    }
    val joined = blocks
      .foldLeft(Vector.empty[BlockRead]) { (before, next) =>
        before.lastOption.flatMap(_.joined(next)).fold(before :+ next)(before.init :+ _)
      }
      .filter(block => linesOf(block.fund).nonEmpty)
    val notRead = joined.flatMap(_.notRead) ++
      Option.when(formulas.isSpent)(NotRead(sheet.name, Reason.ManyFormulas))
    val told = joined.flatMap(_.told)
    val hasSums = joined.exists(block =>
      linesOf(block.fund).exists(line => line.budgeted.isDefined || line.spent.isDefined)
    )
    Option.when(joined.nonEmpty && (hasSums || notRead.nonEmpty || told.nonEmpty))(
      BudgetSheet(
        sheet.name,
        formOf(heads),
        heads.exists(_.hasPrices),
        joined.map(_.fund),
        notRead,
        otherYear(sheet, tops, year).toVector ++ told
      )
    )

  private final case class Title(row: Int, text: String)

  private final case class Top(head: BudgetHead, title: Option[Title])

  private def formOf(heads: Vector[BudgetHead]): BudgetForm =
    val forms = heads.map(_.form)
    Vector(BudgetForm.FundTemplate, BudgetForm.ExpenseReport)
      .find(forms.contains)
      .getOrElse(BudgetForm.Plan)

  /** The nearest title between two rows: a short text alone in its row, below all figures. */
  private def title(sheet: SheetView, after: Int, before: Int): Option[Title] =
    sheet.rows
      .filter((row, _) => row > after && row < before)
      .reverse
      .map((row, columns) => columns.map(CellRef(_, row)).filterNot(sheet.isBlank))
      .takeWhile(cells =>
        after < 0 || !cells.exists(at => CellAmount.of(sheet, at, None).sum.isDefined)
      )
      .collectFirst {
        case Vector(one) if isTitle(sheet.cell(one).fold("")(_.value)) =>
          Title(one.row, PublishedText.line(sheet.text(one)))
      }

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
