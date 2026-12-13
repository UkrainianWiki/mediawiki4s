package ua.org.wikimedia.mediawiki4s.record

/** Who made a revision or an upload, as far as the source tells. */
enum Contributor:
  case Named(id: Long, name: String)

  /** A temporary account: registered, not named. */
  case Temporary(id: Long, name: String)
  case Ip(address: String)

  /** No account id and not an IP address. */
  case Unregistered(name: String)

  /** Suppressed. */
  case Hidden

object Contributor:

  /** Hidden wins; then temporary; then IP; account id 0 is an unregistered name; else named.
    *
    * Without a user name, and for a temporary or a registered account without an id, the source
    * tells nothing: `None`.
    */
  def from(
      user: Option[String],
      userId: Option[Long],
      hidden: Boolean,
      anonymous: Boolean,
      temporary: Boolean
  ): Option[Contributor] =
    if hidden then Some(Hidden)
    else
      user.flatMap { name =>
        if temporary then userId.map(Temporary(_, name))
        else if anonymous then Some(Ip(name))
        else
          userId.map { id =>
            if id == 0L then Unregistered(name) else Named(id, name)
          }
      }
