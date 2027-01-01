package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** A cell: its value as text, a number without the zeros that say nothing (`16`, not `16.0`), an
  * error as it is shown (`#REF!`); its formula without the `=`; and its comments, without the names
  * of the persons whom the file lists.
  *
  * No formula does not mean that somebody typed the value: it is `None` too for a formula that the
  * file shares in a way that cannot be told for certain, for a data table's, and for the other
  * cells of an array's.
  *
  * A cell that is shown as a date has that `date` beside its value, the number of a day; the time
  * of the day is left out, and a cell that shows a time alone has none.
  *
  * One that `isNumberAsText` looks like a number and is a text, in which somebody may have meant
  * something else: `1.234` for thousands.
  *
  * The `units` of a number are what its format alone shows beside it, a sign or a code of money or
  * any other word, each once: `$` for a 12 that is shown as `$12.00`. A format that shows the money
  * of whoever opens the file has [[SheetCell.LocalMoney]].
  */
final case class SheetCell(
    value: String,
    formula: Option[String],
    comment: Option[String],
    date: Option[LocalDate],
    isNumberAsText: Boolean,
    units: Vector[String]
)

object SheetCell:

  val LocalMoney: String = "¤"

  /** That is not shown as a date, and no number that is a text. */
  def apply(value: String, formula: Option[String], comment: Option[String]): SheetCell =
    SheetCell(value, formula, comment, None, isNumberAsText = false)

  /** Whose format shows nothing beside it. */
  def apply(
      value: String,
      formula: Option[String],
      comment: Option[String],
      date: Option[LocalDate],
      isNumberAsText: Boolean
  ): SheetCell = SheetCell(value, formula, comment, date, isNumberAsText, Vector.empty)

/** A sheet of a workbook. A cell that has nothing but its look is not among the `cells`. Of the
  * cells of a `merged` range only the first is shown.
  */
final case class Sheet(
    name: String,
    cells: Map[CellRef, SheetCell],
    private[metrics] val merged: Vector[CellRange]
)

object Sheet:

  /** Without merged cells. */
  def apply(name: String, cells: Map[CellRef, SheetCell]): Sheet = Sheet(name, cells, Vector.empty)

/** Why a file gives no sheets. `text` quotes nothing of the file. */
enum WorkbookError(val text: String):
  case NotWorkbook extends WorkbookError("the file is no workbook (.xlsx)")
  case TooBig extends WorkbookError("the workbook is too big to be read")
  case Damaged extends WorkbookError("the workbook is damaged")

/** Reads an `.xlsx` file. It comes from outside, so nothing in it is trusted: it is unpacked within
  * bounds, its XML has no document type, and no address in it is opened.
  */
object Workbook:

  /** The cells, texts, comments and links that all sheets of a workbook may have together. */
  private[metrics] val MostThings: Long = 500_000L

  /** The letters that a cell of a spreadsheet can have; a longer text is cut, so that a small file
    * cannot make the reading of its sheets slow.
    */
  private[published] val MostLetters: Int = 32_767

  /** The sheets with cells, hidden ones too, in the workbook's order; one of charts is left out. */
  def read(bytes: Array[Byte]): Either[WorkbookError, Vector[Sheet]] =
    try Right(sheets(WorkbookParts.unpack(bytes)))
    catch case refusal: Refusal => Left(refusal.error)

  private def sheets(parts: WorkbookParts): Vector[Sheet] =
    val workbook = parts
      .links("")
      .find(_.kind == "officeDocument")
      .getOrElse(throw Refusal(WorkbookError.NotWorkbook))
      .part
    val head = PartXml.read(parts.take(workbook), "workbook", WorkbookError.NotWorkbook)(
      headOf(_, parts.things)
    )
    val all = parts.links(workbook)
    val links = all.map(link => link.id -> link).toMap
    val strings = all
      .filter(_.kind == "sharedStrings")
      .flatMap(link => PartXml.read(parts.take(link.part), "sst")(texts(_, parts.things)))
    val styles =
      all.find(_.kind == "styles").fold(SheetStyles.None)(link => stylesOf(parts, link))
    val read = head.sheets.flatMap { sheet =>
      val link = links.getOrElse(sheet.link, throw Refusal(WorkbookError.Damaged))
      Option.when(link.kind == "worksheet") {
        val values = SheetCells.read(parts, link.part, strings, styles, head.isFrom1904)
        Commented(
          Sheet(sheet.name, values.cells, values.merged),
          SheetComments.read(parts, link.part)
        )
      }
    }
    val persons = all
      .filter(_.kind == "person")
      .flatMap(link =>
        PartXml.read(parts.take(link.part), "personList")(personsOf(_, parts.things))
      )
    // An author of one sheet's comments may be named in those of another.
    val people = ListedPeople(persons ++ read.flatMap(_.comments.names))
    read.map(_.told(people))

  /** None where they do not read, since they tell no more than how numbers are shown. */
  private def stylesOf(parts: WorkbookParts, link: PartLink): SheetStyles =
    try PartXml.read(parts.take(link.part), "styleSheet")(SheetStyles.read)
    catch case refusal: Refusal if refusal.error == WorkbookError.Damaged => SheetStyles.None

  /** A sheet without its comments yet, and these as the file has them. */
  private final case class Commented(sheet: Sheet, comments: SheetComments):

    def told(people: ListedPeople): Sheet =
      sheet.copy(cells = comments.texts(people).foldLeft(sheet.cells) { case (cells, (at, text)) =>
        cells.updatedWith(at)(cell =>
          Some(
            cell
              .getOrElse(SheetCell("", None, None))
              .copy(comment = Some(PublishedText.cut(text, MostLetters)))
          )
        )
      })

  /** A sheet's name and the id of its link among the workbook's. */
  private final case class SheetName(name: String, link: String)

  /** The sheets of a workbook, and whether its days are counted from 1904, as old programs did. */
  private final case class WorkbookHead(sheets: Vector[SheetName], isFrom1904: Boolean)

  private def headOf(xml: PartXml, things: Allowance): WorkbookHead =
    xml.children(WorkbookHead(Vector.empty, isFrom1904 = false)) {
      case (before, "sheets") =>
        before.copy(sheets = xml.children(before.sheets) { (sheets, _) =>
          things.take(1)
          val sheet = SheetName(xml.required("name"), xml.required("id"))
          xml.skip()
          sheets :+ sheet
        })
      case (before, "workbookPr") =>
        val from1904 = xml.attribute("date1904").exists(Set("1", "true"))
        xml.skip()
        before.copy(isFrom1904 = from1904)
      case (before, _) =>
        xml.skip()
        before
    }

  private def texts(xml: PartXml, things: Allowance): Vector[String] =
    xml.children(Vector.empty[String]) { (before, _) =>
      things.take(1)
      before :+ PublishedText.cut(xml.richText(), MostLetters)
    }

  private def personsOf(xml: PartXml, things: Allowance): Vector[String] =
    xml.children(Vector.empty[String]) { (before, _) =>
      things.take(1)
      val name = xml.attribute("displayName")
      xml.skip()
      before ++ name.toVector.flatMap(SheetComments.namesIn)
    }
