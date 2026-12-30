package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*

class ContainerWikiSpec extends AnyFlatSpec with Matchers:

  "requireLoopback" should "accept only a loopback host" in {
    for endpoint <- Seq(
        uri"http://localhost:8080/api.php",
        uri"http://127.0.0.1:8080/api.php",
        uri"http://[::1]:8080/api.php"
      )
    do ContainerWiki.requireLoopback(endpoint) shouldBe endpoint

    for endpoint <- Seq(
        uri"https://test.wikipedia.org/w/api.php",
        uri"http://localhost.example.org/api.php",
        uri"http://127.0.0.1@example.org/"
      )
    do an[IllegalStateException] should be thrownBy ContainerWiki.requireLoopback(endpoint)
  }
