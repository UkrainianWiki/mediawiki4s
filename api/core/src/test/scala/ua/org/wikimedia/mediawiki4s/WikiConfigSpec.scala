package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.RetryPolicy
import scala.concurrent.duration.*

class WikiConfigSpec extends AnyFlatSpec with Matchers:

  private val agent = "ExampleBot/1.0 (https://example.org/ExampleBot)"

  "UserAgent.Default" should "name the project page and no contact" in {
    UserAgent.Default.value should startWith("mediawiki4s/")
    UserAgent.Default.value should include("/mediawiki4s)")
    UserAgent.Default.value should not include "@"
    UserAgent.Default.hasContact shouldBe false
  }

  "UserAgent.from" should "prefer a MEDIAWIKI4S_USER_AGENT that is not blank" in {
    UserAgent.from(Map("MEDIAWIKI4S_USER_AGENT" -> agent)) shouldBe UserAgent(agent)
    UserAgent.from(Map("MEDIAWIKI4S_USER_AGENT" -> "  ")) shouldBe UserAgent.Default
    UserAgent.from(Map.empty) shouldBe UserAgent.Default
  }

  "hasContact" should "need a contact, not just another name" in {
    UserAgent(agent).hasContact shouldBe true
    UserAgent("ExampleBot/1.0 (bot@example.org)").hasContact shouldBe true
    UserAgent("ExampleBot/1.0").hasContact shouldBe false
  }

  "WikiConfig.forHost" should "derive the endpoint and carry the spec's defaults" in {
    val c = WikiConfig.forHost("example.org")
    c.endpoint.toString shouldBe "https://example.org/w/api.php"
    (c.maxLag, c.maxConcurrent, c.writeInterval, c.dryRun) shouldBe (Some(5), 1, 10.seconds, false)
    c.retry shouldBe RetryPolicy(10, 5.seconds, 120.seconds, 5.seconds)
    c.readTimeout shouldBe 1.minute
  }

  "WikiConfig" should "reject maxConcurrent outside 1 to 3" in {
    val c = WikiConfig.forHost("example.org")
    an[IllegalArgumentException] should be thrownBy c.copy(maxConcurrent = 0)
    an[IllegalArgumentException] should be thrownBy c.copy(maxConcurrent = 4)
  }

  it should "reject a readTimeout that is not positive" in {
    val c = WikiConfig.forHost("example.org")
    an[IllegalArgumentException] should be thrownBy c.copy(readTimeout = 0.seconds)
    an[IllegalArgumentException] should be thrownBy c.copy(readTimeout = (-1).second)
  }

  "isWikimediaHost" should "match the listed domains and their subdomains only" in {
    for h <- Seq("uk.wikipedia.org", "commons.wikimedia.org", "www.wikidata.org", "mediawiki.org")
    do WikiConfig.isWikimediaHost(h) shouldBe true
    for h <- Seq("example.org", "notwikipedia.org", "wikipedia.org.example.org")
    do WikiConfig.isWikimediaHost(h) shouldBe false
  }
