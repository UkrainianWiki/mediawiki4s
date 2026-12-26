package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** A tab of a spreadsheet with a row for each programme, under the headings of directions, and a
  * column for each metric. A direction ends with its "Preliminary total", the sum of its rows, and
  * its "Total", that sum with a coefficient; the "Grand total" is the year's.
  *
  * The year and the part are those of the tab's name. A year in a title or a heading decides
  * nothing, since a tab is often copied from that of the year before: it is told once.
  *
  * What cannot be told for certain is told and not read: a total whose formula takes other rows, or
  * a direction of which it is not known which one it is.
  *
  * A place is a cell, `2025 Results!B19`; what is said of a row stands at its name's cell. A total
  * whose rows are not all read is given still: what is told of them is at cells of the same column,
  * or of the names'.
  */
object ProgrammeSheet extends PublishedForm:

  val name: String = "spreadsheet with a row for each programme"

  def read(document: Document, year: Int): Option[Reading] = document match
    case Document.Grid(sheet) if PublishedText.years(sheet.name).forall(_ == year) =>
      SheetView.of(sheet).fold(tooLarge(sheet, year))(read(_, year))
    case _ => None

  private def read(view: SheetView, year: Int): Option[Reading] =
    SheetHead.of(view).flatMap {
      case Left(why)   => Some(notRead(why, partOf(view.name, Vector.empty)))
      case Right(head) =>
        partOf(view.name, head.metrics).map(part =>
          Tab(view, head, part)
            .reading(year, yearsNamed(view, head, year).toVector ++ otherPart(view, head, part))
        )
    }

  private def notRead(why: NotRead, part: Option[Part]): Reading =
    Reading(name, Vector.empty, Vector.empty, Vector(why), part)

  /** Told only of a tab that has the name of one by programmes, since nothing else of it was looked
    * at.
    */
  private def tooLarge(sheet: Sheet, year: Int): Option[Reading] =
    val tab = PublishedText.short(sheet.name)
    partOf(tab, Vector.empty)
      .filter(_ => PublishedText.years(tab).contains(year))
      .map(part =>
        notRead(NotRead(tab, "the sheet is too large, so nothing of it is read"), Some(part))
      )

  private val Plan = """\b(?:plans?|planned|targets?)\b""".r
  private val Results = """\bresults?\b""".r

  /** By the tab's name, or by its columns of pages where the name says neither. */
  private def partOf(tab: String, columns: Vector[MetricColumn]): Option[Part] =
    val name = PublishedText.name(tab)
    val named = Plan.findFirstIn(name).map(_ => Part.Target).toVector ++
      Results.findFirstIn(name).map(_ => Part.Result)
    val told = if named.nonEmpty then named else columns.flatMap(_.part).distinct
    Option(told).collect { case Vector(one) => one }

  /** The note that the columns of pages are those of the other part than the tab's name says. */
  private def otherPart(sheet: SheetView, head: SheetHead, part: Part): Option[NotRead] =
    def called(of: Part): String = of match
      case Part.Result => "results"
      case Part.Target => "a plan"
    head.metrics.flatMap(_.part).distinct match
      case Vector(other) if other != part =>
        Some(
          NotRead(
            s"${sheet.name}: headings",
            s"its columns are those of ${called(other)}; read as ${called(part)}"
          )
        )
      case _ => None

  /** The note that the title or a column's heading names another year. */
  private def yearsNamed(sheet: SheetView, head: SheetHead, year: Int): Option[NotRead] =
    val titles = for
      (row, columns) <- sheet.rows.takeWhile((row, _) => row <= head.row)
      column <- columns
      if row < head.row || column >= head.names
    yield sheet.text(CellRef(column, row))
    val others = titles
      .map(PublishedText.years)
      .filterNot(_.contains(year))
      .flatten
    Option.when(others.nonEmpty)(
      NotRead(
        s"${sheet.name}: headings",
        s"they name ${others.distinct.sorted.mkString(", ")}; read as ${year.toString}"
      )
    )

  /** A direction with the name that its figures are given under, `None` where it is not known which
    * one it is.
    */
  private final case class Called(
      direction: SheetDirection,
      name: Option[String],
      isByOrder: Boolean
  )

  /** Rows by the names that a total's `sum` gives them. */
  private type Known = Map[Int, String]

  /** What the figures of a row are of. */
  private final case class Owner(
      level: Level,
      name: String,
      direction: Option[String],
      known: Known
  )

  private val ByOrder = "direction"

  /** A heading that would be taken for a name that the bot gives. */
  private val LikeByOrder = s"$ByOrder [0-9]+".r

  /** Of the comments of all figures together: a long one on a heading is given to each below. */
  private val MostLetters = 10_000_000

  private final class Tab(sheet: SheetView, head: SheetHead, part: Part):

    private val formulas = SheetFormulas(sheet)

    // The state of one reading.
    private var letters = MostLetters // scalafix:ok DisableSyntax.var

    def reading(year: Int, notes: Vector[NotRead]): Reading =
      val lines = SheetLine.all(sheet, head, year)
      val directions = called(SheetDirections.of(lines, taken))
      val read = Partly.all(
        grand(lines.filter(_.kind == LineKind.Grand), directions) +: directions.map(direction)
      )
      Reading(
        name,
        read.figures,
        Vector.empty,
        notes ++ head.notRead ++ unheaded(directions) ++ spent ++ read.notRead,
        Some(part)
      )

    private def spent: Vector[NotRead] =
      Option
        .when(formulas.isSpent)(
          NotRead(sheet.name, "the formulas of its totals take too many cells, not all are read")
        )
        .toVector ++
        Option.when(letters < 0)(
          NotRead(sheet.name, "it has more comments than the bot keeps, the last are left out")
        )

    private def told(line: SheetLine, why: String): Partly =
      Partly.told(sheet.place(CellRef(head.names, line.row)), why)

    private def taken(total: SheetLine): Option[Vector[Set[Int]]] =
      val rows = head.metrics.flatMap(column =>
        formulas
          .of(CellRef(column.at, total.row))
          .map(sum => (sum.plus ++ sum.minus).filter(_.column == column.at).map(_.row).toSet)
      )
      Option.when(!formulas.isSpent)(rows)

    /** Each by its heading, or by its order where that is not one name of it alone, as long as the
      * ones before it can be counted.
      */
    private def called(directions: Vector[SheetDirection]): Vector[Called] =
      val times = directions.flatMap(_.heading).groupMapReduce(_.key)(_ => 1)(_ + _)
      val areCounted = directions.scanLeft(true)((before, of) => before && of.unsure.isEmpty)
      directions.zip(areCounted).zipWithIndex.map { case ((direction, isCounted), at) =>
        val own = direction.heading
          .filter(line =>
            times(line.key) == 1 && !direction.rows.exists(_.key == line.key) &&
              !LikeByOrder.matches(line.key)
          )
          .map(_.name.stripSuffix(":").trim)
        val byOrder = Option.when(isCounted)(s"$ByOrder ${(at + 1).toString}")
        Called(direction, own.orElse(byOrder).filter(_ => direction.unsure.isEmpty), own.isEmpty)
      }

    private def unheaded(directions: Vector[Called]): Option[NotRead] =
      val byOrder = directions.filter(_.isByOrder).flatMap(_.name)
      Option.when(byOrder.nonEmpty)(
        NotRead(
          sheet.name,
          "directions without a heading of their own are called by their order: " +
            byOrder.mkString(", ")
        )
      )

    private def grand(lines: Vector[SheetLine], directions: Vector[Called]): Partly = lines match
      case Vector(one) if one.isOtherYear => told(one, "a total of another year")
      case Vector(one)                    =>
        val totals = for
          of <- directions
          total <- of.direction.total
          name <- of.name
        yield total.row -> name
        figures(one, Owner(Level.Year, "", None, totals.toMap))
      case Vector() => Partly.told(sheet.name, """the sheet has no row "Grand total"""")
      case several  => Partly.all(several.map(told(_, """several rows are called "Grand total"""")))

    private def direction(of: Called): Partly =
      val rows = of.direction.rows
      val times = rows.groupMapReduce(_.key)(_ => 1)(_ + _)
      val read = rows.map(line =>
        line.kind match
          case LineKind.Unnamed    => told(line, "a row without a name")
          case LineKind.OtherTotal =>
            told(line, "it may be a total, and is not one that the bot knows")
          case _ if times(line.key) > 1 =>
            told(line, "several rows of the direction have this name")
          case _ => figures(line, Owner(Level.Programme, line.name, of.name, Map.empty))
      )
      val named = rows.filter(line => line.kind == LineKind.Named && times(line.key) == 1)
      Partly.all(read :+ of.name.fold(untotalled(of.direction))(totals(of.direction, named, _)))

    private def untotalled(direction: SheetDirection): Partly =
      direction.unsure
        .orElse(
          direction.first.map(
            Told(_, "it cannot be told which direction this is, so its totals are not read")
          )
        )
        .fold(Partly.Nothing)(of => told(of.line, of.why))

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
      def unread(why: String): Partly = Partly.told(sheet.place(at), why)
      if sheet.isBlank(at) then Partly.Nothing
      else if sheet.merge(at).isDefined then unread("the cell is merged with others")
      else if sheet.lacksValue(at) then unread("a formula without its value")
      else
        PublishedText.figure(sheet.text(at)) match
          case CellFigure.Nothing       => Partly.Nothing
          case CellFigure.Unclear       => unread("not a whole number")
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

    /** The comments of a cell and its row's name, what the sheet's own comments say on the row, and
      * the comment of the column's heading.
      */
    private def comment(at: CellRef): Option[String] =
      def commentOf(at: CellRef): Option[String] = sheet.cell(at).flatMap(_.comment)
      val own = head.comments.map(column => CellRef(column, at.row)).filterNot(sheet.isBlank)
      val all = (commentOf(at).toVector ++
        commentOf(at.copy(column = head.names)) ++
        own.flatMap(sheet.cell(_).map(_.value)) ++
        commentOf(at.copy(row = head.row))).filterNot(_.isBlank).distinct
      // Nothing is taken away once they are spent, however many follow.
      if letters >= 0 then letters -= all.map(_.length).sum
      if letters < 0 then None
      else
        all match
          case Vector(one) => Some(one)
          case _           => Option.when(all.nonEmpty)(all.mkString("\n"))

    /** What the formula of a total takes, `None` when that is not all of its column's `known` rows.
      * A cell without a figure in another row adds nothing, and is left out.
      */
    private def sum(at: CellRef, known: Known): Option[PublishedSum] =
      def name(cell: CellRef): Option[String] =
        known.get(cell.row).filter(_ => cell.column == at.column)
      def names(cells: Vector[CellRef]): Option[Vector[String]] =
        Option.when(cells.forall(cell => name(cell).isDefined || sheet.isBlank(cell)))(
          cells.flatMap(name)
        )
      // A programme's own formula adds up no rows.
      for
        read <- Option.when(known.nonEmpty)(at).flatMap(formulas.of)
        rows <- names(read.plus)
        without <- names(read.minus)
        if rows.nonEmpty || without.nonEmpty
      yield PublishedSum(rows, without, read.times, read.roundedTo)
