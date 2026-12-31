package ua.org.wikimedia.mediawiki4s.examples

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What a snippet of `wikitext/java/README.md` says that it gives. */
class WikitextFromJavaSpec extends AnyFlatSpec with Matchers:

  "parameters without a name" should "be removed one after another" in {
    WikitextFromJava.removeSeveral() shouldBe "{{Card|3=stone}}"
  }
