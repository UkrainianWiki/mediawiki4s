package ua.org.wikimedia.mediawiki4s.pageviews

import java.lang.Long.hashCode as longHash
import java.util.concurrent.TimeUnit
import java.util.{Arrays, HashMap as JavaHashMap, SplittableRandom}

import scala.annotation.tailrec
import scala.collection.mutable

import com.carrotsearch.hppc.LongIntHashMap as HppcLongIntMap
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap
import org.eclipse.collections.impl.map.mutable.primitive.LongIntHashMap as EclipseLongIntMap
import org.openjdk.jmh.annotations.*
import ua.org.wikimedia.mediawiki4s.id.PageId

/** The counting collector's map: views summed by page id and title, as counting a month of a dump
  * does, in several maps. `pairs` keys one map by the id and title together (the collector today);
  * `index` keys a map by the id alone to a row of primitive arrays, the rare second title of an id
  * in a small map of its own, and is tried over the maps of several libraries.
  */
@State(Scope.Benchmark)
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@OperationsPerInvocation(MapBenchmark.Rows)
@Warmup(iterations = Runs.Warmups, time = Runs.Seconds)
@Measurement(iterations = Runs.Measurements, time = Runs.Seconds)
@Fork(1)
class MapBenchmark:
  @Param(
    Array(
      "scala-pairs",
      "java-pairs",
      "scala-longmap",
      "java-boxed",
      "eclipse",
      "fastutil",
      "hppc",
      "handwritten"
    )
  )
  // JMH sets a parameter by assigning it.
  var map: String = "" // scalafix:ok DisableSyntax.var

  private val rows = KeyedRows(MapBenchmark.Rows)

  @Benchmark
  def sum(): Int =
    val sums = Sums(map)
    rows.ids.indices.foreach { row =>
      sums.add(PageId(rows.ids(row)), rows.titles(row), rows.desktop(row), rows.mobile(row))
    }
    sums.pages

object MapBenchmark:
  final val Rows: 1000000 = 1000000

/** Rows of a month's counting: each picks one of 1.25 times as many pages as there are rows, so a
  * page is read about 1.44 times, as uk.wikipedia's November 2025 was (4,760,391 rows of 3,316,374
  * pages); one row in a hundred gives its page another title, and every row's title is a string of
  * its own, as a parsed line's is.
  */
final class KeyedRows(count: Int):
  private val random = SplittableRandom(KeyedRows.Seed)
  private val pages = count / KeyedRows.RowsOfFour * KeyedRows.PagesOfFour
  private val picked = Array.fill(count)(random.nextInt(pages))
  private val renamed = Array.fill(count)(random.nextInt(KeyedRows.InHundred) == 0)

  val ids: Array[Long] = picked.map(page => page.toLong + 1)
  val titles: Array[String] = picked.indices.map { row =>
    val title = s"Сторінка_${picked(row).toString}"
    String(if renamed(row) then s"${title}_(інша)" else title)
  }.toArray
  val desktop: Array[Long] = Array.fill(count)(random.nextInt(KeyedRows.MostViews).toLong)
  val mobile: Array[Long] = Array.fill(count)(random.nextInt(KeyedRows.MostViews).toLong)

object KeyedRows:
  private val Seed = 2026L
  private val RowsOfFour = 4
  private val PagesOfFour = 5
  private val InHundred = 100
  private val MostViews = 1000

/** Views summed by page id and title. */
trait Sums:
  def add(id: PageId, title: String, onDesktop: Long, onMobile: Long): Unit
  def pages: Int

object Sums:
  def apply(name: String): Sums = name match
    case "scala-pairs" => ScalaPairs()
    case "java-pairs"  => JavaPairs()
    case other         => Indexed(IdIndex(other))

  private final case class Key(id: PageId, title: String)

  /** The collector today: one map keyed by the id and title, of immutable views. */
  private final class ScalaPairs extends Sums:
    private val sums = mutable.HashMap.empty[Key, Views]
    def add(id: PageId, title: String, onDesktop: Long, onMobile: Long): Unit =
      val key = Key(id, title)
      sums.update(key, sums.getOrElse(key, Views.Zero) + Views(onDesktop, onMobile))
    def pages: Int = sums.size

  private final class JavaPairs extends Sums:
    private val sums = JavaHashMap[Key, Views]()
    def add(id: PageId, title: String, onDesktop: Long, onMobile: Long): Unit =
      sums.merge(Key(id, title), Views(onDesktop, onMobile), _ + _): Unit
    def pages: Int = sums.size

  /** A map from the id to a row of the arrays, the first title of each id in the row; a second
    * title of an id is a row of its own, found through a map by the id and title.
    */
  private final class Indexed(index: IdIndex) extends Sums:
    private val titles = mutable.ArrayBuffer.empty[String]
    private val desktop = LongColumn()
    private val mobile = LongColumn()
    private val others = mutable.HashMap.empty[Key, Int]

    def add(id: PageId, title: String, onDesktop: Long, onMobile: Long): Unit =
      val found = index.rowOf(id)
      val row =
        if found < 0 then
          index.put(id, titles.size)
          newRow(title)
        else if titles(found) == title then found
        else others.getOrElseUpdate(Key(id, title), newRow(title))
      desktop.add(row, onDesktop)
      mobile.add(row, onMobile)

    def pages: Int = titles.size

    private def newRow(title: String): Int =
      titles += title
      titles.size - 1

