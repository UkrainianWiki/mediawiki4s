package ua.org.wikimedia.mediawiki4s.record

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.{GlobalUserId, UserId}
import ua.org.wikimedia.mediawiki4s.user.UserName

/** An account. `localId` belongs to one wiki; `globalId` is the same on all wikis that share
  * accounts.
  */
final case class AccountRecord(
    name: UserName,
    localId: Option[UserId] = None,
    globalId: Option[GlobalUserId] = None,
    registered: Option[Instant] = None,
    editCount: Option[Long] = None
)
