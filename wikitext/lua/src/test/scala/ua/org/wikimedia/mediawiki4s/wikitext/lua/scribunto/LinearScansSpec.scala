package ua.org.wikimedia.mediawiki4s.wikitext.lua.scribunto

import scala.util.Random

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.wikitext.expand.PhpJson

/** What Scribunto and MediaWiki do by regular expressions that take long on some texts. */
class LinearScansSpec extends AnyFlatSpec with Matchers:

  private val random = Random(20261228)

  private def texts(letters: String): Iterator[String] =
    Iterator
      .continually(String(Array.fill(random.nextInt(12))(letters(random.nextInt(letters.length)))))
      .take(200_000)

  /** `FormatJson::parse` with `TRY_FIXING`. */
  private val LastComma =
    "(?s),([ \\t]*[}\\]][^\"\\r\\n]*(?:[\\r\\n]|\\z)|[ \\t]*[\\r\\n][ \\t\\r\\n]*[}\\]])".r

  "The commas before a bracket" should "go as MediaWiki has them go" in {
    texts(",,,]]} \"\n\r\ta")
      .filter(text => PhpJson.withoutLastCommas(text) != LastComma.replaceAllIn(text, "$1"))
      .toVector shouldBe Vector.empty
  }

  private val Place = "([^\n]*?):([0-9]+): ([^\n]*)\n?".r

  "The place in an error" should "be found as Scribunto finds it" in {
    texts("a::: 12\n")
      .filter: text =>
        val expected = Place.unapplySeq(text).map(parts => (parts(0), parts(1), parts(2)))
        Placed.unapply(text) != expected
      .toVector shouldBe Vector.empty
  }
