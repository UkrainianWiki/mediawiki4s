package ua.org.wikimedia.mediawiki4s.replicas

import java.io.DataInputStream
import java.net.{InetAddress, ServerSocket, Socket}

import scala.annotation.tailrec
import scala.util.{Try, Using}

/** A server on this machine that takes any login of one client and every setting, and falls silent
  * at the first question: after `rows` rows of its answer, or for 0 before any of it. The
  * connection stays open, as one does whose network is gone.
  */
private[replicas] final class FakeSilentServer(rows: Int) extends AutoCloseable:

  private val listener = ServerSocket(0, 1, InetAddress.getLoopbackAddress)
  Thread.ofVirtual().start(() => Try(serve()): Unit): Unit

  val address: Address = Address("127.0.0.1", listener.getLocalPort, "ukwiki_p")

  def close(): Unit = listener.close()

  private def serve(): Unit =
    Using.resource(listener.accept()): client =>
      send(client, FakeProtocol.greeting(ssl = false, "mysql_native_password"))
      val input = DataInputStream(client.getInputStream)
      read(input): Unit
      send(client, FakeProtocol.done(2))
      answer(client, input)

  /** Answers until the client is gone, which fails a read. */
  @tailrec
  private def answer(client: Socket, input: DataInputStream): Unit =
    val question = read(input)
    if question.drop(1).toLowerCase.startsWith("set ") then send(client, FakeProtocol.done(1))
    else if rows > 0 then send(client, FakeProtocol.endless(rows))
    answer(client, input)

  private def read(input: DataInputStream): String =
    val head = Array.fill(4)(input.readUnsignedByte())
    String(input.readNBytes(head(0) | head(1) << 8 | head(2) << 16), "UTF-8")

  private def send(client: Socket, bytes: Array[Byte]): Unit = client.getOutputStream.write(bytes)
