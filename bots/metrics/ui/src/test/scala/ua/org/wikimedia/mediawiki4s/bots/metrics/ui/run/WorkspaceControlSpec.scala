package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}

import org.scalatest.Assertion
import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.ProjectFolder
import ua.org.wikimedia.mediawiki4s.bots.metrics.{
  ControlledRun,
  FakeReads,
  HeldReads,
  HistoryLines,
  InputFiles
}
import ua.org.wikimedia.mediawiki4s.dumps.history.{HistorySite, PartSpan}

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
        val files = HistorySite(Map.empty).files(dir.resolve("history"))
        val history = HistorySource(files, tell)
        Engine(reads, history, tell, () => Now, Some(Engine.SizesPatience), Some(control)).run(of)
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

  /** What the view had of a count after each event: the activities' states, by their ids, and how
    * many were done of how many.
    */
  private def followed(rows: String*)(
      act: (Workspace, RunEvent) => Unit
  ): Vector[(RunEvent, Map[String, String], Option[(Int, Int)])] =
    val dir = folder()
    val header = "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcohort"
    write(dir.resolve("activities.tsv"), header +: rows)
    write(dir.resolve("rules.tsv"), Seq("rule\tvalue", "year\tdays"))
    val options = ProjectFolder(dir, dir.resolve("cache"))
      .options(2025, keep = false, history = false, None)
      .fold(fail(_), identity)
    val seen = AtomicReference(Vector.empty[(RunEvent, Map[String, String], Option[(Int, Int)])])
    val made = AtomicReference(Option.empty[Workspace])
    val workspace = Workspace(
      (of, control, tell) =>
        def told(event: RunEvent): Unit =
          tell(event)
          val view = made.get.get.view
          val states = view.activities.map(one => one.id -> one.state).toMap
          seen.updateAndGet(
            _ :+ (event, states, view.progress.map(of => (of.done, of.of)))
          ): Unit
          act(made.get.get, event)
        val files = HistorySite(Map.empty).files(dir.resolve("history"))
        val history = HistorySource(files, told)
        Engine(FakeReads(), history, told, () => Now, Some(Engine.SizesPatience), Some(control))
          .run(of)
      ,
      () => Now
    )
    made.set(Some(workspace))
    workspace.start(options) shouldBe true
    eventually(workspace.view.state shouldBe "ended")
    seen.get

  private def row(id: String, start: String, end: String): String =
    s"$id\t$id name\tcontests\t$start\t$end\tuk.wikipedia\tcategory\t$id\tyes"

  private val Turn = row("turn", "2024-12-20", "2025-01-10")

  "An activity counted once more for its cohort" should "be shown as its year's count is" in {
    val seen = followed(Turn)((_, _) => ())
    val since = seen.dropWhile((event, _, _) => !event.isInstanceOf[RunEvent.Counted])
    since.map((_, states, _) => states("turn")).distinct shouldBe Vector("counted")
    since.head.last shouldBe Some((1, 1))
    val cohort = since.find((event, _, _) => event == RunEvent.CohortCounted("turn"))
    cohort.map(_.last) shouldBe Some(Some((1, 1)))
  }

  it should "be shown as put off and skipped with the two of them" in {
    val isFirst = AtomicReference(true)
    val seen = followed(Turn, row("two", "2025-03-10", "2025-03-20")) { (workspace, event) =>
      event match
        case RunEvent.ActivityBegun(_) if isFirst.getAndSet(false) =>
          workspace.later("turn") shouldBe true
          workspace.view.activities.map(_.state) shouldBe Vector("put-off", "waiting")
          workspace.skip("turn") shouldBe true: Unit
        case _ => ()
    }
    val (_, states, _) = seen.last
    states shouldBe Map("turn" -> "skipped", "two" -> "counted")
    val counted = seen.collect { case (RunEvent.Counted("two", _, _), _, progress) => progress }
    counted shouldBe Vector(Some((1, 2)))
  }

  "One counted for its cohort alone" should "not be work to do once it is skipped" in {
    val seen = followed(
      row("one", "2025-03-10", "2025-03-20").stripSuffix("yes"),
      row("old", "2024-03-10", "2024-03-20")
    ) { (workspace, event) =>
      event match
        case RunEvent.Counted("one", _, _) => workspace.finish() shouldBe true: Unit
        case _                             => ()
    }
    val skipped = seen.find((event, _, _) => event == RunEvent.CohortNotCounted("old", "skipped"))
    skipped.map(_.last) shouldBe Some(Some((1, 1)))
  }

  /** A run with the history files, whose lists are read before these. When only what is counted for
    * who stayed can be left out, by the progress, the control is asked to finish: not the first
    * `earlier` times that this is so. `None` when it never is after them.
    */
  private def finishedAfter(earlier: Int): Option[Boolean] =
    val dir = folder()
    val header = "activity\tname\tprogramme\tstart\tend\twiki\tsource\tvalue\tcohort"
    val old = row("old", "2024-03-10", "2024-03-20")
    write(dir.resolve("activities.tsv"), Seq(header, Turn, old))
    write(dir.resolve("rules.tsv"), Seq("rule\tvalue", "year\tdays"))
    val options = ProjectFolder(dir, dir.resolve("cache"))
      .options(2025, keep = false, history = true, None)
      .fold(fail(_), identity)
    val files = Vector(2024, 2025).map { year =>
      val line = HistoryLines.edit(1, Instant.parse(s"$year-01-05T12:00:00Z"))
      HistoryLines.name(PartSpan.OfYear(year)).copy(database = "ukwiki") -> HistoryLines.packed(
        line
      )
    }
    val progress = AtomicReference(RunProgress.of(None))
    val isListed = AtomicBoolean(false)
    val times = AtomicInteger(0)
    val answer = AtomicReference(Option.empty[Boolean])
    val run = ControlledRun(
      dir,
      options,
      FakeReads(),
      HistoryLines.site(files.toMap),
      () => Now
    ) { (control, event) =>
      val now = progress.updateAndGet(_.after(event, Now))
      if event.isInstanceOf[RunEvent.ListsRead] then isListed.set(true)
      val isOffered = isListed.get && now.view(Now).exists(_.cohorts > 0)
      if isOffered && times.getAndIncrement() == earlier then answer.set(Some(control.finish()))
    }
    run.ended.isRight shouldBe true
    run.events.exists(_.isInstanceOf[RunEvent.PassEnded]) shouldBe true
    answer.get

  "What the progress has left to finish without" should "be what the control can leave out" in {
    val answers = Iterator.from(0).map(finishedAfter).takeWhile(_.nonEmpty).flatten.toVector
    answers should not be empty
    answers.distinct shouldBe Vector(true)
  }

  "A skipped activity" should "be shown as such, and be one of the year that is not done" in {
    val project = Project("one", "two")
    import project.*
    begin()
    reads.isAsked("one") shouldBe true
    workspace.skip("one") shouldBe true
    reads.isAsked("two") shouldBe true
    states shouldBe Vector("skipped", "counting")
    val one = workspace.view.activities.head
    (one.why, one.failure, one.steps) shouldBe (None, None, Vector.empty)
    workspace.view.progress.map(of => (of.done, of.of, of.skipped)) shouldBe Some((0, 2, 1))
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
    RunTimes.read(options, ReadSource.Api) shouldBe None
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
    withClue("the time it waited is not that of the work: ")(
      RunTimes.read(options, ReadSource.Api) shouldBe None
    )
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

  "The view" should "say that a count waits exactly when its control does" in {
    val project = Project("one", "two", "three")
    import project.*
    val control = AtomicReference(Option.empty[RunControl])
    val workspace = Workspace(
      (of, made, tell) =>
        control.set(Some(made))
        val history = HistorySource(HistorySite(Map.empty).files(dir.resolve("history")), tell)
        Engine(reads, history, tell, () => Now, None, Some(made)).run(of)
      ,
      () => Now
    )
    def agree(waits: Boolean) = eventually {
      control.get.exists(_.waitingGroups > 0) shouldBe waits
      workspace.view.waits shouldBe waits
    }
    workspace.start(options) shouldBe true
    reads.isAsked("one") shouldBe true
    agree(false)
    workspace.later("one") shouldBe true
    reads.isAsked("two") shouldBe true
    agree(false)
    workspace.later("two") shouldBe true
    reads.isAsked("three") shouldBe true
    agree(false)
    reads.open("three")
    agree(true)
    workspace.skip("one") shouldBe true
    agree(true)
    workspace.resume("two") shouldBe true
    reads.isAsked("two") shouldBe true
    agree(false)
    reads.open("two")
    eventually(workspace.view.state shouldBe "ended")
  }

  "A control" should "change nothing of the view once its count has ended" in {
    val kept = AtomicReference(Option.empty[RunControl])
    val workspace = Workspace(
      (_, control, tell) =>
        control.begin(Vector(RunUnit.ofYear("one")), tell)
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
