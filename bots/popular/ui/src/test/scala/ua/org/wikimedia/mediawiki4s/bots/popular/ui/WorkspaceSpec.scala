package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.LocalDate
import java.util.concurrent.CountDownLatch

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, DisplayName}
import ua.org.wikimedia.mediawiki4s.id.PageId

class WorkspaceSpec extends AnyFlatSpec with Matchers:

  private val names: Map[PageId, DisplayName] = Map(
    PageId(1) -> DisplayName("First", None),
    PageId(2) -> DisplayName("Second", None),
    PageId(3) -> DisplayName("Third", None)
  )

  private val folder: Path = Files.createTempDirectory("workspace")

  /** The fake wiki's period, as the page's form gives it. */
  private val options = Options(
    "xx.wiki",
    LocalDate.of(2026, 1, 1),
    LocalDate.of(2026, 2, 1),
    Selection.Top(1),
    spare = 1,
    allTraffic = false,
    review = None,
    reviewOut = None,
    MobileFlag.Default,
    Format.Text,
    out = None,
    folder.resolve("cache"),
    connections = 3,
    cards = Some(CardOptions(Path.of(""), None, CardSvg.DefaultRows))
  )

  /** A path that names nothing. */
  private def absent: Path = folder.resolve(s"absent-${System.nanoTime.toString}.tsv")

  /** A workspace whose counts run at once, on the calling thread. */
  private def synchronous(sources: Sources): Workspace =
    Workspace(tell => Engine(sources, tell), body => body())

  /** Sources whose count waits for `open` after telling `entered`, then counts as `inner` does. */
  private final class Held(inner: Sources, entered: CountDownLatch, open: CountDownLatch)
      extends Sources:
    def count(options: Options, tell: Event => Unit): Report =
      entered.countDown()
      open.await()
      inner.count(options, tell)
    def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
      inner.names(wiki, rows, tell)
    def cardAssets(cache: Path, tell: Event => Unit): CardAssets = inner.cardAssets(cache, tell)

  /** Sources whose count fails with `error`. */
  private final class Failing(error: Throwable) extends Sources:
    def count(options: Options, tell: Event => Unit): Report = throw error
    def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
      Map.empty
    def cardAssets(cache: Path, tell: Event => Unit): CardAssets = CardAssets(Map.empty, Map.empty)

  "Workspace" should "start idle, with no lines" in {
    val workspace = synchronous(FakeSources(names))
    workspace.stage shouldBe Stage.Idle
    workspace.lines shouldBe Vector.empty[String]
  }

  "count" should "give the report and the names of every counted row" in {
    val sources = FakeSources(names)
    val workspace = synchronous(sources)
    val review = absent
    workspace.count(options, review) shouldBe Right(())
    val report = FakeSources(names).count(options, _ => ())
    workspace.stage shouldBe Stage.Counted(
      CountedRun(options, review, report, Vector.empty, Some(names.removed(PageId(3))))
    )
    // Top 1 and 1 spare: the two counted rows, "Three" not among them.
    report.ranking.rows.map(_.article.pageId) shouldBe Vector(PageId(1), PageId(2))
    sources.calls shouldBe Vector("count", "names")
    workspace.lines shouldBe Vector(
      "counted pageviews-202601-user.bz2",
      "counted pageviews-20260201-user.bz2",
      "redirects from 1970-01-01T00:00:00Z"
    )
  }

  it should "show the files counted of all while it counts" in {
    val seen = Vector.newBuilder[Stage]
    val sources = FakeSources(names)
    lazy val workspace: Workspace = Workspace(
      tell =>
        Engine(
          sources,
          event =>
            tell(event)
            (seen += workspace.stage): Unit
        ),
      body => body()
    )
    workspace.count(options, absent) shouldBe Right(())
    seen.result().take(2) shouldBe Vector(Stage.Counting(1, 2), Stage.Counting(2, 2))
  }

  it should "refuse a second count while one runs" in {
    val entered = CountDownLatch(1)
    val open = CountDownLatch(1)
    val sources = Held(FakeSources(names), entered, open)
    val threads = Vector.newBuilder[Thread]
    val workspace = Workspace(
      tell => Engine(sources, tell),
      body => (threads += Thread.ofPlatform().start(() => body())): Unit
    )
    workspace.count(options, absent) shouldBe Right(())
    entered.await()
    workspace.stage shouldBe Stage.Counting(0, 0)
    workspace.count(options, absent) shouldBe Left("a count is running")
    open.countDown()
    threads.result().foreach(_.join())
    workspace.stage shouldBe a[Stage.Counted]
  }

  it should "end failed with the error's description, and take a later count" in {
    val failing = synchronous(Failing(IOException("/a/private/path")))
    failing.count(options, absent) shouldBe Right(())
    failing.stage shouldBe Stage.Failed("a file could not be read or written: IOException")
    failing.count(options, absent) shouldBe Right(())
    failing.stage shouldBe Stage.Failed("a file could not be read or written: IOException")
  }

  it should "end failed on a fatal error, let it go on, and take a later count" in {
    val failing = synchronous(Failing(StackOverflowError("deep")))
    a[StackOverflowError] should be thrownBy failing.count(options, absent)
    failing.stage shouldBe Stage.Failed("stopped: StackOverflowError")
    // Not refused as running: the later count is started, and fails the same way.
    a[StackOverflowError] should be thrownBy failing.count(options, absent)
    failing.stage shouldBe Stage.Failed("stopped: StackOverflowError")
  }

  it should "end failed when the count cannot be started" in {
    val unstarted = Workspace(
      tell => Engine(FakeSources(names), tell),
      _ => throw IllegalStateException("no thread")
    )
    unstarted.count(options, absent) shouldBe Left("stopped: IllegalStateException")
    unstarted.stage shouldBe Stage.Failed("stopped: IllegalStateException")
    val fatal = Workspace(tell => Engine(FakeSources(names), tell), _ => throw OutOfMemoryError())
    an[OutOfMemoryError] should be thrownBy fatal.count(options, absent)
    fatal.stage shouldBe Stage.Failed("stopped: OutOfMemoryError")
  }

  it should "count again after a count has ended" in {
    val workspace = synchronous(FakeSources(names))
    workspace.count(options, absent) shouldBe Right(())
    workspace.count(options, absent) shouldBe Right(())
    workspace.stage shouldBe a[Stage.Counted]
  }

  it should "read an empty file as a new table" in {
    val sources = FakeSources(names)
    val workspace = synchronous(sources)
    val empty = Files.createTempFile(folder, "empty", ".tsv")
    workspace.count(options, empty) shouldBe Right(())
    workspace.stage match
      case Stage.Counted(run) => run.decisions shouldBe Vector.empty
      case other              => fail(s"not counted: $other")
  }

  it should "read the table's decisions" in {
    val workspace = synchronous(FakeSources(names))
    val table = Files.createTempFile(folder, "review", ".tsv")
    Files.writeString(table, "page_id\ttitle\tleave_out\tcard_name\n2\tTwo\tyes\t\n", UTF_8)
    workspace.count(options, table) shouldBe Right(())
    workspace.stage match
      case Stage.Counted(run) => run.decisions.map(_.title) shouldBe Vector("Two")
      case other              => fail(s"not counted: $other")
  }

  it should "refuse a file that is not a review table, counting nothing" in {
    val sources = FakeSources(names)
    val workspace = synchronous(sources)
    val table = Files.createTempFile(folder, "notes", ".tsv")
    Files.writeString(table, "these are notes\n", UTF_8)
    val refused = workspace.count(options, table)
    refused.isLeft shouldBe true
    refused.left.toOption.get should startWith(table.toString)
    sources.calls shouldBe empty
    workspace.stage shouldBe Stage.Idle
  }

  "lines" should "keep the last 500 texts" in {
    val workspace = Workspace(
      tell =>
        (1 to 600).foreach(n => tell(Event.Line(s"line ${n.toString}")))
        Engine(FakeSources(names), tell)
      ,
      body => body()
    )
    workspace.count(options, absent) shouldBe Right(())
    workspace.lines.size shouldBe Workspace.LineLimit
    workspace.lines.last shouldBe "redirects from 1970-01-01T00:00:00Z"
    workspace.lines.head shouldBe "line 104"
  }
