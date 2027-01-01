package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.net.URLClassLoader
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.util.Comparator

import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.ui.Response

class AssetsSpec extends AnyFlatSpec with Matchers:

  private val Page = "<!doctype html><title>Сторінка</title>"

  /** The files of a built page, and others beside them that are none of its files. */
  private val Built = Vector(
    "web/index.html" -> Page,
    "web/assets/index-A_b1.js" -> "js",
    "web/assets/index-A_b1.css" -> "css",
    "web/assets/icon.svg" -> "svg",
    "web/assets/data.json" -> "json",
    "web/assets/notes.txt" -> "txt",
    "web/licences.txt" -> "Ліцензії",
    "web/assets/font.woff2" -> "woff2",
    "web/assets/index.js.map" -> "map",
    "web/assets/without" -> "none",
    "web/assets/a b.js" -> "space",
    "web/assets/folder/inner.js" -> "inner",
    "web/other.js" -> "other",
    "outside.js" -> "outside"
  )

  /** Uses the assets over `files` as if they were on the classpath of the bot. */
  private def over(files: Vector[(String, String)])(use: Assets => Unit): Unit =
    val root = Files.createTempDirectory("metrics-assets")
    try
      files.foreach { (name, text) =>
        val file = root.resolve(Path.of("ua/org/wikimedia/mediawiki4s/bots/metrics/ui", name))
        Files.createDirectories(file.getParent)
        Files.writeString(file, text, UTF_8)
      }
      Using.resource(
        URLClassLoader(Array(root.toUri.toURL), ClassLoader.getPlatformClassLoader)
      )(loader => use(Assets.of(loader)))
    finally delete(root)

  /** Deletes a folder with all that is in it, the deepest first. */
  private def delete(root: Path): Unit =
    Using.resource(Files.walk(root))(
      _.sorted(Comparator.reverseOrder[Path]).forEach(path => Files.delete(path))
    )

  private def text(response: Response): String = String(response.body, UTF_8)

  "The page" should "be the built one, with its policy" in over(Built) { built =>
    val page = built.file(Vector.empty)
    page.map(_.status) shouldBe Some(200)
    page.map(_.contentType) shouldBe Some("text/html; charset=utf-8")
    page.map(text) shouldBe Some(Page)
    page.map(_.headers) shouldBe Some(
      Vector(
        "Content-Security-Policy" ->
          ("default-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'; " +
            "frame-ancestors 'none'")
      )
    )
  }

  it should "say how it is built when it is not" in over(Vector.empty) { unbuilt =>
    val page = unbuilt.file(Vector.empty)
    page.map(_.status) shouldBe Some(503)
    page.map(_.contentType) shouldBe Some("text/plain; charset=utf-8")
    page.map(text) shouldBe Some("the page was not built: npm run build in bots/metrics/web")
  }

  "A file of the page" should "have the content type of its extension" in over(Built) { built =>
    val types = Vector(
      "index-A_b1.js" -> "text/javascript; charset=utf-8",
      "index-A_b1.css" -> "text/css; charset=utf-8",
      "icon.svg" -> "image/svg+xml",
      "data.json" -> "application/json; charset=utf-8",
      "notes.txt" -> "text/plain; charset=utf-8",
      "font.woff2" -> "font/woff2"
    )
    for (name, contentType) <- types do
      val file = built.file(Vector("assets", name))
      file.map(_.status) shouldBe Some(200)
      file.map(_.contentType) shouldBe Some(contentType)
      file.map(_.headers) shouldBe Some(Vector.empty)
    built.file(Vector("assets", "icon.svg")).map(text) shouldBe Some("svg")
  }

  it should "be nothing when the page has none of that name" in {
    over(Built)(_.file(Vector("assets", "missing.js")) shouldBe None)
    over(Vector.empty)(_.file(Vector("assets", "index-A_b1.js")) shouldBe None)
  }

  it should "be nothing for a kind that the page does not have" in over(Built) { built =>
    for name <- Vector("index.js.map", "without", "folder") do
      built.file(Vector("assets", name)) shouldBe None
  }

  it should "be nothing for a segment that is no plain file name" in over(Built) { built =>
    val names = Vector("..", ".", "", "a b.js", "folder/inner.js", "../other.js", "..\\other.js")
    for name <- names do built.file(Vector("assets", name)) shouldBe None
  }

  it should "be nothing at another address" in over(Built) { built =>
    val paths = Vector(
      Vector("index.html"),
      Vector("other.js"),
      Vector("assets"),
      Vector("assets", "..", "other.js"),
      Vector("assets", "folder", "inner.js"),
      Vector("..", "outside.js")
    )
    for path <- paths do built.file(path) shouldBe None
  }

  "The licences" should "be served beside the page, and nothing when it was not built" in {
    over(Built) { built =>
      val licences = built.file(Vector("licences.txt"))
      licences.map(_.contentType) shouldBe Some("text/plain; charset=utf-8")
      licences.map(text) shouldBe Some("Ліцензії")
    }
    over(Vector.empty)(_.file(Vector("licences.txt")) shouldBe None)
  }

  "The bot's own assets" should "be looked for on its classpath" in {
    // Whether the page was built is not this test's to know: it is answered either way.
    Assets.resources.file(Vector.empty).map(_.status) should contain oneOf (200, 503)
    Assets.resources.file(Vector("assets", "missing.js")) shouldBe None
  }
