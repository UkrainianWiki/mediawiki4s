package ua.org.wikimedia.mediawiki4s.id

import scala.collection.immutable.ArraySeq

import upickle.default.{ReadWriter, readwriter}

/** A page's id on its wiki (MediaWiki's `page_id`). An opaque type over `Long`: the compiler tells
  * it from any other number (a count, a size, another kind of id) and refuses one for the other,
  * while the program holds it as a plain `long`, in an array too, so it costs nothing. It is sent
  * and read as the number it is.
  */
opaque type PageId = Long

object PageId:
  def apply(id: Long): PageId = id

  extension (id: PageId) def value: Long = id

  /** The number, so that a pattern can match an id: `case PageId(7L) =>`. */
  def unapply(id: PageId): Some[Long] = Some(id)

  given Ordering[PageId] = Ordering.Long

  /** Read and written as the number. */
  given ReadWriter[PageId] = readwriter[Long].bimap[PageId](_.value, PageId(_))

  /** The ids of an array, without copying or boxing it. */
  private[mediawiki4s] def all(ids: Array[Long]): ArraySeq[PageId] = ArraySeq.unsafeWrapArray(ids)
