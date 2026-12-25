package ua.org.wikimedia.mediawiki4s.pageviews

import java.util.SplittableRandom

import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.title.PageTitle

/** Rows shaped like one wiki's rows of a `pageview_complete` dump, made up from a fixed seed:
  * titles in Cyrillic and Latin, most with a page id, some with `null` and a few without the
  * column, the three access methods, and the hourly cell.
  */
object DumpRows:

  private val Seed = 2026L
  private val Words = Vector("Київ", "Україна", "Список", "футбол", "Station", "Film", "Шевченко")
  private val WordsInTitle = 3
  private val PagesBy = 4_000_000
  private val InHundred = 100
  private val WithoutIdBelow = 12
  private val WithoutColumnBelow = 13
  private val Access = Vector("desktop", "mobile-web", "mobile-app")
  private val MostViews = 1000

  /** `count` rows of the wiki `xx.wikipedia`. */
  def lines(count: Int): Array[String] =
    val random = SplittableRandom(Seed)
    Array.fill(count) {
      val title =
        Vector
          .fill(1 + random.nextInt(WordsInTitle))(Words(random.nextInt(Words.size)))
          .mkString("_")
      val access = Access(random.nextInt(Access.size))
      val views = 1 + random.nextInt(MostViews)
      val kind = random.nextInt(InHundred)
      val id =
        if kind < WithoutIdBelow then "null "
        else if kind < WithoutColumnBelow then ""
        else s"${random.nextInt(PagesBy).toString} "
      s"xx.wikipedia $title $id$access ${views.toString} A${views.toString}"
    }

  /** The parser by `split` that [[SliceCounts.Row.parse]] replaced, kept to time it against. */
  def splitParse(line: String): SliceCounts.Row =
    def views(access: String, count: String) =
      val n = count.toLongOption.getOrElse(throw PageviewsError.Damaged("a row"))
      if access == Access.head then Views(n, 0) else Views(0, n)
    line.split(' ') match
      case Array(_, title, id, access, count, _) =>
        SliceCounts.Row(title, id.toLongOption.map(PageId(_)), views(access, count))
      case Array(_, title, access, count, _) => SliceCounts.Row(title, None, views(access, count))
      case _                                 => throw PageviewsError.Damaged("a row")

  /** `count` pages of ids below `idsBelow`, in no order, some ids more than once. */
  def pages(count: Int, idsBelow: Int, seed: Long): Vector[PageViews] =
    val random = SplittableRandom(seed)
    Vector.fill(count) {
      val id = random.nextInt(idsBelow).toLong
      PageViews(
        PageId(id),
        PageTitle(s"${Words(random.nextInt(Words.size))}_${id.toString}"),
        Views(random.nextInt(MostViews), random.nextInt(MostViews))
      )
    }
