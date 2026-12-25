package ua.org.wikimedia.mediawiki4s.bots.metrics

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}

/** Why a contest's page does not tell a number. `text` quotes nothing of the page but the names of
  * the columns that are looked for.
  */
enum ContestGap(val text: String):
  case NoPage extends ContestGap("the wiki has no such page, or its text is hidden")
  case NoColumn(name: String) extends ContestGap(s"the page has no table with a column \"$name\"")
  case SeveralColumns(name: String) extends ContestGap(s"the page has several columns \"$name\"")
  case NoTotal extends ContestGap("the table has no row \"Total\"")
  case SeveralTotals extends ContestGap("the table has several rows \"Total\"")
  case CellsDiffer
      extends ContestGap("the row \"Total\" has not as many cells as the table has columns")
  case NotNumber(name: String) extends ContestGap(s"the total of \"$name\" is not a whole number")

/** How many objects a contest pictured in a year, and how many of them for the first time, or why
  * the page does not tell these.
  */
final case class ContestTotal(objects: Long, first: Either[ContestGap, Long])

/** What a page tells of one contest: its numbers have no ids of objects, so what is on one page for
  * one year is counted once, and what is on two pages is added, but for a part of an activity that
  * has its own numbers ([[YearCount.contestsNotAdded]]).
  */
final case class ContestKey(wiki: String, page: PageId, year: Int)

/** A number that a revision of a contest's page gives. */
final case class ContestNumber(contest: ContestKey, revision: RevisionId, n: Long)

object ContestNumber:

  /** The numbers added, that of each contest once: by the newest of the revisions that were read.
    */
  def sum(numbers: Set[ContestNumber]): Long =
    numbers.groupBy(_.contest).values.map(_.maxBy(_.revision.value).n).sum

/** The page of a contest that the `line` of the register names, `None` where `wiki` has none, for
  * the objects of `year`.
  */
private[metrics] final case class ContestRead(
    line: Long,
    wiki: String,
    year: Int,
    page: Option[PageText]
):

  val total: Either[ContestGap, ContestTotal] =
    page.toRight(ContestGap.NoPage).flatMap(of => ContestPage.total(of.text, year))

  /** `n` as a number of the page. */
  def number(n: Long): Option[ContestNumber] =
    page.map(of => ContestNumber(ContestKey(wiki, of.id, year), of.revision, n))

  /** What is told of it, the page's revision first. */
  def notes(isOver: Boolean): Vector[Note] =
    val lacking = total match
      case Left(ContestGap.NoColumn(_)) if !isOver => Some(Note.ObjectsNotYet(line, year))
      case Left(why)                               => Some(Note.ObjectsUnknown(line, why))
      case Right(ContestTotal(_, Left(why)))       => Some(Note.FirstUnknown(line, why))
      case Right(_)                                => None
    page.map(of => Note.ObjectsFrom(line, linkTo(of.revision), of.at)).toVector ++ lacking

  private def linkTo(revision: RevisionId): String =
    s"https://$wiki.org/w/index.php?oldid=${revision.toString}"

/** Reads the page of a contest's statistics that the scalawiki tool wlx writes (its report
  * `MonumentsPicturedByRegion`): a table with a row for each region, a row of totals and columns
  * for each year. Only the row of totals is read, by the names of the columns. What is not as wlx
  * writes it is never guessed.
  */
