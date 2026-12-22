package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FontMeasureSpec extends AnyFlatSpec with Matchers:

  private val face = Face("Example Sans", Weight.Regular)

  private def measure =
    assume(SystemFont.bytes.isDefined, "no TrueType font on this host")
    FontMeasure(Map(face -> SystemFont.bytes.get))

  "width" should "grow with the text and with the size" in {
    val fonts = measure
    fonts.width("ab", face, 20) should be > fonts.width("a", face, 20)
    fonts.width("Україна", face, 40) shouldBe (2 * fonts.width("Україна", face, 20) +- 0.02 *
      fonts.width("Україна", face, 40))
  }

  it should "refuse a face it has no font for" in {
    val error = intercept[IllegalArgumentException](
      measure.width("a", Face("Other", Weight.Bold), 10)
    )
    error.getMessage should include("Other")
  }
