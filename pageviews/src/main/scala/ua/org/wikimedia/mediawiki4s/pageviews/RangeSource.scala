package ua.org.wikimedia.mediawiki4s.pageviews

/** A file read by byte ranges. */
private[pageviews] trait RangeSource:

  /** The path, for messages. */
  def path: String

  /** What changes when the file's content does (its ETag). */
  def version: String

  def size: Long

  /** `length` bytes from `from`, fewer only at the end of the file. */
  def read(from: Long, length: Int): Array[Byte]
