package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.IOException
import java.net.{InetAddress, InetSocketAddress}
import java.util.concurrent.CountDownLatch

import scala.concurrent.duration.DurationInt

import com.sun.net.httpserver.HttpServer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.{DefaultSyncBackend, UriContext}
import sttp.client4.testing.{BackendStub, ResponseStub}
import sttp.model.{HeaderNames, StatusCode}
import ua.org.wikimedia.mediawiki4s.UserAgent

class HttpFetchSpec extends AnyFlatSpec with Matchers:

  private val agent = UserAgent("ExampleBot/1.0 (https://example.org)")
  private val address = uri"https://example.org/logo.png"

  "bytes" should "send the User-Agent and give the body" in {
    val backend = BackendStub.synchronous
      .whenRequestMatches(_.header(HeaderNames.UserAgent).contains(agent.value))
      .thenRespondAdjust("png")
    HttpFetch(backend, agent).bytes(address).toVector shouldBe "png".getBytes.toVector
  }

  it should "throw for an answer that is not a success, naming the address" in {
    val backend = BackendStub.synchronous.whenAnyRequest
      .thenRespond(ResponseStub.adjust("gone", StatusCode.NotFound))
    val error = intercept[IOException](HttpFetch(backend, agent).bytes(address))
    error.getMessage should (include("https://example.org/logo.png") and include("404"))
  }

  it should "give up on a body that stops coming, naming the address" in {
    val release = CountDownLatch(1)
    val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress, 0), 0)
    server.createContext(
      "/",
      exchange =>
        exchange.sendResponseHeaders(200, 0)
        exchange.getResponseBody.write("png".getBytes)
        exchange.getResponseBody.flush()
        release.await()
        exchange.close()
    )
    server.start()
    val backend = DefaultSyncBackend()
    try
      val stalled = uri"http://localhost:${server.getAddress.getPort}/logo.png"
      val error = intercept[IOException](HttpFetch(backend, agent, 500.millis).bytes(stalled))
      error.getMessage should include(stalled.toString)
    finally
      release.countDown()
      backend.close()
      server.stop(0)
  }
