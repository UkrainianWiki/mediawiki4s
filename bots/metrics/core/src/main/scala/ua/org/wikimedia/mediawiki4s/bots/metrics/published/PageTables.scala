package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.annotation.tailrec
import scala.util.matching.Regex

/** A cell of a page's table. `text` is what it says, without its attributes and bold marks and with
  * a `#switch` replaced by what it gives; `source` is all that the page has for it. A cell that
  * covers several rows or columns `isMerged`, and stands in each of them, `isRepeated` in all but
  * the first.
  */
private[metrics] final case class PageCell(
    text: String,
    source: String,
    isHeader: Boolean,
    isMerged: Boolean,
    isRepeated: Boolean
):

  /** The text as a name, a long one cut with `…`, that as the name of a column, and whether it says
    * nothing. Each is read once, for all the rows in which a merged cell [[repeated]] stands.
    */
  private[published] lazy val name: String = PublishedText.shortLine(text)
  private[published] lazy val key: String = PublishedText.name(name)
  private[published] lazy val heading: String = PublishedText.heading(name)
  private[published] lazy val isBlank: Boolean = PublishedText.isBlank(PublishedText.short(text))

  /** The cell as it stands in all rows but its first, the same one in each. */
  private[published] def repeated: PageCell = if isRepeated then this else copy(isRepeated = true)

/** The cells of a row, one for each column, up to the first column that has none. */
private[metrics] final case class PageTableRow(cells: Vector[PageCell])

/** A table, with the heading of the section in which it stands. It is not `isLaidOut` when its
  * merged cells would make it huge: each of them is then only in its own row, and a cell's place is
  * not its column. `hasLooseText` tells of text in no cell, as that of a template that makes rows.
  */
private[metrics] final case class PageTable(
    section: Option[String],
    caption: Option[String],
    rows: Vector[PageTableRow],
    isLaidOut: Boolean,
    hasLooseText: Boolean
)

