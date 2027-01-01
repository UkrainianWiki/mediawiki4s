package ua.org.wikimedia.mediawiki4s.bots.topics.cli

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class WikiQuestionSpec extends AnyFlatSpec with Matchers:

  "A question" should "keep its address a link and its markup a text" in {
    WikiQuestion("is it? https://example.org/wiki/Talk_page?a=b&c=d#Тема (2026)") shouldBe
      "is it? https://example.org/wiki/Talk_page?a=b&c=d#Тема (2026)"
    WikiQuestion("a || b {{evil}} [[x]] http://example.org/ ok") shouldBe
      "<nowiki>a &#124;&#124; b {{evil}} [[x]] </nowiki>http://example.org/ ok"
    WikiQuestion("one\ntwo") shouldBe "one two"
  }

  it should "end an address before what could change the page" in {
    WikiQuestion("https://example.org/{{evil}}|x") shouldBe
      "https://example.org/<nowiki>{{evil}}&#124;x</nowiki>"
    WikiQuestion("https://example.org/|x") shouldBe "https://example.org/<nowiki/>&#124;x"
    WikiQuestion("https://example.org/''x") shouldBe "https://example.org/<nowiki>''x</nowiki>"
    WikiQuestion("[https://example.org/ x]</nowiki><script>") shouldBe
      "<nowiki>[</nowiki>https://example.org/<nowiki> x]&lt;/nowiki>&lt;script></nowiki>"
  }

  it should "write what a wiki replaces even inside an address as its code" in {
    WikiQuestion("https://example.org/~~~~") shouldBe "https://example.org/%7E%7E%7E%7E"
    WikiQuestion("https://example.org/__NOTOC__") shouldBe
      "https://example.org/%5F%5FNOTOC%5F%5F"
    WikiQuestion("https://example.org/___x_y") shouldBe "https://example.org/%5F%5F%5Fx_y"
  }

  it should "make no link of another scheme" in {
    WikiQuestion("ftp://example.org/") shouldBe "<nowiki>ftp://example.org/</nowiki>"
    WikiQuestion("https://") shouldBe "<nowiki>https://</nowiki>"
  }
