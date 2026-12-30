package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.Socket
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.concurrent.{CountDownLatch, TimeUnit}

import scala.util.Using

/** Clients that send the beginning of a request and then nothing, as a browser does whose computer
  * is asleep. A server that reads inside `synchronized` on a virtual thread, as the JDK's does when
  * given such threads, holds a carrier for each of them on Java 21 to 23.
  */
private object StalledClients:

  private val PatienceSeconds = 10L
  private val SettleMillis = 500L
  private val PatienceMillis = 10000

  /** Whether another virtual thread of the program still runs while there are as many such clients
    * of `server` as carriers, each having sent `beginning`. This thread must be a platform thread.
    */
  def leaveRunning(host: String, port: Int, beginning: String): Boolean =
    val clients = Vector.fill(Runtime.getRuntime.availableProcessors)(Socket(host, port))
    try
      clients.foreach { client =>
        client.getOutputStream.write(beginning.getBytes(ISO_8859_1))
        client.getOutputStream.flush()
      }
      // Nothing tells when the server waits for the rest; too early, the test would only pass.
      Thread.sleep(SettleMillis)
      val ran = CountDownLatch(1)
      Thread.ofVirtual.start(() => ran.countDown())
      ran.await(PatienceSeconds, TimeUnit.SECONDS)
    finally clients.foreach(_.close())

  /** What the server has sent, when it closes the connection, to a client that sent `beginning` and
    * then nothing, and what `meanwhile` gave while that client waited. A server that never lets it
    * go fails with a `SocketTimeoutException`.
    */
  def letGo[A](host: String, port: Int, beginning: String)(meanwhile: => A): (String, A) =
    Using.resource(Socket(host, port)) { client =>
      client.setSoTimeout(PatienceMillis)
      client.getOutputStream.write(beginning.getBytes(ISO_8859_1))
      client.getOutputStream.flush()
      val result = meanwhile
      String(client.getInputStream.readAllBytes, ISO_8859_1) -> result
    }

  /** All that the server answers to `request` before it closes the connection. */
  def answer(host: String, port: Int, request: String): String =
    letGo(host, port, request)(()).head
