package ua.org.wikimedia.mediawiki4s.pageviews

import scala.collection.immutable.ArraySeq

/** A page's id on its wiki (MediaWiki's `page_id`). An opaque type over `Long`: the compiler tells
  * it from a count of views and refuses one for the other, while the program holds it as a plain
  * `long`, in an array too, so it costs nothing.
  */
opaque type PageId = Long

object PageId:
  def apply(id: Long): PageId = id

  extension (id: PageId) def value: Long = id

  given Ordering[PageId] = Ordering.Long

  /** The ids of an array, without copying or boxing it. */
  private[pageviews] def all(ids: Array[Long]): ArraySeq[PageId] = ArraySeq.unsafeWrapArray(ids)
