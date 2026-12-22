package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import java.io.IOException

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.UriContext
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
