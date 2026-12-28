package ua.org.wikimedia.mediawiki4s.wikitext.expand

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class NoticesSpec extends AnyFlatSpec with Matchers:

  "A message" should "be filled in, each place once" in {
    Notices.filled("$2 $1 $1", "a", "$1") shouldBe "$1 a a"
    Notices.filled("$1 $3 $0 $", "\\$2") shouldBe "\\$2 $3 $0 $"
  }

  it should "take the longest number that has a value" in {
    val twelve = (1 to 12).map(n => s"<$n>")
    Notices.filled("$12", "a", "b") shouldBe "a2"
    Notices.filled("$12 $1", twelve*) shouldBe "<12> <1>"
    Notices.filled("$13", twelve*) shouldBe "<1>3"
  }
