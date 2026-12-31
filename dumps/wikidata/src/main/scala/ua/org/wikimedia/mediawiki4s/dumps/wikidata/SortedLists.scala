package ua.org.wikimedia.mediawiki4s.dumps.wikidata

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.dumps.BulkInput.require
import ua.org.wikimedia.mediawiki4s.dumps.{BulkInput, BulkOutput}
import ua.org.wikimedia.mediawiki4s.id.EntityId

/** What entities were merged into, two codes for each, sorted by the first. */
private[wikidata] final class EntityPairs private (from: Array[Int], to: Array[Int]):

  def get(code: Int): Option[Int] =
    Option(Arrays.binarySearch(from, code)).filter(_ >= 0).map(to(_))

  def size: Int = from.length

  /** The highest numbers of those that were merged. */
  def last: LastNumbers =
    LastNumbers(
      from.lastOption.fold(0)(_.max(0)),
      from.headOption.fold(0)(code => (-code).max(0))
    )

  def foreach(use: (Int, Int) => Unit): Unit = from.indices.foreach(at => use(from(at), to(at)))

  def write(out: BulkOutput): Unit =
    out.int(from.length)
    out.ints(from)
    out.ints(to)

private[wikidata] object EntityPairs:

  val Empty: EntityPairs = of(Vector.empty)

  def of(pairs: Vector[(EntityId, EntityId)]): EntityPairs =
    ofPacked(pairs.map((from, to) => packed(EntityCode.of(from), EntityCode.of(to))).toArray)

  /** A pair as one number, by which pairs are sorted. */
  def packed(from: Int, to: Int): Long =
    (from.toLong << Integer.SIZE) | Integer.toUnsignedLong(to)

  /** Of pairs that were [[packed]], each `from` once. */
  def ofPacked(pairs: Array[Long]): EntityPairs =
    val sorted = pairs.sorted
    EntityPairs(sorted.map(pair => (pair >> Integer.SIZE).toInt), sorted.map(_.toInt))

  def read(in: BulkInput): EntityPairs =
    val size = in.int()
    val from = SortedLists.ascending(in.ints(size))
    val to = in.ints(size)
    require((from ++ to).forall(EntityCode.isOne))
    EntityPairs(from, to)

/** Where each entity stands in the file of a store, sorted by their codes. */
private[wikidata] final class EntityPlaces private (codes: Array[Int], places: Array[Long]):

  def get(code: Int): Option[Long] =
    Option(Arrays.binarySearch(codes, code)).filter(_ >= 0).map(places(_))

  def size: Int = codes.length

  def write(out: BulkOutput): Unit =
    out.int(codes.length)
    out.ints(codes)
    out.longs(places)

private[wikidata] object EntityPlaces:

  /** Of codes in any order, each once, with the place of each. */
  def of(codes: Array[Int], places: Array[Long]): EntityPlaces =
    val sorted = codes.sorted
    val placed = new Array[Long](places.length)
    codes.indices.foreach(at => placed(Arrays.binarySearch(sorted, codes(at))) = places(at))
    EntityPlaces(sorted, placed)

  /** No place may be at `end` or after it. */
  def read(in: BulkInput, end: Long): EntityPlaces =
    val size = in.int()
    val codes = SortedLists.ascending(in.ints(size))
    val places = in.longs(size)
    require(codes.forall(EntityCode.isOne) && places.forall(place => place >= 0 && place < end))
    EntityPlaces(codes, places)

/** The codes of entities by keys of 64 bits, sorted. Several may have one key: when it is the hash
  * of a name ([[NameHash]]), what is found must be compared with the name itself.
  */
private[wikidata] final class KeyedCodes private (keys: Array[Long], codes: Array[Int]):

  def get(key: Long): Vector[Int] =
    val first = SortedLists.firstOf(keys, key)
    Iterator
      .from(first)
      .takeWhile(at => at < keys.length && keys(at) == key)
      .map(codes(_))
      .toVector

  def size: Int = keys.length

  def write(out: BulkOutput): Unit =
    out.int(size)
    writeValues(out)

  /** The keys and then the codes, without their number, as [[HashedCodes]] reads them. */
  def writeValues(out: BulkOutput): Unit =
    out.longs(keys)
    out.ints(codes)

private[wikidata] object KeyedCodes:

  /** Of keys in any order, each with the code of what has it. */
  def of(keys: Array[Long], codes: Array[Int]): KeyedCodes =
    val sorted = keys.sorted
    val placed = new Array[Int](codes.length)

    /** The first free place for this key: no code is 0. */
    @tailrec
    def free(at: Int): Int = if placed(at) == 0 then at else free(at + 1)
    keys.indices.foreach: at =>
      placed(free(SortedLists.firstOf(sorted, keys(at)))) = codes(at)
    KeyedCodes(sorted, placed)

  def read(in: BulkInput): KeyedCodes =
    val size = in.int()
    val keys = in.longs(size)
    val codes = in.ints(size)
    require((1 until size).forall(at => keys(at - 1) <= keys(at)))
    require(codes.forall(EntityCode.isOne))
    KeyedCodes(keys, codes)

private[wikidata] object SortedLists:

  /** `values`, each of which must be more than the one before. */
  def ascending(values: Array[Int]): Array[Int] =
    require((1 until values.length).forall(at => values(at - 1) < values(at)))
    values

  /** The first place of a value that is not less than `value`. */
  def firstOf(sorted: Array[Long], value: Long): Int =
    @tailrec
    def go(from: Int, until: Int): Int =
      if from >= until then from
      else
        val middle = (from + until) >>> 1
        if sorted(middle) < value then go(middle + 1, until) else go(from, middle)
    go(0, sorted.length)

/** The hashes by which names are looked up in a store: 64 bits, FNV-1a of the UTF-8. */
private[wikidata] object NameHash:

  private val Start = 0xcbf29ce484222325L
  private val Prime = 0x100000001b3L
  private val ByteMask = 0xff

  def of(name: String): Long =
    name.getBytes(UTF_8).foldLeft(Start)((hash, byte) => (hash ^ (byte & ByteMask)) * Prime)

  /** What is hashed of a label in a language: no code of a language has a line end. */
  def labelled(language: String, label: String): String = s"$language\n$label"
