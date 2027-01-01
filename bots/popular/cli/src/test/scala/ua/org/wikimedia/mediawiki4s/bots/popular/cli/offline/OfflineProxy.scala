package ua.org.wikimedia.mediawiki4s.bots.popular.cli.offline

import java.io.{IOException, InputStream}
import java.net.{InetAddress, InetSocketAddress, ServerSocket, Socket, SocketException, URLDecoder}
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, Path}
import java.security.{KeyStore, SecureRandom}
import java.util.UUID
import java.util.concurrent.{Executors, ThreadFactory}
import javax.net.ssl.{KeyManagerFactory, SSLContext, TrustManager}

import scala.annotation.tailrec
import scala.jdk.CollectionConverters.*
import scala.util.Using

import com.sun.net.httpserver.{HttpExchange, HttpsConfigurator, HttpsServer}

/** A request as the stand-in reads it: the query and a form's fields together in `params`. */
final case class Asked(
    method: String,
    host: String,
    path: String,
    params: Map[String, String],
    headers: Map[String, String]
)

/** What the stand-in answers; for a `HEAD`, `body` gives only the length. */
final case class Answer(status: Int, headers: Map[String, String], body: Array[Byte])

/** A proxy on the loopback for a program that takes `https.proxyHost`: whichever site is asked, the
  * connection ends at a server here, with a certificate made for the run, which `sites` answers
  * for.
  */
final class OfflineProxy private (
    val sites: OfflineSites,
    server: HttpsServer,
    listener: ServerSocket,
    store: Path,
    password: String
):

  /** The settings that send a program here and have it trust the certificate. */
  val settings: Vector[String] = Vector(
    "https.proxyHost" -> listener.getInetAddress.getHostAddress,
    "https.proxyPort" -> listener.getLocalPort.toString,
    "javax.net.ssl.trustStore" -> store.toString,
    "javax.net.ssl.trustStorePassword" -> password,
    "javax.net.ssl.trustStoreType" -> OfflineProxy.StoreType
  ).map((name, value) => s"-D$name=$value")

  /** The requests asked that `sites` had no answer for. */
  def unanswered: Vector[String] = sites.unanswered

  @tailrec private def accept(): Unit =
    val client =
      try Some(listener.accept())
      catch case _: SocketException => None
    client match
      case None         => ()
      case Some(socket) =>
        OfflineProxy.Threads.newThread(() => tunnel(socket)).start()
        accept()

  /** Joins a `CONNECT` to the server here; the host it names is read from the request inside. */
  private def tunnel(client: Socket): Unit =
    try
      Using.resources(client, Socket(server.getAddress.getAddress, server.getAddress.getPort)) {
        (client, inside) =>
          val head = OfflineProxy.head(client.getInputStream)
          if head.startsWith("CONNECT ") then
            client.getOutputStream.write("HTTP/1.1 200 OK\r\n\r\n".getBytes(ISO_8859_1))
            val back = OfflineProxy.Threads.newThread(() => copy(inside, client))
            back.start()
            copy(client, inside)
            back.join()
          else client.getOutputStream.write("HTTP/1.1 405 No\r\n\r\n".getBytes(ISO_8859_1))
      }
    catch case _: IOException => () // the program went away

  private def copy(from: Socket, to: Socket): Unit =
    try
      from.getInputStream.transferTo(to.getOutputStream)
      to.shutdownOutput()
    catch case _: IOException => ()

