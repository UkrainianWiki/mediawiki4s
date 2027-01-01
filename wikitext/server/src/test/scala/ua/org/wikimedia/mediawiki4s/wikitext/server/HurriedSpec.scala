package ua.org.wikimedia.mediawiki4s.wikitext.server

import java.net.InetSocketAddress
import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}

import scala.concurrent.duration.*

import com.sun.net.httpserver.HttpServer
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.{ResponseStub, SyncBackendStub}
import sttp.client4.{DefaultSyncBackend, SttpClientException, UriContext, basicRequest}

class HurriedSpec extends AnyFlatSpec with Matchers:

  import HurriedSpec.*

  "A request to a wiki that a page can do without" should "not wait long" in:
    val stub = SyncBackendStub
      .whenRequestMatches(_.options.readTimeout == 10.seconds)
      .thenRespondAdjust("in time")
      .whenAnyRequest
      .thenRespondAdjust("late")
    val request = basicRequest.get(uri"https://example.org")
    request.send(stub).body shouldBe Right("late")
    request.send(Hurried(stub, 10.seconds)).body shouldBe Right("in time")

  it should "not wait for the rest of an answer that has begun" in:
    val goOn = CountDownLatch(1)
    val stalling = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    // No virtual threads: the JDK's server blocks inside `synchronized`, which holds a carrier on 21
    stalling.setExecutor(Executors.newThreadPerTaskExecutor(Thread.ofPlatform.daemon.factory))
    stalling.createContext(
      "/",
      exchange =>
        exchange.sendResponseHeaders(200, 4)
        exchange.getResponseBody.write("ab".getBytes)
        exchange.getResponseBody.flush()
        goOn.await(Stalled.toSeconds, TimeUnit.SECONDS): Unit
        exchange.getResponseBody.write("cd".getBytes)
        exchange.close()
    )
    stalling.start()
    try
      val hurried = Hurried(DefaultSyncBackend(), 200.millis)
      val address = uri"http://127.0.0.1:${stalling.getAddress.getPort}/"
      a[SttpClientException.TimeoutException] should be thrownBy
        basicRequest.get(address).send(hurried)
      goOn.countDown()
      basicRequest.get(address).send(Hurried(DefaultSyncBackend(), 10.seconds)).body shouldBe
        Right("abcd")
    finally stalling.stop(0)

  it should "fail as it does without hurry, and end with the page that needs it" in:
    val failing = SyncBackendStub.whenAnyRequest.thenThrow(IllegalStateException("x"))
    val request = basicRequest.get(uri"https://example.org")
    an[IllegalStateException] should be thrownBy request.send(Hurried(failing, 10.seconds))
    val waiting = SyncBackendStub.whenRequestMatchesPartial:
      case _ =>
        CountDownLatch(1).await()
        ResponseStub.adjust("late")
    Thread.currentThread().interrupt()
    try an[InterruptedException] should be thrownBy request.send(Hurried(waiting, 10.seconds))
    finally Thread.interrupted(): Unit

private object HurriedSpec:

  private val Stalled = 5.seconds
