package ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.{
  CellFigure,
  NotRead,
  Partly,
  PublishedText,
  Reason
}

/** A row of what was spent, `None` where its sum is not known. */
final case class PublishedSpent(name: String, spent: Option[BigDecimal])

/** What the page of a yearly report tells of the money spent in its `year`: the rows above the
  * total of its table, and this `total`, in the `currency` that the heading of the sums names. Each
  * is `None` where it is not certain, and `notRead` tells why. The revenues and the funds left,
  * which stand below the total, are not there.
  */
final case class PublishedMoney(
    year: Int,
    currency: Option[String],
    rows: Vector[PublishedSpent],
    total: Option[BigDecimal],
    notRead: Vector[NotRead]
)

/** The table of money on the page of a [[FundReport]]: what was spent by categories, then a total,
  * and below it other revenues and what is left.
  */
private[published] object FundMoney:

  private val Place = "Budget overview"
  private val SpentColumn = "Amount spent"
  private val TotalRow = "Total"

  private val Caption = """.*\bbudget overview\b.*""".r
  private val AnySpent = """amount spent\b.*""".r
  private val Spent = """amount spent(?:,? (?:in )?(?:[a-z]{3}|(?:us ?)?\$))?""".r
  private val AnyAmount = """amount\b.*""".r
  private val Total =
    ("""(?:grand |overall )?total(?: amount)?""" +
      """(?: (?:spent|expenses?|expenditures?|costs?|spending))?(?: (?:for|in|of))?""").r

  /** The heading of a column of numbers, and such a number. */
  private val Numbering = """#|№|n[or]\.?|numbers?""".r
  private val RowNumber = """[0-9]{1,4}(?:\.[0-9]{1,4}){0,4}\.?""".r

  /** What a heading has in parentheses, also where the year's end took the last one away. */
  private val Beside = """\s*[(\[].*""".r
  private val Code = """(?<!\p{L})([A-Z]{3})(?![\p{L}$])""".r

  /** The sign that tells whose dollars it means. */
  private val UsSign = """(?<!\p{L})US ?\$""".r
  private val Usd = "USD"

  private val Sign = """^[$€£] ?| ?[$€£]$""".r

  /** A sum with cents, after a point, or after a comma where no other is in it. */
  private val WithCents = """(.*[0-9])\.([0-9]{1,2})""".r
  private val CommaCents = """([^,]*[0-9]),([0-9]{1,2})""".r

  /** The tables of a page that are of money: those with the caption, else those that have the
    * column of what was spent.
    */
  def tables(all: Vector[PageTable]): Vector[PageTable] =
    val captioned = all.filter(
      _.caption
        .map(of => PublishedText.heading(PublishedText.shortLine(of)))
        .exists(Caption.matches)
    )
    if captioned.nonEmpty then captioned else all.filter(headAt(_).isDefined)

  /** The texts of a table in which a year may be named. */
  def headings(table: PageTable): Vector[String] =
    table.section.toVector ++ table.caption ++
      headAt(table).toVector.flatMap(table.rows(_).cells.map(_.text))

  /** What the only one of these `tables` tells of the `year`, with the `notes` on its headings. */
  def read(tables: Vector[PageTable], year: Int, notes: Vector[NotRead]): PublishedMoney =
    def nothing(place: String, reason: Reason) =
      PublishedMoney(year, None, Vector.empty, None, notes :+ NotRead(place, reason))
    tables match
      case Vector(one) =>
        one.notLaidOut
          .map(nothing(Place, _))
          .orElse(columnsOf(one).map(rowsOf(one, _, year, notes)))
          .getOrElse(nothing(s"$Place, $SpentColumn", Reason.NoColumn))
      case _ => nothing(Place, Reason.SeveralTables)

  /** The first row that has the column of what was spent. */
  private def headAt(table: PageTable): Option[Int] =
    Some(table.rows.indexWhere(_.cells.exists(cell => !cell.isRepeated && isSpent(cell))))
      .filter(_ >= 0)

  private def isSpent(cell: PageCell): Boolean = AnySpent.matches(cell.heading)

  /** Where the names and the sums spent stand below the row `head`, and what the sums are in. The
    * columns of numbers before the names, `passed`, may have the name of the total.
    */
  private final case class MoneyColumns(
      head: Int,
      width: Int,
      names: Int,
      passed: Vector[Int],
      spent: Int,
      currency: Option[String]
  ):

    def nameOf(row: PageTableRow): Option[PageCell] =
      row.cells
        .lift(names)
        .filterNot(_.isBlank)
        .orElse(
          passed
            .flatMap(row.cells.lift(_))
            .find(cell => !cell.isBlank && !RowNumber.matches(cell.name))
        )

  /** The names stand in the first column that is of no amount and no numbers. */
  private def columnsOf(table: PageTable): Option[MoneyColumns] =
    for
      head <- headAt(table)
      cells = table.rows(head).cells
      spent <- cells.indices.filter(at => isSpent(cells(at))) match
        case Seq(one) => Some(one)
        case _        => None
      if Spent.matches(Beside.replaceAllIn(cells(spent).heading, ""))
      others = cells.indices.toVector.filterNot(at => AnyAmount.matches(cells(at).heading))
      (passed, rest) = others.span(isOfNumbers(table.rows.drop(head), _))
      names <- rest.headOption
    yield MoneyColumns(head, cells.size, names, passed, spent, currency(cells(spent).name))

  /** Whether the heading of a column, the first of its `rows`, says that it has numbers; or, where
    * it says nothing, whether they are all that stands below it.
    */
  private def isOfNumbers(rows: Vector[PageTableRow], at: Int): Boolean =
    val cells = rows.flatMap(_.cells.lift(at))
    val below = cells.drop(1).filterNot(cell => cell.isBlank || isTotal(cell))
    cells.headOption.exists(head =>
      Numbering.matches(head.heading) ||
        head.isBlank && below.nonEmpty && below.forall(cell => RowNumber.matches(cell.name))
    )

  private def currency(heading: String): Option[String] =
    Code.findAllMatchIn(UsSign.replaceAllIn(heading, Usd)).map(_.group(1)).toVector.distinct match
      case Vector(one) => Some(one)
      case _           => None

  private def rowsOf(
      table: PageTable,
      columns: MoneyColumns,
      year: Int,
      notes: Vector[NotRead]
  ): PublishedMoney =
    val all = table.rows.drop(columns.head + 1)
    val totals = all.indices.filter(at => columns.nameOf(all(at)).exists(isTotal))
    val rows = Partly.all(all.take(totals.headOption.getOrElse(all.size)).map(rowOf(columns, _)))
    val totalPlace = s"$Place: $TotalRow"
    val total = totals match
      case Seq(one) =>
        val read = rowOf(columns, all(one))
        if read.found.flatMap(_.spent).isEmpty && read.notRead.isEmpty then
          Partly.told(totalPlace, Reason.NotAmount)
        else read
      case Seq() => Partly.told(totalPlace, Reason.NoTotalRow)
      case _     => Partly.told(totalPlace, Reason.SeveralRows)
    val loose = Option.when(table.hasLooseText)(NotRead(Place, Reason.LooseText))
    val unnamed = Option.when(columns.currency.isEmpty)(
      NotRead(s"$Place, $SpentColumn", Reason.NotAmount)
    )
    PublishedMoney(
      year,
      columns.currency,
      rows.found,
      total.found.flatMap(_.spent).headOption,
      notes ++ loose ++ unnamed ++ rows.notRead ++ total.notRead
    )

  private def isTotal(cell: PageCell): Boolean =
    Total.matches(Beside.replaceAllIn(cell.heading, ""))

  /** A row with its sum; none for one that is blank, or a name over the whole width. */
  private def rowOf(columns: MoneyColumns, row: PageTableRow): Partly[PublishedSpent] =
    val name = columns.nameOf(row)
    val place = name.fold(Place)(of => s"$Place: ${of.name}")
    def told(reason: Reason) =
      Partly(
        name.map(of => PublishedSpent(of.name, None)).toVector,
        Vector(NotRead(place, reason))
      )
    row.cells.lift(columns.spent) match
      case _ if row.cells.filterNot(_.isRepeated).forall(_.isBlank) => Partly.Nothing
      case _ if row.cells.size != columns.width                     => told(Reason.ShortRow)
      case Some(cell) if name.exists(of => of.isMerged && cell.isMerged && of.text == cell.text) =>
        Partly.Nothing
      case Some(cell) if !cell.isBlank && name.isEmpty  => told(Reason.Nameless)
      case Some(cell) if !cell.isBlank && cell.isMerged => told(Reason.Merged)
      case Some(cell)                                   =>
        amount(cell.text, columns.currency) match
          case Right(sum) =>
            Partly(name.map(of => PublishedSpent(of.name, sum)).toVector, Vector.empty)
          case Left(reason) => told(reason)
      case None => told(Reason.ShortRow)

  /** The sum of a cell, `None` for an empty one or one that says that there is none. */
  private def amount(text: String, currency: Option[String]): Either[Reason, Option[BigDecimal]] =
    val line = PublishedText.line(PublishedText.short(text))
    val named = if currency.contains(Usd) then UsSign.replaceAllIn(line, Usd) else line
    val bare = currency.fold(named)(code => named.stripPrefix(code).stripSuffix(code).trim)
    val (whole, cents) = Sign.replaceAllIn(bare, "") match
      case WithCents(before, after)  => (before, after)
      case CommaCents(before, after) => (before, after)
      case before                    => (before, "0")
    PublishedText.figure(whole) match
      case CellFigure.Whole(units) => Right(Some(BigDecimal(s"${units.toString}.$cents")))
      case CellFigure.Nothing      => Right(None)
      case CellFigure.Unclear      => Left(Reason.NotAmount)
