package ua.org.wikimedia.mediawiki4s.pageviews

import scala.collection.mutable

/** Views on the desktop site, and on the mobile site and in the apps. */
final case class Views(desktop: Long, mobile: Long):
  def total: Long = desktop + mobile
  def +(that: Views): Views = Views(desktop + that.desktop, mobile + that.mobile)

  /** The mobile part, 0 to 1; 0 without views. */
  def mobileShare: Double = if total == 0 then 0 else mobile.toDouble / total

object Views:
  val Zero: Views = Views(0, 0)

/** A page's views, under every title it was read by; `title` is the one with the most views. */
final case class PageViews(pageId: Long, title: String, views: Views)

object PageViews:

  /** The most viewed first, then by page id. Compares without building a key, so a sort of millions
    * of pages allocates nothing per comparison.
    */
  val MostViewed: Ordering[PageViews] = (one, other) =>
    val byViews = other.views.total.compare(one.views.total)
    if byViews != 0 then byViews else one.pageId.compare(other.pageId)

/** One wiki's part of one dump file, summed by page.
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
    pages: Vector[PageViews],
    unattributed: Long
):
  def total: Long = pages.iterator.map(_.views.total).sum + unattributed

object SliceCounts:

  /** A row: `wiki title [page id] access total hourly`. Rows without an id have `null` there or, in
    * some files, no such column (the dumps' readme).
    */
  private[pageviews] final case class Row(title: String, pageId: Option[Long], views: Views)

  private[pageviews] object Row:
    private val Desktop = "desktop"

    def parse(line: String): Row =
      def views(access: String, count: String) =
        val n = count.toLongOption.getOrElse(malformed(line))
        if access == Desktop then Views(n, 0) else Views(0, n)
      line.split(' ') match
        case Array(_, title, id, access, count, _) =>
          Row(title, id.toLongOption, views(access, count))
        case Array(_, title, access, count, _) => Row(title, None, views(access, count))
        case _                                 => malformed(line)

    private def malformed(line: String): Nothing =
      throw PageviewsError.Damaged(s"a row of ${line.count(_ == ' ') + 1} columns cannot be read")

  /** The title of rows whose title was not recorded. */
  private val NoTitle = "-"

  private final case class Named(pageId: Long, title: String)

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
      val owners = mutable.HashMap.empty[String, PageViews]
      named.foreach { case (Named(id, title), views) =>
        val one = PageViews(id, title, views)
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
      val best = mutable.LongMap.empty[PageViews]
      named.foreach { case (Named(id, title), views) =>
        val one = PageViews(id, title, views)
        sums.update(id, sums.getOrElse(id, Views.Zero) + views)
        if best.get(id).forall(better(one, _)) then best.update(id, one)
      }
      val pages = best.valuesIterator.map(p => p.copy(views = sums(p.pageId))).toVector
      SliceCounts(wiki, file, version, pages.sorted(using PageViews.MostViewed), lost)

    /** A recorded title before none, then the more viewed, then an order that is always the same.
      */
    private def better(one: PageViews, other: PageViews): Boolean =
      Ordering[(Boolean, Long, String, Long)].lt(rank(one), rank(other))

    private def rank(p: PageViews) = (p.title == NoTitle, -p.views.total, p.title, p.pageId)
