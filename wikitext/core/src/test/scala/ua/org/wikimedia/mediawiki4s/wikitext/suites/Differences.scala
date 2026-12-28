package ua.org.wikimedia.mediawiki4s.wikitext.suites

import scala.annotation.tailrec

import Differences.Piece

/** What a text holds, by kind (`links`), each kind as its pieces in the order of the text. */
type Pieces = Map[String, Vector[Piece]]

/** In how many pieces the parser and a suite differ. */
object Differences:

  /** A piece of a construct: its `role` in it, such as a link's target, and its `text`, `None`
    * where the suite does not tell it, which agrees with any.
    */
  final case class Piece(role: String, text: Option[String]):

    def agrees(other: Piece): Boolean =
      role == other.role && (text.isEmpty || other.text.isEmpty || text == other.text)

  object Piece:
    def apply(role: String, text: String): Piece = Piece(role, Some(text))

  /** For each kind that differs, how many pieces only one of the two has. One piece with two texts
    * counts as two.
    */
  def of(suite: Pieces, parser: Pieces): Map[String, Int] =
    (suite.keySet ++ parser.keySet).toVector
      .map(kind =>
        kind -> between(
          suite.getOrElse(kind, Vector.empty),
          parser.getOrElse(kind, Vector.empty)
        )
      )
      .filter((_, number) => number > 0)
      .toMap

  /** `links:1 templates:2`. */
  def written(differences: Map[String, Int]): String =
    differences.toVector.sorted.map((kind, number) => s"$kind:$number").mkString(" ")

  /** The fewest pieces that have to go from the two for the rest to agree, one with one. */
  @tailrec
  private def between(some: Vector[Piece], others: Vector[Piece]): Int =
    val same = some.zip(others).takeWhile(_.agrees(_)).size
    if same > 0 then between(some.drop(same), others.drop(same))
    else
      // Row by row: the number for the pieces of `some` so far and for each beginning of `others`.
      some
        .foldLeft((0 to others.size).toVector): (row, piece) =>
          others.indices
            .scanLeft(row.head + 1): (left, n) =>
              val alone = math.min(left, row(n + 1)) + 1
              if piece.agrees(others(n)) then math.min(row(n), alone) else alone
            .toVector
        .last
