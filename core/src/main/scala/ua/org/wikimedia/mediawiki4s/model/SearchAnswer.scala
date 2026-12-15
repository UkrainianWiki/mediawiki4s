package ua.org.wikimedia.mediawiki4s.model

/** One answer of `list=search` with what the server says about the whole search (`searchinfo`).
  *
  * @param hits
  *   the rows of this answer
  * @param totalHits
  *   how many pages the engine counted for the whole search, `None` when it gives no count (the
  *   server leaves `totalhits` out when the engine's count is null). It may exceed every hit read:
  *   the server skips a hit whose title is broken or whose revision is missing, and an engine may
  *   stop paging before the count (CirrusSearch at an offset of 10,000).
  * @param approximate
  *   the count is an estimate (`approximate_totalhits`)
  * @param truncated
  *   the server cut this answer at its size limit (the warning `truncatedresult`); the continuation
  *   still starts at the first hit left out, so no hit is lost
  */
final case class SearchAnswer[+R](
    hits: Vector[R],
    totalHits: Option[Long],
    approximate: Boolean,
    truncated: Boolean
)
