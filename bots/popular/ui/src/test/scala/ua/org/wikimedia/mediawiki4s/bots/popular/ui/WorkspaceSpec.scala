package ua.org.wikimedia.mediawiki4s.bots.popular.ui

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.{Instant, LocalDate}
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

import scala.collection.immutable.AbstractMap

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.popular.*
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, DisplayName}
import ua.org.wikimedia.mediawiki4s.bots.popular.review.Decision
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
    cards = Some(CardOptions(Path.of(""), None, CardSvg.DefaultRows)),
    publish = None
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

  /** The names `inner` holds; the first walk through them once `armed` is set tells `entered` and
    * waits for `open`. A decision's save walks them between its store and its write.
    */
  private final class GatedNames(
      inner: Map[PageId, DisplayName],
      armed: AtomicBoolean,
      entered: CountDownLatch,
      open: CountDownLatch
  ) extends AbstractMap[PageId, DisplayName]:
    def get(key: PageId): Option[DisplayName] = inner.get(key)
    def iterator: Iterator[(PageId, DisplayName)] =
      if armed.compareAndSet(true, false) then
        entered.countDown()
        open.await()
      inner.iterator
    def removed(key: PageId): Map[PageId, DisplayName] = inner.removed(key)
    def updated[V >: DisplayName](key: PageId, value: V): Map[PageId, V] =
      inner.updated(key, value)

  /** Sources that count as `inner` does and suggest `suggested` as the names. */
  private final class Suggesting(inner: Sources, suggested: Map[PageId, DisplayName])
      extends Sources:
    def count(options: Options, tell: Event => Unit): Report = inner.count(options, tell)
    def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
      suggested
    def cardAssets(cache: Path, tell: Event => Unit): CardAssets = inner.cardAssets(cache, tell)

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
      s"a new review table: ${review.toString}",
      "page views of January 2026 (1 of 2)",
      "page views of 1 February 2026 (2 of 2)",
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
    seen.result().take(2).map(reached) shouldBe Vector(
      Some(Progress(Phase.Views, 1, Some(2))),
      Some(Progress(Phase.Views, 2, Some(2)))
    )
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
    workspace.stage shouldBe a[Stage.Counting]
    reached(workspace.stage) shouldBe None
    workspace.count(options, absent) shouldBe Left("a count is running")
    open.countDown()
    threads.result().foreach(_.join())
    workspace.stage shouldBe a[Stage.Counted]
  }

  /** How far the count of `stage` is. */
  private def reached(stage: Stage): Option[Progress] = stage match
    case Stage.Counting(count) => count.reached.map(_.progress)
    case _                     => None

  /** A workspace whose count runs `body` on a thread of its own, and that thread, once started. */
  private def threaded(
      body: (Event => Unit) => Unit
  ): (workspace: Workspace, thread: () => Thread) =
    val started = AtomicReference(Option.empty[Thread])
    val inner = FakeSources(names)
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report =
        body(tell)
        inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        inner.names(wiki, rows, tell)
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets = inner.cardAssets(cache, tell)
    val workspace = Workspace(
      tell => Engine(sources, tell),
      run => started.set(Some(Thread.ofPlatform().start(() => run())))
    )
    (workspace = workspace, thread = () => started.get.getOrElse(fail("no thread")))

  "stop" should "end a count that waits, and leave the workspace free for another" in {
    val entered = CountDownLatch(1)
    val never = CountDownLatch(1)
    val waiting = threaded { _ =>
      entered.countDown()
      never.await()
    }
    waiting.workspace.count(options, absent) shouldBe Right(())
    entered.await()
    waiting.workspace.stop()
    waiting.thread().join()
    waiting.workspace.stage shouldBe Stage.Stopped
    never.countDown()
    waiting.workspace.count(options, absent) shouldBe Right(())
    waiting.thread().join()
    waiting.workspace.stage shouldBe a[Stage.Counted]
  }

  it should "end a count that lost the interrupt at the next thing it tells" in {
    val entered = CountDownLatch(1)
    val stopped = CountDownLatch(1)
    val further = AtomicBoolean(false)
    val deaf = threaded { tell =>
      entered.countDown()
      while stopped.getCount > 0 do
        try stopped.await()
        catch case _: InterruptedException => ()
      tell(Event.Line("reading on"))
      further.set(true)
    }
    deaf.workspace.count(options, absent) shouldBe Right(())
    entered.await()
    deaf.workspace.stop()
    deaf.workspace.stage match
      case Stage.Counting(count) => count.stopping shouldBe true
      case other                 => fail(s"not counting: $other")
    stopped.countDown()
    deaf.thread().join()
    further.get shouldBe false
    deaf.workspace.stage shouldBe Stage.Stopped
  }

  it should "tell a failure that the stop brought about as a stop" in {
    val entered = CountDownLatch(1)
    val never = CountDownLatch(1)
    val failing = threaded { _ =>
      entered.countDown()
      try never.await()
      catch case e: InterruptedException => throw IOException("closed", e)
    }
    failing.workspace.count(options, absent) shouldBe Right(())
    entered.await()
    failing.workspace.stop()
    failing.thread().join()
    failing.workspace.stage shouldBe Stage.Stopped
  }

  it should "leave an ended count as it is" in {
    val workspace = synchronous(FakeSources(names))
    workspace.stop()
    workspace.stage shouldBe Stage.Idle
    workspace.count(options, absent) shouldBe Right(())
    workspace.stop()
    workspace.stage shouldBe a[Stage.Counted]
    Thread.currentThread.isInterrupted shouldBe false
  }

  "count" should "end failed with the error's description, and take a later count" in {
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

  it should "tell whether the review table is new or how many decisions it read" in {
    val review = absent
    val workspace = synchronous(FakeSources(names))
    workspace.count(options, review) shouldBe Right(())
    workspace.lines.head shouldBe s"a new review table: ${review.toString}"
    val table = Files.createTempFile(folder, "review", ".tsv")
    Files.writeString(table, "page_id\ttitle\tleave_out\n2\tTwo\tyes\n", UTF_8)
    workspace.count(options, table) shouldBe Right(())
    workspace.lines.head shouldBe s"read 1 decision from ${table.toString}"
    Files.writeString(table, "page_id\ttitle\tleave_out\n1\tOne\t\n2\tTwo\tyes\n", UTF_8)
    workspace.count(options, table) shouldBe Right(())
    workspace.lines.head shouldBe s"read 2 decisions from ${table.toString}"
  }

  "unclaimed" should "give back the run as it was, with the lines told since the claim" in {
    val before = Snapshot(Stage.Idle, Vector("an earlier line"), Some("not saved"))
    val claimed = Snapshot(
      Stage.Counting(Ongoing(Instant.EPOCH)),
      Vector("logo not found on Commons: x.png"),
      None
    )
    Workspace.unclaimed(before, claimed) shouldBe
      Snapshot(
        Stage.Idle,
        Vector("an earlier line", "logo not found on Commons: x.png"),
        Some("not saved")
      )
    val full = Snapshot(Stage.Idle, Vector.tabulate(Workspace.LineLimit)(_.toString), None)
    Workspace.unclaimed(full, claimed).lines.last shouldBe "logo not found on Commons: x.png"
    Workspace.unclaimed(full, claimed).lines.size shouldBe Workspace.LineLimit
  }

  it should "keep a line told while a review table it cannot read was being read" in {
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)
    val reading = CountDownLatch(1)
    val refuse = CountDownLatch(1)
    val inner = FakeSources(names)
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report = inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        inner.names(wiki, rows, tell)
      // The previews' first load of the fonts, held, then telling a line.
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets =
        entered.countDown()
        release.await()
        tell(Event.Line("logo not found on Commons: x.png"))
        inner.cardAssets(cache, tell)
    // The read of the table, held between the claim and its refusal.
    val read = (path: Path) =>
      reading.countDown()
      refuse.await()
      Left(s"${path.toString}: not a review table")
    val workspace = Workspace(tell => Engine(sources, tell), body => body(), read)
    workspace.count(options, absent) shouldBe Right(())
    val previews = Thread.ofPlatform().start(() => workspace.previews: Unit)
    entered.await()
    val table = Files.createTempFile(folder, "notes", ".tsv")
    Files.writeString(table, "these are notes\n", UTF_8)
    val refused = AtomicReference(Option.empty[Either[String, Unit]])
    val counting = Thread.ofPlatform().start { () =>
      refused.set(Some(workspace.count(options, table)))
    }
    reading.await()
    release.countDown()
    previews.join()
    refuse.countDown()
    counting.join()
    refused.get shouldBe Some(Left(s"${table.toString}: not a review table"))
    workspace.stage shouldBe a[Stage.Counted]
    workspace.lines.last shouldBe "logo not found on Commons: x.png"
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
    // The review table's line, 600 lines, two files counted and the redirects: 104 go.
    workspace.lines.head shouldBe "line 104"
  }

  "count" should "be refused while a decision is saved, and then count with it" in {
    val armed = AtomicBoolean(false)
    val entered = CountDownLatch(1)
    val open = CountDownLatch(1)
    val gated = GatedNames(names.removed(PageId(3)), armed, entered, open)
    val workspace = synchronous(Suggesting(FakeSources(names), gated))
    val review = absent
    workspace.count(options, review) shouldBe Right(())
    armed.set(true)
    val deciding = Thread.ofPlatform().start { () =>
      workspace.decide(PageId(1), Some("a duplicate"), None): Unit
    }
    entered.await()
    // Stored, not yet saved: a count now would read the table without the decision.
    workspace.count(options, review) shouldBe Left("a decision or write is being saved")
    open.countDown()
    deciding.join()
    workspace.count(options, review) shouldBe Right(())
    workspace.stage match
      case Stage.Counted(run) =>
        // The saved table has a row per counted article; the decision is in it.
        run.decisions.find(_.pageId.contains(PageId(1))) shouldBe
          Some(Decision(Some(PageId(1)), PageTitle("One"), None, Some("a duplicate")))
      case other => fail(s"not counted: ${other.toString}")
  }

  it should "be refused while a write runs, and count once it has ended" in {
    val entered = CountDownLatch(1)
    val open = CountDownLatch(1)
    val inner = FakeSources(names)
    val sources = new Sources:
      def count(options: Options, tell: Event => Unit): Report = inner.count(options, tell)
      def names(wiki: String, rows: Vector[Ranked], tell: Event => Unit): Map[PageId, DisplayName] =
        inner.names(wiki, rows, tell)
      // The write's first fetch of the fonts, held.
      def cardAssets(cache: Path, tell: Event => Unit): CardAssets =
        entered.countDown()
        open.await()
        inner.cardAssets(cache, tell)
    val workspace = synchronous(sources)
    val review = absent
    workspace.count(options, review) shouldBe Right(())
    val place = Files.createTempDirectory(folder, "write")
    val writing = Thread.ofPlatform().start { () =>
      workspace.write(
        Format.Text,
        place.resolve("list.txt"),
        place.resolve("cards"),
        Some(place.resolve("review.tsv"))
      ): Unit
    }
    entered.await()
    workspace.count(options, review) shouldBe Left("a decision or write is being saved")
    open.countDown()
    writing.join()
    workspace.count(options, review) shouldBe Right(())
    workspace.stage shouldBe a[Stage.Counted]
  }

  "claim" should "claim again when the state changed between its read and its claim" in {
    val ref = AtomicReference("counted")
    val reads = AtomicInteger()
    val running = (now: String) =>
      // A line told while the cards load lands between the read and the claim, once.
      if reads.getAndIncrement() == 0 then ref.set("counted, a font's line told")
      now.startsWith("counting")
    Workspace.claim(ref, running, "counting") shouldBe Some("counted, a font's line told")
    ref.get shouldBe "counting"
  }

  it should "be refused when a count was claimed between its read and its claim" in {
    val ref = AtomicReference("counted")
    val reads = AtomicInteger()
    val running = (now: String) =>
      if reads.getAndIncrement() == 0 then ref.set("counting elsewhere")
      now.startsWith("counting")
    Workspace.claim(ref, running, "counting") shouldBe None
    ref.get shouldBe "counting elsewhere"
  }
