package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FontMeasureSpec extends AnyFlatSpec with Matchers:

  private val face = Look.Codex.regular

  private def measure = FontMeasure(TestFonts.require())

  // Whole, half and fitted sizes; a fitted size has as many decimals as a card's font-size.
  private val CardSizes = Vector(12.0, 13.5, 22.18, 24.0, 31.337, 57.97, 60.0)
  private val Shown = 20

  "width" should "equal the JDK's layout for every line of the corpus at the em size" in {
    val fonts = TestFonts.require()
    val mine = FontMeasure(fonts)
    val awt = AwtMeasure(fonts)
    for (face, bytes) <- fonts do
      val em = TestFonts.unitsPerEm(bytes).toDouble
      val wrong =
        KerningCorpus.lines.filter(line => mine.width(line, face, em) != awt.width(line, face, em))
      withClue(s"${face.family} ${face.weight.toString}, ${wrong.size} lines: ")(
        wrong.take(Shown) shouldBe empty
      )
  }

  it should "equal the JDK's layout at the cards' sizes" in {
    val fonts = TestFonts.require()
    val mine = FontMeasure(fonts)
    val awt = AwtMeasure(fonts)
    for
      face <- fonts.keys
      size <- CardSizes
    do
      val wrong =
        KerningCorpus.lines.filter(line =>
          mine.width(line, face, size) != awt.width(line, face, size)
        )
      withClue(s"${face.family} ${face.weight.toString} at $size, ${wrong.size} lines: ")(
        wrong.take(Shown) shouldBe empty
      )
  }

  it should "not kern across a change of script" in {
    val blue = Look.Blue.regular
    val fonts = FontMeasure(TestFonts.require())
    fonts
      .width("АA", blue, 100) shouldBe (fonts.width("А", blue, 100) + fonts.width("A", blue, 100))
    fonts.width("AV", blue, 100) should be < (fonts
      .width("A", blue, 100) + fonts.width("V", blue, 100))
  }

  it should "give 0 for the empty text without a font" in {
    FontMeasure(Map.empty).width("", face, 10) shouldBe 0
  }

  it should "grow with the text and with the size" in {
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
