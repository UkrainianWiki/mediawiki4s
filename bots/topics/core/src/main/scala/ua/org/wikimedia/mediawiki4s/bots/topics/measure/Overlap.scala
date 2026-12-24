package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{ResolvedNested, ResolvedShare}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** What two subjects both hold.
  *
  * @param shared
  *   how many articles both hold
  * @param share
  *   those over the articles of the smaller of the two, 0 when that one is empty
  * @param ceiling
  *   the share they may hold, as a part of 1
  */
final case class PairOverlap(
    a: CategoryNode,
    b: CategoryNode,
    shared: Int,
    share: Double,
    ceiling: Double
):
  def above: Boolean = share > ceiling

/** How much subjects overlap. A pair of which one is declared to lie inside the other is not
  * counted.
  *
  * @param shareInTwo
  *   of the articles that at least one subject holds, the share that two subjects, not nested in
  *   each other, hold
  * @param meanPair
  *   the mean share of a pair
  * @param pairs
  *   every pair that counts, the most shared articles first
  */
final case class OverlapResult(shareInTwo: Double, meanPair: Double, pairs: Vector[PairOverlap]):

  /** The pairs that share more than they may, the most shared articles first. */
  def above: Vector[PairOverlap] = pairs.filter(_.above)

object Overlap:

  /** What a pair without a `share` of its own may hold in common, as a part of 1. */
  private val Ceiling = 0.01

  /** The overlap of `subjects`, each its walk down, which are of one graph. */
  def of(
      subjects: Vector[Walked],
      shares: Vector[ResolvedShare],
      nested: Vector[ResolvedNested]
  ): OverlapResult =
    val ceilings = shares.map(s => Set(s.a, s.b) -> s.ceiling.fraction).toMap
    val inside = nested.map(n => Set(n.inner, n.outer)).toSet
    val counted =
      subjects.indices.toVector
        .flatMap(at => subjects.drop(at + 1).map(subjects(at) -> _))
        .filterNot((a, b) => inside(Set(a.start, b.start)))
    val pairs = counted.map { (a, b) =>
      val shared = a.articles.shared(b.articles)
      val share = Shares.of(shared, a.articles.size.min(b.articles.size))
      val ceiling = ceilings.getOrElse(Set(a.start, b.start), Ceiling)
      PairOverlap(a.start, b.start, shared, share, ceiling)
    }
    val held = union(subjects.map(_.articles))
    val inTwo = union(counted.map((a, b) => a.articles & b.articles))
    OverlapResult(
      held.zip(inTwo).fold(0.0)((all, two) => Shares.of(two.size, all.size)),
      if pairs.isEmpty then 0.0 else pairs.map(_.share).sum / pairs.size,
      pairs.sortBy(pair => (-pair.shared, pair.a.value, pair.b.value))
    )

  private def union(sets: Vector[ArticleSet]): Option[ArticleSet] = sets.reduceOption(_ | _)
