package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.{CellAmount, LineNumber}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.{SheetFormulas, SheetView}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{NotRead, PublishedText}

/** A row of a budget's table. `takes` are the rows that its formula adds up, one alone where it
  * `isCopy` of the sum there; `isAlone` is of a name with nothing beside it, as a heading has;
  * `hasFigure` counts the numbers and prices of units too, and `hasWords` tells of words in place
  * of these, `isExplained` that all of these are words. One that `isTitle` stood above the headings
  * of a table, and is the heading of all its lines.
  */
private[budget] final case class BudgetRow(
    row: Int,
    number: Option[LineNumber],
    name: String,
    typed: Option[String],
    isTypeMerged: Boolean,
    note: Option[String],
    budgeted: CellAmount,
    spent: CellAmount,
    takes: Set[Int],
    isCopy: Boolean,
    isAlone: Boolean,
    hasFigure: Boolean,
    hasWords: Boolean,
    isExplained: Boolean,
    isTitle: Boolean,
    notRead: Vector[NotRead],
    told: Vector[String]
):

  /** As spreadsheets number it. */
  def at: Int = row + 1

  def hasSum: Boolean = budgeted.isSomething || spent.isSomething

  def isNamed: Boolean = name.nonEmpty || number.isDefined

  /** Without anything that could make it a line. */
  def isEmpty: Boolean = !isNamed && typed.isEmpty && !hasSum

  /** Whether it tells a sum at all, one of nothing too. */
  def tellsSum: Boolean = hasSum || budgeted.sum.isDefined || spent.sum.isDefined

  def isTotal: Boolean = BudgetWords.isTotal(name)

  /** What its sums are held against others by. */
  def sum: Option[BigDecimal] = budgeted.sum.orElse(spent.sum)

private[budget] object BudgetRow:

  /** The title of a table as the heading of its lines. */
  def ofTitle(row: Int, text: String): BudgetRow =
    val (number, name) = LineNumber.before(text)
    BudgetRow(
      row = row,
      number = number,
      name = name,
      typed = None,
      isTypeMerged = false,
      note = None,
      budgeted = CellAmount.Blank,
      spent = CellAmount.Blank,
      takes = Set.empty,
      isCopy = false,
      isAlone = true,
      hasFigure = false,
      hasWords = false,
      isExplained = false,
      isTitle = true,
      notRead = Vector.empty,
      told = Vector.empty
    )

