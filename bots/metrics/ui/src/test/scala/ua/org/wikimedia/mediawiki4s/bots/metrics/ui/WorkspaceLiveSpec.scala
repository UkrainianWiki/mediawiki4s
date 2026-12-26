package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{ConcurrentLinkedQueue, CountDownLatch, LinkedBlockingQueue, TimeUnit}

import scala.jdk.CollectionConverters.*

import org.scalatest.Assertion
import org.scalatest.concurrent.Eventually
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import org.scalatest.time.{Seconds, Span}
import ua.org.wikimedia.mediawiki4s.bots.metrics.*

/** The report of what a count has so far, which is made while the count goes on. */
class WorkspaceLiveSpec extends AnyFlatSpec with Matchers with Eventually with InputFiles:

  private val LimitSeconds = 30L

  override implicit val patienceConfig: PatienceConfig =
    PatienceConfig(timeout = Span(LimitSeconds, Seconds))

  private val Now = Instant.parse("2025-06-01T12:00:00Z")

  private val options =
    ProjectFolder(folder(), folder())
      .options(2025, keep = false, history = true, None)
      .fold(why => throw IllegalStateException(why), identity)

  /** A report that says how many activities it has by its rules, and whom it skipped. */
  private def report(done: Int, skipped: Set[String]): ReportData = ReportData(
    ReportData.Format,
    2025,
    Now,
    None,
    false,
    false,
    Completeness.CountAgain,
    false,
    None,
    Map.empty,
    Vector.empty,
    skipped.toVector.sorted.map(NotCountedData(_, "", None, None)),
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector(RuleData("", "done", done.toString, true)),
    None
  )

  private val Begun =
    RunEvent.Begun(
      Vector("one", "two").map(id => BegunActivity(id, s"$id name", "contests")),
      Vector.empty
    )

  /** A count that does what the spec tells it, one thing after another, until it is let end. */
  private final class Project:
    private type Step = (RunControl, RunEvent => Unit) => Unit
    private val steps = LinkedBlockingQueue[Option[Step]]()

    val workspace: Workspace = Workspace(
      (_, control, tell) =>
        Iterator.continually(steps.take()).takeWhile(_.nonEmpty).flatten.foreach(_(control, tell))
        Outcome.Done
      ,
      () => Now
    )

    /** What was made, each with the thread it was made on. */
    private val making = ConcurrentLinkedQueue[(Int, Thread)]()

    def made: Vector[Int] = making.asScala.toVector.map((done, _) => done)
    def makers: Set[Thread] = making.asScala.map((_, by) => by).toSet

    def begin(): Unit =
      workspace.start(options) shouldBe true
      does((_, tell) => tell(Begun))

    /** The count does `step`; returns once it has. */
    def does(step: Step): Unit =
      val did = CountDownLatch(1)
      steps.put(
        Some { (control, tell) =>
          step(control, tell)
          did.countDown()
        }
      )
      reached(did): Unit

    /** The count has `done` activities, whose report `make` gives. */
    def counts(done: Int)(make: Set[String] => ReportData = report(done, _)): Unit =
      does((control, _) => control.tellSoFar(soFar(done)(make)))

    def soFar(done: Int)(make: Set[String] => ReportData): CountSoFar =
      CountSoFar(
        done,
        skipped =>
          making.add((done, Thread.currentThread)): Unit
          make(skipped)
        ,
        Vector.empty
      )

    /** Of how many activities the report is that is shown. */
    def shown: Option[String] = live.map(_.rules.head.value)

    def live: Option[ReportData] = workspace.live.map(_.data)

    def ends(): Unit =
      steps.put(None)
      eventually(workspace.view.state shouldBe "ended"): Unit

  private def reached(gate: CountDownLatch): Assertion =
    gate.await(LimitSeconds, TimeUnit.SECONDS) shouldBe true

  "What is counted so far" should "be shown under a number that grows with each report" in {
    val project = Project()
    import project.*
    workspace.live shouldBe None
    begin()
    workspace.view.live shouldBe None
    val numbers = for done <- 0 to 2 yield
      counts(done)()
      eventually(shown shouldBe Some(done.toString))
      workspace.view.live shouldBe workspace.live.map(_.number)
      workspace.view.live.get
    numbers shouldBe numbers.sorted.distinct
    // Nobody makes it anew because it is looked at.
    made shouldBe Vector(0, 1, 2)
    ends()
  }

  it should "be made on a thread of its own, the last state alone when several came" in {
    val project = Project()
    import project.*
    val (begun, open) = (CountDownLatch(1), CountDownLatch(1))
    begin()
    counts(0) { skipped =>
      begun.countDown()
      open.await()
      report(0, skipped)
    }
    reached(begun)
    // The count goes on meanwhile, or these would not return.
    for done <- 1 to 3 do counts(done)()
    workspace.view.live shouldBe None
    open.countDown()
    eventually(shown shouldBe Some("3"))
    made shouldBe Vector(0, 3)
    makers.map(of => (of.getName, of.isVirtual, of.isDaemon)) shouldBe
      Set((Workspace.LiveThread, false, true))
    ends()
  }

  it should "not go back when less is told after more" in {
    val project = Project()
    import project.*
    begin()
    counts(2)()
    eventually(shown shouldBe Some("2"))
    counts(1)()
    counts(3)()
    eventually(shown shouldBe Some("3"))
    made shouldBe Vector(2, 3)
    ends()
  }

  it should "be made again when a person skips something" in {
    val project = Project()
    import project.*
    begin()
    counts(1)()
    eventually(shown shouldBe Some("1"))
    val before = workspace.view.live.get
    does((_, tell) => tell(RunEvent.NotCounted("two", Failure.Skipped)))
    eventually(live.get.notCounted.map(_.id) shouldBe Vector("two"))
    workspace.view.live.get should be > before
    ends()
  }

  it should "stay as it was when it cannot be made, which one line tells" in {
    val project = Project()
    import project.*
    begin()
    counts(1)()
    eventually(shown shouldBe Some("1"))
    val before = workspace.view.live
    for done <- 2 to 3 do
      counts(done)(_ => throw IllegalStateException("ExampleUser"))
      eventually(made.lastOption shouldBe Some(done))
    eventually(
      workspace.view.messages shouldBe Vector(
        "the report of what is counted so far cannot be made: IllegalStateException"
      )
    )
    (workspace.view.live, shown, workspace.view.state) shouldBe (before, Some("1"), "counting")
    counts(4)()
    eventually(shown shouldBe Some("4"))
    workspace.view.messages shouldBe empty
    counts(5)(_ => throw OutOfMemoryError("example"))
    eventually(workspace.view.messages should have size 1)
    ends()
    (workspace.view.ended, workspace.view.messages) shouldBe (Some("done"), Vector.empty)
  }

  it should "be gone at the end, also when one is being made then" in {
    val project = Project()
    import project.*
    val (begun, open, over) = (CountDownLatch(1), CountDownLatch(1), CountDownLatch(1))
    begin()
    counts(1)()
    eventually(shown shouldBe Some("1"))
    counts(2) { skipped =>
      begun.countDown()
      open.await()
      try report(2, skipped)
      finally over.countDown()
    }
    reached(begun)
    ends()
    (workspace.view.live, workspace.live, workspace.counting(2025)) shouldBe (None, None, None)
    workspace.start(options) shouldBe true
    open.countDown()
    reached(over)
    for maker <- makers do maker.join(TimeUnit.SECONDS.toMillis(LimitSeconds))
    (workspace.view.live, workspace.live) shouldBe (None, None)
    ends()
  }

  it should "be gone as soon as the count is stopped, and not come back in the next" in {
    val project = Project()
    import project.*
    begin()
    counts(1)()
    eventually(shown shouldBe Some("1"))
    val before = workspace.view.live.get
    val controls = AtomicReference(Option.empty[RunControl])
    does((control, _) => controls.set(Some(control)))
    workspace.stop() shouldBe true
    (workspace.view.live, workspace.live) shouldBe (None, None)
    eventually(workspace.view.ended shouldBe Some("stopped"))
    begin()
    // Of the count that was stopped.
    controls.get.get.tellSoFar(soFar(9)(report(9, _)))
    counts(0)()
    eventually(shown shouldBe Some("0"))
    workspace.view.live.get should be > before
    made shouldBe Vector(1, 0)
    ends()
  }
