package ua.org.wikimedia.mediawiki4s.replicas

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.AccountRecord
import ua.org.wikimedia.mediawiki4s.session.UserGroup
import ua.org.wikimedia.mediawiki4s.user.UserName

/** An account of one wiki.
  *
  * @param registered
  *   when it was made on this wiki; `None` where the wiki did not note it, as for old accounts
  * @param editCount
  *   the wiki's own count, which is not exact; `None` when it has none
  * @param temporary
  *   whether the wiki made it for somebody who was not logged in
  * @param groups
  *   its groups on this wiki, without global ones and without those whose time is over by the clock
  *   of the machine that asks
  */
final case class Account(
    id: UserId,
    name: UserName,
    registered: Option[Instant],
    editCount: Option[Long],
    temporary: Boolean,
    groups: Set[UserGroup]
):

  /** The account as every source of the library gives one. The global id is `None`, since the
    * wiki's own tables do not have it.
    */
  def toRecord: AccountRecord = AccountRecord(
    name = name,
    localId = Some(id),
    globalId = None,
    registered = registered,
    editCount = editCount
  )
