package ua.org.wikimedia.mediawiki4s.pageviews

import java.lang.Long.parseLong

import scala.annotation.tailrec
import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Views on the desktop site, and on the mobile site and in the apps. */
final case class Views(desktop: Long, mobile: Long):
  def total: Long = desktop + mobile
  def +(that: Views): Views = Views(desktop + that.desktop, mobile + that.mobile)

  /** The mobile part, 0 to 1; 0 without views. */
  def mobileShare: Double = if total == 0 then 0 else mobile.toDouble / total

object Views:
  val Zero: Views = Views(0, 0)

/** A page's views, under every title it was read by; `title` is the one with the most views (the
  * dump's form, with underscores, read as a page's title).
  */
final case class PageViews(pageId: PageId, title: PageTitle, views: Views)

/** One wiki's part of one dump file, summed by page id. Who came through a redirect is counted
  * under the id of its target, as the dump has it. A row without an id goes to the page that has
  * its title in the file, the one most viewed under it when there are several; one without a title
  * either (`-`) goes to none.
  *
  * @param version
  *   the [[RangeSource.version]] of the file it was read from
  * @param unattributed
  *   views of rows without a page id whose title no page of the file has: special pages, files of
  *   Commons, titles without a page
  */
final case class SliceCounts(
    wiki: String,
    file: DumpFile,
    version: String,
    pages: PageTable,
    unattributed: Long
):
  def total: Long = pages.total + unattributed

object SliceCounts:

  /** A row: `wiki title [page id] access total hourly`. Rows without an id have `null` there or, in
    * some files, no such column (the dumps' readme).
    */
  private[pageviews] final case class Row(title: String, pageId: Option[PageId], views: Views)

  private[pageviews] object Row:
    private val Desktop = "desktop"
    private val Space = ' '
    private val Decimal = 10

    /** Reads a row of five or six cells by where its spaces are, cutting out only the title: a
      * year's dumps are billions of rows. A number is read as `toLongOption` reads it.
      */
    def parse(line: String): Row =
      val end = contentEnd(line, line.length)
      val first = spaceFrom(line, 0, end)
      val second = after(line, first, end)
      val third = after(line, second, end)
      val fourth = after(line, third, end)
      val fifth = after(line, fourth, end)
      if fourth < 0 || after(line, fifth, end) >= 0 then malformed(line)
      else if fifth < 0 then
        Row(line.substring(first + 1, second), None, views(line, second, third, fourth))
      else
        Row(
          line.substring(first + 1, second),
          id(line, second + 1, third),
          views(line, third, fourth, fifth)
        )

    /** Where the spaces at the end of `line` begin, which are no cells: `split` drops them. */
    @tailrec private def contentEnd(line: String, end: Int): Int =
      if end > 0 && line.charAt(end - 1) == Space then contentEnd(line, end - 1) else end

    /** The first space from `from` before `end`; -1 when there is none. */
    private def spaceFrom(line: String, from: Int, end: Int): Int =
      val at = line.indexOf(Space, from)
      if at < end then at else -1

    /** The next space after `at` before `end`; -1 when there is none, or none at `at`. */
    private def after(line: String, at: Int, end: Int): Int =
      if at < 0 then at else spaceFrom(line, at + 1, end)

    /** The views of the access cell after `access` and the count cell after `count`, which ends at
      * `end`.
      */
    private def views(line: String, access: Int, count: Int, end: Int): Views =
      val n =
        try parseLong(line, count + 1, end, Decimal)
        catch case _: NumberFormatException => malformed(line)
      val desktop =
        count - access - 1 == Desktop.length && line.startsWith(Desktop, access + 1)
      if desktop then Views(n, 0) else Views(0, n)

    /** The id in `line(from until to)`; `None` for one that is not a whole number (`null`), or too
      * large for a `Long`. Checked before it is parsed: rows without an id are many, and an
      * exception for each would cost more than the row.
      */
    private def id(line: String, from: Int, to: Int): Option[PageId] =
      val signed = from < to && (line.charAt(from) == '+' || line.charAt(from) == '-')
      val digits = if signed then from + 1 else from
      val whole =
        digits < to && (digits until to).forall(at =>
          Character.digit(line.charAt(at), Decimal) >= 0
        )
      if !whole then None
      else
        try Some(PageId(parseLong(line, from, to, Decimal)))
        catch case _: NumberFormatException => None

    private def malformed(line: String): Nothing =
      throw PageviewsError.Damaged(s"a row of ${line.count(_ == ' ') + 1} columns cannot be read")

  /** The title of rows whose title was not recorded. */
  private val NoTitle = "-"

  private final case class Named(pageId: PageId, title: String)

  /** A page's views under one title as the dump spells it, compared by that spelling. */
  private final case class Candidate(pageId: PageId, title: String, views: Views)

  /** Sums rows by page id. */
  private[pageviews] final class Collector:
    private val named = mutable.HashMap.empty[Named, Views]
    private val unnamed = mutable.HashMap.empty[String, Views]

    def add(row: Row): Unit =
      row.pageId match
        case Some(id) => add(named, Named(id, row.title), row.views)
        case None     => add(unnamed, row.title, row.views)

    private def add[K](sums: mutable.HashMap[K, Views], key: K, views: Views): Unit =
      sums.update(key, sums.getOrElse(key, Views.Zero) + views)

    def result(wiki: String, file: DumpFile, version: String): SliceCounts =
      val owners = mutable.HashMap.empty[String, Candidate]
      named.foreach { case (Named(id, title), views) =>
        val one = Candidate(id, title, views)
        if title != NoTitle && owners.get(title).forall(better(one, _)) then
          owners.update(title, one)
      }
      val lost = unnamed.iterator.map { case (title, views) =>
        owners.get(title) match
          case Some(owner) =>
            add(named, Named(owner.pageId, title), views)
            0L
          case None => views.total
      }.sum
      val sums = mutable.LongMap.empty[Views]
      val best = mutable.LongMap.empty[Candidate]
      named.foreach { case (Named(id, title), views) =>
        val one = Candidate(id, title, views)
        sums.update(id.value, sums.getOrElse(id.value, Views.Zero) + views)
        if best.get(id.value).forall(better(one, _)) then best.update(id.value, one)
      }
      val pages = PageTable.Builder()
      best.valuesIterator.foreach(p => pages.add(p.pageId, p.title, sums(p.pageId.value)))
      SliceCounts(wiki, file, version, pages.result(), lost)

    /** A recorded title before none, then the more viewed, then an order that is always the same
      * (by title, then the lower id). The fields are compared one after another, building nothing:
      * it runs a few times for each of millions of pages.
      */
    private def better(one: Candidate, other: Candidate): Boolean =
      val untitled = one.title == NoTitle
      if untitled != (other.title == NoTitle) then !untitled
      else if one.views.total != other.views.total then one.views.total > other.views.total
      else
        val byTitle = one.title.compareTo(other.title)
        if byTitle != 0 then byTitle < 0 else one.pageId.value < other.pageId.value
