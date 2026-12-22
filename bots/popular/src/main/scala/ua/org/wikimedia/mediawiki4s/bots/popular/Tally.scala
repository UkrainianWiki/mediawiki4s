package ua.org.wikimedia.mediawiki4s.bots.popular

import java.util.concurrent.atomic.{AtomicReference, LongAdder}

import ua.org.wikimedia.mediawiki4s.pageviews.{PageTable, SliceCounts}

/** The views of a wiki's pages over several dump files. `pages` has each page once, with the last
  * title it was read by; `total` counts also the views that belong to no page.
  */
final case class Tally(pages: PageTable, total: Long)

object Tally:

  /** Adds the slices that `read` gives one at a time, so that only their sum is held. */
  def of(read: (SliceCounts => Unit) => Unit): Tally =
    val pages = AtomicReference(PageTable.Empty)
    val total = LongAdder()
    read { slice =>
      pages.updateAndGet(_.merge(slice.pages)): Unit
      total.add(slice.total)
    }
    Tally(pages.get, total.sum)
