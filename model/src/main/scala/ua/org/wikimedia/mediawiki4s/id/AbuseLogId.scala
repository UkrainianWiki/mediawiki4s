package ua.org.wikimedia.mediawiki4s.id

/** An AbuseFilter log entry's id (`abuse_filter_log.afl_id`, the API's `afllogid` and the entry's
  * `id`); not a logging id ([[LogId]]) nor a recent change's id. An opaque type over `Long`: the
  * compiler tells it from any other number and refuses one for the other, while the program holds
  * it as a plain `long`, so it costs nothing. It compares with an AbuseFilter log id only: `==`
  * with another id or a plain number does not compile. It is sent and read as the number it is
  * (`core`'s `json.IdCodecs`).
  */
opaque type AbuseLogId = Long

object AbuseLogId:
  def apply(id: Long): AbuseLogId = id

  extension (id: AbuseLogId) def value: Long = id

  /** The number, so that a pattern can match an id: `case AbuseLogId(7001L) =>`. */
  def unapply(id: AbuseLogId): Some[Long] = Some(id)

  given Ordering[AbuseLogId] = Ordering.Long

  /** An AbuseFilter log id compares with an AbuseFilter log id; without this, `==` with another id
    * would compile.
    */
  given CanEqual[AbuseLogId, AbuseLogId] = CanEqual.derived
