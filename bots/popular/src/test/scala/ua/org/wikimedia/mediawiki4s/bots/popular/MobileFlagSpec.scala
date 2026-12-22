package ua.org.wikimedia.mediawiki4s.bots.popular

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.pageviews.Views

class MobileFlagSpec extends AnyFlatSpec with Matchers:

  "flags" should "mark a share under below or over above, in whole percents" in {
    MobileFlag.Default.flags(Views(96, 4)) shouldBe true
    MobileFlag.Default.flags(Views(95, 5)) shouldBe false
    MobileFlag.Default.flags(Views(5, 95)) shouldBe false
    MobileFlag.Default.flags(Views(4, 96)) shouldBe true
    MobileFlag(10, 90).flags(Views(92, 8)) shouldBe true
  }

  it should "not mark a share exactly at a cut-off" in {
    MobileFlag(0, 7).flags(Views(93, 7)) shouldBe false
    MobileFlag(29, 100).flags(Views(71, 29)) shouldBe false
    MobileFlag(0, 7).flags(Views(92, 8)) shouldBe true
  }

  it should "mark an article without views, whose share is 0" in {
    MobileFlag(10, 90).flags(Views(0, 0)) shouldBe true
  }
