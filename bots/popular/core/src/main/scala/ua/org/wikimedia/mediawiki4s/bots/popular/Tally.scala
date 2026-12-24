package ua.org.wikimedia.mediawiki4s.bots.popular

import java.util.concurrent.atomic.LongAdder

import ua.org.wikimedia.mediawiki4s.pageviews.{PageTable, SliceCounts}

/** The views of a wiki's pages over several dump files. `pages` has each page once, with the last
  * title it was read by; `total` counts also the views that belong to no page.
  */
final case class Tally(pages: PageTable, total: Long)

object Tally:

  /** Adds the slices that `read` gives one at a time, so that only their sum is held, in arrays
    * that each slice is merged into again (`PageTable.Sum`).
    */
  def of(read: (SliceCounts => Unit) => Unit): Tally =
    val pages = PageTable.Sum()
    val total = LongAdder()
    read { slice =>
      pages.add(slice.pages)
      total.add(slice.total)
    }
    Tally(pages.result(), total.sum)
