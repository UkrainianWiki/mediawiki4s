package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.{ResolvedBook, ResolvedNested, ResolvedShare}
import ua.org.wikimedia.mediawiki4s.dumps.categories.CategoryNode

/** A subject and the articles it holds. */
final case class Held(subject: CategoryNode, articles: ArticleSet)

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

/** How much subjects overlap. A pair of which one is declared to lie inside the other, by one
  * `nested` line or by several in a row, is not counted.
  *
  * @param shareInTwo
  *   of the articles that at least one subject holds, the share that two subjects, not nested in
  *   each other, hold. It may rise when links are cut, since the articles that one subject alone
  *   held are no longer counted either
  * @param ofAll
  *   the same articles as a share of all the graph's, which cutting links never raises: what two
  *   rulebooks are compared by
  * @param meanPair
  *   the mean share of a pair
  * @param pairs
  *   every pair that counts, the most shared articles first
  */
final case class OverlapResult(
    shareInTwo: Double,
    ofAll: Double,
    meanPair: Double,
    pairs: Vector[PairOverlap]
):

  /** The pairs that share more than they may, the most shared articles first. */
  def above: Vector[PairOverlap] = pairs.filter(_.above)

object Overlap:

  /** What a pair without a `share` of its own may hold in common, as a part of 1. */
  private val Ceiling = 0.01

  /** The overlap of `subjects`, which are of one graph. */
  def of(
      subjects: Vector[Held],
      shares: Vector[ResolvedShare],
      nested: Vector[ResolvedNested]
  ): OverlapResult =
    val ceilings = shares.map(s => Set(s.a, s.b) -> s.ceiling.fraction).toMap
    val inside = Nested(nested)
    val counted =
      subjects.indices.toVector
        .flatMap(at => subjects.drop(at + 1).map(subjects(at) -> _))
        .filterNot((a, b) => inside.either(a.subject, b.subject))
    val pairs = counted.map { (a, b) =>
      val shared = a.articles.shared(b.articles)
      val share = Shares.of(shared, a.articles.size.min(b.articles.size))
      val ceiling = ceilings.getOrElse(Set(a.subject, b.subject), Ceiling)
      PairOverlap(a.subject, b.subject, shared, share, ceiling)
    }
    val held = union(subjects.map(_.articles))
    val inTwo = union(counted.iterator.map((a, b) => a.articles & b.articles))
    OverlapResult(
      held.zip(inTwo).fold(0.0)((all, two) => Shares.of(two.size, all.size)),
      inTwo.fold(0.0)(two => Shares.of(two.size, two.articles)),
      if pairs.isEmpty then 0.0 else pairs.map(_.share).sum / pairs.size,
      pairs.sortBy(pair => (-pair.shared, pair.a.value, pair.b.value))
    )

  /** The overlap of the general subjects among `lists`, by some of their articles; a local one,
    * such as a country's music, crosses them by design and is not compared.
    */
  private[topics] def general(lists: Vector[SubjectList], book: ResolvedBook)(
      articles: SubjectList => ArticleSet
  ): OverlapResult =
    val compared = lists.filterNot(list => book.local(list.topic))
    of(compared.map(list => Held(list.topic, articles(list))), book.shares, book.nested)

  /** All of `sets`, of which an iterator's are held one at a time. */
  private def union(sets: IterableOnce[ArticleSet]): Option[ArticleSet] =
    sets.iterator.reduceOption(_ | _)
