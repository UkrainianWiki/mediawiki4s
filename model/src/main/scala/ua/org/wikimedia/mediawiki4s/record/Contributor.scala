package ua.org.wikimedia.mediawiki4s.record

import ua.org.wikimedia.mediawiki4s.id.UserId
import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Who made a revision or an upload, as far as the source tells. */
enum Contributor:
  case Named(id: UserId, name: UserName)

  /** A temporary account: registered, not named. */
  case Temporary(id: UserId, name: UserName)
  case Ip(address: String)

  /** No account id and not an IP address: an imported author, or a name the source gives with
    * account id 0.
    */
  case Unregistered(name: String)

  /** Suppressed. */
  case Hidden

object Contributor:

  /** The checks, in order: `hidden` gives `Hidden`, whatever else is set; without a user, `None`;
    * an address is `Ip` and an imported author `Unregistered`; a temporary account with an id is
    * `Temporary`, one without an id that the source reports as `unregistered` (account id 0) is
    * `Unregistered`, keeping its name; a named account the source reports as `unregistered` is
    * `Unregistered`, else with an id `Named`.
    *
    * For an account without an id that is not reported as `unregistered`, the source tells nothing:
    * `None`.
    */
  def from(
      user: Option[UserTarget.Actor],
      userId: Option[UserId],
      unregistered: Boolean,
      hidden: Boolean
  ): Option[Contributor] =
    if hidden then Some(Hidden)
    else
      user.flatMap {
        case UserTarget.Ip(address)     => Some(Ip(address))
        case UserTarget.Interwiki(name) => Some(Unregistered(name))
        case UserTarget.Temp(name)      =>
          userId.map(Temporary(_, name)).orElse(Option.when(unregistered)(Unregistered(name.value)))
        case UserTarget.Name(name) =>
          if unregistered then Some(Unregistered(name.value)) else userId.map(Named(_, name))
      }
