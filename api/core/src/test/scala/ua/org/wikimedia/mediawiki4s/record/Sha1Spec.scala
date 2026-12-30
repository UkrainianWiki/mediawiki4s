package ua.org.wikimedia.mediawiki4s.record

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class Sha1Spec extends AnyFlatSpec with Matchers:

  // the hash of empty text, as MediaWiki stores it
  private val hex = "da39a3ee5e6b4b0d3255bfef95601890afd80709"
  private val base36 = "phoiac9h4m842xq45sp7s6u21eteeq1"

  "Sha1" should "hold one form for both encodings" in {
    Sha1.fromBase36(base36).map(_.hex) shouldBe Some(hex)
    Sha1.fromHex("DA39A3EE5E6B4B0D3255BFEF95601890AFD80709").map(_.base36) shouldBe Some(base36)
    Sha1.fromHex(hex) shouldBe Sha1.fromBase36(base36)
  }

  it should "pad short values" in {
    Sha1.fromBase36("1").map(_.hex) shouldBe Some("0" * 39 + "1")
    Sha1.fromHex("0" * 39 + "1").map(_.base36) shouldBe Some("0" * 30 + "1")
  }

  it should "refuse what is not a hash" in {
    Sha1.fromHex("da39") shouldBe None
    Sha1.fromHex("z" * 40) shouldBe None
    Sha1.fromBase36("") shouldBe None
    Sha1.fromBase36("a" * 32) shouldBe None
    Sha1.fromBase36("ABC") shouldBe None
    Sha1.fromBase36("z" * 31) shouldBe None // above 160 bits
  }
