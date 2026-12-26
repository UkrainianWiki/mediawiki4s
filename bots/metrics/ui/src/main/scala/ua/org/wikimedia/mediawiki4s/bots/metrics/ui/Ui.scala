package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.net.URI
import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.SafeError
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Options, Outcome, RunControl, RunEvent}
import ua.org.wikimedia.mediawiki4s.bots.ui.Server
import ua.org.wikimedia.mediawiki4s.cli.UsageError

/** The metrics bot's local page: a server on 127.0.0.1 for one project. */
object Ui:

  /** The line that gives the page's address, as `start` tells it. */
  def addressLine(address: URI): String = s"metrics ui: ${address.toString}"

  /** Starts the server for `project`, tells its address ([[addressLine]]) and opens it with
    * `browse`. A folder that is not there is a wrong use, and nothing is started. A request that
    * fails is told as its class and code (`SafeError`), never its message.
    *
    * @param run
    *   runs the engine with the control given, telling its events; an interrupt of its thread stops
    *   it
    * @param cannotCount
    *   why no count can be started, when none can
    * @param fromFolder
    *   whether the counts read the edit history files from a folder of dumps
    * @param tell
    *   where the server's lines go: its address and the requests that failed
    * @param browse
    *   opens the address, or gives it to what does
    */
  def start(
      project: ProjectFolder,
      run: (Options, RunControl, RunEvent => Unit) => Outcome,
      cannotCount: Option[String],
      fromFolder: Boolean,
      tell: String => Unit,
      browse: URI => Unit
  ): Server =
    if !project.isFolder then throw UsageError(s"there is no folder \"${project.typed}\"")
    val now = () => Instant.now()
    val handlers =
      Handlers(project, Workspace(run, now), cannotCount, fromFolder, now, Assets.resources)
    val server =
      Server.start(_ => handlers, error => tell(s"a request failed: ${SafeError.describe(error)}"))
    tell(addressLine(server.address))
    browse(server.address)
    server
