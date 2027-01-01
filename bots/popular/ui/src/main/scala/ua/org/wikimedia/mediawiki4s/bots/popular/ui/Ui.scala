package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.net.URI
import java.nio.file.Path
import java.time.LocalDate

import scala.concurrent.duration.*

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.popular.{Engine, Sources}
import ua.org.wikimedia.mediawiki4s.bots.ui.{Server, Serving, SignIn}

/** The page's server, until [[stop]]. */
final class Ui private (server: Server, desk: Option[Desk]) extends Serving.Served:

  def address: URI = server.address

  /** Stops listening, gives up a sign-in under way and lets a write in flight finish, for
    * [[Ui.WritePatience]] at most.
    */
  def stop(): Unit =
    server.stop()
    desk.flatMap(_.signIn).foreach(_.close())
    desk.foreach(_.publisher.stop(Ui.WritePatience))

/** The popular bot's local web UI over the engine: a server on 127.0.0.1 whose one page covers the
  * whole run.
  */
object Ui:

  /** How long a write in flight may hold up the end: less than the desktop app waits before it ends
    * the bot (`PATIENCE` of its `bot.rs`).
    */
  val WritePatience: FiniteDuration = 4.seconds

  /** The name of the virtual thread a count runs on. */
  val CountThread: String = "popular-count"

  /** The name of the virtual thread a publication runs on. */
  val PublishThread: String = "popular-publish"

  /** The line that gives the page's address, as `start` prints it. */
  def addressLine(address: URI): String = s"popular ui: ${address.toString}"

  /** Starts the server over `sources`, tells its address ([[addressLine]]) and opens it with
    * `browse`. Each count runs on a virtual thread of its own ([[CountThread]]), so it goes on
    * whether or not a page watches it; a request that fails is told as its class and code
    * (`SafeError`), never its message.
    *
    * @param today
    *   the current day in UTC, whose views are not counted yet
    * @param cache
    *   the folder for the counted parts of the dumps
    * @param tell
    *   where the server's lines go: its address and the requests that failed
    * @param publishing
    *   what publishes and who signs in; none for a page without both
    * @param browse
    *   opens the address: `Browser.desktop` in the bot, a recorder in the specs
    */
  def start(
      sources: Sources,
      today: () => LocalDate,
      cache: Path,
      tell: String => Unit,
      publishing: Option[UiPublishing],
      browse: URI => Unit
  ): Ui =
    val workspace = Workspace(
      events => Engine(sources, events),
      body => Thread.ofVirtual.name(CountThread).start(() => body()): Unit
    )
    val desk = publishing.map { found =>
      val publisher = Publisher(
        workspace,
        (events, port) => Engine(sources, events, Some(port), today),
        found.open,
        body => Thread.ofVirtual.name(PublishThread).start(() => body()): Unit
      )
      Desk(found.signIn, found.ownCredentials, publisher)
    }
    val handlers = Handlers(workspace, today, cache, desk)
    val server =
      Server.start(_ => handlers, error => tell(s"a request failed: ${SafeError.describe(error)}"))
    tell(addressLine(server.address))
    browse(server.address)
    new Ui(server, desk)

/** What a page publishes through.
  *
  * @param signIn
  *   the sign-in in the browser; none where the bot has no consumer to sign in with
  * @param ownCredentials
  *   whether the bot was started with an account's credentials
  */
final case class UiPublishing(
    signIn: Option[SignIn],
    ownCredentials: Boolean,
    open: OpenPublishing
)
