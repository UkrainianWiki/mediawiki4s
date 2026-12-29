package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.Instant

import scala.collection.concurrent.TrieMap

/** Answers of `ask` that are used again for [[LiveWiki.KeptFor]], by the time that `clock` tells;
  * `ask` leaves out what it does not know, and may tell more than it was asked. What is held weighs
  * no more than `most`, the oldest going first; by itself each value weighs 1. Only what was asked
  * for together may weigh more, and stays until something newer needs the room. Two threads that
  * need the same at once may both ask.
  */
final private[api] class Kept[K, V](
    clock: () => Instant,
    most: Long = Kept.Most,
    weight: V => Long = (_: V) => 1L
)(
    ask: Vector[K] => Map[K, V]
):

  private val known = TrieMap.empty[K, Kept.Told[V]]

  /** What is known of each of `keys`, asked in one go for those that are not kept. None of
    * `together`, for which `keys` are a part of the question, goes to make room for them.
    */
  def apply(keys: Vector[K], together: Set[K] = Set.empty): Map[K, V] =
    val now = clock()
    val here = keys.flatMap(key => fresh(key, now).map(key -> _)).toMap
    val left = keys.filterNot(here.contains).distinct
    val found =
      if left.isEmpty then Map.empty
      else
        val answers = ask(left)
        val beside = answers.keySet.diff(left.toSet).toVector
        put((left ++ beside).map(key => key -> answers.get(key)), now, together)
        answers
    here.collect { case (key, Some(value)) => key -> value } ++
      left.flatMap(key => found.get(key).map(key -> _))

  /** What is known of `keys` without asking. */
  def here(keys: Vector[K]): Map[K, V] =
    val now = clock()
    keys.flatMap(key => fresh(key, now).flatten.map(key -> _)).toMap

  /** Those of `keys` that would be asked for. */
  def lacks(keys: Vector[K]): Vector[K] =
    val now = clock()
    keys.distinct.filter(key => fresh(key, now).isEmpty)

  def keep(answers: Map[K, V]): Unit =
    put(answers.view.mapValues(Some(_)).toVector, clock(), Set.empty)

  private def fresh(key: K, now: Instant): Option[Option[V]] =
    known.get(key).filter(one => isFresh(one.at, now)).map(_.value)

  private def isFresh(at: Instant, now: Instant): Boolean = now.isBefore(at.plus(LiveWiki.KeptFor))

  /** What is too old goes, so that no more is held than was asked for lately. */
  private def put(answers: Vector[(K, Option[V])], now: Instant, together: Set[K]): Unit =
    known.filterInPlace((_, value) => isFresh(value.at, now)): Unit
    known ++= answers.map((key, value) => key -> Kept.Told(now, value, value.fold(1L)(weight)))
    val tooMuch = known.valuesIterator.map(_.weight).sum - most
    if tooMuch > 0 then
      val stay = together ++ answers.map((key, _) => key)
      val needed = tooMuch.min(answers.map((_, value) => value.fold(1L)(weight)).sum)
      val byAge = known.toVector.filterNot((key, _) => stay(key)).sortBy((_, told) => told.at)
      val before = byAge.scanLeft(0L)((sum, one) => sum + one.last.weight)
      byAge
        .zip(before)
        .takeWhile((_, gone) => gone < needed)
        .foreach { case ((key, _), _) => known.remove(key) }

private object Kept:

  /** Far more than the templates of any page, and still little beside the pages themselves. */
  val Most: Long = 20000

  /** `None` for what is not known. */
  final case class Told[V](at: Instant, value: Option[V], weight: Long)
