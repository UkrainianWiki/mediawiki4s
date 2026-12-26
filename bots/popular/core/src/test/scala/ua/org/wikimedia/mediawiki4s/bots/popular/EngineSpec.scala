package ua.org.wikimedia.mediawiki4s.bots.popular

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate

import scala.collection.mutable.ArrayBuffer
import scala.util.Using

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.FakePublishing.Call
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, Cards, DisplayName, Look, Shape}
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{
  CardDescription,
  CardFiles,
  CardUploaded,
  ListPage,
  ListSaved,
  PageDiff,
  Publishing
}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.{Decision, Review, ReviewTable}
import ua.org.wikimedia.mediawiki4s.id.PageId

class EngineSpec extends AnyFlatSpec with Matchers:

  private val names: Map[PageId, DisplayName] = Map(
    PageId(1) -> DisplayName("First", None),
    PageId(2) -> DisplayName("Second", None),
    PageId(3) -> DisplayName("Third", None)
  )

  /** The day the fixtures' runs date their cards' descriptions with. */
  private val publishedOn = LocalDate.of(2026, 3, 1)

  /** A run in a temporary folder: the list, the review table and the cards all written there. */
  private final class Fixture(sources: Sources, publishing: Option[Publishing] = None):
    val folder: Path = Files.createTempDirectory("engine")
    val list: Path = folder.resolve("list.txt")
    val table: Path = folder.resolve("review.tsv")
    val cards: Path = folder.resolve("cards")
    val events: ArrayBuffer[Event] = ArrayBuffer.empty
    val printed: ArrayBuffer[String] = ArrayBuffer.empty
    val engine: Engine = Engine(sources, events += _, publishing, () => publishedOn)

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
      Decision(Some(PageId(1)), PageTitle("One"), None, None),
      Decision(None, PageTitle("One"), Some("Uno"), None)
    )
    fx.run(options, Right(decisions)) shouldBe Outcome.Conflicts(Vector(PageTitle("One")))
    // The command line's line names only what applies to it: no decision is saved by a run.
    fx.texts.last shouldBe
      "t.tsv: two rows for One, one by page_id and one by title alone: delete one of them from " +
      "the file"
    fx.texts.last shouldBe Engine.conflict("t.tsv", PageTitle("One"))
    Files.exists(fx.list) shouldBe false
    Files.exists(fx.table) shouldBe false
    Files.exists(fx.cards) shouldBe false
    sources.calls shouldBe Vector("count")
  }

  it should "write nothing when the list is short" in {
    val fx = Fixture(FakeSources(names))
    val options = fx.options.copy(selection = Selection.Top(3), spare = 0)
    val decisions = Vector(Decision(Some(PageId(2)), PageTitle("Two"), None, Some("technical")))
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
    // A card whose name a folder with something in it has: told by name, the others written.
    val taken = Cards.files(fx.cards).head
    Files.delete(taken)
    Files.createDirectories(taken.resolve("inside"))
    val others = Cards.files(fx.cards).tail
    others.foreach(Files.delete(_))
    fx.engine.writeCards(fx.options, card, reviewed, Some(names), assets) shouldBe false
    fx.texts.filter(_.startsWith("card: ")) shouldBe others.map(file => s"card: ${file.toString}")
    fx.texts.filterNot(_.startsWith("card: ")) should have size 1
    fx.texts.filterNot(_.startsWith("card: ")).head should startWith(
      s"card not written: ${taken.toString} ("
    )
    others.forall(Files.isRegularFile(_)) shouldBe true
    Using.resource(Files.list(fx.cards))(_.count) shouldBe 5
    fx.events.clear()
    val none = Review(Vector.empty, Vector.empty, fx.options.selection)
    fx.engine.writeCards(fx.options, card, none, Some(names), assets) shouldBe true
    fx.texts shouldBe Vector("no articles: no cards written")
  }

  "cardNames" should "take the review's name, else the suggested one, told when shortened" in {
    val fx = Fixture(FakeSources(names))
    val report = reportOf(fx.options.copy(selection = Selection.Top(3), spare = 0))
    val decisions = Vector(Decision(Some(PageId(1)), PageTitle("One"), Some("Uno"), None))
    val reviewed = Review(report.ranking.rows, decisions, Selection.Top(3))
    val suggested = Map(PageId(2) -> DisplayName("Second", Some("Second Full Name")))
    fx.engine.cardNames(reviewed, suggested, 3) shouldBe Vector("Uno", "Second", "Three")
    fx.texts shouldBe Vector(
      "name shortened on the cards: Second Full Name -> Second; another in card_name"
    )
  }

  /** The page and the prefix of the publishing cases' wiki, which has no labels of its own. */
  private val page = "Project:Popular"
  private val wiki = "xx.wikipedia"

  private val cardPublish = CardPublish(None, "Cc-zero", Vector("Example cards"), replace = false)

  /** A run on [[wiki]] that publishes the list on [[page]] when `list`, and the cards with `cards`.
    */
  private def publishing(fx: Fixture, list: Boolean, cards: Option[CardPublish]): Options =
    val listPage = Option.when(list)(page)
    fx.options.copy(wiki = wiki, publish = Some(Publish(listPage, cards, confirm = true)))

  /** The four cards' file names, in the order they are drawn and uploaded. */
  private def cardNames(options: Options): Vector[String] =
    val prefix = CardFiles.defaultPrefix(options.wiki)
    for
      look <- Look.All
      shape <- Shape.values.toVector
    yield CardFiles.name(prefix, look, shape, options.from, options.to)

  /** The description page of every card of `options`' run, made on [[publishedOn]]. */
  private def description(options: Options, listPage: Option[String]): String =
    CardFiles.description(
      CardDescription(
        options.wiki,
        options.from,
        options.to,
        publishedOn,
        FakePublishing.Account,
        listPage,
        cardPublish.licence,
        cardPublish.categories,
        Vector.empty
      )
    )

  private def uploads(port: FakePublishing): Vector[Call.Upload] =
    port.calls.collect { case upload: Call.Upload => upload }

  "publishing" should "save the list as a wikitable, after the files are written" in {
    val port = FakePublishing()
    val fx = Fixture(FakeSources(names), Some(port))
    val options = publishing(fx, list = true, None)
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Done
    val reviewed = Review(reportOf(options).ranking.rows, Vector.empty, options.selection)
    port.calls shouldBe Vector(
      Call.SaveList(
        page,
        Render.list(reviewed.list, Format.Wiki, Labels.forWiki(wiki), MobileFlag.Default),
        ListPage.summary(wiki, options.from, options.to)
      )
    )
    fx.texts.last shouldBe s"saved $page"
    fx.texts.lastIndexWhere(_.startsWith("card: ")) should be < fx.texts.indexOf(s"saved $page")
    Files.readString(fx.list, UTF_8) shouldBe
      Render.list(reviewed.list, Format.Text, Labels.forWiki(wiki), MobileFlag.Default)
  }

  it should "tell a dry run of the list as the page's diff" in {
    val diff = ListSaved.DryRun(Some("before\n"), "after\n")
    val port = new FakePublishing(None, Map(page -> diff), Set.empty, Map.empty)
    val fx = Fixture(FakeSources(names), Some(port))
    fx.run(publishing(fx, list = true, None), Right(Vector.empty)) shouldBe Outcome.Done
    val told = s"page $page:" +: PageDiff.lines(Some("before\n"), "after\n")
    told.size should be > 1
    fx.texts.takeRight(told.size) shouldBe told
  }

  it should "tell an unchanged list, and a refused one as not done" in {
    val unchanged = new FakePublishing(None, Map(page -> ListSaved.Unchanged), Set.empty, Map.empty)
    val fx = Fixture(FakeSources(names), Some(unchanged))
    fx.run(publishing(fx, list = true, None), Right(Vector.empty)) shouldBe Outcome.Done
    fx.texts.last shouldBe s"$page unchanged"
    val why = "the page must hold the markers"
    val refused =
      new FakePublishing(None, Map(page -> ListSaved.Refused(why)), Set.empty, Map.empty)
    val other = Fixture(FakeSources(names), Some(refused))
    other.run(publishing(other, list = true, None), Right(Vector.empty)) shouldBe
      Outcome.Incomplete
    other.texts.last shouldBe s"$page not saved: $why"
  }

  it should "upload each card outlined, with its description, after asking which exist" in {
    val port = FakePublishing()
    val fx = Fixture(FakeSources(names), Some(port))
    val options = publishing(fx, list = false, Some(cardPublish))
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Done
    val files = cardNames(options)
    port.calls.head shouldBe Call.Existing(files)
    uploads(port).map(_.file.name) shouldBe files
    port.calls.size shouldBe files.size + 1
    for upload <- uploads(port) do
      withClue(s"${upload.file.name}: ") {
        upload.replace shouldBe false
        upload.svg should (include("<path") and not include "<text")
        upload.file.description shouldBe description(options, None)
      }
    files.foreach(name => fx.texts should contain(s"uploaded $name"))
    // The folder's cards keep their text as text.
    Cards.files(fx.cards).filter(_.toString.endsWith(".svg")).foreach { file =>
      Files.readString(file, UTF_8) should include("<text")
    }
  }

  it should "link the list's page from the descriptions" in {
    val port = FakePublishing()
    val fx = Fixture(FakeSources(names), Some(port))
    val options = publishing(fx, list = true, Some(cardPublish))
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Done
    port.calls.head shouldBe a[Call.SaveList]
    val described = uploads(port).map(_.file.description)
    described.size shouldBe 4
    described.foreach { text =>
      text shouldBe description(options, Some(page))
      text should (include(s"[[:xx:$page]]") and include(s"[[User:${FakePublishing.Account}|"))
    }
  }

  it should "upload no card when the list is refused, told, and show both in a dry run" in {
    val refused = ListSaved.Refused("the page must hold the markers")
    val port = new FakePublishing(
      Some(FakePublishing.Account),
      Map(page -> refused),
      Set.empty,
      Map.empty
    )
    val fx = Fixture(FakeSources(names), Some(port))
    val options = publishing(fx, list = true, Some(cardPublish))
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Incomplete
    port.calls should matchPattern { case Vector(_: Call.SaveList) => }
    fx.texts.last shouldBe "cards not published: the list was not saved"
    // A dry run shows the cards as a confirmed run would upload them once the list is saved.
    val dry = cardNames(options).map(_ -> CardUploaded.DryRun).toMap
    val dryPort =
      new FakePublishing(Some(FakePublishing.Account), Map(page -> refused), Set.empty, dry)
    val shown = Fixture(FakeSources(names), Some(dryPort))
    val confirmed = publishing(shown, list = true, Some(cardPublish))
    val dryRun = confirmed.copy(publish = confirmed.publish.map(_.copy(confirm = false)))
    shown.run(dryRun, Right(Vector.empty)) shouldBe Outcome.Incomplete
    shown.texts should not contain "cards not published: the list was not saved"
    val described = uploads(dryPort).map(_.file.description)
    described.size shouldBe 4
    described.foreach(_ shouldBe description(dryRun, Some(page)))
  }

  it should "save no empty list, told, and so publish no card" in {
    val port = FakePublishing()
    val fx = Fixture(FakeSources(names), Some(port))
    val options =
      publishing(fx, list = true, Some(cardPublish)).copy(selection = Selection.AtLeast(1000000))
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Incomplete
    port.calls shouldBe empty
    fx.texts should contain(s"$page not saved: the list has no articles")
    fx.texts.last shouldBe "cards not published: the list was not saved"
  }

  it should "refuse a file that exists without --replace-cards, and upload none" in {
    val fx = Fixture(FakeSources(names))
    val files = cardNames(publishing(fx, list = false, Some(cardPublish)))
    val port = new FakePublishing(Some("ExampleBot"), Map.empty, Set(files(1)), Map.empty)
    val run = Fixture(FakeSources(names), Some(port))
    run.run(publishing(run, list = false, Some(cardPublish)), Right(Vector.empty)) shouldBe
      Outcome.Incomplete
    port.calls shouldBe Vector(Call.Existing(files))
    run.texts.last shouldBe s"${files(1)} exists on Commons: give --replace-cards"
    val replacing = new FakePublishing(Some("ExampleBot"), Map.empty, Set(files(1)), Map.empty)
    val again = Fixture(FakeSources(names), Some(replacing))
    val replace = CardPublish(None, "Cc-zero", Vector("Example cards"), replace = true)
    again.run(publishing(again, list = false, Some(replace)), Right(Vector.empty)) shouldBe
      Outcome.Done
    uploads(replacing).map(upload => (upload.file.name, upload.replace)) shouldBe
      files.map((_, true))
  }

  it should "say a replaced card's description page stays as it is, live and in a dry run" in {
    val fx = Fixture(FakeSources(names))
    val files = cardNames(publishing(fx, list = false, Some(cardPublish)))
    val replace = CardPublish(None, "Cc-zero", Vector("Example cards"), replace = true)
    val kept = "its description page stays as it is"
    val live = new FakePublishing(Some("ExampleBot"), Map.empty, Set(files(1)), Map.empty)
    val run = Fixture(FakeSources(names), Some(live))
    run.run(publishing(run, list = false, Some(replace)), Right(Vector.empty)) shouldBe
      Outcome.Done
    run.texts should contain(s"${files(1)}: replaced; $kept")
    run.texts should not contain s"uploaded ${files(1)}"
    run.texts should contain(s"uploaded ${files(0)}")
    val dry = files.map(_ -> CardUploaded.DryRun).toMap
    val dryPort = new FakePublishing(Some("ExampleBot"), Map.empty, Set(files(1)), dry)
    val shown = Fixture(FakeSources(names), Some(dryPort))
    shown.run(publishing(shown, list = false, Some(replace)), Right(Vector.empty)) shouldBe
      Outcome.Done
    shown.texts should contain(s"file ${files(1)}: would replace the file there; $kept")
    shown.texts should not contain s"file ${files(1)}:"
    shown.texts.count(_ == s"file ${files(0)}:") shouldBe 1
    // Every card's description has the same first line: it is told for the three new cards, not
    // the replaced one.
    val described = uploads(dryPort).head.file.description.linesIterator.next()
    shown.texts.count(_ == described) shouldBe files.size - 1
  }

  it should "tell a dry run of each card as its name and its description page" in {
    val fx = Fixture(FakeSources(names))
    val files = cardNames(publishing(fx, list = false, Some(cardPublish)))
    val dry = files.map(_ -> CardUploaded.DryRun).toMap
    val port = new FakePublishing(Some("ExampleBot"), Map.empty, Set.empty, dry)
    val run = Fixture(FakeSources(names), Some(port))
    run.run(publishing(run, list = false, Some(cardPublish)), Right(Vector.empty)) shouldBe
      Outcome.Done
    uploads(port).size shouldBe 4
    for upload <- uploads(port) do
      val told = s"file ${upload.file.name}:" +: upload.file.description.linesIterator.toVector
      withClue(s"${upload.file.name}: ") { run.texts.containsSlice(told) shouldBe true }
  }

  it should "stop at a card the wiki stops, uploading no further card" in {
    val fx = Fixture(FakeSources(names))
    val files = cardNames(publishing(fx, list = false, Some(cardPublish)))
    val stopped = Map(files(1) -> CardUploaded.Stopped("duplicate of Example.svg"))
    val port = new FakePublishing(Some("ExampleBot"), Map.empty, Set.empty, stopped)
    val run = Fixture(FakeSources(names), Some(port))
    run.run(publishing(run, list = false, Some(cardPublish)), Right(Vector.empty)) shouldBe
      Outcome.Incomplete
    uploads(port).map(_.file.name) shouldBe files.take(2)
    run.texts.last shouldBe s"${files(1)} not uploaded: duplicate of Example.svg"
  }

  it should "refuse to outline a card whose text needs shaping, and upload none" in {
    val hebrew = "\u05e9\u05dc\u05d5\u05dd"
    val named = Map(PageId(1) -> DisplayName(hebrew, None))
    val port = FakePublishing()
    val fx = Fixture(FakeSources(named), Some(port))
    val options = publishing(fx, list = false, Some(cardPublish))
    fx.run(options, Right(Vector.empty)) shouldBe Outcome.Incomplete
    port.calls shouldBe empty
    fx.texts.last shouldBe s"${cardNames(options).head}: not published, its text needs " +
      s"shaping the outlines lack (a right-to-left character, U+05E9, in '$hebrew')"
    Cards.files(fx.cards).forall(Files.exists(_)) shouldBe true
  }

  it should "publish no cards that failed to draw, the list still saved" in {
    val error = IOException("fonts out of reach")
    val inner = FakeSources(names)
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report = inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit) =
        inner.names(wiki, rows, tell)
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets = throw error
    val port = FakePublishing()
    val fx = Fixture(sources, Some(port))
    fx.run(publishing(fx, list = true, Some(cardPublish)), Right(Vector.empty)) shouldBe
      Outcome.Incomplete
    port.calls should matchPattern { case Vector(_: Call.SaveList) => }
    fx.texts should contain(s"cards not written: ${Cards.describe(error)}")
    fx.texts.last shouldBe "cards not published: they were not drawn"
  }

  it should "publish nothing for a list cut short or a review in conflict" in {
    val port = FakePublishing()
    val fx = Fixture(FakeSources(names), Some(port))
    val both = publishing(fx, list = true, Some(cardPublish))
    val short = both.copy(selection = Selection.Top(3), spare = 0)
    val leftOut = Vector(Decision(Some(PageId(2)), PageTitle("Two"), None, Some("technical")))
    fx.run(short, Right(leftOut)) shouldBe Outcome.Short(1)
    val conflicting = Vector(
      Decision(Some(PageId(1)), PageTitle("One"), None, None),
      Decision(None, PageTitle("One"), Some("Uno"), None)
    )
    fx.run(both.copy(review = Some(Path.of("t.tsv"))), Right(conflicting)) shouldBe
      Outcome.Conflicts(Vector(PageTitle("One")))
    port.calls shouldBe empty
  }

  it should "publish nothing, told, without a way to publish" in {
    val fx = Fixture(FakeSources(names))
    fx.run(publishing(fx, list = true, None), Right(Vector.empty)) shouldBe Outcome.Incomplete
    fx.texts.last shouldBe "nothing published: this run cannot publish"
  }

  "Engine" should "be made without a way to publish by its two-argument form" in {
    val told = ArrayBuffer.empty[Event]
    val engine = Engine(FakeSources(names), told += _)
    val fx = Fixture(FakeSources(names))
    val options = publishing(fx, list = true, None).copy(cards = None)
    engine.run(options, Right(Vector.empty), _ => ()) shouldBe Outcome.Incomplete
    told.last.text shouldBe "nothing published: this run cannot publish"
  }