/** Reads the rows of one table. */
private[budget] final class BudgetRows(
    sheet: SheetView,
    columns: BudgetColumns,
    formulas: SheetFormulas
):

  import BudgetRows.*

  def read(row: Int): BudgetRow =
    def cell(at: Int): CellRef = CellRef(at, row)
    val texts = columns.names.map(cell).filterNot(sheet.isBlank)
    val typedText = columns.typed.map(at => full(cell(at))).filterNot(PublishedText.isBlank)
    // A total may stand under the types.
    val isTotalTyped = typedText.exists(BudgetWords.isTotal)
    val named = Named.of(texts.map(at => Text(at, full(at))))
    val name = if isTotalTyped then typedText.getOrElse("") else named.name
    val more = named.more ++ (if isTotalTyped then Some(named.name).filter(_.nonEmpty) else None)
    val budgeted = Read.of(columns.budgeted, row)
    val spent = Read.of(columns.spent, row)
    val beside = (columns.unit ++ columns.quantities).map(cell).filterNot(sheet.isBlank)
    val figures = (columns.quantities ++ columns.sums).map(cell)
    val notes = columns.notes.map(cell).filterNot(sheet.isBlank).map(full)
    val note = Some((more ++ notes).mkString("; ")).filter(_.nonEmpty)
    val summed = columns.sums.map(cell).filter(takes(_).nonEmpty)
    val adding = summed.find(!isCopy(_)).orElse(summed.headOption)
    val inWords =
      columns.quantities.map(cell).map(at => Letters.findFirstIn(sheet.text(at)).isDefined)
    val dated = texts.find(at => sheet.cell(at).exists(_.date.isDefined))
    BudgetRow(
      row = row,
      number = named.number,
      name = name,
      typed = typedText.filterNot(_ => isTotalTyped),
      isTypeMerged = columns.typed.exists(at => sheet.merge(cell(at)).exists(_.first.row < row)),
      note = note,
      budgeted = budgeted.own,
      spent = spent.own,
      takes = adding.fold(Set.empty)(takes),
      isCopy = adding.exists(isCopy),
      isAlone = name.nonEmpty && note.isEmpty && beside.isEmpty &&
        columns.sums.forall(at => sheet.isBlank(cell(at))),
      hasFigure = figures.exists(at => CellAmount.of(sheet, at, None).sum.exists(_.signum != 0)),
      hasWords = inWords.contains(true),
      isExplained = inWords.nonEmpty && !inWords.contains(false),
      isTitle = false,
      notRead = budgeted.notRead ++ spent.notRead,
      told = budgeted.told ++ spent.told ++
        dated.map(at => s"${sheet.place(at)}: a date stands where a name or a number should")
    )

  /** The place of the row's name, as one that has none is told. */
  def nameOf(row: Int): String =
    sheet.place(CellRef(columns.names.headOption.orElse(columns.typed).getOrElse(0), row))

  /** Other rows of the same column, none for a share of them. */
  private def takes(at: CellRef): Set[Int] =
    formulas.of(at).filter(_.times.isEmpty).fold(Set.empty) { sum =>
      sum.plus.filter(of => of.column == at.column && of.row != at.row).map(_.row).toSet --
        sum.minus.map(_.row)
    }

  /** Whether a formula is another cell alone, `=E2`, and no sum of it. */
  private def isCopy(at: CellRef): Boolean =
    sheet.cell(at).flatMap(_.formula).exists(text => Copy.matches(text.trim))

  private def full(at: CellRef): String =
    sheet.cell(at).fold("")(of => PublishedText.line(of.value))

  /** The sum of a row in one sort, and what is to be told of it. */
  private final case class Read(own: CellAmount, notRead: Vector[NotRead], told: Vector[String])

  private object Read:

    def of(sort: SumColumns, row: Int): Read =
      def amount(at: Option[Int], currency: Option[String]): CellAmount =
        at.fold(CellAmount.Blank)(at => CellAmount.of(sheet, CellRef(at, row), currency))
      val own = amount(sort.own, columns.currency)
      val local = amount(sort.local, columns.local)
      val notRead = own match
        case CellAmount.Unclear(reason) => sort.own.map(at => NotRead(place(at, row), reason))
        case _                          => None
      Read(own, notRead.toVector, compared(sort, row, own, local).toVector)

    private def place(at: Int, row: Int): String = sheet.place(CellRef(at, row))

    private def compared(
        sort: SumColumns,
        row: Int,
        own: CellAmount,
        local: CellAmount
    ): Option[String] =
      val codes = columns.currency.zip(columns.local)
      (own, local) match
        case (CellAmount.Sum(sum), CellAmount.Sum(other)) if sort.isOneMoney =>
          val code = columns.currency.getOrElse("")
          sort.local
            .filter(_ => (other - sum).abs >= Tolerance)
            .map(at =>
              s"${place(at, row)}: ${shown(sum)} $code and ${shown(other)} $code should be one sum"
            )
        case (CellAmount.Sum(sum), CellAmount.Sum(other)) =>
          for
            (currency, code) <- codes
            rate <- sort.rate
            at <- sort.local
            if ((other / rate) - sum).abs >= Tolerance
          yield s"${place(at, row)}: ${shown(sum)} $currency and ${shown(other)} $code differ by " +
            s"the rate of ${shown(rate)} $code per 1 $currency"
        case (CellAmount.Blank, some) if some.isSomething && sort.own.isDefined =>
          sort.local.map(at =>
            s"${place(at, row)}: a sum in ${columns.local.getOrElse("local money")} alone, which is not read"
          )
        case (CellAmount.Sum(_), CellAmount.Unclear(_)) =>
          sort.local.map(at => s"${place(at, row)}: it cannot be told what sum this is")
        case _ => None

private[budget] object BudgetRows:

  /** Below one of the currency two sums differ by rounding alone, a workbook's or a page's. */
  val Tolerance: BigDecimal = BigDecimal(1)

  private val Copy = """\+?\$?[A-Za-z]{1,3}\$?[0-9]{1,7}""".r

  private val Letters = """\p{L}{2}""".r

  private def shown(sum: BigDecimal): String = sum.bigDecimal.toPlainString

  private final case class Text(at: CellRef, text: String)

  /** The texts of a row as its number, its name and others. */
  private final case class Named(number: Option[LineNumber], name: String, more: Vector[String])

  private object Named:

    /** The number is a text of its own left of the name, or what the name begins with. */
    def of(texts: Vector[Text]): Named =
      val (numbers, others) = texts.partition(of => LineNumber.read(of.text).isDefined)
      others.headOption match
        case None =>
          Named(numbers.headOption.flatMap(of => LineNumber.read(of.text)), "", Vector.empty)
        case Some(name) =>
          val (left, right) = numbers.partition(_.at.column < name.at.column)
          val rest = others.drop(1).map(_.text) ++ right.map(_.text)
          left.headOption.flatMap(of => LineNumber.read(of.text)) match
            case Some(number) => Named(Some(number), name.text, left.drop(1).map(_.text) ++ rest)
            case None         =>
              val (number, bare) = LineNumber.before(name.text)
              Named(number, bare, rest)
