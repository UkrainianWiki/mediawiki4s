package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.topics.book.ResolvedNested
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** Which subjects lie inside which by the `nested` lines, and by several of them in a row: with
  * parrots in birds and birds in biology, parrots lie in biology.
  */
private[measure] final class Nested(lines: Vector[ResolvedNested]):

  private val outers: Map[CategoryNode, Vector[CategoryNode]] =
    lines.groupMap(_.inner)(_.outer)

  private val around: Map[CategoryNode, Set[CategoryNode]] =
    outers.keys.map(inner => inner -> above(List(inner), Set.empty)).toMap

  /** Whether `inner` is declared to lie inside `outer`. */
  def apply(inner: CategoryNode, outer: CategoryNode): Boolean =
    around.get(inner).exists(_.contains(outer))

  /** Whether one of the two is declared to lie inside the other. */
  def either(a: CategoryNode, b: CategoryNode): Boolean = apply(a, b) || apply(b, a)

  @tailrec private def above(
      left: List[CategoryNode],
      found: Set[CategoryNode]
  ): Set[CategoryNode] =
    left match
      case Nil          => found
      case next :: rest =>
        val added = outers.getOrElse(next, Vector.empty).filterNot(found)
        above(added.toList ++ rest, found ++ added)
