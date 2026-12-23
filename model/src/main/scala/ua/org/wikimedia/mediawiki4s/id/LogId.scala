package ua.org.wikimedia.mediawiki4s.id

/** A log entry's id (MediaWiki's `log_id`); not a recent change's `rcid`, a block's id or an
  * AbuseFilter log entry's id. It is never 0: `log_id` counts from 1, and where the server sends 0
  * for none the library reads none. An opaque type over `Long`: the compiler tells it from any
  * other number and refuses one for the other, while the program holds it as a plain `long`, so it
  * costs nothing. It compares with a log id only: `==` with another id or a plain number does not
  * compile. It is sent and read as the number it is (`core`'s `json.IdCodecs`).
  */
opaque type LogId = Long

object LogId:
  def apply(id: Long): LogId = id

  extension (id: LogId) def value: Long = id

  /** The number, so that a pattern can match an id: `case LogId(7001L) =>`. */
  def unapply(id: LogId): Some[Long] = Some(id)

  given Ordering[LogId] = Ordering.Long

  /** A log id compares with a log id; without this, `==` with another id would compile. */
  given CanEqual[LogId, LogId] = CanEqual.derived
