package ua.org.wikimedia.mediawiki4s.bots

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SiteSpec extends AnyFlatSpec with Matchers:

  "wikimediaWiki" should "find a Wikimedia wiki's API from its id" in {
    val wiki = Site.wikimediaWiki("xx.wikipedia")
    wiki.id shouldBe "xx.wikipedia"
    wiki.endpoint.toString shouldBe "https://xx.wikipedia.org/w/api.php"
    Site.wikimediaWiki("commons.wikimedia") shouldBe
      Site.wikimedia("commons.wikimedia", "https://commons.wikimedia.org")
  }
