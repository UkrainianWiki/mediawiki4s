package ua.org.wikimedia.mediawiki4s.cli.mwx

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class SentValuesSpec extends AnyFlatSpec with Matchers:

  private val Many = 1000000
  private val Stride = 997

  "SentValues" should "add a value once" in {
    val sent = SentValues()
    sent.add(Vector("12")) shouldBe true
    sent.add(Vector("12")) shouldBe false
    sent.add(Vector("Kyiv")) shouldBe true
    sent.add(Vector("Kyiv")) shouldBe false
    sent.size shouldBe 2
  }

  it should "tell apart values that only a lax reading would join" in {
    val sent = SentValues()
    Vector(
      Vector("7"),
      Vector("007"),
      Vector("0"),
      Vector("-0"),
      Vector("a\u001fb"),
      Vector("a", "b"),
      Vector("ab"),
      Vector(""),
      Vector("", ""),
      Vector("Київ"),
      Vector("9223372036854775807")
    ).foreach(values => withClue(values)(sent.add(values) shouldBe true))
    sent.size shouldBe 11
  }

  it should "keep a million ids and as many titles through its growth" in {
    val sent = SentValues()
    (1 to Many).foreach(i => sent.add(Vector(i.toString)) shouldBe true)
    (1 to Many).foreach(i => sent.add(Vector(s"Title $i")) shouldBe true)
    (1 to Many by Stride).foreach(i => sent.add(Vector(i.toString)) shouldBe false)
    (1 to Many by Stride).foreach(i => sent.add(Vector(s"Title $i")) shouldBe false)
    sent.size shouldBe 2 * Many
  }
