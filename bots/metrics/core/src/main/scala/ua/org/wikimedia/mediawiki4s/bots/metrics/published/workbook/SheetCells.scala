package ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** The cells of a sheet, and the ranges of those that are merged. */
private[published] final case class SheetContent(
    cells: Map[CellRef, SheetCell],
    merged: Vector[CellRange]
)

/** Reads the cells of one sheet, whose strings are among the workbook's `strings`. */
private[published] final class SheetCells private (
    xml: PartXml,
    parts: WorkbookParts,
    strings: Vector[String],
    styles: SheetStyles,
    isFrom1904: Boolean
):

  import SheetCells.*

  private val dates = SheetDates(styles.dates, isFrom1904)

  private val cells = mutable.HashMap.empty[CellRef, SheetCell]

  /** The shared formulas by their numbers, `None` for a number that two have. */
  private val shared = mutable.HashMap.empty[String, Option[SharedFormula]]

  /** The cells that share a formula which another cell has, with its number. */
  private val sharing = mutable.HashMap.empty[CellRef, String]

  private def read(): SheetContent =
    val merged = xml.children(Vector.empty[CellRange]) {
      case (before, "sheetData") =>
        xml.children(-1)((before, _) => row(before + 1)): Unit
        before
      case (before, "mergeCells") => xml.children(before)((ranges, _) => ranges :+ range())
      case (before, _)            =>
        xml.skip()
        before
    }
    sharing.foreach { (at, number) =>
      for
        formula <- shared.get(number).flatten
        if formula.within.contains(at)
        _ = parts.movedLetters.take(formula.text.length)
        text <- formula.at(at)
      do cells.updateWith(at)(_.map(_.copy(formula = Some(text)))): Unit
    }
    SheetContent(cells.toMap, merged)

  private def range(): CellRange =
    parts.things.take(1)
    val range = CellRange.read(xml.required("ref")).getOrElse(throw damaged)
    xml.skip()
    range

  /** Reads a row, `next` its number where it tells none, and gives its number. */
  private def row(next: Int): Int =
    val own = xml.attribute("r").fold(next)(_.toIntOption.getOrElse(throw damaged) - 1)
    xml.children(-1)((before, _) => cell(CellRef(before + 1, own))): Unit
    own

  /** Reads a cell, `next` its place where it tells none, and gives its column. */
  private def cell(next: CellRef): Int =
    val at = xml.attribute("r").fold(Some(next))(CellRef.read).filter(_.isInSheet)
    val place = at.getOrElse(throw damaged)
    val kind = xml.attribute("t").getOrElse(Number)
    val style = xml.attribute("s").fold(0)(_.toIntOption.getOrElse(-1))
    val found = xml.children(Found(None, None)) {
      case (before, "v")  => before.copy(value = Some(value(kind, xml.text())))
      case (before, "is") => before.copy(value = Some(xml.richText()))
      case (before, "f")  => before.copy(formula = formula(place))
      case (before, _)    =>
        xml.skip()
        before
    }
    val text = PublishedText.cut(found.value.getOrElse(""), Workbook.MostLetters)
    val date = kind match
      case Number => dates.ofNumber(text, style)
      case "d"    => SheetDates.ofText(text)
      case _      => None
    val units = if kind == Number && text.nonEmpty then styles.unitsOf(style) else Vector.empty
    val isAsText = Texts(kind) && Decimal.matches(text.trim)
    val cell = SheetCell(text, found.formula, None, date, isAsText, units)
    if cell != Empty || sharing.contains(place) then
      parts.things.take(1)
      if cells.put(place, cell).isDefined then throw damaged
    place.column

  /** Reads a formula of the cell `at`, and gives its text where the cell itself has it. */
  private def formula(at: CellRef): Option[String] =
    val kind = xml.attribute("t").getOrElse(Normal)
    val number = xml.attribute("si")
    val range = xml.attribute("ref").flatMap(CellRange.read)
    val text = Some(xml.text().trim).filter(_.nonEmpty)
    if kind == Shared then
      number.foreach { of =>
        text match
          case None       => sharing.put(at, of): Unit
          case Some(made) =>
            val one = range.map(SharedFormula(at, made, _))
            shared.updateWith(of)(before => Some(if before.isEmpty then one else None)): Unit
      }
    text.filter(_ => Written(kind))

  private def value(kind: String, text: String): String = kind match
    case Number => number(text.trim)
    case "s"    => text.trim.toIntOption.flatMap(strings.lift).getOrElse(throw damaged)
    case "b"    => if text.trim == "1" then "TRUE" else "FALSE"
    case "str" | "inlineStr" | "e" | "d" => text
    case _                               => throw damaged

private[published] object SheetCells:

  /** The sheet that is `part`; a cell with nothing in it is left out. */
  def read(
      parts: WorkbookParts,
      part: String,
      strings: Vector[String],
      styles: SheetStyles,
      isFrom1904: Boolean
  ): SheetContent =
    PartXml.read(parts.take(part), "worksheet")(
      SheetCells(_, parts, strings, styles, isFrom1904).read()
    )

  private final case class Found(value: Option[String], formula: Option[String])

  private val Empty = SheetCell("", None, None)

  /** The kind of a cell that is a number. */
  private val Number = "n"

  /** The kinds of a cell that is a text. */
  private val Texts = Set("s", "str", "inlineStr")

  private val Normal = "normal"
  private val Shared = "shared"

  /** The kinds of formulas whose text is the cell's own; a data table's is none. */
  private val Written = Set(Normal, Shared, "array")

  private val Decimal = """-?[0-9]{1,20}(\.[0-9]{1,20})?([Ee][+-]?[0-9]{1,2})?""".r

  /** Programs write `16.0`, `1.6E3` and `0.10000000000000001`; anything unusual stays as it is. */
  private def number(text: String): String =
    if Decimal.matches(text) then
      BigDecimal(text.toDouble).bigDecimal.stripTrailingZeros.toPlainString
    else text

  private def damaged: Refusal = Refusal(WorkbookError.Damaged)
