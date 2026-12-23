package ua.org.wikimedia.mediawiki4s.id

/** A global account's id (CentralAuth's `gu_id`), shared by the wikis of a farm; not the account's
  * id on any one of them ([[UserId]]). It is never 0, which MediaWiki sends for no account. An
  * opaque type over `Long`: the compiler tells it from any other number and refuses one for the
  * other, while the program holds it as a plain `long`, so it costs nothing. It compares with a
  * global user id only: `==` with another id or a plain number does not compile. It is sent and
  * read as the number it is (`core`'s `json.IdCodecs`).
  */
opaque type GlobalUserId = Long

object GlobalUserId:
  def apply(id: Long): GlobalUserId = id

  extension (id: GlobalUserId) def value: Long = id

  /** The number, so that a pattern can match an id: `case GlobalUserId(7001L) =>`. */
  def unapply(id: GlobalUserId): Some[Long] = Some(id)

  given Ordering[GlobalUserId] = Ordering.Long

  /** A global user id compares with a global user id; without this, `==` with another id would
    * compile.
    */
  given CanEqual[GlobalUserId, GlobalUserId] = CanEqual.derived
