package ua.org.wikimedia.mediawiki4s.bots.metrics.published.sheet

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.workbook.CellRef

/** What a row of a [[ProgrammeSheet]] is by its name. */
private[published] enum LineKind:
  case Named, Unnamed, Preliminary, Total, Grand

  /** Called some total, but not as one of those above. */
  case OtherTotal

/** A row with a name or a figure. `hasFigures` too when it says of one that there is none, as `-`
  * does; `isApart` when an empty row stands right above it; `isOtherYear` for a total that names
  * another year, also beside this one.
  */
private[published] final case class SheetLine(
    row: Int,
    name: String,
    kind: LineKind,
    hasFigures: Boolean,
    isApart: Boolean,
    isOtherYear: Boolean
):
  /** As rows are told apart by it. */
  def key: String = PublishedText.name(name)

private[published] object SheetLine:

  val GrandTotal: String = "grand total"
  val Total: String = "total"
  private val PreliminaryTotal = "preliminary total"
  private val LikeTotal = """.*\b(?:sub-?)?totals?\b.*""".r

  /** Whether a row of this name has the sum of a direction before its coefficient. */
  def isPreliminary(name: String): Boolean = kind(name) == LineKind.Preliminary

  /** The rows of the table, from the top. */
  def all(sheet: SheetView, head: SheetHead, year: Int): Vector[SheetLine] =
    val counted = head.counted.toSet
    sheet.rows
      .filter((row, _) => row > head.row && row < head.end)
      .foldLeft(Vector.empty[SheetLine]) { case (above, (row, columns)) =>
        val figures = columns.filter(counted).map(CellRef(_, row))
        val called = name(sheet, CellRef(head.names, row))
        if called.isEmpty && figures.forall(sheet.isBlank) then above
        else
          val own = called.getOrElse(Called("", LineKind.Unnamed))
          val years = PublishedText.years(own.name)
          above :+ SheetLine(
            row,
            own.name,
            own.kind,
            figures.exists(at => sheet.lacksValue(at) || !sheet.text(at).isBlank),
            above.lastOption.exists(_.row + 1 < row),
            years.exists(_ != year)
          )
      }

  private final case class Called(name: String, kind: LineKind)

  /** The name of a row, `None` where it has none of its own: a name merged over several rows is of
    * no one of them, and still that of some total where it is one.
    */
  private def name(sheet: SheetView, at: CellRef): Option[Called] =
    val name = PublishedText.line(sheet.text(at))
    val own = Option.when(!PublishedText.isBlank(name))(Called(name, kind(name)))
    sheet.merge(at) match
      case Some(range) if range.first != at => None
      case Some(range) if range.isTall      =>
        own.filter(_.kind != LineKind.Named).map(_.copy(kind = LineKind.OtherTotal))
      case _ => own

  private def kind(name: String): LineKind = PublishedText.heading(name) match
    case PreliminaryTotal => LineKind.Preliminary
    case Total            => LineKind.Total
    case GrandTotal       => LineKind.Grand
    case LikeTotal()      => LineKind.OtherTotal
    case _                => LineKind.Named
