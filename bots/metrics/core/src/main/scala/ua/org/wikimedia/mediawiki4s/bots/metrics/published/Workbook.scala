package ua.org.wikimedia.mediawiki4s.bots.metrics.published

/** A cell: its value as text, a number without the zeros that say nothing (`16`, not `16.0`), an
  * error as it is shown (`#REF!`); its formula without the `=`, `None` too where the file shares a
  * formula in a way that cannot be told for certain; and its comments, without who wrote them.
  */
final case class SheetCell(value: String, formula: Option[String], comment: Option[String])

/** A sheet of a workbook. A cell that has nothing but its look is not among the `cells`. */
final case class Sheet(name: String, cells: Map[CellRef, SheetCell])

/** Why a file gives no sheets. `text` quotes nothing of the file. */
enum WorkbookError(val text: String):
  case NotWorkbook extends WorkbookError("the file is no workbook (.xlsx)")
  case TooBig extends WorkbookError("the workbook is too big to be read")
  case Damaged extends WorkbookError("the workbook is damaged")

/** Reads an `.xlsx` file. It comes from outside, so nothing in it is trusted: it is unpacked within
  * bounds, its XML has no document type, and no address in it is opened.
  */
object Workbook:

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
    val named = PartXml.read(parts.take(workbook), "workbook", WorkbookError.NotWorkbook)(names)
    val links = parts.links(workbook)
    val strings = links
      .filter(_.kind == "sharedStrings")
      .flatMap(link => PartXml.read(parts.take(link.part), "sst")(texts(_, parts.things)))
    named.flatMap { sheet =>
      val link = links.find(_.id == sheet.link).getOrElse(throw Refusal(WorkbookError.Damaged))
      Option.when(link.kind == "worksheet")(
        Sheet(sheet.name, cells(link.part, parts, strings))
      )
    }

  /** A sheet's name and the id of its link among the workbook's. */
  private final case class SheetName(name: String, link: String)

  private def names(xml: PartXml): Vector[SheetName] =
    xml.children(Vector.empty[SheetName]) {
      case (before, "sheets") =>
        xml.children(before) { (sheets, _) =>
          val sheet = SheetName(xml.required("name"), xml.required("id"))
          xml.skip()
          sheets :+ sheet
        }
      case (before, _) =>
        xml.skip()
        before
    }

  private def texts(xml: PartXml, things: Allowance): Vector[String] =
    xml.children(Vector.empty[String]) { (before, _) =>
      things.take(1)
      before :+ xml.richText()
    }

  private def cells(
      part: String,
      parts: WorkbookParts,
      strings: Vector[String]
  ): Map[CellRef, SheetCell] =
    val values = SheetCells.read(parts, part, strings)
    SheetComments.read(parts, part).foldLeft(values) { case (cells, (at, comment)) =>
      cells.updatedWith(at)(cell =>
        Some(cell.getOrElse(SheetCell("", None, None)).copy(comment = Some(comment)))
      )
    }
