package ua.org.wikimedia.mediawiki4s.bots.metrics.input

import ua.org.wikimedia.mediawiki4s.user.{UserName, UserTarget}

/** Account names as a wiki writes them, so that one account typed two ways is one. */
object AccountName:

  /** The name as one account's name is always written (`UserName.typed`); `None` for a blank. Of
    * the prefixes only `User:` is taken off: [[TypedNames]] knows those of the wikis.
    */
  def normal(name: String): Option[String] = UserName.typed(name).map(_.value)

  /** Whether `name` is an IP address, which is no account's name. */
  def isAddress(name: String): Boolean = UserTarget.Ip.isLike(name)