/** Page ids to rows; `rowOf` gives -1 for an id not put. */
trait IdIndex:
  def rowOf(id: PageId): Int
  def put(id: PageId, row: Int): Unit

object IdIndex:
  private val Absent = -1

  def apply(name: String): IdIndex = name match
    case "scala-longmap" =>
      new IdIndex:
        private val rows = mutable.LongMap.empty[Int]
        def rowOf(id: PageId): Int = rows.getOrElse(id.value, Absent)
        def put(id: PageId, row: Int): Unit = rows.update(id.value, row)
    case "java-boxed" =>
      new IdIndex:
        private val rows = JavaHashMap[Long, Int]()
        def rowOf(id: PageId): Int = rows.getOrDefault(id.value, Absent)
        def put(id: PageId, row: Int): Unit = rows.put(id.value, row): Unit
    case "eclipse" =>
      new IdIndex:
        private val rows = EclipseLongIntMap()
        def rowOf(id: PageId): Int = rows.getIfAbsent(id.value, Absent)
        def put(id: PageId, row: Int): Unit = rows.put(id.value, row)
    case "fastutil" =>
      new IdIndex:
        private val rows = Long2IntOpenHashMap()
        rows.defaultReturnValue(Absent)
        def rowOf(id: PageId): Int = rows.get(id.value)
        def put(id: PageId, row: Int): Unit = rows.put(id.value, row): Unit
    case "hppc" =>
      new IdIndex:
        private val rows = HppcLongIntMap()
        def rowOf(id: PageId): Int = rows.getOrDefault(id.value, Absent)
        def put(id: PageId, row: Int): Unit = rows.put(id.value, row): Unit
    case "handwritten" => OpenIndex()
    case other         => throw IllegalArgumentException(s"no map $other")

/** Open addressing over two arrays, by linear probing; a row of -1 is a free slot. It doubles at
  * half full, so a probe is short.
  */
final class OpenIndex extends IdIndex:
  private val table = Array(OpenIndex.Table(OpenIndex.Start))

  def rowOf(id: PageId): Int =
    val current = table(0)
    current.rows(current.slotOf(id.value))

  def put(id: PageId, row: Int): Unit =
    val current = table(0)
    val slot = current.slotOf(id.value)
    if current.rows(slot) < 0 then current.size(0) += 1
    current.keys(slot) = id.value
    current.rows(slot) = row
    if current.size(0) * OpenIndex.Fill > current.keys.length then table(0) = current.doubled

object OpenIndex:
  private val Start = 1 << 10
  private val Fill = 2
  private val Spread = 0x9e3779b97f4a7c15L

  final class Table(capacity: Int):
    val keys: Array[Long] = new Array[Long](capacity)
    val rows: Array[Int] = Array.fill(capacity)(-1)
    val size: Array[Int] = Array(0)
    private val mask = capacity - 1

    /** The slot that holds `id`, or the free slot where it would go. */
    def slotOf(id: Long): Int =
      @tailrec
      def probe(slot: Int): Int =
        if rows(slot) < 0 || keys(slot) == id then slot else probe((slot + 1) & mask)
      probe(longHash(id * Spread) & mask)

    def doubled: Table =
      val bigger = Table(keys.length * Fill)
      keys.indices.filter(slot => rows(slot) >= 0).foreach { slot =>
        val at = bigger.slotOf(keys(slot))
        bigger.keys(at) = keys(slot)
        bigger.rows(at) = rows(slot)
      }
      bigger.size(0) = size(0)
      bigger

/** A column of longs that grows as rows are added to it. */
final class LongColumn:
  private val store = Array(new Array[Long](LongColumn.Start))

  def add(row: Int, value: Long): Unit =
    if row >= store(0).length then
      store(0) = Arrays.copyOf(store(0), store(0).length * LongColumn.Growth)
    store(0)(row) += value

object LongColumn:
  private val Start = 1 << 10
  private val Growth = 2
