package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.{Metric, TargetMetric}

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
  val Together: String = TargetMetric.PagesName

/** The row of a [[ProgrammeSheet]] that names its columns, and what they are: `names` the column of
  * the rows' names, `metrics` those read, `counted` all that hold figures, those not read too, and
  * `comments` those with a text on each row. The table goes down to the row `end`, without it.
  */
private[published] final case class SheetHead(
    row: Int,
    end: Int,
    names: Int,
    metrics: Vector[MetricColumn],
    counted: Vector[Int],
    comments: Vector[Int],
    notRead: Vector[NotRead]
)

private[published] object SheetHead:

  /** What is told of a column that the form has and the bot does not count: no metric of the bot's
    * can stand in it.
    */
  val NotCounted: String = "the bot does not count this column"

  /** What is told of figures under any other heading, which may be another wording of a metric's.
    */
  val Unknown: String = "the bot does not know what this column has"

  /** `None` for a sheet without such a row or without a column that names totals; why nothing of it
    * is read where it cannot be told which column that is.
    */
  def of(sheet: SheetView): Option[Either[NotRead, SheetHead]] =
    val headings = sheet.rows.map((row, columns) =>
      HeadingRow(
        row,
        columns.map(at => Heading(at, PublishedText.heading(sheet.text(CellRef(at, row)))))
      )
    )
    for
      own <- headings.find(_.isHead)
      first <- own.metrics.map(_.at).minOption
      second = headings.find(of => of.row > own.row && isSecond(own, of))
      end = second.fold(Int.MaxValue)(_.row)
      names <- namesColumn(headings.filter(of => of.row > own.row && of.row < end), first)
    yield names match
      case None     => Left(NotRead(sheet.name, "several columns name totals"))
      case Some(at) =>
        val below = sheet.rows.filter((row, _) => row > own.row && row < end)
        val unknown = unknownHeadings(sheet, below, own.metrics.map(_.at), at)
        Right(head(sheet, own, Below(unknown.getOrElse(end), at)))

  /** Whether a row below the headings has those of another table: one in a column of figures, or
    * several anywhere. A comment may be the name of a metric too.
    */
  private def isSecond(own: HeadingRow, row: HeadingRow): Boolean =
    val figures = own.metrics.map(_.at)
    val names = row.metrics.map(_.at).filter(at => figures.minOption.exists(_ <= at))
    names.sizeIs > 1 || names.exists(figures.contains)

  /** The first of `rows` that names the columns of another table, though none of them is known: a
    * row with words alone in the columns of `figures`, below one that has a number there. With a
    * name of its own it has to have two different words, since a programme may have a word in place
    * of its figures.
    */
  private def unknownHeadings(
      sheet: SheetView,
      rows: Vector[(Int, Vector[Int])],
      figures: Vector[Int],
      names: Int
  ): Option[Int] =
    def isHeadings(row: Int, cells: Vector[CellRef]): Boolean =
      val words = cells
        .filterNot(sheet.isBlank)
        .map(at => PublishedText.heading(sheet.text(at)))
        .distinct
      val isNamed = !sheet.isBlank(CellRef(names, row))
      !cells.exists(isNumber(sheet, _)) && words.forall(Word.matches) &&
      words.nonEmpty && (!isNamed || words.sizeIs > 1)
    rows
      .map((row, columns) => row -> columns.filter(figures.contains).map(CellRef(_, row)))
      .dropWhile((_, cells) => !cells.exists(isNumber(sheet, _)))
      .collectFirst { case (row, cells) if isHeadings(row, cells) => row }

  /** What may name a column: letters, no digit, and no error of a formula. */
  private val Word = """[^#0-9][^0-9]*""".r

  private final case class Heading(at: Int, text: String)

  private final case class HeadingRow(row: Int, cells: Vector[Heading]):
    def isHead: Boolean =
      cells.exists(_.text == "editors (total)") && cells.exists(_.text.startsWith(AllParticipants))
    def metrics: Vector[MetricColumn] =
      cells.flatMap(of => metric(of.text).map(MetricColumn(of.at, _)))

  /** What stands below the headings: where it ends, and the column of its rows' names. */
  private final case class Below(end: Int, names: Int)

  private val AllParticipants = "participants (total"

  /** The one column left of the figures that names a total, or of several the one that has the
    * grand total; `Some(None)` where that is not one either.
    */
  private def namesColumn(rows: Vector[HeadingRow], before: Int): Option[Option[Int]] =
    def having(names: Set[String]): Vector[Int] =
      rows.flatMap(_.cells.filter(of => of.at < before && names(of.text)).map(_.at)).distinct
    val all = having(Set(SheetLine.GrandTotal, SheetLine.Total))
    val grand = having(Set(SheetLine.GrandTotal))
    Option.when(all.nonEmpty)(Vector(all, grand).collectFirst { case Vector(one) => one })

  private def head(sheet: SheetView, own: HeadingRow, below: Below): SheetHead =
    val metrics = own.metrics
    val times = metrics.groupMapReduce(_.metric)(_ => 1)(_ + _)
    val (single, several) = metrics.partition(of => times(of.metric) == 1)
    val (wide, read) =
      single.partition(of => sheet.merge(CellRef(of.at, own.row)).exists(_.isWide))
    val headings = own.cells.map(of => of.at -> of.text).toMap
    def isCalled(at: Int, name: String => Boolean): Boolean = headings.get(at).exists(name)
    val others = sheet.rows
      .filter((row, _) => row > own.row && row < below.end)
      .flatMap((row, columns) => columns.filter(at => isNumber(sheet, CellRef(at, row))))
      .distinct
      .sorted
      .filterNot(at =>
        at <= below.names || metrics.exists(_.at == at) || isCalled(at, Comments.matches)
      )
    def told(at: Int, why: String): NotRead = NotRead(sheet.place(CellRef(at, own.row)), why)
    SheetHead(
      own.row,
      below.end,
      below.names,
      read,
      (metrics.map(_.at) ++ others).sorted,
      own.cells.filter(of => of.at > below.names && Comments.matches(of.text)).map(_.at),
      several.map(of => told(of.at, "several columns have this meaning")) ++
        wide.map(of => told(of.at, "the heading is merged over several columns")) ++
        others
          .filterNot(isCalled(_, _.startsWith("content pages (total")))
          .map(at => told(at, if isCalled(at, Uncounted) then NotCounted else Unknown)) ++
        Option.when(below.end < Int.MaxValue)(
          NotRead(
            sheet.place(CellRef(below.names, below.end)),
            "a second table, of which nothing is read"
          )
        )
    )

  private val Comments = "comments?".r

  /** Something with a digit and no letter: `120`, `~100`, `1.5`. */
  private val Number = """[^\p{L}0-9]*[0-9][^\p{L}]*""".r

  private def isNumber(sheet: SheetView, at: CellRef): Boolean =
    sheet.lacksValue(at) || Number.matches(sheet.text(at))

  private val People: Map[String, Metric] = Map(
    "editors (returning)" -> Metric.ReturningEditors,
    "editors (new)" -> Metric.NewEditors,
    "editors (total)" -> Metric.Editors,
    "non-editor participants" -> Metric.NonEditors,
    "organizers (volunteers + staff)" -> Metric.Organisers,
    "partnerships" -> Metric.Partnerships
  )

  /** Headings of the form whose figures the bot does not count. */
  private val Uncounted =
    Set("organizers (new)", "new organizers", "number of new organizers")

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
    if project == FundTable.Commons then Metric.Files.id
    else s"${MetricColumn.Together}:$project"
