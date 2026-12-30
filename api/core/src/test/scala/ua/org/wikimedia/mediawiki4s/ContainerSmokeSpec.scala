package ua.org.wikimedia.mediawiki4s

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.api.ApiRequest
import ua.org.wikimedia.mediawiki4s.api.ParamValue.Multi

class ContainerSmokeSpec extends AnyFlatSpec with Matchers:

  "the container" should "answer as a stock MediaWiki 1.47 named ExampleWiki" taggedAs Container in {
    val g = ContainerWiki
      .wiki()
      .request(ApiRequest("query", "meta" -> Multi(Seq("siteinfo"))))
      .body("query")("general")
    g("sitename").str shouldBe "ExampleWiki"
    g("generator").str should startWith("MediaWiki 1.47")
  }
