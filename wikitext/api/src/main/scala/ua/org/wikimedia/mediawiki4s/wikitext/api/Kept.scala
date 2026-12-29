package ua.org.wikimedia.mediawiki4s.wikitext.api

import java.time.{Duration, Instant}

import scala.collection.concurrent.TrieMap

/** Answers of `ask` that are used again for as long as their shelf says, by the time that `clock`
  * tells; `ask` leaves out what it does not know, and may tell more than it was asked. Each shelf
  * holds no more than it may, the oldest going first. Only what was asked for together may weigh
  * more, and stays until something newer needs the room. Two threads that need the same at once may
  * both ask.
  */
final private[api] class Kept[K, V] private (
    clock: () => Instant,
    shelfOf: K => Kept.Shelf[V],
    weight: V => Long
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
    known.get(key).filter(told => now.isBefore(told.until)).map(_.value)

  /** What is too old goes, so that no more is held than was asked for lately. */
  private def put(answers: Vector[(K, Option[V])], now: Instant, together: Set[K]): Unit =
    known.filterInPlace((_, told) => now.isBefore(told.until)): Unit
    val told = answers.map: (key, value) =>
      val shelf = shelfOf(key)
      val until = now.plus(value.fold(LiveWiki.KeptFor)(shelf.keptFor))
      key -> Kept.Told(now, until, value, value.fold(1L)(weight), shelf)
    known ++= told
    val stay = together ++ answers.map((key, _) => key)
    told
      .map(_.last)
      .groupMapReduce(_.shelf)(_.weight)(_ + _)
      .foreach((shelf, added) => makeRoom(shelf, added, stay))

  /** What is on `shelf` too much for the `added` goes, but for those that `stay`. */
  private def makeRoom(shelf: Kept.Shelf[V], added: Long, stay: Set[K]): Unit =
    val held = known.toVector.filter((_, told) => told.shelf == shelf)
    val needed = (held.map(_.last.weight).sum - shelf.most).min(added)
    val byAge = held.filterNot((key, _) => stay(key)).sortBy((_, told) => told.at)
    val before = byAge.scanLeft(0L)((sum, one) => sum + one.last.weight)
    byAge
      .zip(before)
      .takeWhile((_, gone) => gone < needed)
      .foreach { case ((key, _), _) => known.remove(key) }

private[api] object Kept:

  /** Far more than the templates of any page, and still little beside the pages themselves. */
  val Most: Long = 20000

  /** All on one shelf, for [[LiveWiki.KeptFor]]. */
  def apply[K, V](clock: () => Instant, most: Long = Most, weight: V => Long = (_: V) => 1L)(
      ask: Vector[K] => Map[K, V]
  ): Kept[K, V] =
    val shelf = Shelf[V](most, _ => LiveWiki.KeptFor)
    new Kept(clock, (_: K) => shelf, weight)(ask)

  def onShelves[K, V](
      clock: () => Instant,
      shelfOf: K => Shelf[V],
      weight: V => Long = (_: V) => 1L
  )(ask: Vector[K] => Map[K, V]): Kept[K, V] = new Kept(clock, shelfOf, weight)(ask)

  /** A room of its own, of which no other shelf takes any.
    *
    * @param most
    *   how much all on it may weigh
    * @param keptFor
    *   how long a value is used again; that nothing is known is so for [[LiveWiki.KeptFor]]
    */
  final class Shelf[V](val most: Long, val keptFor: V => Duration)

  /** `None` for what is not known. */
  private final case class Told[V](
      at: Instant,
      until: Instant,
      value: Option[V],
      weight: Long,
      shelf: Shelf[V]
  )
