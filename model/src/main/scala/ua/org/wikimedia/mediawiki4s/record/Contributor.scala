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

  /** The checks, in order: `hidden` gives `Hidden`, whatever else is set; without a user name,
    * `None`; a `temporary` account with an id is `Temporary`, one without an id that the source
    * reports as `unregistered` (account id 0) is `Unregistered`, keeping its name; then `anonymous`
    * is `Ip`; then `unregistered` is `Unregistered`; else `Named`.
    *
    * For a temporary account without an id that is not reported as `unregistered`, and for a
    * registered account without an id, the source tells nothing: `None`.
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
        if temporary then
          userId.map(Temporary(_, name)).orElse(Option.when(unregistered)(Unregistered(name)))
        else if anonymous then Some(Ip(name))
        else if unregistered then Some(Unregistered(name))
        else userId.map(Named(_, name))
      }
