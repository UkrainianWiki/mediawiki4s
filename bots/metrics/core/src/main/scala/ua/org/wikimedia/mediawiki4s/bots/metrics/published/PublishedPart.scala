package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Metric, People}

/** The figures of one part, results or targets, in one document: a tab, or without one the page.
  * `told` are the cells of the tab of which something was told and not read.
  */
private[published] final case class PublishedPart(
    part: Part,
    tab: Option[String],
    figures: Vector[PublishedFigure],
    told: Vector[CellRef]
):
  import PublishedPart.key

  private final case class Line(level: Level, name: String, direction: Option[String])

  private val byLine: Map[Line, Vector[PublishedFigure]] = figures.groupBy(of =>
    val within = of.direction.map(key).filter(_ => of.level == Level.Programme)
    Line(of.level, key(of.name), within)
  )

  private val cells: Map[PublishedFigure, CellRef] =
    figures.flatMap(of => PublishedTable.cellOf(of).map(cell => of -> cell.at)).toMap

  private val firstColumn = cells.values.map(_.column).minOption

  /** Each published direction, by its name as compared. */
  val directions: Vector[String] = figures
    .flatMap(of => if of.level == Level.Year then None else of.direction.map(key))
    .distinct

  /** The figures of a total of the direction. */
  def ofDirection(level: Level, direction: String): Vector[PublishedFigure] =
    byLine.getOrElse(Line(level, direction, None), Vector.empty)

  val ofYear: Vector[PublishedFigure] = byLine.getOrElse(Line(Level.Year, "", None), Vector.empty)

  val programmes: Vector[PublishedFigure] = figures.filter(_.level == Level.Programme)

  /** All figures of the programmes of the direction. */
  def rowsOf(direction: String): Vector[PublishedFigure] =
    programmes.filter(_.direction.exists(key(_) == direction))

  /** The figures of each line: of a programme, a direction, its sum of rows or the year. */
  def lines: Vector[Vector[PublishedFigure]] = byLine.values.toVector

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

  /** Whether some row was not read, which is told at the cell of its name. */
  def hasUnreadRows: Boolean = told.exists(isName)

  private def isOf(cell: CellRef, metric: String): Boolean =
    isName(cell) || figures.exists(of =>
      of.metric == metric && cells.get(of).exists(_.column == cell.column)
    )

  private def isName(cell: CellRef): Boolean = firstColumn.exists(cell.column < _)

private[published] object PublishedPart:

  /** A name as it is compared. */
  def key(name: String): String = KeptCell.key(name)

  /** The parts of each document, the page first: it is the report itself. */
  def all(figures: Vector[PublishedFigure], notRead: Vector[NotRead]): Vector[PublishedPart] =
    val told = notRead.flatMap(of => PublishedTable.cellAt(of.place))
    val tabs = figures.map(tabOf).distinct.sortBy(_.isDefined)
    for
      tab <- tabs
      part <- Part.values.toVector
      own = figures.filter(of => of.part == part && tabOf(of) == tab)
      if own.nonEmpty
    yield PublishedPart(part, tab, own, told.filter(of => tab.contains(of.tab)).map(_.at))

  private def tabOf(figure: PublishedFigure): Option[String] =
    PublishedTable.cellOf(figure).map(_.tab)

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
