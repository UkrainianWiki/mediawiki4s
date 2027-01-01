package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.bots.ui.{Account, SignIn}

/** Who a page publishes as, and what publishes.
  *
  * @param signIn
  *   the sign-in in the browser; none where the bot has no consumer to sign in with
  * @param ownCredentials
  *   whether the bot was started with an account's credentials, used while nobody is signed in
  */
final class Desk(
    val signIn: Option[SignIn],
    val ownCredentials: Boolean,
    val publisher: Publisher
):

  /** Whether there is an account to publish as. */
  def ready: Boolean =
    ownCredentials || signIn.map(_.state).exists {
      case Account.SignedIn(_, _) => true
      case _                      => false
    }
