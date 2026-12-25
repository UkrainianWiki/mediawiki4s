package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.URI
import java.time.{Duration, Instant}
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

import scala.concurrent.duration.*
import scala.util.control.NonFatal

import sttp.model.Uri
import ua.org.wikimedia.mediawiki4s.LoginFailed
import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.cli.UsageError
import ua.org.wikimedia.mediawiki4s.session.*

/** Who the page is signed in as. */
enum Account:

  /** Nobody, and why when a sign-in ended by itself. */
  case SignedOut(why: Option[String])

  /** The person is at the wiki's authorisation page, at `address`. */
  case Waiting(address: URI)

  /** A sign-in kept from an earlier run is awaited from the program that keeps it, or is being
    * checked.
    */
  case Resuming

  case SignedIn(name: String, keeping: Keeping)

/** Whether a sign-in outlives the bot. */
enum Keeping:

  /** The token was handed over; no word yet. */
  case Asked
  case Kept
  case NotKept

/** Keeps the sign-in for the next run, in the system's own store and never in a file of the bot.
  * Its answer comes to [[SignIn.kept]].
  */
trait Keeper:

  /** Hands the token over; `false` when it could not be, and no answer will come. */
  def keep(refreshToken: String): Boolean
  def forget(): Unit

/** The wiki's side of a sign-in. */
trait SignInFlow:
  def authorize(redirect: Uri): OAuth2Authorization
  def exchange(authorization: OAuth2Authorization, code: String): OAuth2Tokens
  def refresh(refreshToken: String): OAuth2Tokens

  /** The account the credentials are. */
  def nameOf(credentials: Credentials): String

/** The one account of a bot's page, signed in through the person's browser. Every call may come
  * from any thread, and none but [[credentials]] waits for the network.
  *
  * @param browse
  *   opens an address in the person's browser
  * @param keeper
  *   keeps the sign-in between runs; it first says whether there is one, by [[SignIn.resume]] or
  *   [[SignIn.nothingKept]]
  * @param start
  *   runs work on a thread of its own
  */
