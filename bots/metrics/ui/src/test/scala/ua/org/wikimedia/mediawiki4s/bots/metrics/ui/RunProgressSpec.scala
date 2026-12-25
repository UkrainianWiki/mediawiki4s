package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.*

class RunProgressSpec extends AnyFlatSpec with Matchers:

  import RunEvent.{Writing => _, *}
  import RunStage.*

  private val Start = Instant.parse("2025-06-01T12:00:00Z")
  private val NoSizes =
    ListedSizes(0, 0, 0, 0, None, Vector.empty, Vector.empty, nothing = false)

  private def at(seconds: Long): Instant = Start.plusSeconds(seconds)

  /** The progress after `events`, each at so many seconds of the run. */
  private def after(times: Option[RunTimes], events: (Long, RunEvent)*): RunProgress =
    events.foldLeft(RunProgress.of(times)) { case (progress, (seconds, event)) =>
      progress.after(event, at(seconds))
    }

  private def views(times: Option[RunTimes], events: (Long, RunEvent)*): Vector[ProgressView] =
    events.toVector
      .scanLeft(RunProgress.of(times)) { case (progress, (seconds, event)) =>
        progress.after(event, at(seconds))
      }
      .zip(0L +: events.map((seconds, _) => seconds))
      .flatMap((progress, seconds) => progress.view(at(seconds)))

  private def counted(id: String) = Counted(id, Vector.empty, notFinal = false)
  private def failed(id: String) = NotCounted(id, Failure("HttpError(503)", FailureKind.Wiki))
  private def files(id: String, done: Int, of: Int) =
    ActivitySteps(id, Vector(StepAt(ActivityStep.Files, done, Some(of), StepState.Doing)))

  private val All = RunStage.values.toVector

  /** A run with every stage: two activities on one wiki and one on another, which fails. */
  private val Whole: Vector[(Long, RunEvent)] = Vector(
    0L -> Stages(All),
    1L -> StageBegun(Download, Vector.empty),
    5L -> Measured(Download, 50, 100),
    9L -> Measured(Download, 100, 100),
    10L -> StageBegun(Lists, Vector(Vector("a", "b"), Vector("c"))),
    10L -> ActivityBegun("a"),
    10L -> ActivityBegun("c"),
    20L -> files("a", 10, 100),
    21L -> failed("c"),
    30L -> files("a", 90, 100),
    // More was found than was thought: the part done is smaller, and the percent stays.
    31L -> files("a", 90, 900),
    40L -> ListsRead("a", NoSizes),
    40L -> ActivityBegun("b"),
    50L -> ListsRead("b", NoSizes),
    50L -> StageBegun(History, Vector.empty),
    60L -> Measured(History, 100, 200),
    70L -> Measured(History, 200, 200),
    70L -> StageBegun(Counting, Vector(Vector("a", "b"), Vector("c"))),
    70L -> ActivityBegun("a"),
    75L -> counted("a"),
    75L -> ActivityBegun("b"),
    80L -> counted("b"),
    80L -> StageBegun(Later, Vector.empty),
    81L -> Measured(Later, 0, 4),
    85L -> Measured(Later, 4, 4),
    86L -> RunEvent.Writing
  )

  private val Times =
    RunTimes(
      Map("lists" -> 1000, "history" -> 100, "counting" -> 60, "later" -> 30, "writing" -> 10),
      Map(
        "lists" -> Map("a" -> 900.0, "b" -> 100.0, "c" -> 10.0),
        "counting" -> Map("a" -> 50.0, "b" -> 10.0)
      )
    )

  "The percent of a run" should "never fall, and be below 100 until the report is written" in {
    for times <- Vector(None, Some(Times)) do
      val percents = views(times, Whole*).map(_.percent)
      percents.size should be > 20
      percents shouldBe percents.sorted
      percents.head shouldBe 0
      percents.distinct.size should be > 8
      percents.last should (be > 90 and be < 100)
      after(times, Whole :+ (90L -> Written)*).view(at(90)).map(_.percent) shouldBe Some(100)
  }

  it should "go by how long each stage took in the last count" in {
    val upTo = Whole.takeWhile { case (_, event) => event != StageBegun(History, Vector.empty) }
    after(None, upTo*).view(at(50)).get.percent should be < 60
    // Of 1200 s, and what a download may take beside them.
    after(Some(Times), upTo*).view(at(50)).get.percent should be > 75
  }

  it should "go by the longest of the groups counted at once" in {
    val events = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> StageBegun(Counting, Vector(Vector("a", "b", "c", "d"), Vector("e"), Vector("f"))),
      1L -> counted("e"),
      1L -> counted("f"),
      1L -> counted("a")
    )
    after(None, events*).view(at(1)).get.percent should (be > 15 and be < 26)
  }

  "The stage" should "be told with what is done of it, in activities or as a percentage" in {
    def told(until: Long) =
      val view = after(None, Whole.takeWhile((seconds, _) => seconds <= until)*).view(at(until)).get
      (view.stage, view.done, view.of, view.unit)
    told(5) shouldBe ("download", 50, 100, "percent")
    told(21) shouldBe ("lists", 1, 3, "activities")
    told(60) shouldBe ("history", 50, 100, "percent")
    withClue("one that failed before is done with: ")(
      told(75) shouldBe ("counting", 2, 3, "activities")
    )
    told(81) shouldBe ("later", 0, 100, "percent")
    told(86) shouldBe ("writing", 0, 100, "percent")
    after(None, Whole*).view(at(86)).get.stages shouldBe All.map(_.id)
  }

  it should "not be told before the stages are known" in {
    RunProgress.of(None).view(at(1)) shouldBe None
    after(None, 0L -> Begun(Vector.empty, Vector.empty)).view(at(1)) shouldBe None
    after(None, 0L -> Stages(All)).view(at(1)) shouldBe None
  }

  it should "count one of a retention like the others" in {
    val events = Vector(
      0L -> Stages(All.tail),
      0L -> StageBegun(Lists, Vector(Vector("old", "lost"), Vector("a"))),
      1L -> CohortListsRead("old"),
      2L -> CohortNotCounted("lost", "IOException")
    )
    after(None, events*).view(at(2)).get.done shouldBe 2
    val counting =
      events :+ (3L -> StageBegun(Counting, Vector(Vector("old", "lost"), Vector("a"))))
    after(None, counting :+ (4L -> CohortCounted("old"))*).view(at(4)).get.done shouldBe 2
  }

  private def group(size: Int): Vector[Vector[String]] =
    Vector.tabulate(size)(n => Vector(s"a$n"))

  private def onlyCounting(size: Int, each: Long, done: Int): Vector[(Long, RunEvent)] =
    Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> StageBegun(Counting, Vector(group(size).flatten))
    ) ++ (1 to done).map(n => n * each -> counted(s"a${n - 1}"))

  "The time left" should "be left out while nothing supports it" in {
    val beforeAllAreCounted = Whole.takeWhile { case (_, event) => event != counted("b") }
    views(None, beforeAllAreCounted*).map(_.secondsLeft).distinct shouldBe Vector(None)
    // Without the last count: a tenth of the activities, and three at least.
    def left(size: Int, done: Int) =
      after(None, onlyCounting(size, 10, done)*).view(at(done * 10L)).get.secondsLeft
    left(10, 2) shouldBe None
    left(10, 3) should not be empty
    left(40, 3) shouldBe None
    left(40, 4) should not be empty
  }

  it should "go by the pace of the activities counted" in {
    val left = after(None, onlyCounting(10, 60, 5)*).view(at(300)).get.secondsLeft.get
    left should (be >= 300 and be < 330)
  }

  it should "not forget a large activity whose own pace is slower" in {
    val events = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> StageBegun(Counting, Vector("large") +: group(9)),
      0L -> ActivityBegun("large"),
      0L -> files("large", 0, 82000)
    ) ++ (0 to 8).map(n => 10L -> counted(s"a$n")) :+ (100L -> files("large", 8200, 82000))
    // A tenth in 100 s, so nine times as long is left.
    after(None, events*).view(at(100)).get.secondsLeft.get should (be >= 900 and be < 1000)
  }

  it should "be from the last count at first, then by this run's pace" in {
    val lists = StageBegun(Lists, Vector(Vector("a", "b"), Vector("c")))
    val begun = Vector(0L -> Stages(All.tail), 0L -> lists, 0L -> ActivityBegun("a"))
    after(Some(Times), begun*).view(at(0)).get.secondsLeft shouldBe Some(1200)
    // What took 900 s took 9: most answers were kept, so the rest will not take as long either.
    val quick = begun ++ Vector(9L -> ListsRead("a", NoSizes), 9L -> ActivityBegun("b"))
    val left = after(Some(Times), quick*).view(at(9)).get.secondsLeft.get
    withClue("the files are read, and the report written, as fast as ever: ")(
      left should (be >= 100 and be < 115)
    )
    val slow = begun ++ Vector(1800L -> ListsRead("a", NoSizes), 1800L -> ActivityBegun("b"))
    after(Some(Times), slow*).view(at(1800)).get.secondsLeft.get should (be > 450 and be < 550)
  }

  "The times of a run" should "be how long each stage and activity took" in {
    val times = after(None, Whole :+ (90L -> Written)*).times
    times.stages shouldBe Map(
      "download" -> 9.0,
      "lists" -> 40.0,
      "history" -> 20.0,
      "counting" -> 10.0,
      "later" -> 6.0,
      "writing" -> 4.0
    )
    times.activities shouldBe Map(
      "lists" -> Map("a" -> 30.0, "b" -> 10.0),
      "counting" -> Map("a" -> 5.0, "b" -> 5.0)
    )
  }
