package ua.org.wikimedia.mediawiki4s.wikitext.html.highlight

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class LanguagesSpec extends AnyFlatSpec with Matchers:

  "The languages" should "be those of Pygments, in small letters" in {
    Languages.lexer("c") shouldBe Some("c")
    Languages.lexer("C++") shouldBe Some("c++")
    Languages.lexer("ambienttalk/2") shouldBe Some("ambienttalk/2")
    Languages.names.count(name => Languages.lexer(name).contains(name)) shouldBe 927
  }

  they should "have the older names of GeSHi" in {
    Languages.lexer("dcpu16") shouldBe Some("asm")
    Languages.lexer("DCPU16") shouldBe Some("asm")
    Languages.names.count(name => !Languages.lexer(name).contains(name)) shouldBe 59
  }

  they should "not have any other" in {
    for name <- Vector("nosuch", "", " c", "# languages") do
      withClue(s"'$name' ")(Languages.lexer(name) shouldBe None)
  }

  "A letter that is not Latin" should "stay as it is" in {
    // The sign for kelvin is a small `k` in Unicode, and MediaWiki knows Latin letters alone.
    Languages.lexer("\u212aotlin") shouldBe None
    Languages.lexer("Kotlin") shouldBe Some("kotlin")
  }
