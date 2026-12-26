package ua.org.wikimedia.mediawiki4s.bots.popular

import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.Comparator

import scala.collection.mutable.ArrayBuffer
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import sttp.client4.testing.SyncBackendStub
import sttp.model.Uri.UriContext
import ua.org.wikimedia.mediawiki4s.dumps.DumpSource
import ua.org.wikimedia.mediawiki4s.pageviews.PageviewsError
import ua.org.wikimedia.mediawiki4s.testkit.TestWiki

class LiveSourcesSpec extends AnyFlatSpec with Matchers:

  private def temporary(use: Path => Unit): Unit =
    val folder = Files.createTempDirectory("live-sources")
    try use(folder)
    finally
      Using.resource(Files.walk(folder))(
        _.sorted(Comparator.reverseOrder[Path]).forEach(Files.delete(_))
      )

  private def options(cache: Path): Options = Options(
    "xx.wikipedia",
    LocalDate.of(2026, 1, 1),
    LocalDate.of(2026, 1, 1),
    Selection.Top(1),
    spare = 0,
    allTraffic = false,
    review = None,
    reviewOut = None,
    MobileFlag.Default,
    Format.Text,
    out = None,
    cache,
    connections = 3,
    cards = None,
    publish = None
  )

  /** Counts over `source` with every request refused; gives what stopped it and the lines told. */
  private def stopped(cache: Path)(source: () => DumpSource): (Throwable, Vector[String]) =
    val told = ArrayBuffer.empty[String]
    val refusing = SyncBackendStub.whenAnyRequest.thenThrow(AssertionError("asked the network"))
    val sources = LiveSources(refusing, TestWiki.userAgent, () => None, source)
    val error = the[Throwable] thrownBy
      sources.count(options(cache), event => (told += event.text): Unit)
    (error, told.toVector)

  "A count" should "read the page views of a folder of dumps, say so and ask no site for them" in {
    temporary { folder =>
      val root = Files.createDirectory(folder.resolve("dumps"))
      val (error, told) = stopped(folder.resolve("cache"))(() => DumpSource.folder(root))
      told.head shouldBe s"page views and redirect tables: the dumps in $root"
      error shouldBe PageviewsError.NoFile(root.resolve("other/pageview_complete").toString)
      Using.resource(Files.list(root))(_.count()) shouldBe 0
    }
  }

  it should "stop before any request, and tell it as a wrong setting, when there is no source" in {
    temporary { folder =>
      val wrong = "MEDIAWIKI4S_DUMPS names no folder: /nowhere"
      val (error, told) = stopped(folder)(() => throw IllegalArgumentException(wrong))
      RunFailure.of(error) shouldBe RunFailure.Usage(wrong)
      told shouldBe empty
    }
  }

  it should "choose its source anew each time" in {
    temporary { folder =>
      val chosen = ArrayBuffer.empty[Path]
      val sources = LiveSources(
        SyncBackendStub,
        TestWiki.userAgent,
        () => None,
        () =>
          chosen += folder
          DumpSource.folder(folder)
      )
      for _ <- 1 to 2 do
        a[PageviewsError.NoFile] should be thrownBy
          sources.count(options(folder.resolve("cache")), _ => ())
      chosen.size shouldBe 2
    }
  }

  "The redirect tables" should "be streamed from the site and read in place from a folder" in {
    val kept = Path.of("kept")
    val site = uri"https://dumps.example.org"
    LiveSources.tables(DumpSource.Site(site, Some(kept))) shouldBe DumpSource.Site(site, None)
    LiveSources.tables(DumpSource.folder(kept)) shouldBe DumpSource.folder(kept)
  }
