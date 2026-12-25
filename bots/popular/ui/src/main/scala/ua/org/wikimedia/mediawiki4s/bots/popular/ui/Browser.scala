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
    * property); none on another system than Windows and macOS whose environment (`variables`, the
    * names set) has no display, where `xdg-open` would start a browser of the terminal. No shell
    * reads the address.
    */
  private[ui] def command(
      osName: String,
      variables: Set[String],
      address: URI
  ): Option[Vector[String]] =
    val name = osName.toLowerCase(Locale.ROOT)
    val opener =
      if name.startsWith("windows") then Some(Vector("rundll32", "url.dll,FileProtocolHandler"))
      else if name.startsWith("mac") then Some(Vector("open"))
      else Option.when(Displays.exists(variables.contains))(Vector("xdg-open"))
    opener.map(_ :+ address.toString)

  private val Displays = Vector("DISPLAY", "WAYLAND_DISPLAY")

  /** Opens an address in the default browser. A system without the command is told through `tell`
    * in one line, the printed address being enough; what the command says itself is not shown.
    */
  def system(tell: String => Unit): URI => Unit =
    open(
      address =>
        command(System.getProperty("os.name"), sys.env.keySet, address).foreach { words =>
          ProcessBuilder(words*)
            .redirectOutput(Redirect.DISCARD)
            .redirectError(Redirect.DISCARD)
            .start()
        },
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
