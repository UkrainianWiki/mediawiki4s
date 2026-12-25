package ua.org.wikimedia.mediawiki4s.replicas

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.record.Contributor
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Who made a revision or a file's version, from the row of an `actor` view. */
private[replicas] object Contributors:

  /** @param actorUser
    *   the account's id, none or 0 for an address and an imported author
    * @param name
    *   none when the view has no row of the user, who is then hidden
    * @param temporary
    *   whether the account is known to be a temporary one
    * @param hidden
    *   whether the wiki hides the user, whatever else is given
    */
  def of(
      actorUser: Option[Long],
      name: Option[String],
      temporary: Boolean,
      hidden: Boolean
  ): Contributor =
    name.filterNot(_ => hidden).fold(Contributor.Hidden) { shown =>
      actorUser.filter(_ != 0).map(UserId(_)) match
        case Some(id) if temporary => Contributor.Temporary(id, UserName(shown))
        case Some(id)              => Contributor.Named(id, UserName(shown))
        case None                  =>
          UserTarget.Ip
            .parse(shown)
            .fold(Contributor.Unregistered(shown))(ip => Contributor.Ip(ip.address))
    }
