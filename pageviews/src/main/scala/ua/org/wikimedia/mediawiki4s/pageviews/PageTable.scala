package ua.org.wikimedia.mediawiki4s.pageviews

import java.lang.Math.min
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

import scala.annotation.tailrec
import scala.collection.immutable.ArraySeq
import scala.collection.mutable.ArrayBuilder

/** Pages with their views and titles, one row per page id, sorted by page id.
  *
  * The rows are held in a few arrays (the ids, the desktop and the mobile views, the titles' UTF-8
  * bytes end to end and where each ends) rather than as an object per page: a year of a large wiki
  * is millions of pages, which as objects a garbage collector would walk again at every full
  * collection, while an array of numbers or bytes it does not look into. A title is decoded when it
  * is asked for. The arrays are never changed once the table is made.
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
  def viewsOf(pageId: Long): Option[Views] =
    rowOf(pageId).map(row => Views(desktop(row), mobile(row)))

  /** The page `pageId` with its title; `None` for a page the table does not have. */
  def find(pageId: Long): Option[PageViews] = rowOf(pageId).map(page)

  /** The page ids, the most viewed first, then by page id. */
  def mostViewed: ArraySeq[Long] =
    val order = PageTable.sortedRows(size)((one, other) => totalOf(one) > totalOf(other))
    ArraySeq.unsafeWrapArray(order.map(ids))

  /** The `count` most viewed pages (all when there are fewer), the most viewed first, then by page
    * id; only their titles are decoded.
    */
  def top(count: Int): Vector[PageViews] = mostViewed.iterator.take(count).flatMap(find).toVector

  /** The pages, the most viewed first, then by page id. */
  def toVector: Vector[PageViews] = top(size)

  /** Gives `use` every page, by page id. */
  def foreach(use: PageViews => Unit): Unit = (0 until size).foreach(row => use(page(row)))

  /** This table and `newer` as one: the views of a page in both summed, its title the newer one. */
  def merge(newer: PageTable): PageTable =
    val into = PageTable.Builder()
    @tailrec def next(mine: Int, theirs: Int): Unit =
      val mineLeft = mine < size
      val theirsLeft = theirs < newer.size
      if mineLeft && theirsLeft && ids(mine) == newer.ids(theirs) then
        into.addRow(newer, theirs, desktop(mine), mobile(mine))
        next(mine + 1, theirs + 1)
      else if mineLeft && (!theirsLeft || ids(mine) < newer.ids(theirs)) then
        into.addRow(this, mine, 0, 0)
        next(mine + 1, theirs)
      else if theirsLeft then
        into.addRow(newer, theirs, 0, 0)
        next(mine, theirs + 1)
    next(0, 0)
    into.asAdded()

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

  private def rowOf(pageId: Long): Option[Int] =
    Some(Arrays.binarySearch(ids, pageId)).filter(_ >= 0)

  private def titleStart(row: Int): Int = if row == 0 then 0 else titleEnds(row - 1)

  private def page(row: Int): PageViews =
    val start = titleStart(row)
    PageViews(
      ids(row),
      String(titleBytes, start, titleEnds(row) - start, UTF_8),
      Views(desktop(row), mobile(row))
    )

object PageTable:

  val Empty: PageTable = Builder().result()

  /** The pages as a table; a page id given twice is one row, its views summed and its title the
    * later one.
    */
  def apply(pages: Seq[PageViews]): PageTable =
    val builder = Builder()
    pages.foreach(page => builder.add(page.pageId, page.title, page.views))
    builder.result()

  /** Rows added in any order, made into a table sorted by page id. */
  final class Builder:
    private val ids = ArrayBuilder.ofLong()
    private val desktop = ArrayBuilder.ofLong()
    private val mobile = ArrayBuilder.ofLong()
    private val titleBytes = ArrayBuilder.ofByte()
    private val titleEnds = ArrayBuilder.ofInt()

    def add(pageId: Long, title: String, views: Views): Unit =
      add(pageId, title.getBytes(UTF_8), views.desktop, views.mobile)

    def add(pageId: Long, title: Array[Byte], onDesktop: Long, onMobile: Long): Unit =
      ids.addOne(pageId)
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
