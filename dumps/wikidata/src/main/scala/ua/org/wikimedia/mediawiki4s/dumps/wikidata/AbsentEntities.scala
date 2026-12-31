package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.util.Arrays

import ua.org.wikimedia.mediawiki4s.item.{EntityAnswer, Summary}

/** What is known of the entities that a dump does not have.
  *
  * @param isInDump
  *   whether the dump has the entity of a code
  * @param merged
  *   into what Wikidata's tables say that one was merged
  * @param last
  *   how far these tables know of any
  * @param unsettled
  *   the codes, sorted, of entities that the dump lacks and of which nothing tells why
  * @param isSettled
  *   whether the dump is whole and the merged entities are known: else none is known to be missing
  */
private[wikidata] final class AbsentEntities(
    isInDump: Int => Boolean,
    merged: Int => Option[Int],
    last: LastNumbers,
    unsettled: Array[Int],
    isSettled: Boolean
):

  /** What it was merged into. What the dump has as an entity of its own is none that was merged,
    * whatever the tables said, which are of another day.
    */
  def mergedInto(code: Int): Option[Int] = merged(code).filterNot(_ => isInDump(code))

  /** Whether Wikidata has no such entity, as far as can be known. One with a number above all in
    * Wikidata's tables may have been made, and merged, since.
    */
  def isMissing(code: Int): Boolean =
    isSettled && last.reach(code) && !isInDump(code) && merged(code).isEmpty &&
      Arrays.binarySearch(unsettled, code) < 0

  /** The answer for the entity `code`, whose text is `json` when the source has it; `None` when
    * nothing is known of it.
    */
  def answer(code: Int, json: Option[String]): Option[EntityAnswer] =
    json
      .map(EntityAnswer.Found(_))
      .orElse(mergedInto(code).map(to => EntityAnswer.Redirect(EntityCode.id(to))))
      .orElse(Option.when(isMissing(code))(EntityAnswer.Missing))

  /** The names of the entity `code` by those that the source has, `own`, which has none of a merged
    * one; `None` when nothing is known of it.
    */
  def summary(code: Int, own: Int => Option[Summary]): Option[Summary] =
    def itself(code: Int): Option[Summary] =
      own(code).orElse(Option.when(isMissing(code))(Summary.Missing))
    itself(code).orElse:
      for
        to <- mergedInto(code)
        // One that was merged itself does not count as there
        summary <- itself(to).orElse(mergedInto(to).map(_ => Summary.Missing))
      yield summary.copy(mergedInto = Some(EntityCode.id(to)))

private[wikidata] object AbsentEntities:

  /** What `answer` tells of each of `asked`, without those of which it tells nothing. */
  def told[A, B](asked: Vector[A])(answer: A => Option[B]): Map[A, B] =
    asked.distinct.flatMap(one => answer(one).map(one -> _)).toMap
