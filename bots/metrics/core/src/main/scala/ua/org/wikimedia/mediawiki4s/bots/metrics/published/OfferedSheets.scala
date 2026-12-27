package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.concurrent.duration.*

/** A page of the affiliate that links to its spreadsheets; `id` is its name in the data. */
enum LinkedFrom(val id: String):
  case Grant extends LinkedFrom("grant")
  case Report extends LinkedFrom("report")

/** A spreadsheet that the pages link to: its own `title` where the site told it, the `names` of the
  * links, which may be none, the pages, and the names of its tabs or why it was not had.
  */
final case class OfferedSheet(
    address: SheetAddress,
    title: Option[String],
    names: Vector[String],
    from: Vector[LinkedFrom],
    tabs: Either[Reason, Vector[String]]
)

/** The spreadsheets of the affiliate's pages, from which a person chooses, and what was not read.
  */
final case class OfferedSheets(sheets: Vector[OfferedSheet], notRead: Vector[NotRead])

object OfferedSheets:

  /** Anybody can add links to a page. */
  private val MostSheets = 20

  /** For all of them; a document has a limit of its own. */
  private val Patience = 3.minutes

  private val Spreadsheet = "Spreadsheet"

  /** A link with a name; one of a longer name counts as without. */
  private val Named = """\[(https?://[^\s\]|<>"]++)\s++([^\]\n]{1,300}+)\]""".r
  private val Quotes = "'{2,}".r

  /** Reads the `pages` and then each spreadsheet that they link to, whole and once, one after
    * another. A page or a spreadsheet that is not had leaves the others, and is told.
    */
  def of(source: PublishedSource, pages: Vector[(LinkedFrom, PageAddress)]): OfferedSheets =
    of(source, pages, () => System.nanoTime().nanos)

  /** `clock` tells the time since some moment. */
  private[published] def of(
      source: PublishedSource,
      pages: Vector[(LinkedFrom, PageAddress)],
      clock: () => FiniteDuration
  ): OfferedSheets =
    val began = clock()
    val had = pages.map((from, address) => from -> source.page(address))
    val links = had.collect { case (from, Right(page)) => linksOf(from, page.text.text) }.flatten
    val documents = links.map(_.document).distinct
    val sheets = documents.take(MostSheets).map { document =>
      val same = links.filter(_.document == document)
      val address = SheetAddress(document, None)
      val had =
        if clock() - began > Patience then Left(Reason.TooLate)
        else source.workbook(address).left.map(_.reason)
      OfferedSheet(
        address,
        had.toOption.flatMap(_.title),
        same.flatMap(_.name).distinct,
        same.map(_.from).distinct,
        had.map(_.sheets.map(sheet => PublishedText.tab(sheet.name)))
      )
    }
    val more = Option.when(documents.sizeIs > MostSheets)(
      NotRead(
        Spreadsheet,
        Reason.TooManySpreadsheets,
        Vector(documents.size.toString, MostSheets.toString)
      )
    )
    val notHad = had.collect { case (from, Left(problem)) => NotRead(from.id, problem.reason) }
    OfferedSheets(sheets, notHad ++ more)

  private final case class Linked(document: String, name: Option[String], from: LinkedFrom)

  private def linksOf(from: LinkedFrom, text: String): Vector[Linked] =
    val named = for
      case Named(url, words) <- Named.findAllIn(text).toVector
      address <- SheetAddress.of(url)
      name = PublishedText.shortLine(Quotes.replaceAllIn(words, ""))
    yield Linked(address.document, Some(name).filter(_.nonEmpty), from)
    // Every address once more, for those without a name; the order is that of the page.
    val all = SheetAddress.in(text).map(_.document).distinct
    all.flatMap(document => Linked(document, None, from) +: named.filter(_.document == document))
