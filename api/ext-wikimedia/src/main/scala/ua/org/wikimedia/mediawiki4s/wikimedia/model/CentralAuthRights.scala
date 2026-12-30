package ua.org.wikimedia.mediawiki4s.wikimedia.model

import ua.org.wikimedia.mediawiki4s.session.UserRight

/** The rights of CentralAuth's global lock and hide (`SetGlobalAccountStatus`), held on the central
  * wiki.
  */
object CentralAuthRights:

  /** Lock or unlock a global account. */
  val Lock: UserRight = UserRight.Other("centralauth-lock")

  /** Hide a global account's name (`hidden` `suppressed`), and read hidden accounts. */
  val Suppress: UserRight = UserRight.Other("centralauth-suppress")
