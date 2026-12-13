package ua.org.wikimedia.mediawiki4s.record

import java.time.Instant

/** An account. `localId` belongs to one wiki; `globalId` is the same on all wikis that share
  * accounts.
  */
final case class AccountRecord(
    name: String,
    localId: Option[Long] = None,
    globalId: Option[Long] = None,
    registered: Option[Instant] = None,
    editCount: Option[Long] = None
)
