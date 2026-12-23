package ua.org.wikimedia.mediawiki4s.id

/** A user's id on one wiki (MediaWiki's `user_id`); not the id of the CentralAuth global account
  * ([[GlobalUserId]]). It is never 0, which MediaWiki sends for no account; the exception is
  * `model.UserLookup.MissingId`, which echoes the number a caller asked for. An opaque type over
  * `Long`: the compiler tells it from any other number and refuses one for the other, while the
  * program holds it as a plain `long`, so it costs nothing. It compares with a user id only: `==`
  * with another id or a plain number does not compile. It is sent and read as the number it is
  * (`core`'s `json.IdCodecs`).
  */
opaque type UserId = Long

object UserId:
  def apply(id: Long): UserId = id

  extension (id: UserId) def value: Long = id

  /** The number, so that a pattern can match an id: `case UserId(1001L) =>`. */
  def unapply(id: UserId): Some[Long] = Some(id)

  given Ordering[UserId] = Ordering.Long

  /** A user id compares with a user id; without this, `==` with another id would compile. */
  given CanEqual[UserId, UserId] = CanEqual.derived
