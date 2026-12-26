package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.Metric

/** The page of a yearly report of a Community Fund grant on Meta: a table of people, one of the
  * projects' pages and one of metrics that the affiliate named. It has the year's totals alone.
  *
  * The year is that of the page's title. A year in a heading or a caption decides nothing, since a
  * page is often copied from that of the year before: it is told once.
  */
object FundReport extends PublishedForm:

  val name: String = "yearly report of a Community Fund grant"

  /** A page without exactly one table of people is not of this form. */
  def read(document: Document, year: Int): Option[Reading] = document match
    case Document.Page(title, text) if isOf(title, year) =>
      val tables = PageTables.read(text)
      val found = FundTable.values.toVector.map(kind => kind -> tables.flatMap(Headed.of(kind, _)))
      Option.when(found.exists((kind, own) => kind == FundTable.People && own.size == 1)) {
        val headed = found.flatMap((_, own) => own)
        val parts = found.map(readKind)
        Reading(
          name,
          parts.flatMap(_.figures),
          headed.flatMap(sheets).distinct,
          yearsNamed(text, headed, year).toVector ++ parts.flatMap(_.notRead)
        )
      }
    case _ => None

  /** Whether `title` names `year` and no other, or none. The last part of a title is the report's
    * own, and one before it tells the report's year only when it is nothing but years: the grant's
    * name may say when it began. Of several years none is chosen.
    */
  private def isOf(title: String, year: Int): Boolean =
    val parts = CutYears.replaceAllIn(title, "$1-$2").split('/').toVector.reverse
    val own = parts.take(1).flatMap(years)
    val before = parts.drop(1).filter(OnlyYears.matches).map(years).find(_.nonEmpty)
    val named = if own.nonEmpty then own else before.getOrElse(Vector.empty)
    named.forall(_ == year)

  /** The years of a text; `2024-25` names two. */
  private def years(text: String): Vector[Int] =
    PublishedText.years(ShortSpan.replaceAllIn(text, "$1 20$2"))

  private val ShortSpan = """(?<![0-9])(20[0-9]{2}) ?[-–—] ?([0-9]{2})(?![0-9])""".r

  /** Two years that the `/` between them makes two parts of a title. */
  private val CutYears = """(?<![0-9])(20[0-9]{2})/([0-9]{2})(?![0-9])""".r
  private val OnlyYears = """[\s0-9–—-]+""".r

  /** A table of a kind, cut at the row of its columns' names, and the column of its rows' names. */
  private final case class Headed(
      kind: FundTable,
      table: PageTable,
      header: Vector[PageCell],
      names: Int,
      rows: Vector[PageTableRow]
  ):
    val headings: Vector[String] = header.map(cell => PublishedText.heading(cell.text))

  private object Headed:

    /** `None` unless exactly one row names the columns, one of them of figures. */
    def of(kind: FundTable, table: PageTable): Option[Headed] =
      val heads = for
        (row, at) <- table.rows.zipWithIndex
        (cell, names) <- row.cells.zipWithIndex
        if !cell.isRepeated && PublishedText.heading(cell.text) == kind.names
      yield Head(at, names)
      heads match
        case Vector(Head(at, names)) =>
          Some(Headed(kind, table, table.rows(at).cells, names, table.rows.drop(at + 1)))
            .filter(_.headings.exists(of => kind.columns.exists(_.mayBe(of))))
        case _ => None

    /** Where the row of the columns' names is, and in it the column of the rows' names. */
    private final case class Head(row: Int, names: Int)

  /** What a part of the page gave. */
  private final case class Partly(figures: Vector[PublishedFigure], notRead: Vector[NotRead])

  private object Partly:
    def told(place: String, why: String): Partly = Partly(Vector.empty, Vector(NotRead(place, why)))
    def all(parts: Vector[Partly]): Partly =
      Partly(parts.flatMap(_.figures), parts.flatMap(_.notRead))
    val Nothing: Partly = Partly(Vector.empty, Vector.empty)

  private def readKind(kind: FundTable, tables: Vector[Headed]): Partly = tables match
    case Vector(one) if !one.table.isLaidOut =>
      Partly.told(kind.place, "the table's merged cells make it too big")
    case Vector(one) => readTable(one)
    case Vector()    => Partly.told(kind.place, "the page has no such table")
    case _           => Partly.told(kind.place, "the page has several such tables")

  /** A column of figures, and where it stands. */
  private final case class Placed(column: FundColumn, at: Int)

  private def readTable(table: Headed): Partly =
    val (lacking, columns) = table.kind.columns.partitionMap(placed(table, _))
    val rowsOf = table.rows.flatMap(rowName(table, _)).groupBy(identity)
    val rows = table.rows.map { row =>
      val isOnly = rowName(table, row).forall(rowsOf(_).size == 1)
      readRow(table, columns, row, isOnly)
    }
    val loose = Option.when(table.table.hasLooseText)(
      NotRead(table.kind.place, "it has text in no cell, which is not read")
    )
    Partly.all(Partly(Vector.empty, lacking ++ loose) +: rows)

  /** The one column that could be this one, when it has its very name. */
  private def placed(table: Headed, column: FundColumn): Either[NotRead, Placed] =
    val like = table.headings.zipWithIndex.filter((heading, _) => column.mayBe(heading))
    like match
      case Vector((heading, at)) if column.isExactly(heading) => Right(Placed(column, at))
      case _                                                  =>
        Left(
          NotRead(
            s"${table.kind.place}, ${column.title}",
            "the table has no column of this name alone"
          )
        )

  /** The longest text that is looked at as a name, or as one that says that there is no figure. */
  private val MostName = 200

  /** A name's text, a long one cut with `…`, by which it is no name that the form has. */
  private def named(cell: PageCell): String =
    if cell.text.length <= MostName then PublishedText.line(cell.text)
    else
      val end = if cell.text.charAt(MostName - 1).isHighSurrogate then MostName - 1 else MostName
      PublishedText.line(cell.text.take(end)) + "…"

  private def isBlank(cell: PageCell): Boolean =
    cell.text.length <= MostName && PublishedText.isBlank(cell.text)

  /** A row's name as rows are told apart by it, `None` for a row without one. */
  private def rowName(table: Headed, row: PageTableRow): Option[String] =
    row.cells.lift(table.names).filterNot(isBlank).map(cell => PublishedText.name(named(cell)))

  private def readRow(
      table: Headed,
      columns: Vector[Placed],
      row: PageTableRow,
      isOnly: Boolean
  ): Partly =
    val name = row.cells.lift(table.names)
    val title = name.filterNot(isBlank).map(named)
    val place = title.fold(table.kind.place)(of => s"${table.kind.place}: $of")
    // A name that goes on over the other columns heads the rows below it.
    def saysMore(cell: PageCell): Boolean = !isBlank(cell) &&
      !name.exists(of => of.isMerged && cell.isRepeated && cell.text == of.text)
    val isWhole = row.cells.size == table.header.size
    val figures = columns.flatMap(of => row.cells.lift(of.at).filter(saysMore).map(of -> _))
    if !isWhole && !row.cells.filterNot(_.isRepeated).forall(isBlank) then
      Partly.told(place, "the row has not as many cells as the table has columns")
    else if figures.isEmpty then Partly.Nothing
    else if title.isEmpty then Partly.told(place, "a row without a name")
    else if !isOnly then Partly.told(place, "several rows have this name")
    else
      val counted = figures.flatMap((of, cell) =>
        rowName(table, row).flatMap(table.kind.metric(_, of.column)).map(Counted(of, cell, _))
      )
      if rowName(table, row).exists(table.kind.isNotCounted) then
        Partly.told(place, "the bot does not count this")
      else if counted.isEmpty then Partly.told(place, "a row that the bot does not know")
      else Partly.all(counted.map(figure(table, place, comment(table, row), _)))

  /** A cell under one of the columns, with the metric that it is of. */
  private final case class Counted(under: Placed, cell: PageCell, metric: Metric)

  private def figure(
      table: Headed,
      place: String,
      comment: Option[String],
      of: Counted
  ): Partly =
    val cellPlace = s"$place, ${named(table.header(of.under.at))}"
    PublishedText.figure(of.cell.text) match
      case _ if of.cell.isMerged    => Partly.told(cellPlace, "the cell is merged with another")
      case CellFigure.Nothing       => Partly.Nothing
      case CellFigure.Unclear       => Partly.told(cellPlace, "not a whole number")
      case CellFigure.Whole(number) =>
        val read = PublishedFigure(
          of.under.column.part,
          Level.Year,
          "",
          None,
          of.metric.id,
          number,
          place,
          comment,
          None
        )
        Partly(Vector(read), Vector.empty)

  private def comment(table: Headed, row: PageTableRow): Option[String] =
    table.headings.zipWithIndex.collect {
      case (heading, at) if Comments.matches(heading) => at
    } match
      case Vector(at) => row.cells.lift(at).filterNot(isBlank).map(_.text)
      case _          => None

  private val Comments = """comments?\b.*""".r

  private val YearOfGrant = """(?i)\byear\s*([0-9]{1,2})\b""".r
  private val SwitchedBy = """(?i)#switch:\s*(year\s*[0-9]{1,2})\s*\|""".r

  /** How the template at the top of the page is given the year that it shows. */
  private val YearOfPage = """(?i)\|\s*year\s*=\s*(year\s*[0-9]{1,2})\s*[|}]""".r

  /** The note that headings name another year, or not all the same `Year 2` of the grant. */
  private def yearsNamed(text: String, tables: Vector[Headed], year: Int): Option[NotRead] =
    val headings = tables
      .flatMap(of => of.table.section.toVector ++ of.table.caption ++ of.header.map(_.text))
      .distinct
    val others = headings.map(PublishedText.years).filterNot(_.contains(year)).flatten
    val switches = for
      table <- tables
      row <- table.rows
      cell <- row.cells.filterNot(_.isRepeated)
      switch <- SwitchedBy.findAllMatchIn(cell.source)
    yield switch.group(1)
    val ofPage = YearOfPage.findFirstMatchIn(text).map(_.group(1)).toVector
    val ofGrant = (headings ++ switches ++ ofPage)
      .flatMap(YearOfGrant.findAllMatchIn(_))
      .map(_.group(1).toInt)
      .distinct
      .sorted
    val named = others.distinct.sorted.map(_.toString) ++
      (if ofGrant.size > 1 then ofGrant.map(of => s"Year ${of.toString}") else Vector.empty)
    Option.when(named.nonEmpty)(
      NotRead("Headings", s"they name ${named.mkString(", ")}; read as ${year.toString}")
    )

  /** An id is longer than the `e` of a sheet that is published in another way. */
  private val SheetLink =
    """https?://docs\.google\.com/spreadsheets/(?:u/[0-9]+/)?d/([\w-]{10,})([^\s\]|<>"]*)""".r
  private val Tab = """[#?&]gid=([0-9]{1,18})(?![0-9])""".r.unanchored

  /** The sheets that the texts of a table's cells link to. */
  private def sheets(table: Headed): Vector[SheetAddress] =
    for
      row <- table.rows
      cell <- row.cells.filterNot(_.isRepeated)
      address <- SheetLink.findAllMatchIn(cell.text).collect { case SheetLink(document, rest) =>
        SheetAddress(document, tab(rest))
      }
    yield address

  /** The tab of an address: a browser opens that of the fragment, where there are two. */
  private def tab(rest: String): Option[Long] =
    val (query, fragment) = rest.span(_ != '#')
    Vector(fragment, query).collectFirst { case Tab(id) => id.toLong }
