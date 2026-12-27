package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.annotation.tailrec

/** Finds a workbook that was read already: all its lines among those kept, in their order, where
  * each changes nothing. A reading leaves the lines in the order of its workbook, so this finds
  * again what [[LineMatcher]] may have to add or to tell apart by what has changed since.
  *
  * `read` and `kept` are what each line stands under. `isSame` is whether a line read is one kept
  * and changes nothing of it; `mayLack` is whether the workbook may be without a line kept, which
  * would stay as it is.
  */
private[budget] final class KnownReading(
    read: Vector[Option[Int]],
    kept: Vector[Option[Int]],
    isSame: (Int, Int) => Boolean,
    mayLack: Int => Boolean
):

  import KnownReading.Way

  /** The lines kept that each line read may be. */
  private val same: Vector[Vector[Int]] =
    read.indices.toVector.map(at => kept.indices.toVector.filter(isSame(at, _)))

  /** By position, the first line kept from there on that the workbook has to have. */
  private val nextNeeded: Vector[Int] =
    kept.indices.scanRight(kept.size)((of, next) => if mayLack(of) then next else of).toVector

  /** The ways to find all lines, each the position of the line kept by that of the line read. */
  def ways: Vector[Map[Int, Int]] =
    read.indices
      .foldLeft(Vector(Way(Map.empty, Set.empty, 0)))((ways, at) =>
        // Ways that differ only in what no later line stands under go on in the same manner.
        ways.flatMap(next(_, at)).distinctBy(way => (way.from, above(at + 1).map(way.found.get)))
      )
      .filter(way => nextNeeded(way.from) == kept.size)
      .map(_.found)

  private def next(way: Way, at: Int): Vector[Way] =
    same(at)
      .filter(of => of >= way.from && of <= nextNeeded(way.from))
      .filter(of => isUnder(way, kept(of), read(at)))
      .map(of => Way(way.found + (at -> of), way.taken + of, of + 1))

  /** Whether `of` is what `parent` was found to be, headings that the workbook lacks passed over.
    */
  @tailrec private def isUnder(way: Way, of: Option[Int], parent: Option[Int]): Boolean =
    of match
      case Some(one) if !way.taken(one) => isUnder(way, kept(one), parent)
      case _                            => of == parent.flatMap(way.found.get)

  /** The lines above that of the workbook at this position, none after the last. */
  private def above(at: Int): Vector[Int] =
    Vector.unfold(read.lift(at).flatten)(_.map(one => one -> read(one)))

private[budget] object KnownReading:

  /** The lines `found` so far, those kept that are `taken` by them, and where to go on `from`. */
  private final case class Way(found: Map[Int, Int], taken: Set[Int], from: Int)
