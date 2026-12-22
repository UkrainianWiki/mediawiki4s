package ua.org.wikimedia.mediawiki4s.bots.popular.cards

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class FontMeasureSpec extends AnyFlatSpec with Matchers:

  private val face = Look.Codex.regular

  private def measure = FontMeasure(TestFonts.require())

  // Whole, half and fitted sizes; a fitted size has as many decimals as a card's font-size.
  private val CardSizes = Vector(12.0, 13.5, 22.18, 24.0, 31.337, 57.97, 60.0)
  private val Shown = 20
  private val EmSize = 1000.0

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

  it should "measure every character of the Basic Multilingual Plane as the JDK does, but those left out" in {
    // The shaping FontMeasure does not follow (Shaping): each range differs from the JDK in some face.
    val decomposed = Vector(
      0x013f to 0x0140,
      0x0149 to 0x0149,
      0x01c4 to 0x01c4,
      0x01c6 to 0x01cc,
      0x01f1 to 0x01f1,
      0x01f3 to 0x01f3,
      0x0340 to 0x0341,
      0x0343 to 0x0344,
      0x0374 to 0x0374,
      0x037e to 0x037e,
      0x0385 to 0x0385,
      0x0387 to 0x0387,
      0x038f to 0x038f,
      0x0476 to 0x0477,
      0x1f68 to 0x1f68,
      0x1f6a to 0x1f6a,
      0x1f6c to 0x1f6c,
      0x1fed to 0x1fef,
      0x1ffa to 0x1ffb,
      0x1ffd to 0x1ffd,
      0x219a to 0x219b,
      0x21ae to 0x21ae,
      0x2249 to 0x2249,
      0x2260 to 0x2260,
      0x226e to 0x2271,
      0xfb01 to 0xfb02
    )
    val otherScripts = Vector(0x0e33 to 0x0e33, 0x0eb3 to 0x0eb3, 0x17b6 to 0x17d3)
    val leftOut = (decomposed ++ otherScripts).flatten.toSet
    val fonts = TestFonts.require()
    val mine = FontMeasure(fonts)
    val awt = AwtMeasure(fonts)
    val characters = ((0x20 to 0xffff) ++ (0x1d173 to 0x1d17a) ++ (0xe0000 to 0xe0fff))
      .filter(codePoint =>
        !(Character.MIN_SURROGATE.toInt to Character.MAX_SURROGATE.toInt).contains(codePoint) &&
          Character.getType(codePoint) != Character.CONTROL
      )
    val wrong = fonts.keySet.flatMap { face =>
      characters.filter { codePoint =>
        val text = String(Character.toChars(codePoint))
        mine.width(text, face, EmSize) != awt.width(text, face, EmSize)
      }
    }
    (wrong -- leftOut).toVector.sorted.map(Integer.toHexString) shouldBe empty
    (leftOut -- wrong).toVector.sorted.map(Integer.toHexString) shouldBe empty
  }

  it should "measure a letter and a combining mark apart, where the JDK composes them (a known gap)" in {
    // HarfBuzz composes i and U+0302 into î, which Noto Sans kerns with a closing bracket. The
    // measurer does not compose: the desktop design's known gaps. Fails once it does.
    val fonts = TestFonts.require()
    val mine = FontMeasure(fonts)
    val awt = AwtMeasure(fonts)
    val face = Look.Codex.regular
    val text = "i\u0302)"
    awt.width(text, face, EmSize) - mine.width(text, face, EmSize) shouldBe 50.0
    mine.width("\u00ee)", face, EmSize) shouldBe awt.width(text, face, EmSize)
  }

  it should "kern a pair across a default ignorable, as the JDK's bundled HarfBuzz does" in {
    // A JDK built on a Linux distribution's HarfBuzz may stop the pair at the Mongolian variation
    // selectors and the tag characters, so these are not compared with the JDK that runs the spec.
    val fonts = TestFonts.require()
    val mine = FontMeasure(fonts)
    val between = Vector(0x034f, 0x180b, 0x180c, 0x180d, 0x180e, 0xe0020, 0xe007f)
    val unlike = for
      face <- fonts.keySet.toVector
      pair <- Vector("AV", "Та")
      codePoint <- between
      text = pair.take(1) + String(Character.toChars(codePoint)) + pair.drop(1)
      if mine.width(text, face, EmSize) != mine.width(pair, face, EmSize)
    yield s"${face.toString} ${Integer.toHexString(codePoint)} $pair"
    unlike shouldBe empty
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
