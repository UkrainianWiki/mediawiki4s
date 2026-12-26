package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.*
import ua.org.wikimedia.mediawiki4s.{ApiMessage, UserAgent}
import ua.org.wikimedia.mediawiki4s.cli.UsageError

class BotConfigSpec extends AnyFlatSpec with Matchers:

  private val contact = UserAgent("ExampleBot/1.0 (https://example.org/ExampleBot)")

  "BotConfig" should "print only the code and module of a warning" in {
    val printed = Vector.newBuilder[String]
    val config =
      BotConfig.forSite(Site("local", uri"http://localhost:8080/api.php"), contact, printed += _)
    config.onWarning(ApiMessage("x", "1 Example Street", Some("query"), ujson.Null))
    config.dryRun shouldBe false
    printed.result() shouldBe Vector("warning x from query")
  }

  it should "name the project's page as a tool's contact unless the environment names another" in {
    val project =
      UserAgent("mediawiki4s-example/0.1 (https://github.com/UkrainianWiki/mediawiki4s)")
    BotConfig.userAgent("example", Map.empty) shouldBe project
    BotConfig.userAgent("example", Map("MEDIAWIKI4S_USER_AGENT" -> " ")) shouldBe project
    project.hasContact shouldBe true
    for own <- Vector(contact.value, "ExampleBot/1.0", UserAgent.Default.value) do
      BotConfig.userAgent("example", Map("MEDIAWIKI4S_USER_AGENT" -> own)) shouldBe UserAgent(own)
  }

  it should "refuse a Wikimedia host without an operator contact" in {
    val site = Site.wikimedia("examplewiki", "https://xx.wikipedia.org")
    site.endpoint.toString shouldBe "https://xx.wikipedia.org/w/api.php"
    val refused = intercept[UsageError](BotConfig.forSite(site, UserAgent.Default, _ => ()))
    refused.getMessage shouldBe "set MEDIAWIKI4S_USER_AGENT with an operator contact"
    noException should be thrownBy BotConfig.forSite(site, contact, _ => ())
    noException should be thrownBy
      BotConfig.forSite(
        Site("local", uri"http://localhost:8080/api.php"),
        UserAgent.Default,
        _ => ()
      )
  }

  it should "withhold a warning's code or module that is not a plain identifier" in {
    val printed = Vector.newBuilder[String]
    val config =
      BotConfig.forSite(Site("local", uri"http://localhost:8080/api.php"), contact, printed += _)
    config.onWarning(ApiMessage("x 1 Example Street", "text", Some("query"), ujson.Null))
    config.onWarning(ApiMessage("x", "text", Some("1 Example Street"), ujson.Null))
    printed.result() shouldBe Vector("warning withheld from query", "warning x from withheld")
  }
