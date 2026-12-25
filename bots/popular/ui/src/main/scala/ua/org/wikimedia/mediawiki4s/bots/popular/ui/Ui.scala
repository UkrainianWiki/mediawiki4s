package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.net.URI
import java.nio.file.Path
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.popular.{Engine, Sources}
import ua.org.wikimedia.mediawiki4s.bots.ui.Server

/** The popular bot's local web UI over the engine: a server on 127.0.0.1 whose one page covers the
  * whole run.
  */
object Ui:

  /** The name of the virtual thread a count runs on. */
  val CountThread: String = "popular-count"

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
    * @param browse
    *   opens the address: `Browser.desktop` in the bot, a recorder in the specs
    */
  def start(
      sources: Sources,
      today: () => LocalDate,
      cache: Path,
      tell: String => Unit,
      browse: URI => Unit
  ): Server =
    val workspace = Workspace(
      events => Engine(sources, events),
      body => Thread.ofVirtual.name(CountThread).start(() => body()): Unit
    )
    val handlers = Handlers(workspace, today, cache)
    val server =
      Server.start(_ => handlers, error => tell(s"a request failed: ${SafeError.describe(error)}"))
    tell(addressLine(server.address))
    browse(server.address)
    server