object OfflineProxy:

  private val StoreType = "PKCS12"

  /** Platform threads: the JDK's server blocks inside `synchronized`, where Java 21 holds a virtual
    * thread's carrier, and with few cores the answers and the copies that drain them wait for each
    * other.
    */
  private val Threads: ThreadFactory = Thread.ofPlatform.daemon.factory()

  /** The sites a run may ask, in the certificate. */
  private val Names =
    Vector(
      "wikimedia.org",
      "*.wikimedia.org",
      "*.wikipedia.org",
      "*.wikidata.org",
      "*.githubusercontent.com"
    )

  /** Gives `use` a proxy that `sites` answers for, its key store in `folder`. */
  def using[A](sites: OfflineSites, folder: Path)(use: OfflineProxy => A): A =
    val password = UUID.randomUUID.toString
    val store = folder.resolve("offline.p12")
    makeKeys(store, password)
    val loopback = InetAddress.getLoopbackAddress
    val server = HttpsServer.create(InetSocketAddress(loopback, 0), 0)
    server.setHttpsConfigurator(HttpsConfigurator(context(store, password)))
    server.setExecutor(Executors.newCachedThreadPool(Threads))
    server.createContext("/", exchange => respond(sites, exchange))
    server.start()
    val listener = ServerSocket(0, 50, loopback)
    val proxy = OfflineProxy(sites, server, listener, store, password)
    Threads.newThread(() => proxy.accept()).start()
    try use(proxy)
    finally
      sites.release()
      listener.close()
      server.stop(0)

  /** The bytes up to the empty line, read one by one so that none after it is taken. */
  private def head(in: InputStream): String =
    val read = StringBuilder()
    while !read.endsWith("\r\n\r\n") do
      val byte = in.read()
      if byte < 0 then throw IOException("no request")
      read.append(byte.toChar)
    read.toString

  private def makeKeys(store: Path, password: String): Unit =
    val keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString
    val made = ProcessBuilder(
      keytool,
      "-genkeypair",
      "-alias",
      "offline",
      "-keyalg",
      "EC",
      "-dname",
      "CN=offline",
      "-ext",
      Names.map(name => s"dns:$name").mkString("san=", ",", ""),
      "-validity",
      "2",
      "-storetype",
      StoreType,
      "-storepass",
      password,
      "-keystore",
      store.toString
    ).redirectErrorStream(true).start()
    val said = String(made.getInputStream.readAllBytes, UTF_8)
    if made.waitFor() != 0 then throw IllegalStateException(s"no certificate: $said")

  private def context(store: Path, password: String): SSLContext =
    val keys = KeyStore.getInstance(StoreType)
    Using.resource(Files.newInputStream(store))(keys.load(_, password.toCharArray))
    val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm)
    managers.init(keys, password.toCharArray)
    val context = SSLContext.getInstance("TLS")
    context.init(managers.getKeyManagers, Array.empty[TrustManager], SecureRandom())
    context

  private def respond(sites: OfflineSites, exchange: HttpExchange): Unit =
    try
      val headers = exchange.getRequestHeaders.asScala
        .map((name, values) => name.toLowerCase -> values.asScala.mkString(", "))
        .toMap
      val body = String(exchange.getRequestBody.readAllBytes, UTF_8)
      val form =
        if headers.get("content-type").exists(_.contains("form-urlencoded")) then body else ""
      val uri = exchange.getRequestURI
      val asked = Asked(
        exchange.getRequestMethod,
        headers.getOrElse("host", "").takeWhile(_ != ':'),
        uri.getPath,
        fields(Option(uri.getRawQuery).getOrElse("")) ++ fields(form),
        headers
      )
      val answer = sites.answer(asked)
      answer.headers.foreach((name, value) => exchange.getResponseHeaders.set(name, value))
      if asked.method == "HEAD" then
        exchange.getResponseHeaders.set("Content-Length", answer.body.length.toString)
        exchange.sendResponseHeaders(answer.status, -1)
      else
        exchange.sendResponseHeaders(
          answer.status,
          if answer.body.isEmpty then -1 else answer.body.length
        )
        exchange.getResponseBody.write(answer.body)
    finally exchange.close()

  private def fields(encoded: String): Map[String, String] =
    encoded
      .split('&')
      .filter(_.nonEmpty)
      .map { pair =>
        val (name, value) = pair.splitAt(pair.indexOf('=').max(0))
        URLDecoder.decode(name, UTF_8) -> URLDecoder.decode(value.drop(1), UTF_8)
      }
      .toMap
