package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.Metric

/** A column of figures, and the id of the metric that they are of. */
private[published] final case class MetricColumn(at: Int, metric: String):

  /** What the column tells of its sheet: results have a column each for pages created and improved,
    * and a plan one for both.
    */
  def part: Option[Part] = metric.takeWhile(_ != ':') match
    case MetricColumn.Together              => Some(Part.Target)
    case "pages_created" | "pages_improved" => Some(Part.Result)
    case _                                  => None

private[published] object MetricColumn:

  /** The metric of a project's pages, created and improved in one number. */
  val Together: String = "pages"

/** The row of a [[ProgrammeSheet]] that names its columns, and what they are: `names` the column of
  * the rows' names, `metrics` those read, and `counted` all that hold figures, those not read too.
  */
private[published] final case class SheetHead(
    row: Int,
    names: Int,
    metrics: Vector[MetricColumn],
    counted: Vector[Int],
    notRead: Vector[NotRead]
)

private[published] object SheetHead:

  /** `None` for a sheet without such a row, or without a column that names totals. */
  def of(sheet: Sheet): Option[SheetHead] =
    val headings = sheet.cells.toVector
      .groupMap((at, _) => at.row)((at, cell) => Heading(at, PublishedText.heading(cell.value)))
    for
      row <- headings.collect { case (row, own) if isHead(own.map(_.text)) => row }.minOption
      own = headings(row).sortBy(_.at.column)
      metrics = own.flatMap(of => metric(of.text).map(MetricColumn(of.at.column, _)))
      first <- metrics.map(_.at).minOption
      names <- namesColumn(sheet, row, first)
    yield head(sheet, own.map(of => of.at.column -> of.text).toMap, SheetPlace(row, names), metrics)

  private final case class Heading(at: CellRef, text: String)
  private final case class SheetPlace(row: Int, names: Int)

  private val AllParticipants = "participants (total"

  private def isHead(headings: Vector[String]): Boolean =
    headings.contains("editors (total)") && headings.exists(_.startsWith(AllParticipants))

  /** The first column left of the figures that names a total. */
  private def namesColumn(sheet: Sheet, row: Int, before: Int): Option[Int] =
    sheet.cells.collect {
      case (at, cell)
          if at.row > row && at.column < before && isWholeTotal(
            PublishedText.heading(cell.value)
          ) =>
        at.column
    }.minOption

  private def isWholeTotal(name: String): Boolean =
    name == SheetLine.GrandTotal || name == SheetLine.Total

  private def head(
      sheet: Sheet,
      headings: Map[Int, String],
      place: SheetPlace,
      metrics: Vector[MetricColumn]
  ): SheetHead =
    val times = metrics.groupMapReduce(_.metric)(_ => 1)(_ + _)
    val (single, several) = metrics.partition(of => times(of.metric) == 1)
    val withNumbers = sheet.cells.collect {
      case (at, cell) if at.row > place.row && at.column > place.names && isNumber(cell) =>
        at.column
    }.toSet
    val others = (withNumbers -- metrics.map(_.at)).toVector.sorted
      .filterNot(at => headings.get(at).exists(_.startsWith("comment")))
    def told(at: Int, why: String): NotRead = NotRead(sheet.place(CellRef(at, place.row)), why)
    SheetHead(
      place.row,
      place.names,
      single,
      (metrics.map(_.at) ++ others).sorted,
      several.map(of => told(of.at, "several columns have this meaning")) ++
        others
          .filterNot(at => headings.get(at).exists(_.startsWith("content pages (total")))
          .map(told(_, "the bot does not count this column"))
    )

  private def isNumber(cell: SheetCell): Boolean = PublishedText.figure(cell.value) match
    case CellFigure.Whole(_) => true
    case _                   => false

  private val People: Map[String, Metric] = Map(
    "editors (returning)" -> Metric.ReturningEditors,
    "editors (new)" -> Metric.NewEditors,
    "editors (total)" -> Metric.Editors,
    "non-editor participants" -> Metric.NonEditors,
    "organizers (volunteers + staff)" -> Metric.Organisers,
    "partnerships" -> Metric.Partnerships
  )

  private val Created = "([^:]+): ?created".r
  private val Improved = "([^:]+): ?improved".r
  private val Pages = """content pages \(([^()]+)\)""".r

  /** The projects as a sheet calls them, some shorter than on a report's page. */
  private val ProjectOf: Map[String, String] = FundTable.ProjectOf ++ Map(
    "commons" -> FundTable.Commons,
    "incubator" -> "incubator",
    "wikispecies" -> "species",
    "wikifunctions" -> "wikifunctions"
  )

  private def metric(heading: String): Option[String] = heading match
    case Created(name)  => ProjectOf.get(name).map(created)
    case Improved(name) => ProjectOf.get(name).map(Metric.PagesImproved(_).id)
    case Pages(name)    => ProjectOf.get(name).map(together)
    case all if all.startsWith(AllParticipants) => Some(Metric.Participants.id)
    case people                                 => People.get(people).map(_.id)

  private def created(project: String): String = FundColumn.ResultCreated.ofPages(project).id

  /** Pages created and improved in one number; those of Commons are its files. */
  private def together(project: String): String =
    if project == FundTable.Commons then Metric.Files.id else s"${MetricColumn.Together}:$project"

/** A cell as a person is told of it, `2025 Results!B19`. */
extension (sheet: Sheet)
  private[published] def place(at: CellRef): String = s"${sheet.name}!${at.text}"
