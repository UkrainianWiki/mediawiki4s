package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.io.IOException
import java.net.{BindException, URI}
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.UTF_8
import java.util.concurrent.{ExecutorService, Executors}

import scala.util.control.NonFatal

import org.eclipse.jetty.http.{HttpHeader, HttpHeaderValue}
import org.eclipse.jetty.server.*
import org.eclipse.jetty.util.Callback
import org.eclipse.jetty.util.thread.QueuedThreadPool

/** An HTTP server for the API of a wiki, at [[address]] and at any other path that ends in
  * `/api.php`, listening until [[stop]].
  */
final class ApiServer private (
    http: Server,
    requests: ExecutorService,
    workers: Workers,
    host: String,
    port: Int
):

  val address: URI =
    URI("http", None.orNull, host, port, "/w/api.php", None.orNull, None.orNull)

  /** Stops listening at once and interrupts what is being answered. */
  def stop(): Unit =
    workers.stop()
    requests.shutdownNow(): Unit
    http.stop()

object ApiServer:

  /** The most bytes that a request may send. */
  val MostBody: Int = 8 << 20

  /** The most bytes of the first lines of a request, its address among them. */
  private val MostHeaders = 32 << 10
  private val MostConnections = 1000

  /** Listens as `options` tell; a port that is taken throws a `BindException`. What of `answers`
    * fails is answered by an error without its text, and given to `failed`.
    */
  def start(answers: Answers, options: ServerOptions, failed: Throwable => Unit): ApiServer =
    val requests = Executors.newVirtualThreadPerTaskExecutor()
    val threads = QueuedThreadPool()
    threads.setName("wikitext-http")
    threads.setVirtualThreadsExecutor(requests)
    val http = Server(threads)
    val connector = ServerConnector(http, HttpConnectionFactory(configuration))
    connector.setHost(options.address)
    connector.setPort(options.port)
    connector.setIdleTimeout(options.idle.toMillis)
    http.addConnector(connector)
    http.addBean(NetworkConnectionLimit(MostConnections, connector)): Unit
    val workers = Workers(options.atOnce, options.waiting, options.within)
    try
      connector.open()
      val handler = Requests(answers, workers, options, connector.getLocalPort, failed)
      http.setHandler(Answering(handler))
      http.start()
      new ApiServer(http, requests, workers, options.address, connector.getLocalPort)
    catch
      case NonFatal(error) =>
        workers.stop()
        requests.shutdownNow(): Unit
        http.stop()
        throw bindingOf(error)

  /** Jetty wraps what the system says of a port. */
  private def bindingOf(error: Throwable): Throwable = error match
    case wrapped: IOException =>
      wrapped.getCause match
        case taken: BindException => taken
        case _                    => wrapped
    case other => other

  private def configuration: HttpConfiguration =
    val settings = HttpConfiguration()
    settings.setSendServerVersion(false)
    settings.setRequestHeaderSize(MostHeaders)
    settings

  final private class Answering(requests: Requests) extends Handler.Abstract:
    override def handle(request: Request, response: Response, done: Callback): Boolean =
      val reply = requests.answer(Asked.of(request))
      response.setStatus(reply.status)
      reply.headers.foreach((name, value) => response.getHeaders.put(name, value): Unit)
      // Jetty closes the connection after an answer to a request whose body has not come whole, but
      // does not say so: a client would send its next request there, and lose it.
      if !request.consumeAvailable() then
        response.getHeaders.put(HttpHeader.CONNECTION, HttpHeaderValue.CLOSE): Unit
      response.write(true, ByteBuffer.wrap(reply.body.getBytes(UTF_8)), done)
      true
