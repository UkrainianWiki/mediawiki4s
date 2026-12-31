package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.fund.{FundReport, PublishedMoney}
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet.ProgrammeSheet
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.Sheet
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** What an affiliate published its figures in: a wiki's page by its wikitext, or a tab of a
  * spreadsheet.
  */
enum Document:
  case Page(title: PageTitle, text: String)
  case Grid(sheet: Sheet)

/** What was reached, or what was meant to be. */
enum Part:
  case Result, Target

/** What a figure is of. `Rows` is the sum of a direction's rows before its coefficient. */
enum Level:
  case Year, Direction, Programme, Rows

/** What a published total is made of: the names of the rows that it adds, and `without` of those
  * that it takes away; then its coefficient, and what it is rounded to.
  */
final case class PublishedSum(
    rows: Vector[String],
    without: Vector[String],
    times: Option[BigDecimal],
    roundedTo: Option[Int]
):

  /** The names of `rows` and of `without` as compared, each read once. */
  private[published] lazy val rowKeys: Vector[String] = rows.map(KeptCell.key)
  private[published] lazy val withoutKeys: Vector[String] = without.map(KeptCell.key)

/** A published figure. The `name` is that of its programme or direction as published, empty for the
  * year; `metric` is the bot's id; `place` is where it was read, the table and the row or the cell;
  * `comment` what is written beside it, on one line; and `sum` what a total is made of, where that
  * is known.
  */
final case class PublishedFigure(
    part: Part,
    level: Level,
    name: String,
    direction: Option[String],
    metric: String,
    figure: Long,
    place: String,
    comment: Option[String],
    sum: Option[PublishedSum]
):

  /** The name and the direction as compared, and the line and the cell of the figure. Each is read
    * once, since a figure is held against all others.
    */
  private[published] lazy val key: String = KeptCell.key(name)
  private[published] lazy val directionKey: Option[String] = direction.map(KeptCell.key)
  private[published] lazy val line: PublishedLine = PublishedLine.of(this)
  private[published] lazy val cell: Option[TabCell] = PublishedTable.cellAt(place)

/** A tab of a spreadsheet, by the ids of its address; without a `tab` all of its tabs. */
final case class SheetAddress(document: String, tab: Option[Long]):

  /** The address that a browser shows the tab at. */
  def url: String =
    val at = tab.fold("")(id => s"?gid=${id.toString}#gid=${id.toString}")
    s"https://docs.google.com/spreadsheets/d/$document/edit$at"

object SheetAddress:

  /** An id is longer than the `e` of a sheet that is published in another way. */
  private val Link =
    """https?://docs\.google\.com/spreadsheets/(?:u/[0-9]+/)?d/([\w-]{10,})([^\s\]|<>"]*)""".r
  private val Tab = """[#?&]gid=([0-9]{1,18})(?![0-9])""".r.unanchored

  /** The spreadsheet that a browser shows at `address`, `None` where this is none of Google's. */
  def of(address: String): Option[SheetAddress] = address.trim match
    case Link(document, rest) => Some(SheetAddress(document, tab(rest)))
    case _                    => None

  /** Those that a text has the addresses of, in its order. */
  private[published] def in(text: String): Vector[SheetAddress] =
    Link.findAllIn(text).flatMap(of).toVector

  /** The tab of an address: a browser opens that of the fragment, where there are two. */
  private def tab(rest: String): Option[Long] =
    val (query, fragment) = rest.span(_ != '#')
    Vector(fragment, query).collectFirst { case Tab(id) => id.toLong }

/** What a form reads in a document: the figures, the sheets that it links to, each once, and what
  * was not read. `part` is that of a document which has one alone, known also where it gives no
  * figure, and `money` what a page tells of what was spent, `None` where it has no such table.
  */
final case class Reading(
    form: String,
    figures: Vector[PublishedFigure],
    sheets: Vector[SheetAddress],
    notRead: Vector[NotRead],
    part: Option[Part],
    money: Option[PublishedMoney]
)

/** A form in which figures are published. It finds tables, rows and columns by their names, never
  * by where they stand, and what is not certain is told and never guessed.
  */
trait PublishedForm:

  /** As a person is told of it. */
  def name: String

  /** The figures of `year`, `None` when the document is not of this form or not of this year. */
  def read(document: Document, year: Int): Option[Reading]

/** Why no form reads a document. */
enum FormProblem:
  /** None of the forms that the bot knows. */
  case Unknown(known: Vector[String])

  /** All of these; of a budget, all of these sheets. */
  case Several(names: Vector[String])

  /** These sheets are too large to be read, and nothing else has a budget. */
  case TooLarge(names: Vector[String])

object PublishedForm:

  val All: Vector[PublishedForm] = Vector(FundReport, ProgrammeSheet)

  /** The figures of `year`, by the one form that the document has. */
  def read(document: Document, year: Int): Either[FormProblem, Reading] = read(document, year, All)

  private[published] def read(
      document: Document,
      year: Int,
      forms: Vector[PublishedForm]
  ): Either[FormProblem, Reading] =
    forms.flatMap(_.read(document, year)) match
      case Vector(one) => Right(one)
      case Vector()    => Left(FormProblem.Unknown(forms.map(_.name)))
      case several     => Left(FormProblem.Several(several.map(_.form)))
