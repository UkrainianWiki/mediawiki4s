package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.{InetAddress, InetSocketAddress, URI}
import java.security.SecureRandom
import java.util.HexFormat
import java.util.concurrent.{ExecutorService, Executors}

import scala.util.control.NonFatal

import com.sun.net.httpserver.{HttpExchange, HttpServer}

/** A bot's HTTP server, listening until [[stop]]; `address` is the one page to open, its token
  * included.
  */
final class Server private (http: HttpServer, executor: ExecutorService, val address: URI)
    extends Serving.Served:

  /** Stops listening at once and takes no more requests. */
  def stop(): Unit =
    http.stop(0)
    executor.shutdown()

object Server:

  /** A larger body is refused with 413. */
  val MaxBody: Int = 1 << 20

  private val Loopback = "127.0.0.1"
  private val AnyPort = 0
  private val DefaultBacklog = 0
  private val TokenBytes = 16
  private val TooLarge = 413
  private val Failed = 500
  private val NoBody = -1L

  /** The token is in every address: nothing is to store a page or pass its address on. */
  private val Headers = Vector(
    "Cache-Control" -> "no-store",
    "X-Content-Type-Options" -> "nosniff",
    "Referrer-Policy" -> "no-referrer"
  )

  /** Listens on 127.0.0.1 on a port the system picks, a thread per request. The routes are made
    * with the port, which they may need. A handler's failure is answered 500 without its detail and
    * given to `failed`, which tells it where the page cannot.
    */
  def start(routes: Int => Routes, failed: Throwable => Unit): Server =
    val bytes = new Array[Byte](TokenBytes)
    SecureRandom().nextBytes(bytes)
    val token = HexFormat.of.formatHex(bytes)
    val at = InetSocketAddress(InetAddress.getByName(Loopback), AnyPort)
    val http = HttpServer.create(at, DefaultBacklog)
    val port = http.getAddress.getPort
    val guard = Guard(token, port, routes(port))
    val executor = requestThreads()
    http.createContext("/", exchange => handle(guard, failed, exchange))
    http.setExecutor(executor)
    http.start()
    new Server(http, executor, URI.create(s"http://$Loopback:${port.toString}/$token/"))

  /** A thread for each request, of the system and not virtual: the JDK's server reads and writes
    * inside `synchronized`, where a virtual thread that waits for its client holds a carrier on
    * Java 21 to 23. A client that stops in the middle would hold up the bot's own virtual threads,
    * its count and every time limit among them.
    */
  private[ui] def requestThreads(): ExecutorService =
    Executors.newThreadPerTaskExecutor(Thread.ofPlatform.daemon.name("request-", 0).factory)

  private def handle(guard: Guard, failed: Throwable => Unit, exchange: HttpExchange): Unit =
    try
      val response =
        try answer(guard, exchange)
        catch
          // Nothing of the failure goes to the page: its text may hold what a page must not.
          case NonFatal(error) =>
            // A sink that fails costs the page nothing: the answer is sent all the same.
            try failed(error)
            catch case NonFatal(_) => ()
            Response.refused(Failed, "the bot could not answer this request")
      send(exchange, response)
    finally exchange.close()

  /** The guard's answer, which reads the body only once the token, the `Host` and the method are
    * checked: a client without the token is answered without a byte of its body read.
    */
  private def answer(guard: Guard, exchange: HttpExchange): Response =
    guard(
      exchange.getRequestMethod,
      exchange.getRequestURI.getRawPath,
      Option(exchange.getRequestHeaders.getFirst("Host")),
      Option(exchange.getRequestHeaders.getFirst("Content-Type")),
      body(exchange)
    )

  /** The body's bytes, or 413 for one larger than [[MaxBody]]. */
  private def body(exchange: HttpExchange): Either[Response, Vector[Byte]] =
    // One byte more than allowed tells a larger body without reading it whole.
    val bytes = exchange.getRequestBody.readNBytes(MaxBody + 1)
    if bytes.length > MaxBody then
      val why = s"the request is too large: the limit is ${MaxBody.toString} bytes"
      Left(Response.refused(TooLarge, why))
    else Right(bytes.toVector)

  private[ui] def send(exchange: HttpExchange, response: Response): Unit =
    val headers = exchange.getResponseHeaders
    (Headers ++ response.headers).foreach((name, value) => headers.set(name, value))
    headers.set("Content-Type", response.contentType)
    // A length of 0 would mean a chunked body; a HEAD has none.
    if response.body.isEmpty || exchange.getRequestMethod == "HEAD" then
      exchange.sendResponseHeaders(response.status, NoBody)
    else
      exchange.sendResponseHeaders(response.status, response.body.length.toLong)
      exchange.getResponseBody.write(response.body)
