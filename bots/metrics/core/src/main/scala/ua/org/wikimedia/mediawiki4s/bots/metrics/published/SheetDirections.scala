package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.annotation.tailrec

/** What a row of a [[ProgrammeSheet]] is by its name. */
private[published] enum LineKind:
  case Named, Unnamed, Preliminary, Total, Grand

  /** Called some total, but not as one of those above. */
  case OtherTotal

/** A row with a name or a figure. `isApart` when something that is no programme stands right above
  * it, an empty row or a total of another name.
  */
private[published] final case class SheetLine(
    row: Int,
    name: String,
    kind: LineKind,
    hasFigures: Boolean,
    isApart: Boolean
):
  /** As rows are told apart by it. */
  def key: String = PublishedText.name(name)

private[published] object SheetLine:

  val GrandTotal: String = "grand total"
  val Total: String = "total"
  private val PreliminaryTotal = "preliminary total"
  private val LikeTotal = """.*\b(?:sub-?)?totals?\b.*""".r

  /** The rows below the head, from the top. */
  def all(sheet: Sheet, head: SheetHead): Vector[SheetLine] =
    val counted = head.counted.toSet
    sheet.cells.toVector
      .filter((at, cell) => at.row > head.row && !PublishedText.isBlank(cell.value))
      .groupMap((at, _) => at.row)((at, cell) => at.column -> cell.value)
      .toVector
      .sortBy((row, _) => row)
      .foldLeft(Vector.empty[SheetLine]) { case (above, (row, cells)) =>
        val name = cells.collectFirst { case (head.names, text) => PublishedText.line(text) }
        val hasFigures = cells.exists((column, _) => counted(column))
        if name.isEmpty && !hasFigures then above
        else
          val isApart =
            above.lastOption.exists(last => last.row + 1 < row || last.kind == LineKind.OtherTotal)
          above :+ SheetLine(row, name.getOrElse(""), kind(name), hasFigures, isApart)
      }

  private def kind(name: Option[String]): LineKind =
    name.fold(LineKind.Unnamed)(PublishedText.heading(_) match
      case PreliminaryTotal => LineKind.Preliminary
      case Total            => LineKind.Total
      case GrandTotal       => LineKind.Grand
      case LikeTotal()      => LineKind.OtherTotal
      case _                => LineKind.Named)

/** The rows of a direction with its totals. `unsure` is the row at which it cannot be told whether
  * another direction begins: the rows of such a one may be of several.
  */
private[published] final case class SheetDirection(
    headings: Vector[SheetLine],
    rows: Vector[SheetLine],
    preliminary: Option[SheetLine],
    total: Option[SheetLine],
    unsure: Option[SheetLine]
):
  def totals: Vector[SheetLine] = preliminary.toVector ++ total

  /** The row by which a person finds it. */
  def first: Option[SheetLine] = (headings ++ rows ++ totals).headOption

private[published] object SheetDirections:

  /** The rows that the formula of a total takes, for each column where that is known. */
  type Taken = SheetLine => Vector[Set[Int]]

  /** Cuts the rows into directions: one ends at its total, and a name without figures heads it. */
  def of(lines: Vector[SheetLine], taken: Taken): Vector[SheetDirection] =
    cut(lines.toList, isAfterOpen = false, Vector.empty).flatMap(split(_, taken))

  /** The rows down to a total. `isAfterOpen` when those above it have a preliminary total alone. */
  private final case class Piece(
      rows: Vector[SheetLine],
      preliminary: Option[SheetLine],
      total: Option[SheetLine],
      isAfterOpen: Boolean
  ):
    def whole(unsure: SheetLine): SheetDirection =
      SheetDirection(Vector.empty, rows, preliminary, total, Some(unsure))

  @tailrec
  private def cut(
      lines: List[SheetLine],
      isAfterOpen: Boolean,
      before: Vector[Piece]
  ): Vector[Piece] =
    val (own, rest) = lines.span(line => !Closing(line.kind))
    def piece(preliminary: Option[SheetLine], total: Option[SheetLine]): Piece =
      Piece(own.toVector, preliminary, total, isAfterOpen)
    rest match
      case first :: second :: after
          if first.kind == LineKind.Preliminary && second.kind == LineKind.Total =>
        cut(after, isAfterOpen = false, before :+ piece(Some(first), Some(second)))
      case first :: after if first.kind == LineKind.Preliminary =>
        cut(after, isAfterOpen = true, before :+ piece(Some(first), None))
      case first :: after if first.kind == LineKind.Total =>
        cut(after, isAfterOpen = false, before :+ piece(None, Some(first)))
      case _ :: after => cut(after, isAfterOpen = false, before :+ piece(None, None))
      case Nil        => before :+ piece(None, None)

  private val Closing = Set(LineKind.Preliminary, LineKind.Total, LineKind.Grand)

  /** What a name without figures is. */
  private enum Role:
    case Heading, Programme, Unsure

  private def split(piece: Piece, taken: Taken): Vector[SheetDirection] =
    val rows = piece.rows.map(_.row).toSet
    val takes = piece.preliminary
      .orElse(piece.total)
      .fold(Vector.empty)(taken)
      .map(_.intersect(rows))
      .filter(_.nonEmpty)
    val firstFigures = piece.rows.find(_.hasFigures).map(_.row)
    // A total that takes a row above another covers both.
    def firstTaken(from: Option[Int]): Option[Int] =
      from.flatMap(top => takes.flatMap(_.filter(_ >= top)).minOption)
    val covered = firstTaken(firstFigures)
    def role(line: SheetLine): Role =
      val isFirst = firstFigures.forall(_ > line.row)
      if takes.nonEmpty && takes.forall(_(line.row)) || covered.exists(_ < line.row) then
        Role.Programme
      else if isFirst || line.isApart || takes.nonEmpty then Role.Heading
      else Role.Unsure
    val roles = piece.rows
      .filter(line => line.kind == LineKind.Named && !line.hasFigures)
      .map(line => line.row -> role(line))
      .toMap
    val directions = headed(piece, row => roles.get(row).contains(Role.Heading))
    val unsure = piece.rows.find(line => roles.get(line.row).contains(Role.Unsure))
    // Rows after those of a direction whose end is not told.
    val open =
      piece.rows.headOption.filter(line => piece.isAfterOpen && line.hasFigures && !line.isApart)
    val gap = directions.lastOption
      .filter(_.totals.nonEmpty)
      .flatMap { last =>
        val top = last.rows.find(_.hasFigures).map(_.row)
        val taken = firstTaken(top)
        last.rows
          .find(line => line.isApart && top.exists(_ < line.row) && !taken.exists(_ < line.row))
      }
    unsure.orElse(open).orElse(gap).fold(directions)(line => Vector(piece.whole(line)))

  /** Cut at the headings; the totals are those of the last. Text alone is no direction. */
  private def headed(piece: Piece, isHeading: Int => Boolean): Vector[SheetDirection] =
    val none = SheetDirection(Vector.empty, Vector.empty, None, None, None)
    val cut = piece.rows.foldLeft(Vector(none)) { (before, line) =>
      val last = before.last
      if !isHeading(line.row) then before.init :+ last.copy(rows = last.rows :+ line)
      else if last.rows.isEmpty then before.init :+ last.copy(headings = last.headings :+ line)
      else before :+ none.copy(headings = Vector(line))
    }
    (cut.init :+ cut.last.copy(preliminary = piece.preliminary, total = piece.total))
      .filter(of => of.rows.nonEmpty || of.totals.nonEmpty)
