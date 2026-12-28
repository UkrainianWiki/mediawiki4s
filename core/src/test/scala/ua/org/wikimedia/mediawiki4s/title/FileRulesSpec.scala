package ua.org.wikimedia.mediawiki4s.title

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import ua.org.wikimedia.mediawiki4s.record.{FileFacts, FileKind}

/** The addresses are those that uk.wikipedia gave on 2026-12-28, without what it adds to count
  * where they are used. The rest is worked out by MediaWiki 1.47's `ImageHandler`.
  */
class FileRulesSpec extends AnyFlatSpec with Matchers:

  private val Originals = "//upload.wikimedia.org/wikipedia/commons"
  private val Thumbs = "//thumb.wikimedia.org/wikipedia/commons/thumb"

  private val wikimedia = FileRules(
    repositories = Map("shared" -> FileRepository(Originals, Thumbs)),
    defaultWidth = 250,
    widths = FileRules.WikimediaWidths,
    largestDrawing = FileRules.WikimediaLargestDrawing,
    longestName = FileRules.WikimediaLongestName,
    uploadPage = None
  )

  private def file(name: String, width: Int, height: Int, kind: FileKind): FileFacts =
    FileFacts(FileName(name), "shared", width, height, kind, Set.empty)

  private val flag = file("Flag of Ukraine.svg", 1200, 800, FileKind.Svg)
  private val example = file("Example.jpg", 172, 178, FileKind.Jpeg)

  private def thumbnail(
      file: FileFacts,
      width: Long,
      height: Option[Long] = None,
      rules: FileRules = wikimedia
  ): Option[Thumbnail] = rules.thumbnail(file, AskedSize(Some(width), height), FileRules.English)

  "A drawing" should "be a picture of the next width that is made" in {
    thumbnail(flag, 22) shouldBe Some(
      Thumbnail(
        s"$Thumbs/4/49/Flag_of_Ukraine.svg/40px-Flag_of_Ukraine.svg.png",
        22,
        15,
        Some(s"$Thumbs/4/49/Flag_of_Ukraine.svg/60px-Flag_of_Ukraine.svg.png")
      )
    )
    thumbnail(flag, 250) shouldBe Some(
      Thumbnail(
        s"$Thumbs/4/49/Flag_of_Ukraine.svg/250px-Flag_of_Ukraine.svg.png",
        250,
        167,
        Some(s"$Thumbs/4/49/Flag_of_Ukraine.svg/500px-Flag_of_Ukraine.svg.png")
      )
    )
  }

  it should "be made as large as the wiki makes drawings, whatever is asked" in {
    val largest = thumbnail(flag, 99_999_999L).get
    largest.url should endWith("/3840px-Flag_of_Ukraine.svg.png")
    largest.width shouldBe 99_999_999L
    largest.height shouldBe 66_666_666L
    largest.doubled shouldBe None
    val everyWidth = wikimedia.copy(widths = Vector.empty)
    // the smaller side is what is limited
    thumbnail(flag, 9000, rules = everyWidth).get.url should endWith(
      "/6144px-Flag_of_Ukraine.svg.png"
    )
    val tall = file("Tall.svg", 100, 200, FileKind.Svg)
    thumbnail(tall, 9000, rules = everyWidth).get.url should endWith("/4096px-Tall.svg.png")
  }

  it should "have its height alone asked" in {
    val asked = AskedSize(None, Some(100))
    val made = wikimedia.thumbnail(flag, asked, "uk").get
    made.width shouldBe 150
    made.height shouldBe 100
  }

  "A photo" should "fit in the box that is asked" in {
    thumbnail(example, 100, Some(50)) shouldBe Some(
      Thumbnail(
        s"$Thumbs/a/a9/Example.jpg/60px-Example.jpg",
        48,
        50,
        Some(s"$Thumbs/a/a9/Example.jpg/120px-Example.jpg")
      )
    )
    thumbnail(example, 100, Some(120)) shouldBe Some(
      Thumbnail(
        s"$Thumbs/a/a9/Example.jpg/120px-Example.jpg",
        100,
        103,
        Some(s"$Originals/a/a9/Example.jpg")
      )
    )
  }

  it should "be the original at its width and over, stretched by the browser" in {
    thumbnail(example, 172) shouldBe
      Some(Thumbnail(s"$Originals/a/a9/Example.jpg", 172, 178, None))
    thumbnail(example, 250) shouldBe
      Some(Thumbnail(s"$Originals/a/a9/Example.jpg", 250, 259, None))
  }

  it should "have any width on a wiki that makes every one" in {
    thumbnail(example, 33, rules = wikimedia.copy(widths = Vector.empty)).get.url shouldBe
      s"$Thumbs/a/a9/Example.jpg/33px-Example.jpg"
  }

  "A size" should "give no picture when there is nothing to show" in {
    thumbnail(example, 0) shouldBe None
    thumbnail(example, -5) shouldBe None
    thumbnail(file("Empty.png", 0, 0, FileKind.Png), 100) shouldBe None
    thumbnail(file("Sound.ogg", 100, 100, FileKind.Other), 100) shouldBe None
    thumbnail(example.copy(repository = "elsewhere"), 100) shouldBe None
  }

  it should "be one pixel at least for a narrow picture" in {
    val line = file("Line.png", 1, 30_000, FileKind.Png)
    thumbnail(line, 100, Some(100)).map(made => (made.width, made.height)) shouldBe Some((1, 100))
    thumbnail(file("Bar.png", 30_000, 1, FileKind.Png), 100).map(_.height) shouldBe Some(0)
  }

  it should "be taken as a thousand million at most" in {
    thumbnail(
      file("Line.svg", 1, Int.MaxValue, FileKind.Svg),
      Long.MaxValue,
      Some(Long.MaxValue)
    ).get.height shouldBe 1_000_000_000L
  }

  "An address" should "have the name in codes" in {
    val name = "Київ \"100%\" d'été?.jpg"
    thumbnail(file(name, 1000, 500, FileKind.Jpeg), 100).get.url shouldBe
      s"$Thumbs/c/c4/%D0%9A%D0%B8%D1%97%D0%B2_%22100%25%22_d%27%C3%A9t%C3%A9%3F.jpg/" +
      "120px-%D0%9A%D0%B8%D1%97%D0%B2_%22100%25%22_d%27%C3%A9t%C3%A9%3F.jpg"
  }

  it should "have a short name for the picture of a file with a long one" in {
    val name = s"${"а" * 90}.JPG"
    thumbnail(file(name, 1000, 500, FileKind.Jpeg), 100).get.url should
      endWith("/120px-thumbnail.jpg")
  }

  it should "tell the language of a drawing's texts but English, and of a drawing alone" in {
    def address(file: FileFacts, language: String) =
      wikimedia.thumbnail(file, AskedSize(Some(20), None), language).map(_.url)
    address(flag, "zh-Hant") shouldBe
      Some(s"$Thumbs/4/49/Flag_of_Ukraine.svg/langzh-hant-20px-Flag_of_Ukraine.svg.png")
    address(flag, "en") shouldBe
      Some(s"$Thumbs/4/49/Flag_of_Ukraine.svg/20px-Flag_of_Ukraine.svg.png")
    address(example, "uk") shouldBe Some(s"$Thumbs/a/a9/Example.jpg/20px-Example.jpg")
  }

  "The original of a file" should "be known where its place is" in {
    wikimedia.original(flag) shouldBe Some(s"$Originals/4/49/Flag_of_Ukraine.svg")
    wikimedia.original(flag.copy(repository = "elsewhere")) shouldBe None
  }

  "A drawing with texts" should "have those of a language in any capitals and of its variants" in {
    val map = flag.copy(languages = Set("uk", "zh-Hans"))
    map.hasTextsIn("UK") shouldBe true
    map.hasTextsIn("zh") shouldBe true
    map.hasTextsIn("z") shouldBe false
    map.hasTextsIn("uk-latn") shouldBe false
  }
