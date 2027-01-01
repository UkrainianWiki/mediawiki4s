package ua.org.wikimedia.mediawiki4s.bots.topics.measure

import ua.org.wikimedia.mediawiki4s.bots.topics.book.ResolvedNested
import ua.org.wikimedia.mediawiki4s.bots.topics.facts.LinkSet
import ua.org.wikimedia.mediawiki4s.dumps.categories.{CategoryGraph, CategoryNode}

/** How long the ways from the subjects to their categories are, in links. */
final case class Steps(median: Double, most: Int)

/** The checks of the tree against itself that need no other wiki. */
object Checks:

  /** The categories that lie below themselves over the links `over`: each set of them that lie
    * below each other, and each category that is its own subcategory. The categories of a set are
    * in the order of their numbers; the largest set comes first.
    */
  def loops(graph: CategoryGraph, over: LinkSet): Vector[Vector[CategoryNode]] =
    Loops(graph, over)

  /** The pairs of `subjects`, an outer and an inner one, where a way leads from the outer to the
    * inner, but those that `nested` declares, by one line or by several in a row, in the subjects'
    * order.
    */
  def subjectInside(
      subjects: Vector[Walked],
      nested: Vector[ResolvedNested]
  ): Vector[(CategoryNode, CategoryNode)] =
    val declared = Nested(nested)
    for
      outer <- subjects
      inner <- subjects
      if outer.start != inner.start && outer.reaches(inner.start)
      if !declared(inner.start, outer.start)
    yield (outer.start, inner.start)

  /** The splits by `word` whose children share far more articles than is usual for their kind
    * ([[Splits]]), the highest share first.
    */
  def splits(graph: CategoryGraph, over: LinkSet, word: String): Vector[SplitOverlap] =
    Splits(graph, over, word)

  /** The steps from each of `subjects` to each category below it, all taken together; none, and so
    * 0, when nothing lies below them.
    */
  def steps(subjects: Vector[Walked]): Steps =
    val counts = subjects.map(_.categoriesByStep)
    // How many categories lie at 1, 2 and more steps of their subject.
    val atStep = (1 until counts.map(_.size).maxOption.getOrElse(0)).toVector
      .map(step => counts.map(_.applyOrElse(step, (_: Int) => 0)).sum)
    val total = atStep.sum
    if total == 0 then Steps(0.0, 0)
    else
      val upTo = atStep.scanLeft(0)(_ + _).drop(1)
      // The steps of the category at `place`, from 0, of all of them in the order of their steps.
      def at(place: Int): Int = upTo.indexWhere(_ > place) + 1
      Steps(Median.of(total, at(_).toDouble), atStep.size)
