package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.count.People
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Metric
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef

/** The figures of one part, results or targets, in one document: a tab, or without one the page.
  * `told` are the cells of the tab of which something was told and not read, and `hasUnknownColumn`
  * whether it has figures under a heading that the bot does not know, which may be of any metric.
  * `unread` are those of them that a programme's row may have, and `ownFormulas` are the cells of
  * programmes whose formula the bot does not follow.
  */
private[published] final case class PublishedPart(
    part: Part,
    tab: Option[String],
    figures: Vector[PublishedFigure],
    told: Vector[CellRef],
    unread: Vector[CellRef],
    hasUnknownColumn: Boolean,
    ownFormulas: Set[CellRef]
):
  private val byLine: Map[PublishedLine, Vector[PublishedFigure]] =
    figures.groupBy(_.line)

  private val cells: Map[PublishedFigure, CellRef] =
    figures.flatMap(of => of.cell.map(cell => of -> cell.at)).toMap

  private val firstColumn = cells.values.map(_.column).minOption

  /** Each published direction, by its name as compared. */
  val directions: Vector[String] = figures
    .flatMap(of => if of.level == Level.Year then None else of.directionKey)
    .distinct

  /** The figures of a total of the direction. */
  def ofDirection(level: Level, direction: String): Vector[PublishedFigure] =
    byLine.getOrElse(PublishedLine(level, direction, None, None), Vector.empty)

  val ofYear: Vector[PublishedFigure] =
    byLine.getOrElse(PublishedLine(Level.Year, "", None, None), Vector.empty)

  val programmes: Vector[PublishedFigure] = figures.filter(_.level == Level.Programme)

  private val byDirection: Map[String, Vector[PublishedFigure]] =
    programmes
      .flatMap(of => of.directionKey.map(_ -> of))
      .groupMap((direction, _) => direction)((_, figure) => figure)

  /** All figures of the programmes of the direction. */
  def rowsOf(direction: String): Vector[PublishedFigure] =
    byDirection.getOrElse(direction, Vector.empty)

  /** The figures of each line: of a programme, a direction, its sum of rows or the year. */
  def lines: Vector[Vector[PublishedFigure]] = byLine.values.toVector

  /** Whether the figure is made in a way that the bot does not follow. */
  def hasOwnFormula(figure: PublishedFigure): Boolean = cells.get(figure).exists(ownFormulas)

  /** Whether something of the metric was not read in the rows of the direction, down to its totals:
    * a cell of the column, or a row by the cell of its name.
    */
  def isTold(direction: String, metric: String): Boolean =
    val totals = Vector(Level.Rows, Level.Direction).flatMap(ofDirection(_, direction))
    val own = (rowsOf(direction) ++ totals).flatMap(cells.get).map(_.row)
    val others = figures
      .filterNot(of => of.level == Level.Programme || totals.contains(of))
      .flatMap(cells.get)
      .map(_.row)
    own.minOption.zip(own.maxOption).exists { (first, last) =>
      val above = others.filter(_ < first).maxOption.getOrElse(-1)
      told.exists(cell => cell.row > above && cell.row <= last && isOf(cell, metric))
    }

  /** The same for the whole tab. */
  def isTold(metric: String): Boolean = told.exists(isOf(_, metric))

  /** Whether the totals of the metric in the direction may be made of something else than its
    * figures here: something was not read, or a person added what the sheet does not have there.
    */
  def isUnsure(direction: String, metric: String): Boolean =
    isTold(direction, metric) || added(metric).exists(_.directionKey.forall(_ == direction))

  /** The same for the year. */
  def isUnsure(metric: String): Boolean = isTold(metric) || added(metric).nonEmpty

  private def added(metric: String): Vector[PublishedFigure] =
    figures.filter(of => tab.isDefined && of.metric == metric && !cells.contains(of))

  /** Whether a row may be there of which no figure was read. */
  def hasUnreadRows: Boolean =
    val rows = cells.values.map(_.row).toSet
    told.exists(cell => !rows(cell.row))

  /** Whether the row of the figure has something that was not read and may be of the metric: a cell
    * of its column, or of one that no figure tells the metric of.
    */
  def isUnread(of: PublishedFigure, metric: String): Boolean =
    cells.get(of).exists(at => told.exists(cell => cell.row == at.row && mayBeOf(cell, metric)))

  /** Whether a row without any figure may be a programme's, with one of the metric that was not
    * read.
    */
  def hasUnreadRow(metric: String): Boolean =
    val rows = cells.values.map(_.row).toSet
    unread.exists(cell => !rows(cell.row) && mayBeOf(cell, metric))

  private def mayBeOf(cell: CellRef, metric: String): Boolean =
    isOf(cell, metric) || !cells.values.exists(_.column == cell.column)

  private def isOf(cell: CellRef, metric: String): Boolean =
    isName(cell) || figures.exists(of =>
      of.metric == metric && cells.get(of).exists(_.column == cell.column)
    )

  private def isName(cell: CellRef): Boolean = firstColumn.exists(cell.column < _)

