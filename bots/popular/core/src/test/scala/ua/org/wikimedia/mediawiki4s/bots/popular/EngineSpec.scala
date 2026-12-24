package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.collection.mutable.ArrayBuffer

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, Cards, DisplayName}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, Review, ReviewTable}
import ua.org.wikimedia.mediawiki4s.id.PageId

class EngineSpec extends AnyFlatSpec with Matchers:

  private val names: Map[PageId, DisplayName] = Map(
    PageId(1) -> DisplayName("First", None),
    PageId(2) -> DisplayName("Second", None),
    PageId(3) -> DisplayName("Third", None)
  )

  /** A run in a temporary folder: the list, the review table and the cards all written there. */
  private final class Fixture(sources: FakeSources):
    val folder: Path = Files.createTempDirectory("engine")
    val list: Path = folder.resolve("list.txt")
    val table: Path = folder.resolve("review.tsv")
    val cards: Path = folder.resolve("cards")
    val events: ArrayBuffer[Event] = ArrayBuffer.empty
    val printed: ArrayBuffer[String] = ArrayBuffer.empty
    val engine: Engine = Engine(sources, events += _)

    val options: Options = Options(
      "xx.wiki",
      LocalDate.of(2026, 1, 1),
      LocalDate.of(2026, 2, 1),
      Selection.Top(1),
      spare = 1,
      allTraffic = false,
      review = None,
      reviewOut = Some(table),
      MobileFlag.Default,
      Format.Text,
      out = Some(list),
      folder.resolve("cache"),
      connections = 3,
      cards = Some(CardOptions(cards, None, CardSvg.DefaultRows)),
      publish = None
    )

    def run(options: Options, decisions: Either[String, Vector[Decision]]): Outcome =
      engine.run(options, decisions, printed += _)

    def texts: Vector[String] = events.toVector.map(_.text)

  /** The fake's report for `options`, counted again without telling. */
  private def reportOf(options: Options): Report = FakeSources(names).count(options, _ => ())

  "Event" should "be printed as its text, a counted file as its name" in {
    Event.Line("reading 2 files").text shouldBe "reading 2 files"
    Event.Counted("pageviews-202601-user.bz2", 1, 2).text shouldBe
      "counted pageviews-202601-user.bz2"
  }

  "run" should "run a whole count in the command line's order" in {
    val sources = FakeSources(names)
    val fx = Fixture(sources)
    val outcome = fx.run(fx.options, Right(Vector.empty))
    val report = reportOf(fx.options)
    val reviewed = Review(report.ranking.rows, Vector.empty, fx.options.selection)
    fx.texts shouldBe Vector(
      "counted pageviews-202601-user.bz2",
      "counted pageviews-20260201-user.bz2",
      "redirects from 1970-01-01T00:00:00Z",
      s"review table: ${fx.table.toString}"
    ) ++ Render.notes(report, reviewed, fx.options.selection, fx.options.flag) ++
      Cards.files(fx.cards).map(file => s"card: ${file.toString}")
    Files.readString(fx.list, UTF_8) shouldBe
      Render.list(reviewed.list, Format.Text, Labels.forWiki("xx.wiki"), MobileFlag.Default)
    fx.printed shouldBe empty
    outcome shouldBe Outcome.Done
  }

  it should "print the list when no file is given" in {
    val fx = Fixture(FakeSources(names))
    val options = fx.options.copy(reviewOut = None, out = None, cards = None)
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Done
    val report = reportOf(options)
    val reviewed = Review(report.ranking.rows, Vector.empty, options.selection)
    fx.printed.toVector shouldBe
      Vector(Render.list(reviewed.list, Format.Text, Labels.English, MobileFlag.Default))
  }

  it should "stop before counting when the review cannot be read" in {
    val sources = FakeSources(names)
    val fx = Fixture(sources)
    fx.run(fx.options, Left("t.tsv: the review table cannot be read")) shouldBe
      Outcome.Unreadable("t.tsv: the review table cannot be read")
    sources.calls shouldBe empty
    fx.events shouldBe empty
  }

  it should "write nothing when two rows name one article" in {
    val sources = FakeSources(names)
    val fx = Fixture(sources)
    val options = fx.options.copy(review = Some(Path.of("t.tsv")))
    val decisions = Vector(
      Decision(Some(PageId(1)), "One", None, None),
      Decision(None, "One", Some("Uno"), None)
    )
    fx.run(options, Right(decisions)) shouldBe Outcome.Conflicts(Vector("One"))
    // The command line's line names only what applies to it: no decision is saved by a run.
    fx.texts.last shouldBe
      "t.tsv: two rows for One, one by page_id and one by title alone: delete one of them from " +
      "the file"
    fx.texts.last shouldBe Engine.conflict("t.tsv", "One")
    Files.exists(fx.list) shouldBe false
    Files.exists(fx.table) shouldBe false
    Files.exists(fx.cards) shouldBe false
    sources.calls shouldBe Vector("count")
  }

  it should "write nothing when the list is short" in {
    val fx = Fixture(FakeSources(names))
    val options = fx.options.copy(selection = Selection.Top(3), spare = 0)
    val decisions = Vector(Decision(Some(PageId(2)), "Two", None, Some("technical")))
    fx.run(options, Right(decisions)) shouldBe Outcome.Short(1)
    fx.texts.last shouldBe "list short by 1: raise --spare"
    Files.exists(fx.list) shouldBe false
    Files.exists(fx.table) shouldBe false
    Files.exists(fx.cards) shouldBe false
  }

  it should "leave names and cards out when the lookup fails" in {
    val error = IllegalStateException("no Wikidata")
    val fx = Fixture(FakeSources.failing(error))
    val outcome = fx.run(fx.options, Right(Vector.empty))
    val report = reportOf(fx.options)
    fx.texts should contain(s"suggested names not looked up: ${Cards.describe(error)}")
    Files.readString(fx.table, UTF_8) shouldBe ReviewTable.write(
      Review.table(report.ranking.rows, Vector.empty, Map.empty, MobileFlag.Default),
      false
    )
    fx.texts.last shouldBe "cards not written: no names to give them"
    Files.exists(fx.cards) shouldBe false
    Files.exists(fx.list) shouldBe true
    outcome shouldBe Outcome.Incomplete
  }

  "cardAssets" should "ask the sources, with the engine's own tell" in {
    val sources = FakeSources(names)
    val fx = Fixture(sources)
    fx.engine.cardAssets(Path.of("cache")).logos shouldBe empty
    sources.calls shouldBe Vector("cardAssets cache")
  }

  "writeCards" should "write the cards told, and tell why when they are not written" in {
    val fx = Fixture(FakeSources(names))
    val report = reportOf(fx.options)
    val reviewed = Review(report.ranking.rows, Vector.empty, fx.options.selection)
    val card = CardOptions(fx.cards, None, 1)
    val assets = () => fx.engine.cardAssets(fx.folder.resolve("cache"))
    fx.engine.writeCards(fx.options, card, reviewed, Some(names), assets) shouldBe true
    fx.texts shouldBe Cards.files(fx.cards).map(file => s"card: ${file.toString}")
    Cards.files(fx.cards).forall(Files.exists(_)) shouldBe true
    fx.events.clear()
    fx.engine.writeCards(fx.options, card, reviewed, None, assets) shouldBe false
    fx.texts shouldBe Vector("cards not written: no names to give them")
    fx.events.clear()
    val error = IOException("fonts out of reach")
    fx.engine.writeCards(fx.options, card, reviewed, Some(names), () => throw error) shouldBe false
    fx.texts shouldBe Vector(s"cards not written: ${Cards.describe(error)}")
    fx.events.clear()
    val none = Review(Vector.empty, Vector.empty, fx.options.selection)
    fx.engine.writeCards(fx.options, card, none, Some(names), assets) shouldBe true
    fx.texts shouldBe Vector("no articles: no cards written")
  }

  "cardNames" should "take the review's name, else the suggested one, told when shortened" in {
    val fx = Fixture(FakeSources(names))
    val report = reportOf(fx.options.copy(selection = Selection.Top(3), spare = 0))
    val decisions = Vector(Decision(Some(PageId(1)), "One", Some("Uno"), None))
    val reviewed = Review(report.ranking.rows, decisions, Selection.Top(3))
    val suggested = Map(PageId(2) -> DisplayName("Second", Some("Second Full Name")))
    fx.engine.cardNames(reviewed, suggested, 3) shouldBe Vector("Uno", "Second", "Three")
    fx.texts shouldBe Vector(
      "name shortened on the cards: Second Full Name -> Second; another in card_name"
    )
  }
