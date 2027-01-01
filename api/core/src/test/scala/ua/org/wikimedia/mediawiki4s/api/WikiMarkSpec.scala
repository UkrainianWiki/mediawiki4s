package ua.org.wikimedia.mediawiki4s.api

import org.scalatest.EitherValues
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.UriContext

class WikiMarkSpec extends AnyFlatSpec with Matchers with EitherValues:

  private val one = uri"https://example.org/w/api.php"
  private val mark = WikiMark(one)
  private val other = WikiMark(uri"https://de.example.org/w/api.php")
  private val position = Continuation(Map("apcontinue" -> "B", "continue" -> "-||"))

  "canonical" should "give the spellings of one address as one" in {
    for spelling <- Seq(
        uri"HTTPS://Example.ORG/w/api.php",
        uri"https://example.org:443/w/api.php",
        uri"https://example.org/w/api.php#x",
        uri"https://ExampleUser:Zq9@example.org/w/api.php"
      )
    do withClue(spelling)(WikiMark.canonical(spelling) shouldBe one)
    WikiMark.canonical(uri"http://localhost:80/api.php") shouldBe uri"http://localhost/api.php"
  }

  it should "keep other addresses apart" in {
    val others = Seq(
      uri"http://example.org/w/api.php",
      uri"https://example.org:8443/w/api.php",
      uri"https://example.org/api.php",
      uri"https://de.example.org/w/api.php"
    ).map(WikiMark.canonical)
    (one +: others).distinct should have size 5
  }

  "marked" should "add the address under the key, and nothing else" in {
    mark.marked(position).params shouldBe
      position.params + ("mediawiki4s-wiki" -> "https://example.org/w/api.php")
  }

  "without" should "take the key out, whichever wiki it names" in {
    WikiMark.without(other.marked(position)) shouldBe position
    WikiMark.without(position) shouldBe position
  }

  "opened" should "take its own mark off" in {
    mark.opened(mark.marked(position)) shouldBe Right(position)
  }

  it should "take a continuation without a mark as it is" in {
    mark.opened(position) shouldBe Right(position)
  }

  it should "refuse another wiki's, naming the key and both addresses" in {
    mark.opened(other.marked(position)).left.value.getMessage should (
      include("mediawiki4s-wiki") and include("https://example.org/w/api.php") and
        include("https://de.example.org/w/api.php")
    )
  }

  it should "show no user name or password of an endpoint" in {
    val secret = WikiMark(uri"https://ExampleUser:Zq9@example.org/w/api.php")
    val token = secret.marked(position)
    val texts = Seq(
      token.params.toString,
      other.opened(token).left.value.getMessage,
      secret.opened(other.marked(position)).left.value.getMessage
    )
    for text <- texts do text should (not include "ExampleUser" and not include "Zq9")
  }
