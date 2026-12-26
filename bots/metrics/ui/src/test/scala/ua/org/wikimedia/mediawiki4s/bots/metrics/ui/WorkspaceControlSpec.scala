package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

import org.scalatest.Assertion
import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.*
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistoryFiles, HistorySite, HistoryStore}

/** Counts of the real engine in which a person skips activities or puts them off. */
class WorkspaceControlSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:

  private val LimitSeconds = 30L

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val Now = Instant.parse("2025-06-01T12:00:00Z")

  /** A project whose activities each list the category of their own id on one wiki. */
  private final class Project(ids: String*):
    val dir: Path = folder()
    private val header = "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcounts"
    private val rows = ids.map(id =>
      s"$id\t$id name\tcontests\t2025-03-10\t2025-03-20\tuk.wikipedia\tcategory\t$id\t"
    )
    write(dir.resolve("activities.tsv"), header +: rows)
    private val project = ProjectFolder(dir, dir.resolve("cache"))
    def options: Options =
      project.options(2025, keep = false, history = false, None).fold(fail(_), identity)

    val reads: HeldReads = HeldReads(FakeReads(), ids*)

    val workspace: Workspace = Workspace(
      (of, control, tell) =>
        val store = HistoryStore(dir.resolve("history"))
        val history = HistorySource(HistoryFiles(HistorySite(Map.empty).http, store), store, tell)
        Engine(reads, history, tell, () => Now, Engine.SizesPatience, Some(control)).run(of)
      ,
      () => Now
    )

    def begin(): Unit = workspace.start(options) shouldBe true: Unit

    /** Forgets the saved answers, so that the lists are asked for again. */
    def forget(): Unit =
      Option(options.cache.toFile.listFiles).toVector.flatten.foreach(_.delete())

    def report: Path = options.out.resolve("report.json")

    def states: Vector[String] = workspace.view.activities.map(_.state)

    def ended(as: String): Assertion = eventually {
      workspace.view.ended shouldBe Some(as)
      workspace.view.state shouldBe "ended"
    }

  /** One with a report of both of its activities. */
  private def counted(): Project =
    val project = Project("one", "two")
    project.reads.open("one")
    project.reads.open("two")
    project.begin()
    project.ended("done")
    project.reads.isAsked("one") shouldBe true
    project.reads.isAsked("two") shouldBe true
    project.forget()
    project

  /** The same after a second count, in which the first was skipped. */
  private def held(): Project =
    val project = counted()
    project.begin()
    project.reads.isAsked("one") shouldBe true
    project.workspace.skip("one") shouldBe true
    project.reads.open("two")
    project.ended("held")
    project

  "A skipped activity" should "be shown as such, and be neither done nor to be done" in {
    val project = Project("one", "two")
    import project.*
    begin()
    reads.isAsked("one") shouldBe true
    workspace.skip("one") shouldBe true
    reads.isAsked("two") shouldBe true
    states shouldBe Vector("skipped", "counting")
    val one = workspace.view.activities.head
    (one.why, one.failure, one.steps) shouldBe (None, None, Vector.empty)
    workspace.view.progress.map(of => (of.done, of.of)) shouldBe Some((0, 1))
    workspace.skip("two") shouldBe true
    ended("nothing-counted")
    states shouldBe Vector("skipped", "skipped")
    Files.exists(options.out) shouldBe false
  }

  it should "leave the year without a report one of the rest" in {
    val project = Project("one", "two")
    import project.*
    begin()
    reads.isAsked("one") shouldBe true
    workspace.skip("one") shouldBe true
    reads.open("two")
    ended("incomplete")
    (workspace.view.written, workspace.view.held) shouldBe (true, None)
    Files.exists(report) shouldBe true
    RunTimes.read(options) shouldBe None
  }

  "An activity put off" should "keep the count waiting for a person, who is told so" in {
    val project = Project("one", "two")
    import project.*
    begin()
    reads.isAsked("one") shouldBe true
    workspace.later("one") shouldBe true
    reads.isAsked("two") shouldBe true
    states shouldBe Vector("put-off", "counting")
    workspace.view.waits shouldBe false
    reads.open("two")
    eventually(workspace.view.waits shouldBe true)
    workspace.view.state shouldBe "counting"
    workspace.view.progress.map(_.secondsLeft) shouldBe Some(None)
    workspace.resume("one") shouldBe true
    reads.isAsked("one") shouldBe true
    workspace.view.waits shouldBe false
    states shouldBe Vector("counting", "counted")
    reads.open("one")
    ended("done")
    withClue("the time it waited is not that of the work: ")(RunTimes.read(options) shouldBe None)
  }

  "A stop" should "end a count that waits, after which nothing is skipped or put off" in {
    val project = Project("one", "two")
    import project.*
    begin()
    reads.isAsked("one") shouldBe true
    workspace.later("one") shouldBe true
    reads.open("two")
    eventually(workspace.view.waits shouldBe true)
    workspace.stop() shouldBe true
    val said = Vector(
      workspace.resume("one"),
      workspace.skip("one"),
      workspace.later("one"),
      workspace.finish()
    )
    said.distinct shouldBe Vector(false)
    ended("stopped")
    states shouldBe Vector("waiting", "counted")
    workspace.view.waits shouldBe false
    Files.exists(options.out) shouldBe false
  }

  "Finishing" should "skip what is not counted" in {
    val project = Project("one", "two", "three")
    import project.*
    workspace.finish() shouldBe false
    reads.open("one")
    begin()
    reads.isAsked("two") shouldBe true
    workspace.finish() shouldBe true
    ended("incomplete")
    states shouldBe Vector("counted", "skipped", "skipped")
    workspace.finish() shouldBe false
  }

  "A partial report" should "be held beside the year's, and saved once a person says so" in {
    val project = counted()
    import project.*
    val before = Files.readString(report)
    begin()
    reads.isAsked("one") shouldBe true
    workspace.skip("one") shouldBe true
    reads.open("two")
    ended("held")
    Files.readString(report) shouldBe before
    (workspace.view.held, workspace.view.written) shouldBe (Some(PartView(1, 2)), false)
    workspace.held.map(_.activities.map(_.id)) shouldBe Some(Vector("two"))
    workspace.saving(()) shouldBe Some(())
    workspace.saveHeld() shouldBe HeldSave.Saved
    ReportData.read(Files.readString(report)).map(_.activities.map(_.id)) shouldBe
      Some(Vector("two"))
    val view = workspace.view
    (view.state, view.ended, view.written, view.held) shouldBe
      ("ended", Some("incomplete"), true, None)
    workspace.held shouldBe None
    workspace.saveHeld() shouldBe HeldSave.NoneHeld
  }

  it should "stay held when it cannot be written" in {
    val project = held()
    import project.*
    val moved = options.out.resolveSibling("moved")
    Files.move(options.out, moved)
    Files.createFile(options.out)
    workspace.saveHeld() shouldBe HeldSave.NotWritten
    workspace.view.held shouldBe Some(PartView(1, 2))
    workspace.view.messages.mkString should include("cannot be written")
    Files.delete(options.out)
    Files.move(moved, options.out)
    workspace.saveHeld() shouldBe HeldSave.Saved
  }

  it should "be gone once another count begins, and not be saved while that runs" in {
    val project = held()
    import project.*
    forget()
    begin()
    workspace.view.held shouldBe None
    workspace.saveHeld() shouldBe HeldSave.Busy
    reads.isAsked("one") shouldBe true
    workspace.stop() shouldBe true
    ended("stopped"): Unit
  }

  "A control" should "change nothing of the view once its count has ended" in {
    val kept = AtomicReference(Option.empty[RunControl])
    val workspace = Workspace(
      (_, control, tell) =>
        control.begin(Vector("one"), Set.empty, tell)
        tell(RunEvent.Begun(Vector(BegunActivity("one", "One", "contests")), Vector.empty))
        kept.set(Some(control))
        Outcome.Done
      ,
      () => Now
    )
    workspace.start(Project("one").options) shouldBe true
    eventually(workspace.view.state shouldBe "ended")
    val before = workspace.view
    an[InterruptedException] should be thrownBy kept.get.get.skip("one")
    workspace.view shouldBe before
  }
