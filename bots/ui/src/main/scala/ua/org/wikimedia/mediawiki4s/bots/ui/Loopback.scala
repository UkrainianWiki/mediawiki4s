package ua.org.wikimedia.mediawiki4s.bots.ui

import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.{ExecutorService, Executors, LinkedBlockingQueue, TimeoutException}

import scala.concurrent.duration.*
import scala.util.control.NonFatal

import org.eclipse.jetty.http.UriCompliance
import org.eclipse.jetty.io.Content
import org.eclipse.jetty.server.{
  Request as JettyRequest,
  Response as JettyResponse,
  Server as JettyServer,
  *
}
import org.eclipse.jetty.util.Callback
import org.eclipse.jetty.util.thread.{QueuedThreadPool, ScheduledExecutorScheduler}

/** Jetty on 127.0.0.1, at a port the system picks, listening until [[stop]]: what [[Server]] and
  * [[RedirectListener]] are made of.
  */
final private[ui] class Loopback private (
    http: JettyServer,
    requests: ExecutorService,
    val port: Int
):

  /** Stops listening at once and closes every connection. A request in work is not waited for. */
  def stop(): Unit =
    // Jetty waits for its own threads: an interrupt ends that wait, and is the caller's to see.
    try http.stop()
    catch case _: InterruptedException => Thread.currentThread.interrupt()
    finally requests.shutdown()

private[ui] object Loopback:

  val Host: String = "127.0.0.1"

  /** How long a client may send nothing of a request it has begun, take nothing of its answer or
    * leave its connection unused, before it is let go.
    */
  val Idle: FiniteDuration = 30.seconds

  private val AnyPort = 0

  /** The most bytes of a request's first lines: a browser sends 127.0.0.1's cookies of every port.
    */
  private val MostHeaders = 32 << 10
  private val TimedOut = 408

  /** Jetty's own numbers for its threads. */
  private val MostThreads = 200
  private val KeptThreads = 8

  /** The token is in every address: nothing is to store a page or pass its address on. */
  private val Headers = Vector(
    "Cache-Control" -> "no-store",
    "X-Content-Type-Options" -> "nosniff",
    "Referrer-Policy" -> "no-referrer"
  )

  /** Listens and gives each request to what `answering` makes of the port, on a thread of its own.
    * One whose answer fails is closed.
    */
  def start(idle: FiniteDuration)(answering: Int => Exchange => Unit): Loopback =
    val requests = requestThreads()
    val threads = connectionThreads()
    val timer = ScheduledExecutorScheduler("page-server-timer", true)
    val http = JettyServer(threads, timer, None.orNull)
    val connector = ServerConnector(http, HttpConnectionFactory(configuration))
    connector.setHost(Host)
    connector.setPort(AnyPort)
    connector.setIdleTimeout(idle.toMillis)
    http.addConnector(connector)
    http.setErrorHandler(Unread)
    try
      connector.open()
      val port = connector.getLocalPort
      http.setHandler(Answering(requests, answering(port)))
      http.start()
      new Loopback(http, requests, port)
    catch
      case NonFatal(error) =>
        connector.close()
        http.stop()
        requests.shutdown()
        throw error

  /** A thread for each request, of the system and not virtual: what answers may wait inside
    * `synchronized`, as [[SignIn]] does, where a virtual thread holds a carrier on Java 21 to 23
    * and may so hold up the bot's own virtual threads, its count and every time limit among them.
    */
  private def requestThreads(): ExecutorService =
    Executors.newThreadPerTaskExecutor(Thread.ofPlatform.daemon.name("request-", 0).factory)

  /** Jetty's own few threads, which read and write and never wait. Not with Jetty's own queue: to
    * lay it out in memory that asks Java's management classes, which slow the start and put a
    * library beside a native executable, which must be one file.
    */
  private def connectionThreads(): QueuedThreadPool =
    val threads = QueuedThreadPool(MostThreads, KeptThreads, LinkedBlockingQueue[Runnable]())
    threads.setName("page-server")
    threads.setDaemon(true)
    threads

  /** Any path is let through, for [[Guard]] to judge: Jetty by itself refuses a `%2F` in one. */
  private def configuration: HttpConfiguration =
    val settings = HttpConfiguration()
    settings.setSendServerVersion(false)
    settings.setRequestHeaderSize(MostHeaders)
    settings.setUriCompliance(UriCompliance.UNSAFE)
    settings

  /** A request and the way to answer it. Each part is as it came: nothing is decoded. */
  final class Exchange private[Loopback] (request: JettyRequest, response: JettyResponse):
    val method: String = request.getMethod
    val rawPath: String = Option(request.getHttpURI.getPath).getOrElse("")
    val rawQuery: Option[String] = Option(request.getHttpURI.getQuery)

    def header(name: String): Option[String] = Option(request.getHeaders.get(name))

    /** The first `most` bytes of the body, or 408 when the client stops sending it. */
    def body(most: Int): Either[Response, Array[Byte]] =
      try
        val bytes = new Array[Byte](most)
        // Into an array: the other `readNBytes` asks once more for 0 bytes, for which Jetty waits.
        val read = Content.Source.asInputStream(request).readNBytes(bytes, 0, most)
        Right(bytes.take(read))
      catch
        case late: IOException if late.getCause.isInstanceOf[TimeoutException] =>
          Left(Response.refused(TimedOut, "the rest of the request did not come"))

    /** Sends the answer, and returns once it is sent. */
    def send(answer: Response): Unit =
      put(response, answer)
      Content.Sink.write(response, true, ByteBuffer.wrap(answer.body))

  private def put(response: JettyResponse, answer: Response): Unit =
    response.setStatus(answer.status)
    val own = Headers ++ answer.headers :+ ("Content-Type" -> answer.contentType)
    own.foreach((name, value) => response.getHeaders.put(name, value): Unit)

  /** Hands a request over to a thread of its own, so that Jetty's few never wait. */
  final private class Answering(requests: ExecutorService, answer: Exchange => Unit)
      extends Handler.Abstract.NonBlocking:
    override def handle(request: JettyRequest, response: JettyResponse, done: Callback): Boolean =
      requests.execute { () =>
        try
          answer(Exchange(request, response))
          done.succeeded()
        catch case error: Throwable => done.failed(error)
      }
      true

  /** The answer to what is no request to read, or whose answer failed: nothing of why. */
  private object Unread extends JettyRequest.Handler:
    override def handle(request: JettyRequest, response: JettyResponse, done: Callback): Boolean =
      val answer = Response.refused(response.getStatus, "the bot could not read this request")
      put(response, answer)
      response.write(true, ByteBuffer.wrap(answer.body), done)
      true
