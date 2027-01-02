package ua.org.wikimedia.mediawiki4s.wikitext

/** How the source of a table writes a row: what a new one is made like. */
private[wikitext] enum RowLayout:

  /** With marks, all cells in one line when it `isInLine`, and with a blank `before` and `behind`
    * the texts.
    */
  case Marks(isInLine: Boolean, before: Boolean, behind: Boolean)

  /** With tags. `first` stands before the first cell, `between` before the others and `last` behind
    * them.
    */
  case Html(first: String, between: String, last: String)

  /** Whether it begins with a mark, which has to begin a line. */
  def beginsLine: Boolean = this match
    case _: Marks => true
    case _: Html  => false

  /** The row with `cells` in the lines of a page whose lines end with `lineEnd`. Each text that is
    * not empty is [[RowLayout.Plain]] there, to be set as that of any other cell.
    */
  def written(cells: Vector[RowLayout.NewCell], lineEnd: String): String = this match
    case Marks(isInLine, before, behind) =>
      // another cell cannot follow in the line of a text with several
      val isWhole = isInLine && !cells.dropRight(1).exists(_.text.contains('\n'))
      val begins = true +: cells.zip(cells.drop(1)).map(!isWhole || _.isHeader != _.isHeader)
      val marks = cells
        .zip(begins)
        .map: (cell, begins) =>
          val mark = if cell.isHeader then "!" else "|"
          if begins then s"$lineEnd$mark" else s"$mark$mark"
      val ends = begins.drop(1) :+ true
      cells
        .lazyZip(marks)
        .lazyZip(ends)
        .map: (cell, mark, ends) =>
          val last = if behind && !ends then RowLayout.Blank else ""
          val isBlankFirst = cell.text.headOption.exists(Blanks.isBlank)
          if cell.text.isEmpty then s"$mark$last"
          else
            s"$mark${if before && !isBlankFirst then RowLayout.Blank else ""}${RowLayout.Plain}$last"
        .mkString(TableMarks.Row, "", "")
    case Html(first, between, last) =>
      val made = cells.map: cell =>
        val tag = if cell.isHeader then "th" else "td"
        s"<$tag>${if cell.text.isEmpty then "" else RowLayout.Plain}</$tag>"
      s"<tr>$first${made.mkString(between)}$last</tr>".replace("\n", lineEnd)

private[wikitext] object RowLayout:

  final case class NewCell(text: String, isHeader: Boolean)

  /** A text that is no mark. */
  val Plain: String = "x"

  private val Blank = " "

  /** That of `row`, `None` when it has cells of both kinds. */
  def of(page: Document, row: TableRow): Option[RowLayout] =
    val source = page.source
    def isTag(at: Int): Boolean = source.charAt(at) == '<'
    val (tags, marks) = row.cells.partition(cell => isTag(cell.span.start))
    if marks.isEmpty then
      def before(cell: Option[TableCell]): String =
        cell.fold("")(cell => lineBlanks(source, cell.span.start, row.span.start))
      val end = source.lastIndexOf('<', row.span.end - 1)
      val hasEnd = end > row.cells.last.content.end && source.startsWith("</tr", end)
      Some(
        Html(
          before(row.cells.headOption),
          before(row.cells.lift(1)),
          if hasEnd then lineBlanks(source, end, row.span.start) else ""
        )
      )
    else if tags.isEmpty then
      val isInLine = row.cells.zip(row.cells.drop(1)).exists(_.span.end == _.span.start)
      def hasText(cell: TableCell): Boolean =
        cell.content.start < cell.content.end && !"\r\n".contains(source.charAt(cell.content.start))
      val inLine = row.cells
        .zip(row.cells.drop(1))
        .collectFirst { case (one, next) if one.span.end == next.span.start && hasText(one) => one }
      val before = row.cells.find(hasText).forall(cell => source.charAt(cell.content.start) == ' ')
      Some(
        Marks(
          isInLine,
          before,
          behind = inLine.fold(before)(cell => source.charAt(cell.content.end - 1) == ' ')
        )
      )
    else None

  /** The blanks before `end`, those of its line with one end of a line before them. */
  private def lineBlanks(source: String, end: Int, from: Int): String =
    val first = math.max(source.lastIndexWhere(!Blanks.isBlank(_), end - 1) + 1, from)
    val blanks = source.substring(first, end)
    blanks.substring(math.max(blanks.lastIndexOf('\n'), 0)).replace("\r", "")