/** Reads the tables of a page's wikitext, as MediaWiki cuts them. */
private[metrics] object PageTables:

  private val CommentStart = "<!--"
  private val CommentEnd = "-->"
  private val Quotes = "'{2,}".r

  private val TableStart = "{|"
  private val TableEnd = "|}"
  private val RowStart = "|-"
  private val CaptionMark = "|+"
  private val HeaderMark = "!"
  private val CellMark = "|"
  private val Link = "[["
  private val HeadingMark = "="

  private val Rowspan = """(?i)(?<![\w-])rowspan\s*+=\s*+["']?+\s*+([0-9]+)""".r
  private val Colspan = """(?i)(?<![\w-])colspan\s*+=\s*+["']?+\s*+([0-9]+)""".r

  /** As many rows and columns as a browser lets one cell cover. */
  private val MostRows = 65534
  private val MostColumns = 1000

  /** The places that the merged cells of one table may fill: more than any real one has. */
  private val MostRepeated = 100_000L

  /** All tables, in the order in which they begin. The table in a cell is one of its own, and the
    * cell keeps the mark of its beginning.
    */
  def read(text: String): Vector[PageTable] =
    WikiTemplates
      .hidden(withoutComments(text, 0, Vector.empty))
      .linesIterator
      .map(_.trim)
      .foldLeft(Tables(Vector.empty, Nil, None))(_.next(_))
      .all
      .map(_.laid)

  /** A comment that does not end hides all that follows, as on the wiki. */
  @tailrec
  private def withoutComments(text: String, from: Int, before: Vector[String]): String =
    val start = text.indexOf(CommentStart, from)
    val shown = before :+ text.substring(from, if start < 0 then text.length else start)
    val end = if start < 0 then start else text.indexOf(CommentEnd, start + CommentStart.length)
    if end < 0 then shown.mkString
    else withoutComments(text, end + CommentEnd.length, shown)

  /** What a text says without its marks. */
  private def plain(text: String): String =
    Quotes.replaceAllIn(WikiTemplates.resolved(WikiTemplates.shown(text)), "").trim

  /** The text of a cell or a caption without the attributes before it. */
  private def content(line: String): String =
    attributes(line).fold(line)(of => line.drop(of.length + 1))

  /** What stands before the first `|`, unless that is a link's. */
  private def attributes(line: String): Option[String] =
    Option(line.indexOf('|')).filter(_ >= 0).map(line.take).filterNot(_.contains(Link))

  /** A cell's lines as the page has them, the first with its attributes. */
  private final case class RawCell(first: String, more: Vector[String], isHeader: Boolean):

    /** With a line that belongs to it. */
    def continued(line: String): RawCell = copy(more = more :+ line)

    /** Worked out once, when the cell has all its lines. */
    lazy val rows: Int = span(Rowspan, MostRows) match
      case 0     => MostRows
      case count => count

    lazy val columns: Int = span(Colspan, MostColumns).max(1)

    def cell: PageCell = PageCell(
      plain((content(first) +: more).mkString("\n")),
      WikiTemplates.shown((first +: more).mkString("\n")),
      isHeader,
      isMerged = rows > 1 || columns > 1,
      isRepeated = false
    )

    private def span(name: Regex, most: Int): Int =
      attributes(first)
        .flatMap(name.findFirstMatchIn)
        .fold(1)(found => found.group(1).toIntOption.getOrElse(most).min(most))

  private final case class RawTable(
      section: Option[String],
      caption: Option[Vector[String]],
      isInCaption: Boolean,
      rows: Vector[Vector[RawCell]],
      hasLooseText: Boolean
  ):

    def next(line: String): RawTable =
      if line.startsWith(RowStart) then newRow
      else if line.startsWith(CaptionMark) then
        val own = Vector(content(line.drop(CaptionMark.length)))
        newRow.copy(caption = caption.orElse(Some(own)), isInCaption = caption.isEmpty)
      else if line.startsWith(HeaderMark) then
        withCells(cells(line.replace("!!", "||"), isHeader = true))
      else if line.startsWith(CellMark) then withCells(cells(line, isHeader = false))
      else continued(line)

    def continued(line: String): RawTable =
      if isInCaption then copy(caption = caption.map(_ :+ line))
      else if rows.lastOption.forall(_.isEmpty) then copy(hasLooseText = true)
      else withLast(row => row.dropRight(1) ++ row.lastOption.map(_.continued(line)))

    /** Laid out as a grid; a row without a cell is none, as in the page itself. */
    def laid: PageTable =
      val filled = rows.filter(_.nonEmpty)
      val grid = filled.foldLeft(Option(Grid(Vector.empty, Map.empty, 0)))((grid, row) =>
        grid.flatMap(_.next(row))
      )
      PageTable(
        section,
        caption.map(lines => plain(lines.mkString("\n"))),
        grid.fold(filled.map(row => PageTableRow(row.map(_.cell))))(_.rows),
        isLaidOut = grid.isDefined,
        hasLooseText
      )

    private def newRow: RawTable = copy(isInCaption = false, rows = rows :+ Vector.empty)

    private def withCells(more: Vector[RawCell]): RawTable =
      val started = if rows.isEmpty then newRow else this
      started.withLast(_ ++ more).copy(isInCaption = false)

    private def withLast(change: Vector[RawCell] => Vector[RawCell]): RawTable =
      copy(rows = rows.dropRight(1) ++ rows.lastOption.map(change))

  /** The cells of a line, cut as MediaWiki does it, which looks at no link. */
  private def cells(line: String, isHeader: Boolean): Vector[RawCell] =
    line.drop(1).split("""\|\|""", -1).toVector.map(RawCell(_, Vector.empty, isHeader))

  /** The tables so far, those that go on by their numbers, the innermost first, and the last
    * heading.
    */
  private final case class Tables(all: Vector[RawTable], open: List[Int], section: Option[String]):

    def next(line: String): Tables = open match
      case _ if line.startsWith(TableStart) =>
        val outer = open.headOption.fold(this)(of => changed(of)(_.continued(TableStart)))
        Tables(
          outer.all :+ RawTable(section, None, false, Vector.empty, false),
          all.size :: open,
          section
        )
      case Nil if line.startsWith(HeadingMark) && line.endsWith(HeadingMark) =>
        copy(section = Some(plain(line.dropWhile(_ == '=').reverse.dropWhile(_ == '=').reverse)))
      case Nil                                     => this
      case _ if line.isEmpty                       => this
      case _ :: outer if line.startsWith(TableEnd) => copy(open = outer)
      case innermost :: _                          => changed(innermost)(_.next(line))

    private def changed(table: Int)(change: RawTable => RawTable): Tables =
      copy(all = all.updated(table, change(all(table))))

  /** A cell that goes on for so many `rows` more. */
  private final case class Held(cell: PageCell, rows: Int)

  /** The rows laid out so far, and by their columns the cells that go on in the next one. */
  private final case class Grid(rows: Vector[PageTableRow], held: Map[Int, Held], repeated: Long):

    /** With a row more, `None` when the merged cells fill too many places. */
    def next(row: Vector[RawCell]): Option[Grid] =
      val filled = repeated + held.size + row.map(_.columns - 1L).sum
      Option.when(filled <= MostRepeated) {
        val own = Iterator.from(0).filterNot(held.contains).zip(row.flatMap(places)).toMap
        val all = own ++ held
        val cells = Iterator.from(0).map(all.get).takeWhile(_.isDefined).flatten.map(_.cell)
        val next = all.collect {
          case (column, Held(cell, left)) if left > 1 =>
            column -> Held(cell.repeated, left - 1)
        }
        Grid(rows :+ PageTableRow(cells.toVector), next, filled)
      }

    /** The cell in each of the columns that it covers. */
    private def places(raw: RawCell): Vector[Held] =
      val cell = raw.cell
      Vector.tabulate(raw.columns)(at => Held(cell.copy(isRepeated = at > 0), raw.rows))
