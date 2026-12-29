package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.{InetSocketAddress, URI}
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{ExecutorService, Executors}

import scala.util.control.NonFatal

import com.sun.net.httpserver.{HttpExchange, HttpServer}

/** An HTTP server for the API of a wiki, at [[address]] and at any other path that ends in
  * `/api.php`, listening until [[stop]].
  */
final class ApiServer private (
    http: HttpServer,
    requests: ExecutorService,
    workers: Workers,
    host: String
):

  val address: URI =
    URI("http", None.orNull, host, http.getAddress.getPort, "/w/api.php", None.orNull, None.orNull)

  /** Stops listening at once and interrupts what is being answered. */
  def stop(): Unit =
    http.stop(0)
    requests.shutdownNow(): Unit
    workers.stop()

object ApiServer:

  /** The most bytes that a request may send. */
  val MostBody: Int = 8 << 20

  private val DefaultBacklog = 0

  /** Listens as `options` tell. What of `answers` fails is answered by an error without its text,
    * and given to `failed`.
    */
  def start(answers: Answers, options: ServerOptions, failed: Throwable => Unit): ApiServer =
    val http = HttpServer.create(InetSocketAddress(options.address, options.port), DefaultBacklog)
    val workers = Workers(options.atOnce, options.waiting, options.within)
    val requests = Executors.newVirtualThreadPerTaskExecutor()
    val own = http.getAddress.getPort
    val handler = Requests(answers, workers, options, own, failed)
    http.createContext("/", exchange => respond(handler, exchange))
    http.setExecutor(requests)
    http.start()
    new ApiServer(http, requests, workers, options.address)

  private def respond(handler: Requests, exchange: HttpExchange): Unit =
    try send(exchange, handler.answer(Asked.of(exchange)))
    catch
      // The client is gone: nobody is left to tell.
      case NonFatal(_) => ()
    finally exchange.close()

  private def send(exchange: HttpExchange, reply: Reply): Unit =
    val headers = exchange.getResponseHeaders
    reply.headers.foreach((name, value) => headers.set(name, value))
    val bytes = reply.body.getBytes(UTF_8)
    if bytes.isEmpty || exchange.getRequestMethod == "HEAD" then
      exchange.sendResponseHeaders(reply.status, NoBody)
    else
      exchange.sendResponseHeaders(reply.status, bytes.length.toLong)
      exchange.getResponseBody.write(bytes)

  /** The JDK's sign for an answer without a body. */
  private val NoBody = -1L
