package ua.org.wikimedia.mediawiki4s.bots.topics.facts

import java.nio.file.Path
import java.time.LocalDate
import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.tables.ReadError

/** Wikidata statements between two items (item, property, value), as they were on one day, each
  * once, with the wiki they are for and the sets that were fetched. Built by [[Statements.builder]]
  * or read from a file, and then never changed.
  *
  * For each property the statements are held twice, sorted by item and by value, each statement one
  * `Long` with the number it is sorted by in the upper half and the other in the lower, and found
  * by binary search. So an item's number must fit in 31 bits, as Wikibase's item ids do
  * ([[Statements.MaxItem]]).
  *
  * @param wiki
  *   the wiki whose pages the statements are about, `{language}.{project}`
  * @param fetched
  *   the sets that were asked for, whether they had statements or not
  * @param origin
  *   where they are from
  */
final class Statements private (
    val wiki: String,
    val date: LocalDate,
    val fetched: Vector[Wanted],
    val origin: StatementOrigin,
    private val properties: Map[Property, Statements.Index]
):

  /** The values of `item`'s statements with `property`, ascending; empty when there are none. */
  def values(property: Property, item: ItemId): IArray[ItemId] =
    properties.get(property).fold(IArray.empty[ItemId])(index => others(index.byItem, item))

  /** The items that have a statement with `property` and `value`, ascending; empty when none. */
  def subjects(property: Property, value: ItemId): IArray[ItemId] =
    properties.get(property).fold(IArray.empty[ItemId])(index => others(index.byValue, value))

  /** The number of statements with `property`. */
  def size(property: Property): Int = properties.get(property).fold(0)(_.byItem.length)

  /** Whether statements with `property` were asked for, so that having none means that there are
    * none.
    */
  def isFetched(property: Property): Boolean = fetched.exists(_.property == property)

  /** Whether the statements of the set `wanted` were asked for: the set itself, or its property for
    * every item.
    */
  def isFetched(wanted: Wanted): Boolean = fetched.exists(_.covers(wanted))

  /** The other halves of the pairs in `sorted` whose upper half is `key`. */
  private def others(sorted: Array[Long], key: ItemId): IArray[ItemId] =
    if !Statements.holds(key) then IArray.empty[ItemId]
    else
      val from = position(sorted, Statements.pair(key.value, 0))
      // All of them are copied, so walking to their end costs less than a second search: most items
      // asked about have none or a few.
      @tailrec def end(at: Int): Int =
        if at < sorted.length && sorted(at) >>> Statements.HalfBits == key.value then end(at + 1)
        else at
      val until = end(from)
      IArray.tabulate(until - from)(at => ItemId(sorted(from + at) & Statements.LowerHalf))

  /** Where `pair` is in `sorted`, or where it would be. */
  private def position(sorted: Array[Long], pair: Long): Int =
    val found = Arrays.binarySearch(sorted, pair)
    if found >= 0 then found else -(found + 1)

  /** Every statement, sorted by property, item and value. */
  private[topics] def rows: Iterator[(Property, ItemId, ItemId)] =
    properties.keys.toVector.sorted.iterator.flatMap { property =>
      properties(property).byItem.iterator.map { pair =>
        (
          property,
          ItemId(pair >>> Statements.HalfBits),
          ItemId(pair & Statements.LowerHalf)
        )
      }
    }

  /** The statements of each property as they are held by item: pairs of numbers, sorted. */
  private[topics] def sorted: Vector[(Property, IArray[Long])] =
    properties.keys.toVector.sorted.map { property =>
      property -> IArray.unsafeFromArray(properties(property).byItem)
    }

