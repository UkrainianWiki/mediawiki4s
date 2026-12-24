package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class OutlineCheckSpec extends AnyFlatSpec with Matchers:

  private lazy val glyphs = FontGlyphs(TestFonts.require())
  private val face = Look.Blue.regular

  private def problem(text: String): Option[String] = OutlineCheck.problem(text, face, glyphs)

  "problem" should "find none in a text the outlines draw as the measurer lays it out" in {
    problem("Найпопулярніші статті 2026: 765 011") shouldBe None
    problem("Zo\u00eb \u2014 caf\u00e9 \u2026") shouldBe None
    problem("") shouldBe None
    // An ignorable is drawn with nothing, by the measurer too.
    problem("a\u200bb\ufe0f") shouldBe None
  }

  it should "refuse a right-to-left character, naming it and the text" in {
    val hebrew = "\u05e9\u05dc\u05d5\u05dd"
    problem(hebrew) shouldBe Some(s"a right-to-left character, U+05E9, in '$hebrew'")
    val arabic = "Ab \u0633\u0644\u0627\u0645"
    problem(arabic) shouldBe Some(s"a right-to-left character, U+0633, in '$arabic'")
    problem("a\u200fb") shouldBe Some("a right-to-left character, U+200F, in 'a\u200fb'")
  }

  it should "refuse a bidi embedding, override or isolate mark, naming it" in {
    for mark <- Vector(0x202a, 0x202b, 0x202c, 0x202d, 0x202e, 0x2066, 0x2067, 0x2068, 0x2069) do
      val text = s"a${Character.toString(mark)}b"
      withClue(f"U+$mark%04X: ") {
        problem(text) shouldBe
          Some(f"a bidi embedding, override or isolate mark, U+$mark%04X, in '$text'")
      }
  }

  it should "refuse a script that needs shaping, naming it" in {
    val devanagari = "\u0928\u092e\u0938\u094d\u0924\u0947"
    problem(devanagari) shouldBe
      Some(s"a character of the Devanagari script, U+0928, in '$devanagari'")
    val thai = "\u0e2a\u0e27\u0e31\u0e2a\u0e14\u0e35"
    problem(thai) shouldBe Some(s"a character of the Thai script, U+0E2A, in '$thai'")
    OutlineCheck.ComplexScripts should contain allOf (
      Character.UnicodeScript.BENGALI,
      Character.UnicodeScript.ARABIC,
      Character.UnicodeScript.KHMER
    )
  }

  it should "refuse a combining mark, which the outlines do not place" in {
    val stressed = "\u0417\u0430\u0301\u043c\u043e\u043a"
    problem(stressed) shouldBe Some(s"a combining mark, U+0301, in '$stressed'")
  }

  it should "refuse a character the face lacks, naming the face's family" in {
    val smile = "Smile \ud83d\ude00"
    problem(smile) shouldBe Some(s"a character Montserrat lacks, U+1F600, in '$smile'")
  }

  "CheckedGlyphs" should "draw as its glyphs do and keep each look's first problem" in {
    val checked = CheckedGlyphs(glyphs)
    checked.outline("Plain", face, 20, 0, 20) shouldBe glyphs.outline("Plain", face, 20, 0, 20)
    checked.width("Plain", face, 20) shouldBe glyphs.width("Plain", face, 20)
    checked.problem(Look.Blue) shouldBe None
    checked.outline("Smile \ud83d\ude00", Look.Blue.bold, 20, 0, 20): Unit
    checked.outline("\u05e9", Look.Blue.bold, 20, 0, 20): Unit
    checked.problem(Look.Blue) shouldBe
      Some("a character Montserrat lacks, U+1F600, in 'Smile \ud83d\ude00'")
    checked.problem(Look.Codex) shouldBe None
  }
