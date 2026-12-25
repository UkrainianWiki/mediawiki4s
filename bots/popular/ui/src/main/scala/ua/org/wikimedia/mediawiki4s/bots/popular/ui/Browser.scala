package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.lang.ProcessBuilder.Redirect
import java.net.URI
import java.util.Locale

import scala.util.control.NonFatal

import ua.org.wikimedia.mediawiki4s.bots.SafeError

/** The person's browser, opened by the system's own command rather than by AWT, whose libraries a
  * native executable would need beside it.
  */
object Browser:

  /** The command that opens `address` in the default browser of the system `osName` (the `os.name`
    * property). No shell reads the address.
    */
  private[ui] def command(osName: String, address: URI): Vector[String] =
    val name = osName.toLowerCase(Locale.ROOT)
    val opener =
      if name.startsWith("windows") then Vector("rundll32", "url.dll,FileProtocolHandler")
      else if name.startsWith("mac") then Vector("open")
      else Vector("xdg-open")
    opener :+ address.toString

  /** Opens an address in the default browser. A system without the command is told through `tell`
    * in one line, the printed address being enough; what the command says itself is not shown.
    */
  def system(tell: String => Unit): URI => Unit =
    open(
      address =>
        ProcessBuilder(command(System.getProperty("os.name"), address)*)
          .redirectOutput(Redirect.DISCARD)
          .redirectError(Redirect.DISCARD)
          .start(): Unit,
      tell
    )

  /** Opens an address with `opener`, telling a failure through `tell` rather than throw it, since
    * the server has started when the browser opens.
    */
  private[ui] def open(opener: URI => Unit, tell: String => Unit): URI => Unit = address =>
    try opener(address)
    catch
      case NonFatal(error) =>
        tell(s"the browser could not be opened (${SafeError.describe(error)}): open the address")
