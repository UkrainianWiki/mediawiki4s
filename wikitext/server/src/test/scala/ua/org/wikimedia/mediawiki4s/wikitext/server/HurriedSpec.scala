package ua.org.wikimedia.mediawiki4s.wikitext.server

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import sttp.client4.{UriContext, basicRequest}

class HurriedSpec extends AnyFlatSpec with Matchers:

  "A request to a wiki that a page can do without" should "not wait long" in:
    val stub = SyncBackendStub
      .whenRequestMatches(_.options.readTimeout == 10.seconds)
      .thenRespondAdjust("in time")
      .whenAnyRequest
      .thenRespondAdjust("late")
    val request = basicRequest.get(uri"https://example.org")
    request.send(stub).body shouldBe Right("late")
    request.send(Hurried(stub, 10.seconds)).body shouldBe Right("in time")
