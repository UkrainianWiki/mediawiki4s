package ua.org.wikimedia.mediawiki4s.bots.popular

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.pageviews.{PageViews, SliceCounts}

/** The views of a wiki's pages over several dump files. `pages` is by page id, each with the last
  * title it was read by; `total` counts also the views that belong to no page.
  */
final case class Tally(pages: collection.Map[Long, PageViews], total: Long)

object Tally:

  /** Reads the slices one at a time, so that only their sum is held. */
  def of(slices: Iterator[SliceCounts]): Tally =
    val pages = mutable.LongMap.empty[PageViews]
    val totals = slices.map { slice =>
      slice.pages.foreach { page =>
        val sum = pages.get(page.pageId).fold(page.views)(_.views + page.views)
        pages.update(page.pageId, page.copy(views = sum))
      }
      slice.total
    }
    val total = totals.sum
    Tally(pages, total)
