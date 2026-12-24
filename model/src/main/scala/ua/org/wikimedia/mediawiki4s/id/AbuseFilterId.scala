package ua.org.wikimedia.mediawiki4s.id

/** An AbuseFilter filter's id (`abuse_filter.af_id`) on the wiki that keeps the filter: a global
  * filter's number names a filter of the central wiki, which the Wikimedia pack's
  * `FilterRef.Global` tells from a local one. Not an AbuseFilter log entry's id. An opaque type
  * over `Long`: the compiler tells it from any other number and refuses one for the other, while
  * the program holds it as a plain `long`, so it costs nothing. It compares with an AbuseFilter
  * filter id only: `==` with another id or a plain number does not compile. It is sent and read as
  * the number it is (`core`'s `json.IdCodecs`).
  */
opaque type AbuseFilterId = Long

object AbuseFilterId:
  def apply(id: Long): AbuseFilterId = id

  extension (id: AbuseFilterId) def value: Long = id

  /** The number, so that a pattern can match an id: `case AbuseFilterId(7001L) =>`. */
  def unapply(id: AbuseFilterId): Some[Long] = Some(id)

  given Ordering[AbuseFilterId] = Ordering.Long

  /** An AbuseFilter filter id compares with an AbuseFilter filter id; without this, `==` with
    * another id would compile.
    */
  given CanEqual[AbuseFilterId, AbuseFilterId] = CanEqual.derived
