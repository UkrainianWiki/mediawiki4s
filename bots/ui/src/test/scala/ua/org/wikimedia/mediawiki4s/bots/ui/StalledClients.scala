package ua.org.wikimedia.mediawiki4s.bots.ui

import java.net.Socket
import java.nio.charset.StandardCharsets.ISO_8859_1
import java.util.concurrent.{CountDownLatch, TimeUnit}

/** Clients that send the beginning of a request and then nothing, as a browser does whose computer
  * is asleep. The JDK's server reads inside `synchronized`, where a virtual thread that waits holds
  * its carrier on Java 21 to 23.
  */
private object StalledClients:

  private val PatienceSeconds = 10L
  private val SettleMillis = 500L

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