object Statements:

  /** The largest number of an item that statements can hold: Wikibase's own limit of an item id. */
  val MaxItem: Long = Int.MaxValue.toLong

  private val HalfBits = Integer.SIZE
  private val LowerHalf = (1L << HalfBits) - 1

  /** One property's statements: (item, value) pairs and (value, item) pairs, each sorted. */
  private final case class Index(byItem: Array[Long], byValue: Array[Long])

  /** Whether statements can hold `item`. */
  private[topics] def holds(item: ItemId): Boolean = item.value > 0 && item.value <= MaxItem

  private def pair(upper: Long, lower: Long): Long = (upper << HalfBits) | lower

  /** A builder of the statements for `wiki` as they were on `date`, of the sets `fetched`, none of
    * which may be of another wiki, from `origin`.
    */
  def builder(
      wiki: String,
      date: LocalDate,
      fetched: Vector[Wanted],
      origin: StatementOrigin = StatementOrigin.Service
  ): Builder =
    val ofWiki = fetched.map(_.scope).forall {
      case Scope.Whole          => true
      case Scope.PagesOf(name)  => name == wiki
      case Scope.TopicsOf(name) => name == wiki
    }
    require(ofWiki, "a set of another wiki")
    Builder(wiki, date, fetched, origin)

  /** The statements that [[Statements.sorted]] gave as `pairs`, whose arrays are not used by
    * anybody else.
    */
  private[topics] def ofSorted(
      wiki: String,
      date: LocalDate,
      fetched: Vector[Wanted],
      origin: StatementOrigin,
      pairs: Vector[(Property, Array[Long])]
  ): Statements =
    val indexes = AtOnce(pairs)((property, byItem) => property -> Index(byItem, turned(byItem)))
    Statements(wiki, date, fetched, origin, indexes.toMap)

  /** Pairs sorted by the one half, sorted by the other. */
  private def turned(byItem: Array[Long]): Array[Long] =
    val byValue = byItem.map(p => pair(p & LowerHalf, p >>> HalfBits))
    Arrays.parallelSort(byValue)
    byValue

  /** Writes `statements` to `file` as gzip TSV ([[StatementsFile]]), which is replaced whole or not
    * at all: it is written beside it first, in a folder that is made when it is not there.
    */
  def write(statements: Statements, file: Path): Unit = StatementsFile.write(statements, file)

  /** The statements of `file`, or why it does not hold them; a file that cannot be read fails with
    * its `IOException`.
    */
  def read(file: Path): Either[ReadError, Statements] = StatementsFile.read(file)

  /** Gathers statements in any order, repeated ones too. */
  final class Builder private[Statements] (
      wiki: String,
      date: LocalDate,
      fetched: Vector[Wanted],
      origin: StatementOrigin
  ):

    // Each property's (item, value) pairs, as they were added.
    private val added = mutable.Map.empty[Property, mutable.ArrayBuilder.ofLong]

    /** Adds the statement; an item's number must be within [[MaxItem]]. */
    def add(property: Property, item: ItemId, value: ItemId): Unit =
      require(holds(item) && holds(value), "an item's number is out of range")
      added.getOrElseUpdate(property, mutable.ArrayBuilder.ofLong()) +=
        pair(item.value, value.value)

    /** The statements added so far. */
    def result(): Statements =
      val indexes = added.map { (property, pairs) =>
        val byItem = distinct(pairs.result())
        // A builder that was exactly full gave its own array away and cannot be added to until it
        // is cleared; refilled, it keeps what was added, each once.
        pairs.clear()
        pairs.addAll(byItem)
        property -> Index(byItem, turned(byItem))
      }
      Statements(wiki, date, fetched, origin, indexes.toMap)

    /** `pairs` sorted, each once, in an array of its own; `pairs` is sorted in place. */
    private def distinct(pairs: Array[Long]): Array[Long] =
      Arrays.parallelSort(pairs)
      val kept = pairs.indices.foldLeft(0) { (count, at) =>
        if count > 0 && pairs(count - 1) == pairs(at) then count
        else
          pairs(count) = pairs(at)
          count + 1
      }
      Arrays.copyOf(pairs, kept)