final class SignIn(
    flow: SignInFlow,
    browse: URI => Unit,
    keeper: Option[Keeper],
    start: (() => Unit) => Unit,
    now: () => Instant
):
  import SignIn.*

  private val refreshing = ReentrantLock()

  // Guarded by `this`, which is never held while the network is asked.
  private val account = AtomicReference[Account](
    if keeper.isEmpty then Account.SignedOut(None) else Account.Resuming
  )
  private val keeping = AtomicReference(Keeping.NotKept)
  private val session = AtomicReference(Option.empty[Session])
  // The sign-in under way; what another one brings is dropped.
  private val attempt = AtomicReference(Option.empty[Attempt])

  def state: Account = synchronized {
    account.get match
      case Account.SignedIn(name, _) => Account.SignedIn(name, keeping.get)
      case other                     => other
  }

  /** Opens the authorisation page and waits for its answer elsewhere; begun again meanwhile, opens
    * the same page again. Nothing when an account is signed in.
    */
  def begin(): Unit =
    val address = synchronized {
      account.get match
        case Account.Waiting(address)                  => Some(address)
        case Account.SignedIn(_, _) | Account.Resuming => None
        case Account.SignedOut(_)                      =>
          val listener = RedirectListener.open(RedirectPath)
          val authorization = flow.authorize(listener.redirect)
          val address = authorization.address.toJavaUri
          val begun = Attempt(Some(listener))
          attempt.set(Some(begun))
          account.set(Account.Waiting(address))
          start(() => signIn(begun, listener, authorization))
          Some(address)
    }
    address.foreach(browse)

  /** Gives up a sign-in under way. */
  def cancel(): Unit = synchronized {
    account.get match
      case Account.Waiting(_) => over(None)
      case _                  => ()
  }

  /** Takes up the sign-in that `refreshToken` was kept of. The store may ask the person first, so
    * it may come late: once the person has signed out or in, it changes nothing.
    */
  def resume(refreshToken: String): Unit = synchronized {
    if expecting then
      val begun = Attempt(None)
      attempt.set(Some(begun))
      start(() => takeUp(begun, refreshToken))
  }

  /** The keeper has no sign-in. */
  def nothingKept(): Unit = synchronized(if expecting then over(None))

  /** Whether the keeper has not said yet what it has. */
  private def expecting: Boolean = account.get == Account.Resuming && attempt.get.isEmpty

  /** Signs out, or gives up a sign-in under way, and has the kept token forgotten. The access token
    * stays valid at the wiki until it expires, but nobody has it any more.
    */
  def signOut(): Unit = synchronized {
    over(None)
    keeper.foreach(_.forget())
  }

  /** The keeper's answer about the last token given to it. */
  def kept(yes: Boolean): Unit =
    synchronized(keeping.set(if yes then Keeping.Kept else Keeping.NotKept))

  /** Ends a wait as the bot stops; what is kept stays. */
  def close(): Unit = synchronized(over(None))

  /** The account's credentials, good for [[Margin]] at least where the wiki gives that long; none
    * when nobody is signed in. They may be refreshed for it: a refusal signs out and fails with a
    * `UsageError`, any other failure leaves the sign-in as it was.
    */
  def credentials(): Option[Credentials] =
    refreshing.lock()
    try
      synchronized(session.get).flatMap { current =>
        if current.lasts(now()) then Some(current.credentials) else refreshed(current)
      }
    finally refreshing.unlock()

  private def refreshed(current: Session): Option[Credentials] =
    val tokens =
      try flow.refresh(current.refreshToken)
      catch
        case refusal: LoginFailed if Final.contains(refusal.result) =>
          val text = overText(refusal)
          synchronized(if session.get.contains(current) then dropped(text))
          throw UsageError(text)
    synchronized {
      Option.when(session.get.contains(current)) {
        val next = sessionOf(tokens, Some(current.refreshToken))
        session.set(next)
        tokens.refreshToken.foreach(keep)
        next.fold(tokens.credentials)(_.credentials)
      }
    }

  private def signIn(
      begun: Attempt,
      listener: RedirectListener,
      authorization: OAuth2Authorization
  ): Unit =
    try
      listener.await(authorization.read, Patience) match
        case Some(OAuth2Answer.Code(code)) =>
          val tokens = flow.exchange(authorization, code)
          val name = flow.nameOf(tokens.credentials)
          settle(begun) {
            session.set(sessionOf(tokens, None))
            account.set(Account.SignedIn(name, keeping.get))
            session.get.foreach(current => keep(current.refreshToken))
          }
        case Some(OAuth2Answer.Refused(error)) =>
          settle(begun)(over(Some(s"the sign-in was not approved (${SafeError.describe(error)})")))
        case _ =>
          settle(begun)(
            over(Some(s"nobody signed in within ${Patience.toMinutes.toString} minutes"))
          )
    catch
      case NonFatal(error) =>
        settle(begun)(over(Some(s"the sign-in failed (${SafeError.describe(error)})")))
    finally listener.close()

  private def takeUp(begun: Attempt, refreshToken: String): Unit =
    try
      if synchronized(attempt.get.contains(begun)) then
        val tokens = flow.refresh(refreshToken)
        // At once: the old token is no longer good, whatever happens next.
        synchronized {
          if attempt.get.contains(begun) then tokens.refreshToken.foreach(keep)
        }
        val name = flow.nameOf(tokens.credentials)
        settle(begun) {
          session.set(sessionOf(tokens, Some(refreshToken)))
          account.set(Account.SignedIn(name, keeping.get))
        }
    catch
      case refusal: LoginFailed if Final.contains(refusal.result) =>
        settle(begun)(dropped(overText(refusal)))
      case NonFatal(error) =>
        val what = SafeError.describe(error)
        settle(begun)(
          over(Some(s"the kept sign-in could not be checked ($what): start the bot again"))
        )

  /** Ends the attempt with `end`, unless it was given up or another one has begun. */
  private def settle(begun: Attempt)(end: => Unit): Unit = synchronized {
    if attempt.get.contains(begun) then
      end
      attempt.set(None)
  }

  private def over(why: Option[String]): Unit =
    attempt.get.flatMap(_.listener).foreach(_.close())
    attempt.set(None)
    session.set(None)
    account.set(Account.SignedOut(why))

  private def dropped(why: String): Unit =
    over(Some(why))
    keeper.foreach(_.forget())

  private def keep(refreshToken: String): Unit =
    keeper.foreach { store =>
      keeping.set(Keeping.Asked)
      if !store.keep(refreshToken) then keeping.set(Keeping.NotKept)
    }

  private def sessionOf(tokens: OAuth2Tokens, before: Option[String]): Option[Session] =
    Some(
      Session(
        tokens.credentials,
        tokens.refreshToken.orElse(before).getOrElse(""),
        tokens.expiresIn.map(lifetime => now().plusSeconds(lifetime.toSeconds))
      )
    )

object SignIn:

  /** The path of the address registered with the consumer, `http://127.0.0.1/signed-in`. */
  val RedirectPath: String = "signed-in"

  /** How long the person has at the wiki's pages. */
  val Patience: FiniteDuration = 10.minutes

  /** Credentials with less left are refreshed before they are given: Wikimedia's last 4 hours, and
    * the longest count, which cannot change them on its way, is to end within them.
    */
  val Margin: FiniteDuration = 3.hours

  /** The refusals no later try changes: the token or the consumer is no longer good. */
  private val Final = Set("invalid_grant", "invalid_client", "unauthorized_client")

  private def overText(refusal: LoginFailed): String =
    s"the sign-in is over (${SafeError.describe(refusal)}): sign in again"

  /** One sign-in under way, told from another by its identity. */
  private final class Attempt(val listener: Option[RedirectListener])

  /** The tokens in use; its identity tells one refresh from the next. */
  private final class Session(
      val credentials: Credentials,
      val refreshToken: String,
      expires: Option[Instant]
  ):
    def lasts(now: Instant): Boolean =
      expires.forall(at => Duration.between(now, at).toSeconds >= Margin.toSeconds)
