package ua.org.wikimedia.mediawiki4s.id

/** A recent change's id (MediaWiki's `recentchanges.rc_id`, the API's `rcid`); not the revision or
  * the log entry the change records, nor an AbuseFilter log entry's id. An opaque type over `Long`:
  * the compiler tells it from any other number and refuses one for the other, while the program
  * holds it as a plain `long`, so it costs nothing. It compares with a recent change id only: `==`
  * with another id or a plain number does not compile. It is sent and read as the number it is
  * (`core`'s `json.IdCodecs`).
  */
opaque type RecentChangeId = Long

object RecentChangeId:
  def apply(id: Long): RecentChangeId = id

  extension (id: RecentChangeId) def value: Long = id

  /** The number, so that a pattern can match an id: `case RecentChangeId(7001L) =>`. */
  def unapply(id: RecentChangeId): Some[Long] = Some(id)

  given Ordering[RecentChangeId] = Ordering.Long

  /** A recent change id compares with a recent change id; without this, `==` with another id would
    * compile.
    */
  given CanEqual[RecentChangeId, RecentChangeId] = CanEqual.derived
