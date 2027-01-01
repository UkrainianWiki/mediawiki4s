package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import scala.concurrent.duration.*

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.FileKind
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Soon
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlCases

class FileOptionsSpec extends AnyFlatSpec with Matchers:

  private val words = FileWords(HtmlCases.saved.wiki.site.syntax.words)

  private def found(part: String, kind: FileKind = FileKind.Jpeg) = words.find(part, Some(kind))

  "The words of a picture" should "be those of the wiki and the English ones" in {
    found("міні") shouldBe Some(FileWord("thumbnail", None))
    found("thumb") shouldBe Some(FileWord("thumbnail", None))
    found("праворуч") shouldBe Some(FileWord("right", None))
    found("100x50пкс") shouldBe Some(FileWord("width", Some("100x50")))
    found("альт=a") shouldBe Some(FileWord("alt", Some("a")))
    found("alt=") shouldBe Some(FileWord("alt", Some("")))
    found("text-top") shouldBe Some(FileWord("text_top", None))
  }

  it should "be compared by their case, and with nothing before or after" in {
    for part <- Vector("Thumb", "thumb a", "a thumb", "alt", "100", "alt=a\nb") do
      withClue(part)(found(part) shouldBe None)
  }

  it should "have a language for a drawing alone" in {
    found("lang=uk", FileKind.Svg) shouldBe Some(FileWord("lang", Some("uk")))
    found("lang=uk") shouldBe None
    words.find("lang=uk", None) shouldBe None
  }

  "The options" should "be cut at each | that is in no -{…}-" in {
    FileOptions.parts("a|b||c") shouldBe Vector("a", "b", "", "c")
    FileOptions.parts("a|-{b|-{c|d}-|e}-|f") shouldBe Vector("a", "-{b|-{c|d}-|e}-", "f")
    FileOptions.parts("") shouldBe Vector("")
    FileOptions.parts("a}-|b") shouldBe Vector("a}-|b")
  }

  "A size" should "have a width, a height or both" in {
    FileSize.read("100") shouldBe Some(FileSize(Some(100), None))
    FileSize.read("x50") shouldBe Some(FileSize(None, Some(50)))
    FileSize.read("100x50 px") shouldBe Some(FileSize(Some(100), Some(50)))
    FileSize.read("99999999999999999999") shouldBe Some(FileSize(Some(Long.MaxValue), None))
    for none <- Vector("", "x", "0", "0x0", "-5", "1.5", "a", "20 0") do
      withClue(none)(FileSize.read(none) shouldBe None)
  }

  it should "be read soon with many blanks, and with none that it cannot have" in {
    val blanks = " " * 1_000_000
    Soon.within(10.seconds):
      FileSize.read(s"1${blanks}px$blanks") shouldBe Some(FileSize(Some(1), None))
      FileSize.read(s"1x2$blanks") shouldBe Some(FileSize(Some(1), Some(2)))
      FileSize.read(s"1x2${blanks}y") shouldBe None
      FileSize.widthOf(s"1${blanks}y") shouldBe None
  }

  "The code of a language" should "have the form of one" in {
    for code <- Vector("uk", "zh-Hant-TW", "sl-rozaj-1994", "de-a-ab-abc-x-a", "x-a", "en-GB-oed")
    do withClue(code)(Languages.isTag(code) shouldBe true)
    for code <- Vector("", "u", "uk-", "uk-a", "uk-x", "x", "uk-abcdefghi", "укр") do
      withClue(code)(Languages.isTag(code) shouldBe false)
  }

  it should "be read however long it is" in {
    for (start, part) <- Vector("x" -> "-a", "uk" -> "-abcde", "uk-a" -> "-ab", "uk" -> "-a-ab") do
      withClue(s"$start$part"):
        Languages.isTag(start + part * 200_000) shouldBe true
        Languages.isTag(start + part * 200_000 + "-") shouldBe false
  }

  "The text of HTML" should "have no tags, and its codes read" in {
    AltText.of("a <b title=\"c\">&lt;d&gt;</b><br />e&#160;f") shouldBe "a <d> e\u00a0f"
    AltText.of("&copy") shouldBe "&copy"
    AltText.of("<style>a</style>b") shouldBe "b"
    AltText.of(" a\n\n b ") shouldBe "a b"
  }
