package ua.org.wikimedia.mediawiki4s.bots.popular

import java.util.concurrent.atomic.LongAdder

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.pageviews.{PageViews, SliceCounts}

/** The views of a wiki's pages over several dump files. `pages` is by page id, each with the last
  * title it was read by; `total` counts also the views that belong to no page.
  */
final case class Tally(pages: collection.Map[Long, PageViews], total: Long)

object Tally:

  /** Adds the slices that `read` gives one at a time, so that only their sum is held. */
  def of(read: (SliceCounts => Unit) => Unit): Tally =
    val pages = mutable.LongMap.empty[PageViews]
    val total = LongAdder()
    read { slice =>
      slice.pages.foreach { page =>
        pages.get(page.pageId) match
          case None       => pages.update(page.pageId, page)
          case Some(held) =>
            // The title held when it is the same, so the slice's copy is not kept past the slice.
            val title = if page.title == held.title then held.title else page.title
            pages.update(page.pageId, PageViews(page.pageId, title, held.views + page.views))
      }
      total.add(slice.total)
    }
    Tally(pages, total.sum)
