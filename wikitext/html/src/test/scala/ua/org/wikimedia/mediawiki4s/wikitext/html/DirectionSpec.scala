package ua.org.wikimedia.mediawiki4s.wikitext.html

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class DirectionSpec extends AnyFlatSpec with Matchers:

  "A language" should "go from the right only when its script does" in:
    Vector("ar", "he", "ms-arab", "yi").map(Direction.of).distinct shouldBe Vector("rtl")
    Vector("uk", "ms", "arab", "ms-").map(Direction.of).distinct shouldBe Vector("ltr")
