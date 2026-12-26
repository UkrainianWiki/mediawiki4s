package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.annotation.tailrec

/** Something that is told of a row. */
private[published] final case class Told(line: SheetLine, why: String)

/** The rows of a direction with its totals. `unsure` tells why its rows may be of several, or its
  * totals of other rows; `isOne` is `false` too where it may be several for another reason, so that
  * those after it cannot be counted. `notRead` are totals left out.
  */
private[published] final case class SheetDirection(
    headings: Vector[SheetLine],
    rows: Vector[SheetLine],
    preliminary: Option[SheetLine],
    total: Option[SheetLine],
    unsure: Option[Told],
    isOne: Boolean,
    notRead: Vector[Told]
):
  def totals: Vector[SheetLine] = preliminary.toVector ++ total

  /** Totals alone, whatever heads them. */
  def isBare: Boolean = !rows.exists(line => SheetDirections.Rows(line.kind))

  /** The row by which a person finds it. */
  def first: Option[SheetLine] = (headings ++ rows ++ totals).headOption

private[published] object SheetDirections:

  /** The rows that the formulas of a total take, for each column where that is known; `None` where
    * they were not all read.
    */
  type Taken = SheetLine => Option[Vector[Set[Int]]]

  /** What a direction is made of. */
  val Rows: Set[LineKind] = Set(LineKind.Named, LineKind.Unnamed)

  /** Cuts the rows into directions: one ends at its total, and a name without figures heads it. */
  def of(lines: Vector[SheetLine], taken: Taken): Vector[SheetDirection] =
    cut(lines.toList, isAfterOpen = false, Vector.empty).flatMap(split(_, taken))

  /** The rows down to a total, and the totals that follow each other there. `isAfterOpen` when
    * those above it have a preliminary total alone.
    */
  private final case class Piece(
      rows: Vector[SheetLine],
      totals: Vector[SheetLine],
      isAfterOpen: Boolean
  ):
    private def only(kind: LineKind): Option[SheetLine] =
      Option(of(kind)).collect { case Vector(one) if !one.isOtherYear => one }
    def of(kind: LineKind): Vector[SheetLine] = totals.filter(_.kind == kind)
    val preliminary: Option[SheetLine] = only(LineKind.Preliminary)
    val total: Option[SheetLine] = only(LineKind.Total)
    val hasSeveral: Boolean =
      Vector(LineKind.Preliminary, LineKind.Total).exists(of(_).sizeIs > 1)
    val notRead: Vector[Told] = totals.collect {
      case line if of(line.kind).sizeIs > 1 => Told(line, "several totals follow each other")
      case line if line.isOtherYear         => Told(line, "a total of another year")
    }

  @tailrec
  private def cut(
      lines: List[SheetLine],
      isAfterOpen: Boolean,
      before: Vector[Piece]
  ): Vector[Piece] =
    val (own, rest) = lines.span(line => !Closing(line.kind) && line.kind != LineKind.Grand)
    val (among, after) = rest.span(line => Closing(line.kind) || line.kind == LineKind.OtherTotal)
    // Totals of another name belong here only between those that end a direction.
    val last = among.lastIndexWhere(line => Closing(line.kind)) + 1
    val (totals, others) = among.take(last).partition(line => Closing(line.kind))
    val piece = Piece((own ++ others).toVector, totals.toVector, isAfterOpen)
    val isOpen = totals.nonEmpty && !totals.exists(_.kind == LineKind.Total)
    among.drop(last) ++ after match
      case Nil                                           => before :+ piece
      case grand :: next if grand.kind == LineKind.Grand => cut(next, isOpen, before :+ piece)
      case next                                          => cut(next, isOpen, before :+ piece)

  private val Closing = Set(LineKind.Preliminary, LineKind.Total)

  /** What a name without figures is. */
  private enum Role:
    case Heading, Programme, Unsure

  private val NoBounds =
    "it cannot be told where a direction begins, so its totals are not read"
  private val OfOthers =
    "the direction's totals are not read, since a formula takes none of its rows"
  private val NotKnown =
    "the direction's totals are not read, since not all of their formulas are"
  private val NotInOrder = "a preliminary total below the total, so neither is read"

  private def split(piece: Piece, taken: Taken): Vector[SheetDirection] =
    val rows = piece.rows.map(_.row).toSet
    val takes = piece.preliminary
      .orElse(piece.total)
      .flatMap(taken)
      .getOrElse(Vector.empty)
      .map(_.intersect(rows))
      .filter(_.nonEmpty)
    // A total that takes a row above another covers both.
    def firstTaken(from: Option[Int]): Option[Int] =
      from.flatMap(top => takes.flatMap(_.filter(_ >= top)).minOption)
    val firstFigures = piece.rows.find(_.hasFigures).map(_.row)
    val covered = firstTaken(firstFigures)
    def role(line: SheetLine): Role =
      val isFirst = firstFigures.forall(_ > line.row)
      if takes.nonEmpty && takes.forall(_(line.row)) || covered.exists(_ < line.row) then
        Role.Programme
      else if isFirst || line.isApart then Role.Heading
      else Role.Unsure
    val roles = piece.rows
      .filter(line => line.kind == LineKind.Named && !line.hasFigures)
      .map(line => line.row -> role(line))
      .toMap
    val directions = headed(piece, row => roles.get(row).contains(Role.Heading))
    // Rows after an empty one, which no total joins to those above it.
    def gap(direction: SheetDirection): Option[SheetLine] =
      val top = direction.rows.find(_.hasFigures).map(_.row)
      val taken = firstTaken(top)
      direction.rows.find(line =>
        line.isApart && Rows(line.kind) && top.exists(_ < line.row) && !taken.exists(_ < line.row)
      )
    val bounds = piece.rows
      .find(line => roles.get(line.row).contains(Role.Unsure))
      // Rows after those of a direction whose end is not told.
      .orElse(
        piece.rows.headOption
          .filter(line => piece.isAfterOpen && line.hasFigures && !line.isApart)
      )
      .orElse(directions.flatMap(gap).headOption)
      .map(Told(_, NoBounds))
    bounds
      .orElse(contradiction(piece, taken))
      .filterNot(_ => directions.forall(_.isBare))
      .fold(directions)(told =>
        Vector(direction(piece, Vector.empty, piece.rows).copy(unsure = Some(told), isOne = false))
      )

  /** Why the totals may not be those of the rows above them. */
  private def contradiction(piece: Piece, taken: Taken): Option[Told] =
    val rows = piece.rows.map(_.row).toSet
    def ofOthers(line: SheetLine, own: Set[Int]): Option[Told] = taken(line) match
      case None        => Some(Told(line, NotKnown))
      case Some(takes) =>
        Option.when(takes.exists(of => of.nonEmpty && of.intersect(own).isEmpty))(
          Told(line, OfOthers)
        )
    val withPreliminary = rows ++ piece.of(LineKind.Preliminary).map(_.row)
    val notInOrder = for
      preliminary <- piece.preliminary
      total <- piece.total
      if total.row < preliminary.row
    yield Told(preliminary, NotInOrder)
    notInOrder
      .orElse(piece.preliminary.flatMap(ofOthers(_, rows)))
      .orElse(piece.total.flatMap(ofOthers(_, withPreliminary)))

  private def direction(
      piece: Piece,
      headings: Vector[SheetLine],
      rows: Vector[SheetLine]
  ): SheetDirection =
    SheetDirection(
      headings,
      rows,
      piece.preliminary,
      piece.total,
      None,
      headings.sizeIs <= 1 && !piece.hasSeveral,
      piece.notRead
    )

  /** Cut at the headings; the totals are those of the last. Text alone is no direction. */
  private def headed(piece: Piece, isHeading: Int => Boolean): Vector[SheetDirection] =
    val none = Headed(Vector.empty, Vector.empty)
    val cut = piece.rows.foldLeft(Vector(none)) { (before, line) =>
      val last = before.last
      if !isHeading(line.row) then before.init :+ last.copy(rows = last.rows :+ line)
      else if last.rows.isEmpty then before.init :+ last.copy(headings = last.headings :+ line)
      else before :+ none.copy(headings = Vector(line))
    }
    val open = Piece(Vector.empty, Vector.empty, isAfterOpen = false)
    (cut.init.map(of => direction(open, of.headings, of.rows)) :+
      direction(piece, cut.last.headings, cut.last.rows))
      .filter(of => of.rows.nonEmpty || of.totals.nonEmpty || of.notRead.nonEmpty)

  private final case class Headed(headings: Vector[SheetLine], rows: Vector[SheetLine])
