package ua.org.wikimedia.mediawiki4s.bots.ui

import java.awt.Desktop
import java.awt.Desktop.Action
import java.net.URI

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.SafeError

/** The desktop's browser, for the address of a server's page. */
object Browser:

  /** Opens an address in the desktop's browser when the desktop has one that it can open; else does
    * nothing, the printed address being enough. It never throws: a browser that cannot open the
    * address is told through `tell` in one line.
    */
  def desktop(tell: String => Unit): URI => Unit =
    guarded(
      address =>
        if Desktop.isDesktopSupported && Desktop.getDesktop.isSupported(Action.BROWSE) then
          Desktop.getDesktop.browse(address),
      tell
    )

  /** Opens an address with `open`, telling a failure through `tell` in one line rather than throw
    * it: a browser that cannot open the address, and AWT's classes that cannot be linked (a
    * `LinkageError`, which escapes `NonFatal`), since the server has started when it opens.
    */
  private[ui] def guarded(open: URI => Unit, tell: String => Unit): URI => Unit = address =>
    def told(error: Throwable): Unit =
      tell(s"the browser could not be opened (${SafeError.describe(error)}): open the address")
    try open(address)
    catch
      case error: LinkageError => told(error)
      case NonFatal(error)     => told(error)
