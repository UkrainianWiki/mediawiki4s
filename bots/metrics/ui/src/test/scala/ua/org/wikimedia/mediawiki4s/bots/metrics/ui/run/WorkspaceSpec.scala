package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.atomic.{AtomicBoolean, AtomicInteger, AtomicReference}
import java.util.concurrent.{CompletableFuture, CountDownLatch, TimeUnit}

import org.scalatest.Assertion
import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.ui.ProjectFolder
import ua.org.wikimedia.mediawiki4s.bots.metrics.{FakeReads, InputFiles, YearEvents}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistorySite
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class WorkspaceSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:

  import WorkspaceSpec.*

  private val LimitSeconds = 30L

  // The end of a run is seen only in the view: nothing of the run is left to open a gate.
  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val Began = Instant.parse("2025-06-01T12:00:00Z")

  private val options =
    ProjectFolder(folder(), folder()).options(2025, keep = false, history = true, None) match
      case Right(made) => made
      case Left(why)   => throw IllegalStateException(why)

  private val Begun = RunEvent.Begun(
    Vector(
      BegunActivity("photos", "Photos", "contests"),
      BegunActivity("contest", "Contest", "contests")
    ),
    Vector(ProgrammePlace("contests", "Contests", "content", "Content", Some("Campaigns")))
  )

  private val Lists =
    ListedSizes(3, 0, 2, 0, None, Vector("#ExampleWeek"), Vector.empty, nothing = false)
  private val Figures = Vector(FigureData("files", Some(4), Vector.empty))

  private val NotRead = Failure("HttpError(503)", FailureKind.Wiki)

  private def reached(gate: CountDownLatch): Assertion =
    gate.await(LimitSeconds, TimeUnit.SECONDS) shouldBe true

  private def ended(workspace: Workspace, as: String): Assertion =
    eventually {
      workspace.view.ended shouldBe Some(as)
      workspace.view.state shouldBe "ended"
    }

  /** A workspace whose runs each do `body`. */
  private def running(body: (RunEvent => Unit) => Outcome): Workspace =
    Workspace((_, _, tell) => body(tell), () => Began)

  /** The view once a run that tells `events` has told them; the run then ends. */
  private def viewAfter(of: Options, events: RunEvent*): RunView =
    val (told, open) = (CountDownLatch(1), CountDownLatch(1))
    val workspace = Workspace(
      (_, _, tell) =>
        events.foreach(tell)
        told.countDown()
        open.await()
        Outcome.Done
      ,
      () => Began
    )
    workspace.start(of) shouldBe true
    reached(told)
    val seen = workspace.view
    open.countDown()
    ended(workspace, "done")
    seen

  /** A project of one activity with a typed number, which the real engine counts. */
  private final class CountedProject:
    private val dir = folder()
    private val header = "activity\tname\tprogramme\tstart\tend\tsource\tvalue\tcounts"
    private val row = "photos\tPhotos\tcontests\t2025-03-10\t2025-03-20\ttyped\t3\tfiles"
    write(dir.resolve("activities.tsv"), Vector(header, row))
    val project: ProjectFolder = ProjectFolder(dir, dir.resolve("cache"))
    val options: Options =
      project.options(2025, keep = false, history = false, None).fold(fail(_), identity)

    def engine(tell: RunEvent => Unit): Engine =
      val files = HistorySite(Map.empty).files(dir.resolve("history"))
      val history = HistorySource(files, tell)
      Engine(FakeReads(), history, tell, () => Began)

  "Workspace" should "be idle before any count" in {
    val workspace = running(_ => Outcome.Done)
    workspace.view shouldBe
      RunView(
        "idle",
        None,
        None,
        None,
        None,
        Vector.empty,
        Vector.empty,
        None,
        false,
        Vector.empty,
        false,
        None,
        None,
        false,
        None
      )
    workspace.stop() shouldBe false
  }

  it should "run a count on a virtual thread of its own" in {
    val thread = CompletableFuture[(String, Boolean)]()
    val asked = AtomicReference(Option.empty[Options])
    val workspace = Workspace(
      (of, _, _) =>
        asked.set(Some(of))
        thread.complete((Thread.currentThread.getName, Thread.currentThread.isVirtual))
        Outcome.Done
      ,
      () => Began
    )
    workspace.start(options) shouldBe true
    thread.get(LimitSeconds, TimeUnit.SECONDS) shouldBe ("metrics-count", true)
    ended(workspace, "done")
    asked.get shouldBe Some(options)
    (workspace.view.year, workspace.view.startedAt) shouldBe (Some(2025), Some(Began))
  }

  it should "stop a count that waits in a download, and count again after" in {
    val held = CountDownLatch(1)
    val runs = AtomicInteger()
    val workspace = running { tell =>
      if runs.incrementAndGet() == 1 then
        tell(Begun)
        tell(RunEvent.Downloading("example.tsv.bz2", Some(7L)))
        held.countDown()
        CountDownLatch(1).await()
      Outcome.Done
    }
    workspace.start(options) shouldBe true
    reached(held)
    workspace.view.step shouldBe Some(StepView("download", Some("example.tsv.bz2"), Some(7L)))
    workspace.stop() shouldBe true
    ended(workspace, "stopped")
    workspace.view.step shouldBe None
    workspace.view.messages shouldBe empty
    workspace.stop() shouldBe false
    workspace.start(options) shouldBe true
    ended(workspace, "done")
  }

  it should "say that it is stopping until the count has ended" in {
    val (held, interrupted, open) = (CountDownLatch(1), CountDownLatch(1), CountDownLatch(1))
    val workspace = running { tell =>
      tell(Begun)
      held.countDown()
      try CountDownLatch(1).await()
      catch case _: InterruptedException => interrupted.countDown()
      open.await()
      Outcome.Incomplete
    }
    workspace.start(options) shouldBe true
    reached(held)
    workspace.stop() shouldBe true
    reached(interrupted)
    workspace.view.state shouldBe "stopping"
    workspace.start(options) shouldBe false
    workspace.saving(()) shouldBe None
    open.countDown()
    ended(workspace, "stopped")
    workspace.view.activities.map(_.state) shouldBe Vector("waiting", "waiting")
    workspace.view.messages shouldBe empty
  }

  it should "go no further than the next event when the interrupt was swallowed" in {
    val (held, swallowed, open) = (CountDownLatch(1), CountDownLatch(1), CountDownLatch(1))
    val further = AtomicInteger()
    val workspace = running { tell =>
      tell(Begun)
      held.countDown()
      try CountDownLatch(1).await()
      catch case _: InterruptedException => swallowed.countDown()
      open.await()
      tell(RunEvent.NotCounted("photos", NotRead))
      further.incrementAndGet()
      Outcome.Done
    }
    workspace.start(options) shouldBe true
    reached(held)
    workspace.stop() shouldBe true
    reached(swallowed)
    open.countDown()
    ended(workspace, "stopped")
    further.get shouldBe 0
    // What the interrupt broke is no failure of an activity.
    workspace.view.activities.map(_.state) shouldBe Vector("waiting", "waiting")
  }

  it should "end the engine's run at an activity's event when the interrupt was swallowed" in {
    val counted = CountedProject()
    val heard = AtomicReference(Vector.empty[RunEvent])
    lazy val workspace: Workspace = Workspace(
      (of, _, tell) =>
        counted
          .engine { event =>
            heard.updateAndGet(_ :+ event)
            // Told on the count's own thread, before any activity is.
            if event.isInstanceOf[RunEvent.Begun] then
              workspace.stop()
              Thread.interrupted()
            else tell(event)
          }
          .run(of),
      () => Began
    )
    workspace.start(counted.options) shouldBe true
    ended(workspace, "stopped")
    heard.get.dropWhile(!_.isInstanceOf[RunEvent.Begun]).drop(1) shouldBe
      Vector(YearEvents.ActivityBegun("photos"))
    counted.project.reports shouldBe empty
  }

  it should "end as stopped when the interrupt comes back as another failure" in {
    val held = CountDownLatch(1)
    val workspace = running { _ =>
      held.countDown()
      try
        CountDownLatch(1).await()
        Outcome.Done
      catch case e: InterruptedException => throw IOException("example", e)
    }
    workspace.start(options) shouldBe true
    reached(held)
    workspace.stop() shouldBe true
    ended(workspace, "stopped")
    workspace.view.messages shouldBe empty
  }

  it should "end as stopped when the run was interrupted" in {
    val workspace = running(_ => throw InterruptedException())
    workspace.start(options) shouldBe true
    ended(workspace, "stopped")
  }

  it should "not stop a count that writes its report" in {
    val (writing, open) = (CountDownLatch(1), CountDownLatch(1))
    val interrupted = AtomicReference(Option.empty[Boolean])
    val workspace = running { tell =>
      tell(Begun)
      tell(RunEvent.Writing)
      writing.countDown()
      open.await()
      interrupted.set(Some(Thread.currentThread.isInterrupted))
      tell(RunEvent.DecisionsKept("local/example.tsv"))
      tell(RunEvent.Written)
      Outcome.Done
    }
    workspace.start(options) shouldBe true
    reached(writing)
    workspace.view.state shouldBe "writing"
    workspace.stop() shouldBe false
    workspace.view.state shouldBe "writing"
    open.countDown()
    ended(workspace, "done")
    interrupted.get shouldBe Some(false)
    workspace.view.messages shouldBe RunEvent.DecisionsKept("local/example.tsv").line.toVector
  }

  it should "end a count that was asked to stop as it came to write, before it writes" in {
    val counted = CountedProject()
    import counted.project
    val asked = AtomicInteger()
    val stopped = AtomicReference(Vector.empty[Boolean])
    lazy val workspace: Workspace = Workspace(
      (of, _, tell) =>
        val heard: RunEvent => Unit = event =>
          if event == RunEvent.Writing && asked.incrementAndGet() == 1 then
            stopped.set(Vector(workspace.stop()))
          tell(event)
        counted.engine(heard).run(of)
      ,
      () => Began
    )
    workspace.start(counted.options) shouldBe true
    ended(workspace, "stopped")
    stopped.get shouldBe Vector(true)
    project.reports shouldBe empty
    Files.exists(counted.options.out.resolve("local/differences.tsv")) shouldBe false
    // The same count, not stopped, writes it.
    workspace.start(counted.options) shouldBe true
    ended(workspace, "done")
    workspace.view.written shouldBe true
    project.reports shouldBe Vector(2025)
  }

  it should "either stop a count or let it write, when both come at once" in {
    for _ <- 1 to Races do
      val ready = CountDownLatch(1)
      val written = AtomicInteger()
      val workspace = running { tell =>
        ready.countDown()
        tell(RunEvent.Writing)
        written.incrementAndGet()
        Outcome.Done
      }
      workspace.start(options) shouldBe true
      reached(ready)
      val stopped = workspace.stop()
      ended(workspace, if stopped then "stopped" else "done")
      written.get shouldBe (if stopped then 0 else 1)
  }

  it should "tell that an activity's editors were not followed, and leave its state counted" in {
    val lost = RunEvent.CohortNotCounted("photos", "HttpError(500)")
    val view =
      viewAfter(options, Begun, RunEvent.Counted("photos", Figures, Vector(Mark.SoFar)), lost)
    view.activities shouldBe Vector(
      RunActivity(
        "photos",
        "Photos",
        "contests",
        "counted",
        None,
        None,
        None,
        Some(Figures),
        Vector(Mark.SoFar),
        Vector.empty,
        None,
        None
      ),
      RunActivity(
        "contest",
        "Contest",
        "contests",
        "waiting",
        None,
        None,
        None,
        None,
        Vector.empty,
        Vector.empty,
        None,
        None
      )
    )
    view.messages shouldBe lost.line.toVector
  }

  it should "tell how far each activity is" in {
    val view =
      viewAfter(
        options,
        Begun,
        RunEvent.ListsRead("photos", Lists),
        RunEvent.NotCounted("contest", NotRead)
      )
    view.state shouldBe "counting"
    view.activities shouldBe Vector(
      RunActivity(
        "photos",
        "Photos",
        "contests",
        "listed",
        None,
        None,
        Some(Lists),
        None,
        Vector.empty,
        Vector.empty,
        None,
        None
      ),
      RunActivity(
        "contest",
        "Contest",
        "contests",
        "failed",
        Some("HttpError(503)"),
        Some("wiki"),
        None,
        None,
        Vector.empty,
        Vector.empty,
        None,
        None
      )
    )
    view.programmes shouldBe
      Vector(ProgrammePlace("contests", "Contests", "content", "Content", Some("Campaigns")))
  }

  it should "tell which activity is being counted, how far, and which wait for it" in {
    val steps = Vector(
      StepAt(ActivityStep.Lists, 9, Some(9), StepState.Done),
      StepAt(ActivityStep.Files, 5, Some(10), StepState.Doing),
      StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
    )
    def states(events: RunEvent*) =
      viewAfter(options, Begun +: events*).activities.map(of => (of.id, of.state, of.waitsFor))
    val turns = Vector(Vector("photos", "contest"))
    val lists = YearEvents.StageBegun(RunStage.Counting, turns)
    val photos = YearEvents.ActivityBegun("photos")
    states(lists, photos) shouldBe
      Vector(("photos", "counting", None), ("contest", "waiting", Some("photos")))
    states(YearEvents.StageBegun(RunStage.Counting, turns.head.map(Vector(_))), photos) shouldBe
      Vector(("photos", "counting", None), ("contest", "waiting", None))
    val view = viewAfter(options, Begun, lists, photos, YearEvents.ActivitySteps("photos", steps))
    view.activities.head.steps shouldBe Vector(
      ActivityStepView("lists", 9, Some(9), "done", None, None),
      ActivityStepView("files", 5, Some(10), "doing", None, None),
      ActivityStepView("accounts", 0, None, "waiting", None, None)
    )
    val row = StepAt(ActivityStep.Files, 5, None, StepState.Doing, Some(RowsAt(3, 30, 0.07)), 0)
    viewAfter(
      options,
      Begun,
      lists,
      photos,
      YearEvents.ActivitySteps("photos", Vector(row))
    ).activities.head.steps shouldBe
      Vector(ActivityStepView("files", 5, None, "doing", Some(RowsView(3, 30)), None))
    withClue("the next one's turn, then its counting: ") {
      val listed = Vector(lists, photos, RunEvent.ListsRead("photos", Lists))
      states(listed*) shouldBe Vector(("photos", "listed", None), ("contest", "waiting", None))
      states(listed :+ photos*) shouldBe
        Vector(("photos", "counting", None), ("contest", "waiting", Some("photos")))
    }
    viewAfter(
      options,
      Begun,
      lists,
      YearEvents.ActivityBegun("contest"),
      YearEvents.ActivitySteps("contest", steps),
      RunEvent.NotCounted("contest", NotRead)
    ).activities(1).steps shouldBe empty
  }

  it should "tell how far the count has got, until it ends" in {
    val stages = RunEvent.Stages(Vector(RunStage.Counting, RunStage.Writing))
    val begun =
      YearEvents.StageBegun(RunStage.Counting, Vector(Vector("photos"), Vector("contest")))
    viewAfter(options, Begun).progress shouldBe None
    val one = RunEvent.Counted("photos", Figures, Vector.empty)
    viewAfter(options, Begun, stages, begun, one).progress.map(of =>
      (of.stage, of.done, of.of)
    ) shouldBe
      Some(("counting", 1, 2))
    val workspace = running { tell =>
      Vector(Begun, stages, begun, one).foreach(tell)
      Outcome.Incomplete
    }
    workspace.start(options) shouldBe true
    ended(workspace, "incomplete")
    workspace.view.progress shouldBe None
  }

  it should "leave the activities as they were when it is stopped" in {
    val held = CountDownLatch(1)
    val workspace = running { tell =>
      tell(Begun)
      tell(YearEvents.StageBegun(RunStage.Counting, Vector(Vector("photos", "contest"))))
      tell(YearEvents.ActivityBegun("photos"))
      held.countDown()
      CountDownLatch(1).await()
      Outcome.Done
    }
    workspace.start(options) shouldBe true
    reached(held)
    workspace.stop() shouldBe true
    ended(workspace, "stopped")
    workspace.view.activities.map(of => (of.state, of.waitsFor)) shouldBe
      Vector.fill(2)(("waiting", None))
  }

  it should "keep how long a whole count took for the next one, and only a whole one" in {
    val counted = CountedProject()
    def times = RunTimes.read(counted.options, ReadSource.Api)
    def count(outcome: Outcome => Outcome, as: String): Unit =
      val workspace = Workspace(
        (of, _, tell) => outcome(counted.engine(tell).run(of)),
        () => Began
      )
      workspace.start(counted.options) shouldBe true
      ended(workspace, as): Unit
    count(_ => Outcome.Incomplete, "incomplete")
    times shouldBe None
    count(identity, "done")
    times.map(_.stages.keySet) shouldBe Some(Set("counting", "writing"))
    withClue("its one activity is typed, so it is no work: ")(
      times.map(_.activities) shouldBe Some(Map.empty)
    )
  }

  it should "keep the earlier times after a count from saved answers" in {
    val stages = RunEvent.Stages(Vector(RunStage.Counting, RunStage.Writing))
    val begun = YearEvents.StageBegun(RunStage.Counting, Vector(Vector("photos")))
    val of = CountedProject().options
    def count(used: RunEvent, took: Long): Option[Double] =
      val time = AtomicReference(Began)
      val workspace = Workspace(
        (_, _, tell) =>
          Vector(Begun, stages, begun).foreach(tell)
          time.set(Began.plusSeconds(took))
          Vector(used, RunEvent.Writing, RunEvent.Written).foreach(tell)
          Outcome.Done
        ,
        () => time.get
      )
      workspace.start(of) shouldBe true
      ended(workspace, "done")
      RunTimes.read(of, ReadSource.Api).flatMap(_.stages.get("counting"))
    count(RunEvent.AnswersUsed(0, 9000), 2400) shouldBe Some(2400)
    count(RunEvent.AnswersUsed(9000, 10), 3) shouldBe Some(2400)
    count(RunEvent.AnswersUsed(10, 9000), 1200) shouldBe Some(1200)
  }

  it should "go by the times of the counts that read the replicas only when it reads them too" in {
    val stages = RunEvent.Stages(Vector(RunStage.Later, RunStage.Writing))
    val begun = YearEvents.StageBegun(RunStage.Later, Vector.empty)
    val of = CountedProject().options
    def count(used: Option[RunEvent], took: Long): Option[Int] =
      val time = AtomicReference(Began)
      val left = AtomicReference(Option.empty[Int])
      lazy val workspace: Workspace = Workspace(
        (_, _, tell) =>
          (used.toVector ++ Vector(Begun, stages, begun)).foreach(tell)
          left.set(workspace.view.progress.flatMap(_.secondsLeft))
          time.set(Began.plusSeconds(took))
          Vector(RunEvent.AnswersUsed(0, 9000), RunEvent.Writing, RunEvent.Written).foreach(tell)
          Outcome.Done
        ,
        () => time.get
      )
      workspace.start(of) shouldBe true
      ended(workspace, "done")
      left.get
    val replicas = Some(RunEvent.ReplicasUsed("example"))
    count(None, 2400) shouldBe None
    withClue("the wikis' times tell nothing of the replicas: ")(count(replicas, 60) shouldBe None)
    def kept(source: ReadSource) = RunTimes.read(of, source).flatMap(_.stages.get("later"))
    (kept(ReadSource.Api), kept(ReadSource.Replicas)) shouldBe (Some(2400), Some(60))
    count(replicas, 60).exists(_ < 120) shouldBe true
    count(None, 2400).exists(_ > 1200) shouldBe true
  }

  it should "tell how long a long list has left, and that the whole takes as long at least" in {
    val time = AtomicReference(Began)
    val done = CountDownLatch(1)
    val workspace = Workspace(
      (_, _, tell) =>
        def files(done: Int) = YearEvents.ActivitySteps(
          "photos",
          Vector(StepAt(ActivityStep.Files, done, Some(82000), StepState.Doing))
        )
        val turns = Vector(Vector("photos", "contest"))
        Vector(
          Begun,
          RunEvent.Stages(Vector(RunStage.Counting, RunStage.Writing)),
          YearEvents.StageBegun(RunStage.Counting, turns),
          YearEvents.ActivityBegun("photos"),
          files(0)
        ).foreach(tell)
        time.set(Began.plusSeconds(600))
        tell(files(20500))
        done.countDown()
        CountDownLatch(1).await()
        Outcome.Done
      ,
      () => time.get
    )
    workspace.start(CountedProject().options) shouldBe true
    reached(done)
    val view = workspace.view
    view.activities.map(_.steps.flatMap(_.secondsLeft)) shouldBe Vector(Vector(1800), Vector.empty)
    view.progress.map(of => (of.secondsLeft, of.atLeast)) shouldBe Some((Some(1800), true))
    workspace.stop() shouldBe true
    ended(workspace, "stopped"): Unit
  }

  it should "count the same with times that cannot be read" in {
    def reportOf(spoil: Options => Unit): String =
      val counted = CountedProject()
      spoil(counted.options)
      val workspace = Workspace((of, _, tell) => counted.engine(tell).run(of), () => Began)
      workspace.start(counted.options) shouldBe true
      ended(workspace, "done")
      Files.readString(counted.options.out.resolve("activity-figures.tsv"))
    def broken(of: Options): Unit =
      Files.createDirectories(of.cache)
      Files.writeString(RunTimes.fileOf(of, ReadSource.Api), "no gzip"): Unit
    reportOf(broken) shouldBe reportOf(_ => ())
  }

  it should "tell decisions that differ apart from the problems that the check shows" in {
    val error = ReadError("decisions.tsv", None, None, "they differ")
    def endAfter(event: RunEvent) =
      val workspace = running { tell =>
        tell(event)
        Outcome.Refused(Vector(error))
      }
      workspace.start(options) shouldBe true
      eventually(workspace.view.state shouldBe "ended")
      (workspace.view.ended, workspace.view.messages)
    endAfter(RunEvent.DecisionsDiffer(error)) shouldBe
      (Some("decisions-differ"), Vector(error.text))
    endAfter(RunEvent.Problem(error)) shouldBe (Some("refused"), Vector.empty)
  }

  it should "keep the figures of what was counted when it ends without a report" in {
    val workspace = running { tell =>
      tell(Begun)
      tell(RunEvent.ListsRead("photos", Lists))
      tell(RunEvent.Counted("photos", Figures, Vector.empty))
      throw IOException("no luck")
    }
    workspace.start(options) shouldBe true
    ended(workspace, "failed")
    val photos = workspace.view.activities.head
    (photos.listed, photos.figures) shouldBe (Some(Lists), Some(Figures))
    workspace.view.written shouldBe false
  }

  it should "leave the activities as they are for one counted only for its retention" in {
    val before = viewAfter(options, Begun)
    val after =
      viewAfter(options, Begun, RunEvent.CohortListsRead("old"), RunEvent.CohortCounted("old"))
    after.activities shouldBe before.activities
  }

  it should "tell of one with edit history files what it reads and what it waits for" in {
    val wikis = Vector("uk.wikipedia")
    val units = Vector("photos", "contest").map(RunUnit.ofYear)
    val (photos, contest) =
      (YearEvents.ActivityBegun("photos"), YearEvents.ActivityBegun("contest"))
    val begun = Vector(
      Begun,
      RunEvent.Passes(Vector(HistoryPass(wikis, units, 10))),
      RunEvent.StageBegun(RunStage.Counting, Vector(units)),
      photos
    )
    def states(events: RunEvent*) = viewAfter(options, begun ++ events*).activities
      .map(of => (of.id, of.state, of.waitsFor, of.history))
    states() shouldBe Vector(
      ("photos", "reading", None, None),
      ("contest", "waiting", Some("photos"), None)
    )
    val read = Vector(RunEvent.ListsRead("photos", Lists), contest)
    val waits = Some(HistoryView(wikis, None))
    states(read*) shouldBe
      Vector(("photos", "listed", None, waits), ("contest", "reading", None, None))
    val passing = read ++ Vector(
      RunEvent.ListsRead("contest", Lists),
      RunEvent.PassBegun(wikis),
      RunEvent.PassMeasured(wikis, 6, 10)
    )
    val half = Some(HistoryView(wikis, Some(60)))
    states(passing*) shouldBe
      Vector(("photos", "listed", None, half), ("contest", "listed", None, half))
    states(passing ++ Vector(RunEvent.PassEnded(wikis), photos)*) shouldBe Vector(
      ("photos", "counting", None, None),
      ("contest", "listed", Some("photos"), None)
    )
    withClue("the pass cannot come before a person continues the other: ")(
      states(read :+ RunEvent.PutOff(RunUnit.ofYear("contest"))*) shouldBe Vector(
        ("photos", "listed", Some("contest"), None),
        ("contest", "put-off", None, None)
      )
    )
  }

  it should "tell the step of the count" in {
    def step(events: RunEvent*) = viewAfter(options, events*).step
    step() shouldBe None
    step(RunEvent.AskingUserPages) shouldBe Some(StepView("user-pages", None, None))
    step(RunEvent.AskingUserPages, RunEvent.NamesAsWritten(PrefixesLeft(1, Vector.empty))) shouldBe
      Some(StepView("user-pages", None, None))
    step(RunEvent.AskingUserPages, Begun) shouldBe Some(StepView("files", None, None))
    step(Begun) shouldBe Some(StepView("files", None, None))
    // So there is a line also while the replicas are asked whether they are ready.
    step(RunEvent.ReplicasUsed("example"), Begun) shouldBe Some(StepView("files", None, None))
    step(Begun, RunEvent.Counted("photos", Figures, Vector(Mark.SoFar))) shouldBe
      Some(StepView("files", None, None))
    val downloading = RunEvent.Downloading("example.tsv.bz2", None)
    step(downloading) shouldBe Some(StepView("download", Some("example.tsv.bz2"), None))
    val counting = YearEvents.StageBegun(RunStage.Counting, Vector(Vector("photos")))
    val count = Some(StepView("count", None, None))
    step(downloading, counting) shouldBe count
    step(counting, RunEvent.Reading("example.tsv.bz2")) shouldBe count
    step(counting, RunEvent.ListsRead("photos", Lists)) shouldBe count
    step(RunEvent.LaterEdits("photos", 1, 1, 2)) shouldBe Some(StepView("later-edits", None, None))
    step(counting, RunEvent.Writing) shouldBe None
    viewAfter(options.copy(history = HistoryChoice.Off), Begun).step shouldBe
      Some(StepView("count", None, None))
  }

  it should "keep where the files are from and what went otherwise than asked, no other line" in {
    val kept = Vector(
      RunEvent.HistoryFrom("the dumps in /example", isFolder = true),
      RunEvent.HistoryPassedOver("2025-06", "en.wikipedia"),
      RunEvent.HistoryNotCovering("2025-05", "example"),
      RunEvent.HistoryByMonth("en.wikipedia", "example"),
      RunEvent.HistoryLacksWindows("en.wikipedia", "2025-05"),
      RunEvent.PickedOfChangedFile("en.wikipedia"),
      RunEvent.PickedOfMissingFile("en.wikipedia"),
      RunEvent.PickedNotKept("en.wikipedia", "IOException"),
      RunEvent.CohortNotCounted("photos", "IOException"),
      RunEvent.DifferencesChanged("a.tsv"),
      RunEvent.SavedMeanwhile("b.tsv"),
      RunEvent.DecisionsKept("c.tsv"),
      RunEvent.DecisionsDiffer(ReadError("decisions.tsv", None, None, "they differ")),
      RunEvent.NamesAsWritten(PrefixesLeft(1, Vector.empty)),
      RunEvent.OfEarlierRun(Vector("totals.tsv")),
      RunEvent.NotWritten("IOException"),
      RunEvent.NotPutBack("d.tsv"),
      RunEvent.NoHistory("example"),
      RunEvent.ReplicasUsed("example"),
      RunEvent.NoReplicas("example")
    )
    val others = Vector(
      RunEvent.AskingUserPages,
      Begun,
      RunEvent.HistoryUsed("2025-05"),
      RunEvent.PickedUsed("en.wikipedia"),
      RunEvent.Downloading("example.tsv.bz2", None),
      RunEvent.Reading("example.tsv.bz2"),
      RunEvent.ListsRead("photos", Lists),
      RunEvent.Counted("photos", Figures, Vector(Mark.SoFar)),
      RunEvent.NotCounted("contest", NotRead),
      RunEvent.CohortListsRead("old"),
      RunEvent.CohortCounted("old"),
      RunEvent.LaterEdits("photos", 1, 1, 2),
      RunEvent.Writing,
      RunEvent.Written
    )
    viewAfter(options, others ++ kept*).messages shouldBe kept.flatMap(_.line)
  }

  it should "tell where the files are from, and that they are the site's not among the messages" in {
    val site = RunEvent.HistoryFrom("the dumps' site", isFolder = false)
    val folder = RunEvent.HistoryFrom("the dumps in /example", isFolder = true)
    viewAfter(options, Begun).historyFrom shouldBe None
    val ofSite = viewAfter(options, Begun, site)
    (ofSite.historyFrom, ofSite.messages) shouldBe (site.line, Vector.empty)
    val ofFolder = viewAfter(options, Begun, folder)
    (ofFolder.historyFrom, ofFolder.messages) shouldBe (folder.line, folder.line.toVector)
  }

  it should "take an event also when it cannot work out how far the count is" in {
    val isBroken = AtomicBoolean(false)
    val workspace = Workspace(
      (_, _, tell) =>
        tell(Begun)
        isBroken.set(true)
        tell(RunEvent.Counted("photos", Figures, Vector.empty))
        tell(RunEvent.ActivityBegun(RunUnit.ofYear("contest")))
        isBroken.set(false)
        Outcome.Done
      ,
      () => if isBroken.get then throw ArithmeticException("no time") else Began
    )
    workspace.start(options) shouldBe true
    ended(workspace, "done")
    workspace.view.activities.map(_.state) shouldBe Vector("counted", "waiting")
    workspace.view.messages shouldBe Vector(
      "how far the count is could not be worked out: ArithmeticException"
    )
  }

  it should "lose nothing told by several threads at once" in {
    val ids = Vector.tabulate(Tellers)(n => s"activity-$n")
    val workspace = running { tell =>
      tell(RunEvent.Begun(ids.map(id => BegunActivity(id, id, "contests")), Vector.empty))
      val go = CountDownLatch(1)
      val threads = ids.map(id =>
        Thread.ofVirtual.start { () =>
          go.await()
          tell(RunEvent.Counted(id, Vector.empty, Vector.empty))
          tell(RunEvent.CohortNotCounted(id, "IOException"))
        }
      )
      go.countDown()
      threads.foreach(_.join())
      Outcome.Incomplete
    }
    workspace.start(options) shouldBe true
    ended(workspace, "incomplete")
    workspace.view.activities.map(_.state).distinct shouldBe Vector("counted")
    workspace.view.messages should have size Tellers
  }

  it should "say how a count ended" in {
    val outcomes = Vector(
      Outcome.Done -> "done",
      Outcome.Incomplete -> "incomplete",
      Outcome.Refused(Vector.empty) -> "refused",
      Outcome.NoHistory("example") -> "no-history",
      Outcome.NoReplicas("example") -> "no-replicas",
      Outcome.NothingCounted -> "nothing-counted"
    )
    for (outcome, as) <- outcomes do
      val workspace = running(_ => outcome)
      workspace.start(options) shouldBe true
      ended(workspace, as)
  }

  it should "say of an incomplete count whether it wrote the report" in {
    def incomplete(events: RunEvent*): Workspace =
      val workspace = running { tell =>
        events.foreach(tell)
        Outcome.Incomplete
      }
      workspace.start(options) shouldBe true
      ended(workspace, "incomplete")
      workspace
    incomplete(RunEvent.Writing, RunEvent.Written).view.written shouldBe true
    incomplete(RunEvent.Writing, RunEvent.NotWritten("IOException")).view.written shouldBe false
    incomplete(RunEvent.NotWritten("IOException")).view.written shouldBe false
  }

  it should "say of each count anew whether it wrote the report" in {
    val runs = AtomicInteger()
    val workspace = running { tell =>
      if runs.incrementAndGet() == 1 then tell(RunEvent.Written)
      Outcome.Incomplete
    }
    workspace.start(options) shouldBe true
    ended(workspace, "incomplete")
    workspace.view.written shouldBe true
    workspace.start(options) shouldBe true
    ended(workspace, "incomplete")
    workspace.view.written shouldBe false
  }

  it should "refuse a second count and a save while one runs" in {
    val (held, open) = (CountDownLatch(1), CountDownLatch(1))
    val workspace = running { _ =>
      held.countDown()
      open.await()
      Outcome.Done
    }
    val saved = AtomicInteger()
    workspace.start(options) shouldBe true
    reached(held)
    workspace.start(options) shouldBe false
    workspace.saving(saved.incrementAndGet()) shouldBe None
    saved.get shouldBe 0
    open.countDown()
    ended(workspace, "done")
    workspace.saving(saved.incrementAndGet()) shouldBe Some(1)
  }

  it should "refuse a count while something is saved, also after a save that failed" in {
    val workspace = running(_ => Outcome.Done)
    workspace.saving(workspace.start(options)) shouldBe Some(false)
    workspace.view.state shouldBe "idle"
    an[IOException] should be thrownBy workspace.saving {
      workspace.start(options) shouldBe false
      throw IOException("example")
    }
    workspace.start(options) shouldBe true
    ended(workspace, "done")
  }

  it should "refuse a count until the outer of two nested saves has ended" in {
    val workspace = running(_ => Outcome.Done)
    val started = workspace.saving {
      workspace.saving(()) shouldBe Some(())
      workspace.start(options)
    }
    started shouldBe Some(false)
    workspace.start(options) shouldBe true
    ended(workspace, "done")
  }

  it should "end as failed, with the class only, when the run throws" in {
    for error <- Vector(IOException("ExampleUser"), StackOverflowError("ExampleUser")) do
      val workspace = running(_ => throw error)
      workspace.start(options) shouldBe true
      ended(workspace, "failed")
      workspace.view.messages shouldBe Vector(error.getClass.getSimpleName)
      workspace.start(options) shouldBe true
      ended(workspace, "failed")
  }

private object WorkspaceSpec:
  private val Races = 200
  private val Tellers = 50
