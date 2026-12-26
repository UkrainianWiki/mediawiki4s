package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** A tab of a spreadsheet with a row for each programme, under the headings of directions, and a
  * column for each metric. A direction ends with its "Preliminary total", the sum of its rows, and
  * its "Total", that sum with a coefficient; the "Grand total" is the year's.
  *
  * The year and the part are those of the tab's name. A year in a title or a heading decides
  * nothing, since a tab is often copied from that of the year before: it is told once.
  *
  * A place is a cell, `2025 Results!B19`; what is said of a row stands at its name's cell. A total
  * whose rows are not all read is given still: what is told of them is at cells of the same column,
  * or of the names'.
  */
object ProgrammeSheet extends PublishedForm:

  val name: String = "spreadsheet with a row for each programme"

  def read(document: Document, year: Int): Option[Reading] = document match
    case Document.Grid(sheet) if PublishedText.years(sheet.name).forall(_ == year) =>
      for
        head <- SheetHead.of(sheet)
        part <- partOf(sheet.name, head.metrics)
      yield Tab(sheet, head, part).reading(yearsNamed(sheet, head, year))
    case _ => None

  private val Plan = """\b(?:plans?|planned|targets?)\b""".r
  private val Results = """\bresults?\b""".r

  /** By the tab's name, or by its columns of pages where the name says neither. */
  private def partOf(tab: String, columns: Vector[MetricColumn]): Option[Part] =
    val name = PublishedText.name(tab)
    val named = Plan.findFirstIn(name).map(_ => Part.Target).toVector ++
      Results.findFirstIn(name).map(_ => Part.Result)
    val told = if named.nonEmpty then named else columns.flatMap(_.part).distinct
    Option(told).collect { case Vector(one) => one }

  /** The note that the title or a column's heading names another year. */
  private def yearsNamed(sheet: Sheet, head: SheetHead, year: Int): Option[NotRead] =
    val others = sheet.cells.toVector
      .filter((at, _) => at.row < head.row || at.row == head.row && at.column >= head.names)
      .map((_, cell) => PublishedText.years(cell.value))
      .filterNot(_.contains(year))
      .flatten
    Option.when(others.nonEmpty)(
      NotRead(
        s"${sheet.name}: headings",
        s"they name ${others.distinct.sorted.mkString(", ")}; read as ${year.toString}"
      )
    )

  /** A direction with the name that its figures are given under, `None` where its rows may be of
    * several.
    */
  private final case class Called(direction: SheetDirection, name: Option[String])

  /** Rows by the names that a total's `sum` gives them. */
  private type Known = Map[Int, String]

  /** What the figures of a row are of. */
  private final case class Owner(
      level: Level,
      name: String,
      direction: Option[String],
      known: Known
  )

  /** What a part of the tab gave. */
  private final case class Partly(figures: Vector[PublishedFigure], notRead: Vector[NotRead])

  private object Partly:
    val Nothing: Partly = Partly(Vector.empty, Vector.empty)
    def all(parts: Vector[Partly]): Partly =
      Partly(parts.flatMap(_.figures), parts.flatMap(_.notRead))

  private final class Tab(sheet: Sheet, head: SheetHead, part: Part):

    def reading(years: Option[NotRead]): Reading =
      val lines = SheetLine.all(sheet, head)
      val directions = called(SheetDirections.of(lines, taken))
      val read = Partly.all(
        grand(lines.filter(_.kind == LineKind.Grand), directions) +: directions.map(of =>
          direction(of.direction, of.name)
        )
      )
      Reading(
        name,
        read.figures,
        Vector.empty,
        years.toVector ++ head.notRead ++ unheaded(directions) ++ read.notRead
      )

    private def value(at: CellRef): String = sheet.cells.get(at).fold("")(_.value)

    private def told(line: SheetLine, why: String): Partly =
      Partly(Vector.empty, Vector(NotRead(sheet.place(CellRef(head.names, line.row)), why)))

    private def formula(at: CellRef): Option[SumFormula] =
      for
        cell <- sheet.cells.get(at)
        text <- cell.formula
        sum <- SumFormula.read(text)
      yield sum

    private def taken(total: SheetLine): Vector[Set[Int]] =
      head.metrics.flatMap(column =>
        formula(CellRef(column.at, total.row)).map(sum =>
          (sum.plus ++ sum.minus).filter(_.column == column.at).map(_.row).toSet
        )
      )

    /** Each by its heading, or by its order where that is not one name of it alone. */
    private def called(directions: Vector[SheetDirection]): Vector[Called] =
      val times = directions.flatMap(_.headings).groupMapReduce(_.key)(_ => 1)(_ + _)
      directions.zipWithIndex.map { (direction, at) =>
        val own = Option(direction.headings).collect {
          case Vector(one) if times(one.key) == 1 && !direction.rows.exists(_.key == one.key) =>
            one.name.stripSuffix(":").trim
        }
        val name = own.getOrElse(s"$ByOrder ${(at + 1).toString}")
        Called(direction, Option.when(direction.unsure.isEmpty && !isBare(direction))(name))
      }

    private val ByOrder = "direction"

    private def isBare(direction: SheetDirection): Boolean =
      direction.headings.isEmpty && direction.rows.isEmpty

    private def unheaded(directions: Vector[Called]): Option[NotRead] =
      val byOrder = directions.zipWithIndex.collect {
        case (Called(_, Some(name)), at) if name == s"$ByOrder ${(at + 1).toString}" => name
      }
      Option.when(byOrder.nonEmpty)(
        NotRead(
          sheet.name,
          "directions without a heading of their own are called by their order: " +
            byOrder.mkString(", ")
        )
      )

    private def grand(lines: Vector[SheetLine], directions: Vector[Called]): Partly = lines match
      case Vector(one) =>
        val totals = for
          Called(direction, name) <- directions
          total <- direction.total
          of <- name
        yield total.row -> of
        figures(one, Owner(Level.Year, "", None, totals.toMap))
      case Vector() =>
        Partly(
          Vector.empty,
          Vector(NotRead(sheet.name, """the sheet has no row "Grand total""""))
        )
      case several => Partly.all(several.map(told(_, """several rows are called "Grand total"""")))

    private def direction(direction: SheetDirection, name: Option[String]): Partly =
      val times = direction.rows.groupMapReduce(_.key)(_ => 1)(_ + _)
      val named = direction.rows.filter(line => line.kind == LineKind.Named && times(line.key) == 1)
      val rows = direction.rows.map(line =>
        line.kind match
          case LineKind.Unnamed    => told(line, "a row without a name")
          case LineKind.OtherTotal =>
            told(line, "it may be a total, and is not one that the bot knows")
          case _ if times(line.key) > 1 =>
            told(line, "several rows of the direction have this name")
          case _ => figures(line, Owner(Level.Programme, line.name, name, Map.empty))
      )
      Partly.all(rows :+ name.fold(untotalled(direction))(totals(direction, named, _)))

    private def untotalled(direction: SheetDirection): Partly = direction.unsure match
      case Some(line) =>
        told(line, "it cannot be told where a direction begins, so its totals are not read")
      case None => Partly.all(direction.totals.map(told(_, "a total without rows of its own")))

    private def totals(
        direction: SheetDirection,
        named: Vector[SheetLine],
        name: String
    ): Partly =
      val rows = named.map(line => line.row -> line.name).toMap
      val withPreliminary = rows ++ direction.preliminary.map(line => line.row -> line.name)
      def read(line: Option[SheetLine], level: Level, known: Known): Partly =
        line.fold(Partly.Nothing)(figures(_, Owner(level, name, Some(name), known)))
      val lacking = direction.first
        .filter(_ => direction.total.isEmpty)
        .fold(Partly.Nothing)(told(_, """the direction has no row "Total""""))
      Partly.all(
        Vector(
          read(direction.preliminary, Level.Rows, rows),
          read(direction.total, Level.Direction, withPreliminary),
          lacking
        )
      )

    private def figures(line: SheetLine, owner: Owner): Partly =
      Partly.all(head.metrics.map(figure(line, owner, _)))

    private def figure(line: SheetLine, owner: Owner, column: MetricColumn): Partly =
      val at = CellRef(column.at, line.row)
      PublishedText.figure(value(at)) match
        case CellFigure.Nothing => Partly.Nothing
        case CellFigure.Unclear =>
          Partly(Vector.empty, Vector(NotRead(sheet.place(at), "not a whole number")))
        case CellFigure.Whole(number) =>
          val read = PublishedFigure(
            part,
            owner.level,
            owner.name,
            owner.direction,
            column.metric,
            number,
            sheet.place(at),
            comment(at),
            sum(at, owner.known)
          )
          Partly(Vector(read), Vector.empty)

    /** The comments of a cell, its row's name and its column's heading. */
    private def comment(at: CellRef): Option[String] =
      val all = Vector(at, at.copy(column = head.names), at.copy(row = head.row))
        .flatMap(sheet.cells.get(_).flatMap(_.comment))
        .filterNot(_.isBlank)
        .distinct
      Option.when(all.nonEmpty)(all.mkString("\n"))

    /** What the formula of a total takes, `None` when that is not all of its column's `known` rows.
      * A cell without a figure in another row adds nothing, and is left out.
      */
    private def sum(at: CellRef, known: Known): Option[PublishedSum] =
      def name(cell: CellRef): Option[String] =
        known.get(cell.row).filter(_ => cell.column == at.column)
      def names(cells: Vector[CellRef]): Option[Vector[String]] =
        Option.when(
          cells.forall(cell => name(cell).isDefined || PublishedText.isBlank(value(cell)))
        )(cells.flatMap(name))
      for
        read <- formula(at)
        rows <- names(read.plus)
        without <- names(read.minus)
        if rows.nonEmpty || without.nonEmpty
      yield PublishedSum(rows, without, read.times, read.roundedTo)
