package ua.org.wikimedia.mediawiki4s.bots.ui

import java.io.{IOException, InputStream, OutputStream, PrintStream}
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean

/** How a bot's command `ui` serves its page: opened in the browser until the process is stopped,
  * or, with `--no-browser`, for a program that shows the page itself and ends the bot with its
  * input.
  */
object Serving:

  /** What the serving uses of its process.
    *
    * @param in
    *   its standard input, read only without a browser
    * @param out
    *   its standard output, which only the address goes to, and only without a browser
    * @param browse
    *   opens an address in the browser
    * @param atExit
    *   has a function run when the process is stopped
    */
  final case class Surroundings(
      in: InputStream,
      out: PrintStream,
      browse: URI => Unit,
      atExit: (() => Unit) => Unit
  )

  object Surroundings:

    /** Those of this process; that the browser could not be opened goes to `tell`. */
    def ofProcess(tell: String => Unit): Surroundings =
      Surroundings(
        System.in,
        System.out,
        Browser.desktop(tell),
        end => Runtime.getRuntime.addShutdownHook(Thread(() => end()))
      )

  /** What is served: a [[Server]], or one with work of its own to end. */
  trait Served:
    def stop(): Unit

  /** Starts a server with `start`, which is given what opens its address, and serves until the
    * process is stopped or, without a `browser`, the input ends. Then the server is stopped and
    * `close` run, once. Gives whether it was the input that ended; when not, the process is ending
    * by itself.
    */
  def run(browser: Boolean, surroundings: Surroundings, close: () => Unit)(
      start: (URI => Unit) => Served
  ): Boolean = run(browser, surroundings, untilClosed, close)(start)

  /** [[run]] with `read` for the input, which it reads to its end, instead of passing over it. */
  def run(
      browser: Boolean,
      surroundings: Surroundings,
      read: InputStream => Unit,
      close: () => Unit
  )(start: (URI => Unit) => Served): Boolean =
    val server =
      start(if browser then surroundings.browse else address => print(surroundings.out, address))
    val end = End(() =>
      try server.stop()
      finally close()
    )
    surroundings.atExit(() => end.now())
    if browser then end.await()
    else
      read(surroundings.in)
      end.now()
    !browser

  /** The end of a serving, which its input and its process may both bring. */
  private final class End(act: () => Unit):
    private val begun = AtomicBoolean(false)
    private val over = CountDownLatch(1)

    /** Ends it, or waits until it has ended when that has begun. */
    def now(): Unit =
      if begun.compareAndSet(false, true) then
        try act()
        finally over.countDown()
      else await()

    def await(): Unit = over.await()

  /** Prints the address alone on its line. A `PrintStream` keeps a failed write to itself. */
  private def print(out: PrintStream, address: URI): Unit =
    out.print(s"${address.toString}\n")
    if out.checkError() then throw IOException("the address was not written")

  /** Reads `in` to its end, whatever it holds; an input that cannot be read has ended. */
  def untilClosed(in: InputStream): Unit =
    try in.transferTo(OutputStream.nullOutputStream): Unit
    catch case _: IOException => ()
