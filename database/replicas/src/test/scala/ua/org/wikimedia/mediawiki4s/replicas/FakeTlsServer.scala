package ua.org.wikimedia.mediawiki4s.replicas

import java.io.{ByteArrayOutputStream, DataInputStream, OutputStream}
import java.lang.ProcessBuilder.Redirect
import java.net.{InetAddress, ServerSocket, Socket}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.security.{KeyStore, SecureRandom}
import java.util.concurrent.{FutureTask, TimeUnit}
import javax.net.ssl.{KeyManagerFactory, SSLContext, SSLSocket, TrustManager}

import scala.util.{Try, Using}

/** A server on this machine that speaks the start of MariaDB's protocol: it greets one client, asks
  * for the password in clear, turns to TLS with a certificate of its own that nobody signed, and
  * keeps what it then receives.
  */
private[replicas] final class FakeTlsServer(keys: Path) extends AutoCloseable:

  import FakeTlsServer.*

  private val listener = ServerSocket(0, 1, InetAddress.getByName(Host))
  private val served = FutureTask(() => serve())
  Thread.ofVirtual().start(served): Unit

  val address: Address = Address(Host, listener.getLocalPort, "ukwiki_p")

  /** What came through TLS, once the client has gone; a client that did not ask for TLS fails it.
    */
  def received: String = served.get(WaitSeconds, TimeUnit.SECONDS)

  def close(): Unit = listener.close()

  private def serve(): String =
    Using.resource(listener.accept()): client =>
      client.setSoTimeout(TimeUnit.SECONDS.toMillis(WaitSeconds).toInt)
      client.getOutputStream.write(greeting)
      val request = DataInputStream(client.getInputStream).readNBytes(SslRequestLength)
      require(request.length == SslRequestLength, "the client left before TLS")
      afterHandshake(client)

  private def afterHandshake(client: Socket): String =
    val secure = context(keys).getSocketFactory
      .createSocket(client, Host, client.getPort, true)
      .asInstanceOf[SSLSocket]
    secure.setUseClientMode(false)
    val bytes = Array.ofDim[Byte](1024)
    // A client that refuses the certificate ends the handshake, or the read after it.
    val count = Try(secure.getInputStream.read(bytes)).getOrElse(0)
    String(bytes, 0, count.max(0), UTF_8)

private[replicas] object FakeTlsServer:

  private val Host = "127.0.0.1"
  private val WaitSeconds = 30L
  private val KillSeconds = 5L

  /** The four bytes before a packet and the 32 of a request for TLS. */
  private val SslRequestLength = 36

  /** The password of the made-up key store. */
  val StorePassword = "example"

  /** Makes a key and its certificate for this machine in `file`, with the JDK's own tool, which is
    * stopped when it takes too long. What the tool says is dropped.
    */
  def makeKeys(file: Path): Unit =
    val tool = Path.of(sys.props("java.home"), "bin", "keytool").toString
    val command = Vector(tool, "-genkeypair", "-alias", "example", "-keyalg", "EC") ++
      Vector("-dname", "CN=localhost", "-ext", s"SAN=ip:$Host", "-storetype", "PKCS12") ++
      Vector("-storepass", StorePassword, "-keystore", file.toString)
    val process = ProcessBuilder(command*)
      .redirectOutput(Redirect.DISCARD)
      .redirectError(Redirect.DISCARD)
      .start()
    process.getOutputStream.close()
    val ended = process.waitFor(WaitSeconds, TimeUnit.SECONDS)
    if !ended then
      // Waited for, so that it no longer writes the file when the caller goes on.
      process.destroyForcibly().waitFor(KillSeconds, TimeUnit.SECONDS): Unit
    require(ended, s"keytool did not end within $WaitSeconds s")
    require(process.exitValue() == 0, s"keytool ended with ${process.exitValue()}")

  private def context(keys: Path): SSLContext =
    val store = KeyStore.getInstance("PKCS12")
    Using.resource(Files.newInputStream(keys))(store.load(_, StorePassword.toCharArray))
    val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm)
    managers.init(store, StorePassword.toCharArray)
    val context = SSLContext.getInstance("TLS")
    context.init(managers.getKeyManagers, Array.empty[TrustManager], SecureRandom())
    context

  /** The server's first packet
    * (https://mariadb.com/docs/server/reference/clientserver-protocol/1-connecting/connection).
    */
  private def greeting: Array[Byte] =
    // CLIENT_MYSQL, CONNECT_WITH_DB, PROTOCOL_41, SSL, TRANSACTIONS, SECURE_CONNECTION, PLUGIN_AUTH
    val capabilities = 1 | 8 | 512 | 2048 | 8192 | 32768 | (1 << 19)
    val body = ByteArrayOutputStream()
    body.write(10)
    text(body, "8.0.36")
    body.write(Array[Byte](1, 0, 0, 0))
    body.write(Array.fill[Byte](8)('a'))
    body.write(0)
    short(body, capabilities)
    body.write(45)
    short(body, 2)
    short(body, capabilities >> 16)
    body.write(21)
    body.write(Array.ofDim[Byte](10))
    body.write(Array.fill[Byte](12)('b'))
    body.write(0)
    text(body, "mysql_clear_password")
    Array[Byte](body.size.toByte, 0, 0, 0) ++ body.toByteArray

  private def text(to: OutputStream, value: String): Unit =
    to.write(value.getBytes(UTF_8))
    to.write(0)

  private def short(to: OutputStream, value: Int): Unit =
    to.write(value & 0xff)
    to.write((value >> 8) & 0xff)
