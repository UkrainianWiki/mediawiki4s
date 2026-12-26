package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import scala.annotation.tailrec

/** Something that is told of a row. */
private[published] final case class Told(line: SheetLine, why: String)

/** The rows of a direction with its totals. Where `unsure` tells why they may not be of one
  * direction, they have no heading and no totals.
  */
private[published] final case class SheetDirection(
    heading: Option[SheetLine],
    rows: Vector[SheetLine],
    preliminary: Option[SheetLine],
    total: Option[SheetLine],
    unsure: Option[Told]
):
  /** The row by which a person finds it. */
  def first: Option[SheetLine] = (heading ++ rows).headOption

/** Finds directions of one shape only: a name without figures that heads it, which may be missing,
  * the rows of its programmes, a preliminary total and a total, with no empty row between them.
  */
private[published] object SheetDirections:

  /** The rows that the formulas of a total take, for each column where that is known; `None` where
    * they were not all read.
    */
  type Taken = SheetLine => Option[Vector[Set[Int]]]

  /** The directions from the top. One without a total at its end is still one. */
  def of(lines: Vector[SheetLine], taken: Taken): Vector[SheetDirection] =
    cut(lines.toList, isAfterOpen = false, Vector.empty).filterNot(_.isText).map { piece =>
      unsure(piece, taken) match
        case None  => direction(piece, taken)
        case known => SheetDirection(None, piece.rows, None, None, known)
    }

  /** The rows down to a total, and the totals right after them. `isAfterOpen` when the totals above
    * it lack the one that ends a direction.
    */
  private final case class Piece(
      rows: Vector[SheetLine],
      totals: Vector[SheetLine],
      isAfterOpen: Boolean
  ):
    /** Text alone, as below the table. */
    def isText: Boolean =
      totals.isEmpty && rows.forall(line => line.kind == LineKind.Named && !line.hasFigures)

  private val Closing = Set(LineKind.Preliminary, LineKind.Total)

  @tailrec
  private def cut(
      lines: List[SheetLine],
      isAfterOpen: Boolean,
      before: Vector[Piece]
  ): Vector[Piece] =
    val (rows, rest) = lines.span(line => !Closing(line.kind) && line.kind != LineKind.Grand)
    val (totals, after) = rest.span(line => Closing(line.kind))
    val pieces = before :+ Piece(rows.toVector, totals.toVector, isAfterOpen)
    val isOpen = totals.nonEmpty && !totals.exists(_.kind == LineKind.Total)
    after match
      case Nil                                           => pieces
      case grand :: next if grand.kind == LineKind.Grand => cut(next, isOpen, pieces)
      case next                                          => cut(next, isOpen, pieces)

  private val Shapes =
    Set(Vector(LineKind.Preliminary), Vector(LineKind.Preliminary, LineKind.Total))

  /** Why the rows and totals may not be those of one direction. */
  private def unsure(piece: Piece, taken: Taken): Option[Told] =
    val totals = piece.totals
    val bare = totals.headOption.filter(_ => !piece.rows.exists(_.hasFigures))
    val first = piece.rows.headOption.filter(line => piece.isAfterOpen && !line.isApart)
    val other = piece.rows
      .find(_.kind != LineKind.Named)
      .orElse(piece.rows.drop(1).find(line => line.isApart || !line.hasFigures))
    val isShaped = Shapes(totals.map(_.kind)) && !totals.exists(_.isApart)
    bare
      .map(Told(_, "a total without rows of its own"))
      .orElse(
        first
          .orElse(other)
          .map(Told(_, "it cannot be told where a direction begins, so its totals are not read"))
      )
      .orElse(totals.find(_.isOtherYear).map(Told(_, "a total of another year")))
      .orElse(
        (totals ++ piece.rows).headOption
          .filterNot(_ => isShaped)
          .map(
            Told(
              _,
              "its totals are not one preliminary total and one total below it, " +
                "so they are not read"
            )
          )
      )
      .orElse(ofOthers(piece, taken))

  /** The total whose formulas take none of the rows above it, or are not all read. */
  private def ofOthers(piece: Piece, taken: Taken): Option[Told] =
    val rows = piece.rows.map(_.row).toSet
    val above = piece.totals.scanLeft(rows)((own, total) => own + total.row)
    piece.totals
      .zip(above)
      .flatMap { (total, own) =>
        taken(total) match
          case None =>
            Some(
              Told(
                total,
                "the direction's totals are not read, since not all of their formulas are"
              )
            )
          case Some(takes) =>
            Option.when(takes.exists(of => of.nonEmpty && of.intersect(own).isEmpty))(
              Told(
                total,
                "the direction's totals are not read, since a formula takes none of its rows"
              )
            )
      }
      .headOption

  /** A name without figures that every formula adds up with the rows may be a programme, and is no
    * heading.
    */
  private def direction(piece: Piece, taken: Taken): SheetDirection =
    val takes = piece.totals.headOption.flatMap(taken).getOrElse(Vector.empty).filter(_.nonEmpty)
    val heading = piece.rows.headOption.filter(line =>
      !line.hasFigures && !(takes.nonEmpty && takes.forall(_(line.row)))
    )
    SheetDirection(
      heading,
      piece.rows.drop(heading.size),
      piece.totals.headOption,
      piece.totals.lift(1),
      None
    )
