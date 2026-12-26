package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.Contributor
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Who made a revision or a file's version, from the row of an `actor` view. */
private[replicas] object Contributors:

  /** Where a row has the user.
    *
    * @param actorId
    *   `actor_id`, `NULL` when the view has no row of the user, who is then hidden
    * @param actorUser
    *   `actor_user`, the account's id, `NULL` or 0 for an address and an imported author
    * @param actorName
    *   `actor_name`
    * @param temporary
    *   `user_is_temp`, `NULL` when no account is shown
    */
  final case class Places(actorId: Int, actorUser: Int, actorName: Int, temporary: Int)

  /** The user of `row`, who is `hidden` when the wiki says so, whatever else the row has. */
  def of(row: LookupRow, at: Places, hidden: Boolean): Contributor =
    val name = row.optional(at.actorName)(_.text(_))
    val temporary = row.optional(at.temporary)(_.flag(_)).contains(true)
    name.filterNot(_ => hidden || row.isNull(at.actorId)).fold(Contributor.Hidden) { shown =>
      row.optional(at.actorUser)(_.long(_)).filter(_ != 0).map(UserId(_)) match
        case Some(id) if temporary => Contributor.Temporary(id, UserName(shown))
        case Some(id)              => Contributor.Named(id, UserName(shown))
        case None                  =>
          UserTarget.Ip
            .parse(shown)
            .fold(Contributor.Unregistered(shown))(ip => Contributor.Ip(ip.address))
    }
