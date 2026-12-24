package ua.org.wikimedia.mediawiki4s.bots

import scala.concurrent.duration.Duration
import scala.util.control.NonFatal

import sttp.client4.Backend
import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.api.ApiRuntime
import ua.org.wikimedia.mediawiki4s.session.{Credentials, UserInfo, UserRight}
import ua.org.wikimedia.mediawiki4s.{Wiki, WikiConfig}

/** A wiki the bot has logged in to. `wiki` reads, and `user` is the account it logged in as.
  * `writers` are the logged-in wikis the bot writes through, each with its own session and its own
  * write slot (one write at a time per `Wiki`): `wiki` alone, paced by the configuration's
  * `writeInterval`, unless `user` has `noratelimit`; then several, each without a write interval.
  * Its text shows the site's id and the number of writers only.
  */
final case class OpenSite(
    site: Site,
    wiki: Wiki[Identity],
    user: UserInfo,
    writers: Vector[Wiki[Identity]]
):
  override def toString: String = s"OpenSite(${site.id}, ${writers.size} writers)"

/** A wiki the bot only reads: logged in as `user` when it was given credentials, else anonymous.
  * Its text says which, never the account.
  */
final case class ReadingSite(wiki: Wiki[Identity], user: Option[UserInfo]):

  /** Whether the account may ask the most a request takes (`apihighlimits`): 500 titles or ids and
    * 5,000 rows of a list, against 50 and 500 for anyone else.
    */
  def highLimits: Boolean = user.exists(_.hasRight(UserRight.Apihighlimits))

  /** Logs out of a logged-in session, ignoring any failure; an anonymous one sends nothing. */
  def close(): Unit = if user.nonEmpty then Sites.logOut(wiki)

  override def toString: String = s"ReadingSite(${user.fold("anonymous")(_ => "logged in")})"

/** Opens the wikis of a site. */
object Sites:

  /** The writers on a wiki where the operator has `noratelimit`, unless asked otherwise. */
  val DefaultWriters: Int = 4

  /** The right that lets one account write through several sessions at once. */

  /** [[open]] with [[DefaultWriters]]. */
  def open(site: Site, credentials: Credentials, config: WikiConfig, backend: Backend[Identity])(
      using ApiRuntime[Identity]
  ): OpenSite =
    open(site, credentials, config, backend, DefaultWriters)

  /** Logs in on `config` and reads the user's rights. Where the user has `noratelimit` (the
    * operator's owner-given speed rule: remove a disclosure as fast as possible), opens `writers`
    * more wikis on `config` with `writeInterval = 0`, each logged in with the same credentials, one
    * after another; elsewhere the logged-in wiki is the only writer. A login that fails, or a
    * writer that logs in as another account, fails the call, after logging out every session it
    * opened; an interrupt is passed on at once, without logging out. `writers` below 1 is refused
    * before anything is sent.
    */
  def open(
      site: Site,
      credentials: Credentials,
      config: WikiConfig,
      backend: Backend[Identity],
      writers: Int
  )(using ApiRuntime[Identity]): OpenSite =
    require(writers >= 1, "writers must be at least 1")
    val wiki = Wiki(config, backend)
    val user = wiki.session.login(credentials)
    if !user.hasRight(UserRight.Noratelimit) then OpenSite(site, wiki, user, Vector(wiki))
    else
      val fast = config.copy(writeInterval = Duration.Zero)
      val opened = Vector.newBuilder[Wiki[Identity]]
      try
        for _ <- 1 to writers do
          val writer = Wiki(fast, backend)
          val as = writer.session.login(credentials)
          opened += writer
          if as.user != user.user then
            throw IllegalStateException("a writer logged in as another account")
        OpenSite(site, wiki, user, opened.result())
      catch
        case NonFatal(e) =>
          (opened.result().reverse :+ wiki).foreach(logOut)
          throw e

  /** Logs in on `config` and reads the user's rights; the logged-in wiki is the only writer, paced
    * by the configuration's `writeInterval` whatever the user's rights (`noratelimit` opens no more
    * sessions), for a bot whose few writes gain nothing from speed. A login that fails fails the
    * call.
    */
  def paced(site: Site, credentials: Credentials, config: WikiConfig, backend: Backend[Identity])(
      using ApiRuntime[Identity]
  ): OpenSite =
    val wiki = Wiki(config, backend)
    OpenSite(site, wiki, wiki.session.login(credentials), Vector(wiki))

  /** A wiki on `config` that reads as the account of `credentials` when they are given, so it asks
    * as much in one request as that account may, else anonymously, sending nothing until asked. A
    * login that fails fails the call.
    */
  def reader(credentials: Option[Credentials], config: WikiConfig, backend: Backend[Identity])(using
      ApiRuntime[Identity]
  ): ReadingSite =
    val wiki = Wiki(config, backend)
    ReadingSite(wiki, credentials.map(wiki.session.login))

  /** Logs out of `wiki`, ignoring any failure. */
  private[bots] def logOut(wiki: Wiki[Identity]): Unit =
    try wiki.session.logout
    catch case NonFatal(_) => ()

  /** A wiki on `config` that never logs in: what any reader sees. */
  def anonymous(config: WikiConfig, backend: Backend[Identity])(using
      ApiRuntime[Identity]
  ): Wiki[Identity] =
    Wiki(config, backend)
