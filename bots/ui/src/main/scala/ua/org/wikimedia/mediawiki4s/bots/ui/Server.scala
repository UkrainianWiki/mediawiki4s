package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.URI
import java.security.SecureRandom
import java.util.HexFormat

import scala.concurrent.duration.FiniteDuration
import scala.util.control.NonFatal

/** A bot's HTTP server, listening until [[stop]]; `address` is the one page to open, its token
  * included.
  */
final class Server private (http: Loopback, val address: URI) extends Serving.Served:

  /** Stops listening at once and takes no more requests. */
  def stop(): Unit = http.stop()

object Server:

  /** A larger body is refused with 413. */
  val MaxBody: Int = 1 << 20

  private val TokenBytes = 16
  private val TooLarge = 413
  private val Failed = 500

  /** Listens on 127.0.0.1 on a port the system picks, a thread per request. The routes are made
    * with the port, which they may need. A handler's failure is answered 500 without its detail and
    * given to `failed`, which tells it where the page cannot. A client that stops in the middle of
    * a request or of its answer is let go after 30 s.
    */
  def start(routes: Int => Routes, failed: Throwable => Unit): Server =
    start(routes, failed, Loopback.Idle)

  /** [[start]] with another time after which a silent client is let go. */
  private[ui] def start(
      routes: Int => Routes,
      failed: Throwable => Unit,
      idle: FiniteDuration
  ): Server =
    val bytes = new Array[Byte](TokenBytes)
    SecureRandom().nextBytes(bytes)
    val token = HexFormat.of.formatHex(bytes)
    val http = Loopback.start(idle) { port =>
      val guard = Guard(token, port, routes(port))
      exchange => handle(guard, failed, exchange)
    }
    new Server(http, URI.create(s"http://${Loopback.Host}:${http.port.toString}/$token/"))

  private def handle(
      guard: Guard,
      failed: Throwable => Unit,
      exchange: Loopback.Exchange
  ): Unit =
    val response =
      try answer(guard, exchange)
      catch
        // Nothing of the failure goes to the page: its text may hold what a page must not.
        case NonFatal(error) =>
          // A sink that fails costs the page nothing: the answer is sent all the same.
          try failed(error)
          catch case NonFatal(_) => ()
          Response.refused(Failed, "the bot could not answer this request")
    exchange.send(response)

  /** The guard's answer, which reads the body only once the token, the `Host` and the method are
    * checked: a client without the token is answered without a byte of its body read.
    */
  private def answer(guard: Guard, exchange: Loopback.Exchange): Response =
    guard(
      exchange.method,
      exchange.rawPath,
      exchange.header("Host"),
      exchange.header("Content-Type"),
      body(exchange)
    )

  /** The body's bytes, 413 for one larger than [[MaxBody]], or 408 for one that stops coming. */
  private def body(exchange: Loopback.Exchange): Either[Response, Vector[Byte]] =
    // One byte more than allowed tells a larger body without reading it whole.
    exchange.body(MaxBody + 1).flatMap { bytes =>
      val why = s"the request is too large: the limit is ${MaxBody.toString} bytes"
      Either.cond(bytes.length <= MaxBody, bytes.toVector, Response.refused(TooLarge, why))
    }
