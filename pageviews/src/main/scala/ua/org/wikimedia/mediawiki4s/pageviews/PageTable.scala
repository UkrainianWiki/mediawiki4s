package ua.org.wikimedia.mediawiki4s.pageviews

import java.lang.Math.min
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays
import java.util.concurrent.atomic.AtomicReference

import scala.annotation.tailrec
import scala.collection.immutable.ArraySeq
import scala.collection.mutable.ArrayBuilder

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Pages with their views and titles, one row per page id, sorted by page id.
  *
  * The rows are held in a few arrays (the ids, the desktop and the mobile views, the titles' UTF-8
  * bytes end to end and where each ends) rather than as an object per page: a year of a large wiki
  * is millions of pages, which as objects a garbage collector would walk again at every full
  * collection, while an array of numbers or bytes it does not look into. A title is kept as the
  * dump spells it, with underscores, and decoded when it is asked for, as a page's title (an
  * underscore read as a space). The arrays are never changed once the table is made.
  */
final class PageTable private (
    private val ids: Array[Long],
    private val desktop: Array[Long],
    private val mobile: Array[Long],
    private val titleBytes: Array[Byte],
    private val titleEnds: Array[Int]
):
  def size: Int = ids.length
  def isEmpty: Boolean = ids.isEmpty

  /** Every page's views summed. */
  def total: Long = (0 until size).foldLeft(0L)((sum, row) => sum + totalOf(row))

  /** The views of `pageId`; `None` for a page the table does not have. */
  def viewsOf(pageId: PageId): Option[Views] =
    rowOf(pageId).map(row => Views(desktop(row), mobile(row)))

  /** The page `pageId` with its title; `None` for a page the table does not have. */
  def find(pageId: PageId): Option[PageViews] = rowOf(pageId).map(page)

  /** The page ids, the most viewed first, then by page id. */
  def mostViewed: ArraySeq[PageId] =
    val order = PageTable.sortedRows(size)((one, other) => totalOf(one) > totalOf(other))
    PageId.all(order.map(ids))

  /** The `count` most viewed pages (all when there are fewer), the most viewed first, then by page
    * id; only their titles are decoded.
    */
  def top(count: Int): Vector[PageViews] = mostViewed.iterator.take(count).flatMap(find).toVector

  /** The pages, the most viewed first, then by page id. */
  def toVector: Vector[PageViews] = top(size)

  /** Gives `use` every page, by page id. */
  def foreach(use: PageViews => Unit): Unit = (0 until size).foreach(row => use(page(row)))

  /** This table and `newer` as one: the views of a page in both summed, its title the newer one.
    * The rows and title bytes of the result are counted first, so its arrays are made once, at
    * their size.
    */
  def merge(newer: PageTable): PageTable =
    val (older, added) = (rows, newer.rows)
    PageTable.Rows
      .merged(older, added, PageTable.Rows.sized(PageTable.Rows.extent(older, added)))
      .table

  private def rows: PageTable.Rows =
    PageTable.Rows(ids, desktop, mobile, titleBytes, titleEnds, size)

  override def equals(other: Any): Boolean = other match
    case that: PageTable =>
      Arrays.equals(ids, that.ids) && Arrays.equals(desktop, that.desktop) &&
      Arrays.equals(mobile, that.mobile) && Arrays.equals(titleEnds, that.titleEnds) &&
      Arrays.equals(titleBytes, that.titleBytes)
    case _ => false

  override def hashCode: Int =
    (Arrays.hashCode(ids), Arrays.hashCode(desktop), Arrays.hashCode(mobile)).hashCode

  override def toString: String = s"PageTable(${size.toString} pages)"

  private def totalOf(row: Int): Long = desktop(row) + mobile(row)

  private def rowOf(pageId: PageId): Option[Int] =
    Some(Arrays.binarySearch(ids, pageId.value)).filter(_ >= 0)

  private def titleStart(row: Int): Int = if row == 0 then 0 else titleEnds(row - 1)

  private def page(row: Int): PageViews =
    PageViews(PageId(ids(row)), titleOf(row), Views(desktop(row), mobile(row)))

  /** The row's title, its underscores made spaces in a copy of its bytes, so that decoding them
    * makes the one string the title costs.
    */
  private def titleOf(row: Int): PageTitle =
    val bytes = Arrays.copyOfRange(titleBytes, titleStart(row), titleEnds(row))
    bytes.indices.foreach(at =>
      if bytes(at) == PageTable.Underscore then bytes(at) = PageTable.Space
    )
    PageTitle(String(bytes, UTF_8))

