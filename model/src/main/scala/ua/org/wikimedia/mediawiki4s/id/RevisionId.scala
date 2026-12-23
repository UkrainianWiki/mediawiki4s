package ua.org.wikimedia.mediawiki4s.id

/** A revision's id on its wiki (MediaWiki's `rev_id`, and `ar_rev_id`, the same number once the
  * revision is deleted). An opaque type over `Long`: the compiler tells it from any other number (a
  * count, a size, a page id) and refuses one for the other, while the program holds it as a plain
  * `long`, so it costs nothing. It compares with a revision id only: `==` with a page id or a plain
  * number does not compile. It is sent and read as the number it is (`core`'s `json.IdCodecs`).
  */
opaque type RevisionId = Long

object RevisionId:
  def apply(id: Long): RevisionId = id

  extension (id: RevisionId) def value: Long = id

  /** The number, so that a pattern can match an id: `case RevisionId(5001L) =>`. */
  def unapply(id: RevisionId): Some[Long] = Some(id)

  given Ordering[RevisionId] = Ordering.Long

  /** A revision id compares with a revision id; without this, `==` with another id would compile.
    */
  given CanEqual[RevisionId, RevisionId] = CanEqual.derived