private[published] object PublishedPart:

  /** The parts of each document, the page first: it is the report itself. A figure of a programme
    * or direction that stands in no cell, since a person added it, goes with those of the sheet.
    */
  def all(figures: Vector[PublishedFigure], notRead: Vector[NotRead]): Vector[PublishedPart] =
    def cells(of: Vector[NotRead]) = of.flatMap(one => PublishedTable.cellAt(one.place))
    val told = cells(notRead.filterNot(of => LeavesNothing(of.reason)))
    val ofRows = cells(notRead.filter(of => OfRow(of.reason)))
    val own = cells(notRead.filter(_.reason == Reason.OwnFormula))
    val unknown = cells(notRead.filter(_.reason == Reason.ColumnUnknown)).map(_.tab).toSet
    val documents = for
      part <- Part.values.toVector
      (tab, ofPart) <- byDocument(figures.filter(_.part == part))
    yield PublishedPart(
      part,
      tab,
      ofPart,
      told.filter(of => tab.contains(of.tab)).map(_.at),
      ofRows.filter(of => tab.contains(of.tab)).map(_.at),
      tab.exists(unknown),
      own.filter(of => tab.contains(of.tab)).map(_.at).toSet
    )
    documents.sortBy(_.tab.isDefined)

  /** What is told and leaves no figure open that the bot looks for. */
  private val LeavesNothing = Set(Reason.ColumnNotCounted, Reason.OwnFormula)

  /** What is told of the row of a programme, or of a cell in it. */
  private val OfRow = Set(
    Reason.Nameless,
    Reason.SeveralRows,
    Reason.SeveralInDirection,
    Reason.LikeTotal,
    Reason.Merged,
    Reason.NotWhole,
    Reason.NoValue
  )

  private type Document = (Option[String], Vector[PublishedFigure])

  private def byDocument(figures: Vector[PublishedFigure]): Vector[Document] =
    val (loose, placed) =
      figures.partition(of => of.level != Level.Year && tabOf(of).isEmpty)
    val tabs = figures.map(tabOf).distinct
    placed.filter(_.level != Level.Year).flatMap(tabOf).distinct match
      case Vector(sheet) =>
        val own = placed.filter(tabOf(_).contains(sheet))
        val others = placed.filter(tabOf(_).isEmpty)
        val further = tabs.flatten.filter(_ != sheet)
        val all = (None -> others) +: (Some(sheet) -> (own ++ missing(loose, own))) +:
          further.map(tab => Some(tab) -> placed.filter(tabOf(_).contains(tab)))
        all.filter((_, figures) => figures.nonEmpty)
      case _ => tabs.map(tab => tab -> figures.filter(tabOf(_) == tab))

  /** Those of the added figures that the sheet's `own` have not, each with the name and in the
    * direction of the one row that it can be of.
    */
  private def missing(
      added: Vector[PublishedFigure],
      own: Vector[PublishedFigure]
  ): Vector[PublishedFigure] =
    val rows = own.distinctBy(_.line)
    added
      .map(of =>
        rows.filter(isSameRow(_, of)) match
          case Vector(row) => of.copy(name = row.name, direction = row.direction)
          case _           => of
      )
      .filterNot(of => own.exists(one => one.metric == of.metric && isSameRow(one, of)))

  /** Whether `added` may be of the row of `one`. */
  private def isSameRow(one: PublishedFigure, added: PublishedFigure): Boolean =
    one.level == added.level && one.key == added.key &&
      (added.direction.isEmpty || one.directionKey == added.directionKey)

  private def tabOf(figure: PublishedFigure): Option[String] =
    figure.cell.map(_.tab)

  /** Whether the bot counts the metric so that a published figure of it can be compared. The others
    * are never added up, or no form reads them.
    */
  def isCompared(metric: String): Boolean = isOfPeople(metric) || isOfPages(metric) ||
    Metric.of(metric).exists(of => of == Metric.Organisers || of == Metric.Partnerships)

  def isOfPeople(metric: String): Boolean = Metric.of(metric).exists(People.Metrics)

  /** What a year has once, whatever has it: pages and files. */
  def isOfPages(metric: String): Boolean = Metric.of(metric).exists {
    case Metric.Files | Metric.PagesCreated(_) | Metric.PagesImproved(_) => true
    case _                                                               => false
  }