object PageTable:

  /** An underscore and a space in UTF-8, each one byte that no longer character contains. */
  private val Underscore: Byte = '_'.toByte
  private val Space: Byte = ' '.toByte

  val Empty: PageTable = Builder().result()

  /** Sums tables into two sets of arrays used in turn: each table is merged from one set into the
    * other, so a long run of sums (a year of dump files) writes into the same memory again, rather
    * than asking for arrays the size of the whole sum at every file. A set that is too small for a
    * sum is replaced by one half as large again as the sum. Safe to use from several threads.
    */
  final class Sum private (current: AtomicReference[Rows], spare: AtomicReference[Rows]):

    def add(table: PageTable): Unit = synchronized {
      val older = current.get
      val added = table.rows
      val extent = Rows.extent(older, added)
      val room = spare.get
      val into =
        if room.ids.length >= extent.rows && room.titleBytes.length >= extent.bytes then room
        else Rows.sized(Extent(withRoom(extent.rows), withRoom(extent.bytes)))
      current.set(Rows.merged(older, added, into))
      spare.set(older)
    }

    /** The sum so far, as a table of its own: later sums do not change it. */
    def result(): PageTable = synchronized(current.get.copied.table)

  object Sum:
    def apply(): Sum = apply(0, 0)

    /** A sum whose arrays start with room for `rows` rows and `bytes` bytes of titles. */
    def apply(rows: Int, bytes: Int): Sum =
      val start = Rows.sized(Extent(rows, bytes))
      new Sum(
        AtomicReference(start.copy(size = 0)),
        AtomicReference(Rows.sized(Extent(rows, bytes)))
      )

  private val RoomNumerator = 3
  private val RoomDenominator = 2
  private val LargestArray = Int.MaxValue - 8

  private def withRoom(needed: Int): Int =
    min(needed.toLong * RoomNumerator / RoomDenominator, LargestArray.toLong).toInt

  /** How many rows and title bytes a merge writes. */
  private final case class Extent(rows: Int, bytes: Int)

  /** Rows `0 until size` of a set of arrays, which may have room for more. */
  private final case class Rows(
      ids: Array[Long],
      desktop: Array[Long],
      mobile: Array[Long],
      titleBytes: Array[Byte],
      titleEnds: Array[Int],
      size: Int
  ):
    def titleStart(row: Int): Int = if row == 0 then 0 else titleEnds(row - 1)
    def titleLength(row: Int): Int = titleEnds(row) - titleStart(row)
    def bytes: Int = if size == 0 then 0 else titleEnds(size - 1)

    /** The rows in arrays of exactly their size. */
    def copied: Rows = Rows(
      Arrays.copyOf(ids, size),
      Arrays.copyOf(desktop, size),
      Arrays.copyOf(mobile, size),
      Arrays.copyOf(titleBytes, bytes),
      Arrays.copyOf(titleEnds, size),
      size
    )

    /** The rows as a table; its arrays must be of exactly the rows' size. */
    def table: PageTable = new PageTable(ids, desktop, mobile, titleBytes, titleEnds)

  private object Rows:
    def sized(extent: Extent): Rows = Rows(
      new Array[Long](extent.rows),
      new Array[Long](extent.rows),
      new Array[Long](extent.rows),
      new Array[Byte](extent.bytes),
      new Array[Int](extent.rows),
      extent.rows
    )

    /** The rows and title bytes that merging `newer` into `older` writes. */
    def extent(older: Rows, newer: Rows): Extent =
      @tailrec def count(mine: Int, theirs: Int, rows: Int, bytes: Long): Extent =
        val mineLeft = mine < older.size
        val theirsLeft = theirs < newer.size
        if mineLeft && theirsLeft && older.ids(mine) == newer.ids(theirs) then
          count(mine + 1, theirs + 1, rows + 1, bytes + newer.titleLength(theirs))
        else if mineLeft && (!theirsLeft || older.ids(mine) < newer.ids(theirs)) then
          count(mine + 1, theirs, rows + 1, bytes + older.titleLength(mine))
        else if theirsLeft then count(mine, theirs + 1, rows + 1, bytes + newer.titleLength(theirs))
        else Extent(rows, Math.toIntExact(bytes))
      count(0, 0, 0, 0)

    /** `older` and `newer` merged into the arrays of `into`, which have room for them. */
    def merged(older: Rows, newer: Rows, into: Rows): Rows =
      @tailrec def next(mine: Int, theirs: Int, at: Int, byteAt: Int): Int =
        val mineLeft = mine < older.size
        val theirsLeft = theirs < newer.size
        if mineLeft && theirsLeft && older.ids(mine) == newer.ids(theirs) then
          val end = put(newer, theirs, older.desktop(mine), older.mobile(mine), into, at, byteAt)
          next(mine + 1, theirs + 1, at + 1, end)
        else if mineLeft && (!theirsLeft || older.ids(mine) < newer.ids(theirs)) then
          next(mine + 1, theirs, at + 1, put(older, mine, 0, 0, into, at, byteAt))
        else if theirsLeft then
          next(mine, theirs + 1, at + 1, put(newer, theirs, 0, 0, into, at, byteAt))
        else at
      into.copy(size = next(0, 0, 0, 0))

    /** Writes row `row` of `from`, its views raised, as row `at` of `into`; gives its title's end.
      */
    private def put(
        from: Rows,
        row: Int,
        onDesktop: Long,
        onMobile: Long,
        into: Rows,
        at: Int,
        byteAt: Int
    ): Int =
      val length = from.titleLength(row)
      into.ids(at) = from.ids(row)
      into.desktop(at) = from.desktop(row) + onDesktop
      into.mobile(at) = from.mobile(row) + onMobile
      System.arraycopy(from.titleBytes, from.titleStart(row), into.titleBytes, byteAt, length)
      into.titleEnds(at) = byteAt + length
      byteAt + length

  /** The pages as a table; a page id given twice is one row, its views summed and its title the
    * later one, kept in the dump's form (its spaces as underscores).
    */
  def apply(pages: Seq[PageViews]): PageTable =
    val builder = Builder()
    pages.foreach(page => builder.add(page.pageId, page.title.value.replace(' ', '_'), page.views))
    builder.result()

  /** Rows added in any order, made into a table sorted by page id. Told how many rows and title
    * bytes to expect (a file of counts says how many rows it has), it makes its arrays once at that
    * size instead of growing them; more than it was told still fit.
    */
  final class Builder(rows: Int, bytes: Int):
    def this() = this(0, 0)

    private val ids = ArrayBuilder.ofLong()
    private val desktop = ArrayBuilder.ofLong()
    private val mobile = ArrayBuilder.ofLong()
    private val titleBytes = ArrayBuilder.ofByte()
    private val titleEnds = ArrayBuilder.ofInt()
    Vector(ids, desktop, mobile, titleEnds).foreach(_.sizeHint(rows))
    titleBytes.sizeHint(bytes)

    def add(pageId: PageId, title: String, views: Views): Unit =
      add(pageId, title.getBytes(UTF_8), views.desktop, views.mobile)

    def add(pageId: PageId, title: Array[Byte], onDesktop: Long, onMobile: Long): Unit =
      ids.addOne(pageId.value)
      desktop.addOne(onDesktop)
      mobile.addOne(onMobile)
      titleBytes.addAll(title)
      titleEnds.addOne(titleBytes.length)

    /** Row `row` of `table`, its views raised by `onDesktop` and `onMobile`. */
    private[PageTable] def addRow(
        table: PageTable,
        row: Int,
        onDesktop: Long,
        onMobile: Long
    ): Unit =
      val start = table.titleStart(row)
      ids.addOne(table.ids(row))
      desktop.addOne(table.desktop(row) + onDesktop)
      mobile.addOne(table.mobile(row) + onMobile)
      titleBytes.addAll(table.titleBytes, start, table.titleEnds(row) - start)
      titleEnds.addOne(titleBytes.length)

    /** The rows in the order they were added, which must be by page id, each id once. */
    private[PageTable] def asAdded(): PageTable =
      new PageTable(
        ids.result(),
        desktop.result(),
        mobile.result(),
        titleBytes.result(),
        titleEnds.result()
      )

    def result(): PageTable =
      val added = asAdded()
      if increasing(added.ids) then added
      else
        val order = sortedRows(added.size)((one, other) => added.ids(one) < added.ids(other))
        val into = Builder()
        order.indices.foreach { at =>
          val row = order(at)
          val last = at + 1 == order.length || added.ids(order(at + 1)) != added.ids(row)
          // A page given more than once: the last of its rows keeps its title and takes the others'
          // views.
          if last then
            into.addRow(
              added,
              row,
              earlier(added.desktop, added.ids, order, at),
              earlier(added.mobile, added.ids, order, at)
            )
        }
        into.asAdded()

  private def increasing(ids: Array[Long]): Boolean =
    (1 until ids.length).forall(at => ids(at - 1) < ids(at))

  /** The sum of `column` over the rows before `at` in `order` that have its page id. */
  private def earlier(column: Array[Long], ids: Array[Long], order: Array[Int], at: Int): Long =
    @tailrec def back(before: Int, sum: Long): Long =
      if before < 0 || ids(order(before)) != ids(order(at)) then sum
      else back(before - 1, sum + column(order(before)))
    back(at - 1, 0)

  /** The rows `0 until size` in the order `before` gives, rows it does not order kept as they were:
    * a merge sort of the row numbers, which boxes nothing.
    */
  private[pageviews] def sortedRows(size: Int)(before: (Int, Int) => Boolean): Array[Int] =
    @tailrec def pass(from: Array[Int], to: Array[Int], width: Int): Array[Int] =
      if width >= size then from
      else
        mergeRuns(from, to, before, size, width, 0)
        pass(to, from, width * Doubling)
    pass(Array.tabulate(size)(identity), new Array[Int](size), 1)

  private val Doubling = 2

  @tailrec private def mergeRuns(
      from: Array[Int],
      to: Array[Int],
      before: (Int, Int) => Boolean,
      size: Int,
      width: Int,
      start: Int
  ): Unit =
    if start < size then
      val middle = min(start + width, size)
      val end = min(middle + width, size)
      mergeRun(from, to, before, start, middle, end, start)
      mergeRuns(from, to, before, size, width, end)

  /** Merges `from(left until middle)` and `from(right until end)` into `to`, from `at`. */
  @tailrec private def mergeRun(
      from: Array[Int],
      to: Array[Int],
      before: (Int, Int) => Boolean,
      left: Int,
      middle: Int,
      end: Int,
      at: Int
  ): Unit =
    val right = at - left + middle
    if at < end then
      if left < middle && (right >= end || !before(from(right), from(left))) then
        to(at) = from(left)
        mergeRun(from, to, before, left + 1, middle, end, at + 1)
      else
        to(at) = from(right)
        mergeRun(from, to, before, left, middle, end, at + 1)