object ContestPage:

  private val Total = "Total"

  private val Comment = "(?s)<!--.*?-->".r
  private val Link = """\[\[[^\[\]|]*\|([^\[\]|]*)\]\]""".r

  /** As many digits as every `Long` can hold. */
  private val Number = """(\d{1,18})""".r

  private val TableStart = "{|"
  private val TableEnd = "|}"
  private val RowStart = "|-"
  private val Caption = "|+"
  private val HeaderMark = "!"
  private val CellMark = "|"

  private def objectsOf(year: Int): String = s"${year.toString} Objects"

  /** The page has this column for its newest year only. */
  private def firstOf(year: Int): String = s"${year.toString} newly pictured"

  /** The totals of `year` in the page's `text`. */
  def total(text: String, year: Int): Either[ContestGap, ContestTotal] =
    val column = objectsOf(year)
    val headed = for
      table <- tables(text)
      header <- table
      if header.isHeader && header.texts.contains(column)
    yield table -> header.texts
    for
      found <- only(headed, ContestGap.NoColumn(column), ContestGap.SeveralColumns(column))
      (table, header) = found
      totals = table.map(_.texts).filter(_.headOption.contains(Total))
      cells <- only(totals, ContestGap.NoTotal, ContestGap.SeveralTotals)
      _ <- Either.cond(cells.size == header.size, (), ContestGap.CellsDiffer)
      columns = header.zip(cells)
      objects <- number(columns, column)
    yield ContestTotal(objects, number(columns, firstOf(year)))

  private def number(
      columns: Vector[(String, String)],
      name: String
  ): Either[ContestGap, Long] =
    val own = columns.collect { case (`name`, cell) => cell }
    only(own, ContestGap.NoColumn(name), ContestGap.SeveralColumns(name)).flatMap {
      case Number(digits) => Right(digits.toLong)
      case _              => Left(ContestGap.NotNumber(name))
    }

  private def only[A](
      found: Vector[A],
      none: ContestGap,
      several: ContestGap
  ): Either[ContestGap, A] = found match
    case Vector(one) => Right(one)
    case Vector()    => Left(none)
    case _           => Left(several)

  private final case class Cell(text: String, isHeader: Boolean)

  private final case class Row(cells: Vector[Cell]):
    def isHeader: Boolean = cells.forall(_.isHeader)

    /** The cells' texts, that of a link for a cell that is one. */
    def texts: Vector[String] = cells.map(_.text.trim match
      case Link(label) => label.trim
      case text        => text)

    /** With a line that belongs to the last cell. */
    def continued(line: String): Row =
      Row(cells.dropRight(1) ++ cells.lastOption.map(of => of.copy(text = s"${of.text} $line")))

  /** The tables so far, and whether the last one goes on. */
  private final case class Tables(all: Vector[Vector[Row]], isOpen: Boolean):

    def next(line: String): Tables =
      if line.startsWith(TableStart) then Tables(all :+ Vector.empty, isOpen = true)
      else if !isOpen || line.isEmpty then this
      else if line.startsWith(TableEnd) then copy(isOpen = false)
      else if line.startsWith(RowStart) || line.startsWith(Caption) then
        withLast(_ :+ Row(Vector.empty))
      else if line.startsWith(HeaderMark) then
        inRow(_ ++ cells(line.replace("!!", "||"), isHeader = true))
      else if line.startsWith(CellMark) then inRow(_ ++ cells(line, isHeader = false))
      else withLast(rows => rows.dropRight(1) ++ rows.lastOption.map(_.continued(line)))

    private def withLast(change: Vector[Row] => Vector[Row]): Tables =
      copy(all = all.dropRight(1) ++ all.lastOption.map(change))

    private def inRow(change: Vector[Cell] => Vector[Cell]): Tables =
      withLast(rows =>
        rows.dropRight(1) :+ Row(change(rows.lastOption.fold(Vector.empty)(_.cells)))
      )

  /** The cells of a line, cut as MediaWiki does it, which looks at no link. */
  private def cells(line: String, isHeader: Boolean): Vector[Cell] =
    line.drop(1).split("""\|\|""", -1).toVector.map(Cell(_, isHeader))

  private def tables(text: String): Vector[Vector[Row]] =
    Comment
      .replaceAllIn(text, "")
      .linesIterator
      .map(_.trim)
      .foldLeft(Tables(Vector.empty, isOpen = false))(_.next(_))
      .all
