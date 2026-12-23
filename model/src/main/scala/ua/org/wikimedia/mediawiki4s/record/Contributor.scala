package ua.org.wikimedia.mediawiki4s.record

import ua.org.wikimedia.mediawiki4s.id.UserId

/** Who made a revision or an upload, as far as the source tells. */
enum Contributor:
  case Named(id: UserId, name: String)

  /** A temporary account: registered, not named. */
  case Temporary(id: UserId, name: String)
  case Ip(address: String)

  /** No account id and not an IP address. */
  case Unregistered(name: String)

  /** Suppressed. */
  case Hidden

object Contributor:

  /** Hidden wins; then temporary; then IP; then `unregistered` (the source's account id 0) is an
    * unregistered name; else named.
    *
    * Without a user name, and for a temporary or a registered account without an id, the source
    * tells nothing: `None`.
    */
  def from(
      user: Option[String],
      userId: Option[UserId],
      unregistered: Boolean,
      hidden: Boolean,
      anonymous: Boolean,
      temporary: Boolean
  ): Option[Contributor] =
    if hidden then Some(Hidden)
    else
      user.flatMap { name =>
        if temporary then userId.map(Temporary(_, name))
        else if anonymous then Some(Ip(name))
        else if unregistered then Some(Unregistered(name))
        else userId.map(Named(_, name))
      }
