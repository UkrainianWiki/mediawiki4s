package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers
import ua.org.wikimedia.mediawiki4s.bots.metrics.*
import ua.org.wikimedia.mediawiki4s.tables.ReadError

class RunProgressSpec extends AnyFlatSpec with Matchers:

  import RunEvent.{
    ActivityBegun as _,
    ActivitySteps as _,
    InTurn as _,
    PutOff as _,
    Resumed as _,
    StageBegun as _,
    Writing as _,
    *
  }
  import RunStage.*
  import YearEvents.*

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

  /** The times of a last count that knew no sizes. */
  private def timesOf(
      stages: Map[String, Double],
      activities: Map[String, Map[String, Double]]
  ): RunTimes = RunTimes(stages, activities, Map.empty)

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
    timesOf(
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

  private def skipped(id: String) = NotCounted(id, Failure.Skipped)

  "A skipped activity" should "leave the work to be done, and the percent not fall" in {
    val ids = Vector("a", "b", "c", "d")
    val begun = Vector(
      0L -> Stages(Vector(Counting, RunStage.Writing)),
      0L -> StageBegun(Counting, Vector(ids)),
      1L -> counted("a")
    )
    def told(events: (Long, RunEvent)*) =
      val view = after(None, begun ++ events*).view(at(2)).get
      (view.done, view.of)
    told() shouldBe (1, 4)
    told(2L -> skipped("b")) shouldBe (1, 3)
    told(2L -> failed("b")) shouldBe (2, 4)
    val all = begun ++ ids.drop(1).zipWithIndex.map((id, n) => (n + 2L) -> skipped(id))
    val percents = views(None, all*).map(_.percent)
    percents shouldBe percents.sorted
    after(None, all*).timesToKeep shouldBe None
  }

  "An activity put off" should "leave the count without an estimate, and its times not kept" in {
    val begun = Vector(
      0L -> Stages(Vector(Counting, RunStage.Writing)),
      0L -> StageBegun(Counting, Vector(Vector("a", "b"), Vector("c"))),
      0L -> ActivityBegun("a"),
      50L -> counted("a"),
      50L -> ActivityBegun("b")
    )
    val times = timesOf(
      Map("counting" -> 100, "writing" -> 1),
      Map("counting" -> Map("a" -> 50.0, "b" -> 50.0, "c" -> 1.0))
    )
    after(Some(times), begun*).view(at(60)).get.secondsLeft should not be None
    val off = begun :+ (60L -> PutOff("b"))
    val waiting = after(Some(times), off :+ (60L -> counted("c"))*)
    after(Some(times), off*).waits shouldBe false
    waiting.waits shouldBe true
    waiting.view(at(60)).get.secondsLeft shouldBe None
    val again = off ++ Vector(60L -> counted("c"), 900L -> Resumed("b"), 900L -> ActivityBegun("b"))
    after(Some(times), again*).waits shouldBe false
    after(Some(times), again*).view(at(910)).get.secondsLeft shouldBe None
    val whole = again ++ Vector(950L -> counted("b"), 950L -> RunEvent.Writing, 951L -> Written)
    after(Some(times), whole*).timesToKeep shouldBe None
    val percents = views(Some(times), whole*).map(_.percent)
    percents shouldBe percents.sorted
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
    val inTurn =
      Vector(Vector("old", "lost").map(RunUnit.ofCohort), Vector(RunUnit.ofYear("a")))
    val events = Vector(
      0L -> Stages(All.tail),
      0L -> RunEvent.StageBegun(Lists, inTurn),
      1L -> CohortListsRead("old"),
      2L -> CohortNotCounted("lost", "IOException")
    )
    after(None, events*).view(at(2)).get.done shouldBe 2
    val counting =
      events :+ (3L -> RunEvent.StageBegun(Counting, inTurn))
    after(None, counting :+ (4L -> CohortCounted("old"))*).view(at(4)).get.done shouldBe 2
  }

  it should "count an activity and its cohort as two, each by itself" in {
    val (year, cohort) = (RunUnit.ofYear("a"), RunUnit.ofCohort("a"))
    val begun = Vector(
      0L -> Stages(Vector(Counting, Later, RunStage.Writing)),
      0L -> RunEvent.StageBegun(Counting, Vector(Vector(year, cohort))),
      0L -> RunEvent.ActivityBegun(year),
      10L -> counted("a")
    )
    def told(events: (Long, RunEvent)*) =
      val progress = after(None, begun ++ events*)
      progress.view(at(20)).map(view => (view.done, view.of)) -> progress.waits
    told() shouldBe (Some((1, 2)), false)
    val again = 10L -> RunEvent.ActivityBegun(cohort)
    told(again) shouldBe (Some((1, 2)), false)
    told(again, 15L -> CohortCounted("a")) shouldBe (Some((2, 2)), false)
    told(again, 15L -> RunEvent.PutOff(cohort)) shouldBe (Some((1, 2)), true)
    told(again, 15L -> CohortNotCounted("a", "skipped")) shouldBe (Some((1, 1)), false)
    told(again, 15L -> CohortNotCounted("a", "IOException")) shouldBe (Some((2, 2)), false)
    val whole = begun ++ Vector(again, 14L -> CohortCounted("a"), 20L -> RunEvent.Writing)
    after(None, whole*).times.activities shouldBe Map("counting" -> Map("a" -> 10.0))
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

  /** The steps of a contest of `of` photos on Commons, `done` of which are read. */
  private def photos(done: Int, of: Int): RunEvent =
    ActivitySteps(
      "photos",
      Vector(
        StepAt(ActivityStep.Lists, of, Some(of), StepState.Done),
        StepAt(ActivityStep.Files, done, Some(of), StepState.Doing),
        StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
      )
    )

  /** A run with the edit history files, an activity of which is listed first, and a contest on
    * Commons alone, which is listed while it is counted, from the second 100 on.
    */
  private val WithContest: Vector[(Long, RunEvent)] = Vector(
    0L -> Stages(Vector(Lists, History, Counting, Writing)),
    0L -> StageBegun(Lists, Vector(Vector("a"))),
    0L -> ActivityBegun("a"),
    50L -> ListsRead("a", NoSizes),
    50L -> StageBegun(History, Vector.empty),
    100L -> Measured(History, 1, 1),
    100L -> StageBegun(Counting, Vector(Vector("a"), Vector("photos"))),
    100L -> ActivityBegun("a"),
    100L -> ActivityBegun("photos"),
    101L -> counted("a"),
    101L -> photos(0, 82000)
  )

  "A contest that is listed while it is counted" should "move the percentage and the time" in {
    val lastTime = timesOf(
      Map("lists" -> 50, "history" -> 50, "counting" -> 2400, "writing" -> 1),
      Map("lists" -> Map("a" -> 50), "counting" -> Map("a" -> 1, "photos" -> 2400))
    )
    for times <- Vector(None, Some(lastTime)) do
      def at(second: Long, done: Int) =
        val events = WithContest :+ (second -> photos(done, 82000))
        after(times, events*).view(Start.plusSeconds(second)).get
      val views =
        Vector(at(101, 0), at(701, 20500), at(1301, 41000), at(1901, 61500), at(2401, 78000))
      val percents = views.map(_.percent)
      withClue(s"${percents.toString}: ") {
        percents shouldBe percents.sorted
        percents.distinct shouldBe percents
      }
      // A quarter in 600 s.
      at(701, 20500).secondsLeft.get should (be >= 1800 and be < 2100)
      at(1901, 61500).secondsLeft.get should (be >= 600 and be < 850)
  }

  it should "not count the lists again of one that was listed before" in {
    val listed = ActivitySteps(
      "a",
      Vector(
        StepAt(ActivityStep.Lists, 9, Some(9), StepState.Done),
        StepAt(ActivityStep.Edits, 0, Some(9), StepState.Doing)
      )
    )
    val events = WithContest.takeWhile { case (_, event) => event != counted("a") }
    val before = after(None, events*).view(at(101)).get.percent
    after(None, events :+ (101L -> listed)*).view(at(101)).get.percent shouldBe before
  }

  /** The photos of a contest of 30 categories, `row` of which is read, `done` of its 100. */
  private def category(row: Int, done: Int, state: StepState): RunEvent =
    val part = (row - 1 + done / 100.0) / 30
    ActivitySteps(
      "photos",
      Vector(
        StepAt(
          ActivityStep.Files,
          (row - 1) * 100 + done,
          None,
          state,
          Some(RowsAt(row, 30, part)),
          0
        )
      )
    )

  "A step of several rows" should "be as far as its rows are" in {
    val begun = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> StageBegun(Counting, Vector(Vector("photos"))),
      0L -> ActivityBegun("photos")
    )
    def percent(events: (Long, RunEvent)*) =
      after(None, begun ++ events*).view(at(200)).get.percent
    percent(9L -> category(1, 100, StepState.Waiting)) should be < 5
    percent(99L -> category(15, 100, StepState.Waiting)) should (be > 40 and be < 50)
    val again = percent(
      99L -> category(15, 100, StepState.Done),
      100L -> category(16, 50, StepState.Doing)
    )
    withClue("one told as done that goes on does not make it fall: ")(again should be > 40)
  }

  "One that failed" should "support no time and be no pace" in {
    val ids = Vector.tabulate(10)(n => s"a$n")
    val lists = Vector(
      0L -> Stages(Vector(Lists, History, Counting, Writing)),
      0L -> StageBegun(Lists, Vector(ids))
    ) ++ ids.take(3).map(id => 1L -> failed(id)) ++ ids
      .drop(3)
      .map(id => 2L -> ListsRead(id, NoSizes))
    val counting = lists ++ Vector(
      2L -> StageBegun(History, Vector.empty),
      3L -> StageBegun(Counting, Vector(ids))
    )
    def viewed(events: Vector[(Long, RunEvent)], second: Long, times: Option[RunTimes] = None) =
      after(times, events*).view(at(second)).get
    viewed(counting, 3).secondsLeft shouldBe None
    val none = viewed(counting, 3).percent
    val two = counting ++ Vector(13L -> counted("a3"), 23L -> counted("a4"))
    viewed(two, 23).secondsLeft shouldBe None
    val three = two :+ (33L -> counted("a5"))
    withClue("three of the seven in 30 s: ")(
      viewed(three, 33).secondsLeft.get should (be >= 40 and be < 45)
    )
    val lost = counting ++ ids.slice(3, 6).map(id => 4L -> failed(id))
    withClue("three that failed in the counting itself: ") {
      viewed(lost, 4).secondsLeft shouldBe None
      viewed(lost, 4).percent shouldBe none
    }
    val last = timesOf(
      Map("lists" -> 100, "history" -> 10, "counting" -> 100, "writing" -> 1),
      Map("counting" -> ids.map(_ -> 10.0).toMap)
    )
    val begun = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> StageBegun(Counting, Vector(ids))
    ) ++ ids.take(3).map(id => 0L -> failed(id))
    withClue("by the last times: ")(
      viewed(begun, 1, Some(last)).secondsLeft.get should be > 90
    )
  }

  it should "give no pace to the stages after the one it failed in" in {
    val last = timesOf(
      Map("lists" -> 600, "history" -> 10, "counting" -> 2400, "writing" -> 1),
      Map(
        "lists" -> Map("a" -> 550, "b" -> 50),
        "counting" -> Map("a" -> 10, "b" -> 10, "photos" -> 2400)
      )
    )
    def left(ofFirst: RunEvent) =
      val events = Vector(
        0L -> Stages(Vector(Lists, History, Counting, Writing)),
        0L -> StageBegun(Lists, Vector(Vector("a", "b"))),
        10L -> ofFirst,
        60L -> ListsRead("b", NoSizes),
        60L -> StageBegun(History, Vector.empty),
        70L -> StageBegun(Counting, Vector(Vector("a", "b"), Vector("photos")))
      )
      after(Some(last), events*).view(at(70)).get.secondsLeft.get
    withClue("a tenth of the last time: ")(left(ListsRead("a", NoSizes)) should be < 300)
    left(failed("a")) should be >= 2400
  }

  "A stage longer than the last time" should "tell no time left before it has a pace" in {
    val quick = timesOf(
      Map("lists" -> 5, "history" -> 1, "counting" -> 5, "writing" -> 1),
      Map("lists" -> Map("a" -> 5))
    )
    val begun = Vector(
      0L -> Stages(Vector(Lists, History, Counting, Writing)),
      0L -> StageBegun(Lists, Vector(Vector("a"))),
      0L -> ActivityBegun("a"),
      0L -> files("a", 0, 82000)
    )
    def left(events: Vector[(Long, RunEvent)], second: Long) =
      after(Some(quick), events*).view(at(second)).get.secondsLeft
    left(begun, 2) should not be empty
    left(begun, 5) should not be empty
    left(begun, 6) shouldBe None
    left(begun :+ (50L -> files("a", 820, 82000)), 50) shouldBe None
    val paced = begun :+ (100L -> files("a", 8200, 82000))
    withClue("a tenth in 100 s: ")(left(paced, 100).get should be >= 900)
  }

  /** What a listing of so many articles gives. */
  private def articles(size: Int): ListedSizes = NoSizes.copy(articles = size)

  private val Small = Vector.tabulate(30)(n => s"a$n")
  private val Photos = 82000

  /** The steps of the contest of `photos` at `second` of its counting: its list is read in three
    * minutes, then 34 photos a second.
    */
  private def contest(second: Long): RunEvent =
    val listing = 180L
    if second < listing then
      ActivitySteps(
        "photos",
        Vector(
          StepAt(
            ActivityStep.Lists,
            (Photos * second / listing).toInt,
            Some(Photos),
            StepState.Doing
          ),
          StepAt(ActivityStep.Files, 0, None, StepState.Waiting),
          StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
        )
      )
    else photos(((second - listing) * 34).toInt, Photos)

  /** A first count: 30 small activities on one wiki, listed before and counted in the first minute
    * of the stage, which begins at 100, beside a contest alone on Commons. The events until
    * `second` of the stage, the contest's told every ten seconds.
    */
  private def beside(second: Long): Vector[(Long, RunEvent)] =
    val small = Small.zipWithIndex.flatMap((id, n) =>
      Vector(n * 2L -> ActivityBegun(id), n * 2L + 2 -> counted(id))
    )
    val large = (0L to second by 10).toVector.map(at => at -> contest(at))
    val counting = (small ++ large).filter((at, _) => at <= second).sortBy((at, _) => at)
    Vector(
      0L -> Stages(Vector(Lists, History, Counting, Writing)),
      0L -> StageBegun(Lists, Vector(Small))
    ) ++ Small.map(id => 50L -> ListsRead(id, articles(100))) ++ Vector(
      50L -> StageBegun(History, Vector.empty),
      100L -> StageBegun(Counting, Vector(Small, Vector("photos"))),
      100L -> ActivityBegun("photos")
    ) ++ counting.map((at, event) => (100 + at, event))

  "A first count of one large contest beside many small activities" should
    "go by the contest" in {
      def told(second: Long) =
        val view = after(None, beside(second)*).view(at(100 + second)).get
        (second, view.percent, view.secondsLeft, view.atLeast)
      // The counting is the part from 79 to 97 of a count with these stages.
      Vector(30L, 60L, 180L, 290L, 310L, 1300L, 2480L).map(told) shouldBe Vector(
        (30, 79, None, false),
        (60, 79, Some(121), true),
        (180, 80, None, false),
        (290, 81, None, false),
        (310, 81, Some(2282), true),
        (1300, 87, Some(1465), false),
        (2480, 95, Some(345), false)
      )
      val percents = views(None, beside(2590)*).map(_.percent)
      percents shouldBe percents.sorted
    }

  it should "not run ahead while the size of the contest is not known" in {
    val unknown = ActivitySteps(
      "photos",
      Vector(StepAt(ActivityStep.Lists, 5000, None, StepState.Doing))
    )
    val events = beside(60).filter { case (_, event) => event != contest(0) }.collect {
      case (second, RunEvent.ActivitySteps(_, _)) => second -> unknown
      case other                                  => other
    }
    val view = after(None, events*).view(at(160)).get
    (view.percent, view.secondsLeft) shouldBe (79, None)
  }

  "Activities counted in turn" should "weigh as much as their lists have" in {
    def percent(sizes: Int*) =
      val ids = sizes.indices.map(n => s"a$n").toVector
      val listed = ids.zip(sizes).map((id, size) => 1L -> ListsRead(id, articles(size)))
      val events = Vector(
        0L -> Stages(Vector(Lists, Counting)),
        0L -> StageBegun(Lists, Vector(ids))
      ) ++ listed ++ Vector(2L -> StageBegun(Counting, Vector(ids)), 3L -> counted("a0"))
      after(None, events*).view(at(3)).get.percent
    // The lists are 75 of the hundred, the counting 25.
    percent(100, 100) shouldBe 87
    percent(900, 100) shouldBe 97
    percent(100, 900) shouldBe 77
    withClue("people and files are as much as articles: ") {
      val people = NoSizes.copy(files = 300, signedUp = 400, named = 200)
      val events = Vector(
        0L -> Stages(Vector(Lists, Counting)),
        0L -> StageBegun(Lists, Vector(Vector("a", "b"))),
        1L -> ListsRead("a", people),
        1L -> ListsRead("b", articles(100)),
        2L -> StageBegun(Counting, Vector(Vector("a", "b"))),
        3L -> counted("a")
      )
      after(None, events*).view(at(3)).get.percent shouldBe 97
    }
  }

  /** A run whose lists took until `counting`, with the `sizes` of all lists known before them: the
    * small activities on one wiki, counted in the first minute of the counting as in [[beside]],
    * and contests alone on Commons, counted in turn, each told every ten seconds. The events until
    * `second` of the counting.
    */
  private def inTurn(counting: Long, second: Long, contests: (String, Int)*) =
    val begins = contests.scanLeft(0L) { case (from, (_, size)) => from + secondsOf(size) }
    val large = contests.zip(begins).flatMap { case ((id, size), from) =>
      val until = from + secondsOf(size)
      val steps = (from until until by 10).map(at => at -> contestOf(id, size, at - from))
      (from -> ActivityBegun(id)) +: steps :+ (until -> counted(id))
    }
    val small = Small.zipWithIndex.flatMap((id, n) =>
      Vector(n * 2L -> ActivityBegun(id), n * 2L + 2 -> counted(id))
    )
    val told = (small ++ large).filter((at, _) => at <= second).sortBy((at, _) => at)
    Vector(
      0L -> Stages(Vector(Lists, History, Counting, Writing)),
      0L -> SizesKnown((Small.map(_ -> 100) ++ contests).toMap),
      0L -> StageBegun(Lists, Vector(Small))
    ) ++ Small.map(id => counting - 50 -> ListsRead(id, articles(100))) ++ Vector(
      counting - 50 -> StageBegun(History, Vector.empty),
      counting -> StageBegun(Counting, Vector(Small, contests.map((id, _) => id).toVector))
    ) ++ told.map((at, event) => (counting + at, event))

  /** A list has 455 pages a second, and the photos come 34 a second. */
  private def secondsOf(size: Int): Long = size / 455L + size / 34L

  private def contestOf(id: String, size: Int, second: Long): RunEvent =
    val listing = size / 455L
    val listed = if second < listing then (size * second / listing).toInt else size
    val state = if second < listing then StepState.Doing else StepState.Done
    val read = math.max(0, (second - listing) * 34).toInt
    val reading = if second < listing then StepState.Waiting else StepState.Doing
    ActivitySteps(
      id,
      Vector(
        StepAt(ActivityStep.Lists, listed, Some(size), state),
        StepAt(ActivityStep.Files, read, Some(size), reading),
        StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
      )
    )

  /** What is told at each second of the counting, with the seconds that are really left. */
  private def toldInTurn(times: Option[RunTimes], counting: Long, contests: (String, Int)*)(
      seconds: Long*
  ): Vector[(Long, Int, Option[Int], Long)] =
    val all = contests.map((_, size) => secondsOf(size)).sum
    seconds.toVector.map { second =>
      val events = inTurn(counting, second, contests*)
      val view = after(times, events*).view(at(counting + second)).get
      (second, view.percent, view.secondsLeft, all - second)
    }

  /** Whether each time told is within a third of the one that is left. */
  private def areNear(told: Vector[(Long, Int, Option[Int], Long)]): Unit =
    for case (second, _, Some(left), really) <- told do
      withClue(s"at ${second.toString}: ${left.toString} for ${really.toString}: ")(
        math.abs(left - really) should be <= really / 3
      )

  "A large contest that comes last in its group" should "be seen from the start" in {
    val told = toldInTurn(None, 100, "first" -> 10000, "photos" -> 82000)(
      30, 60, 200, 310, 400, 480, 600, 1300, 2000
    )
    areNear(told)
    told.map((second, percent, _, _) => (second, percent)) shouldBe Vector(
      (30, 79),
      (60, 79),
      (200, 80),
      (310, 81),
      (400, 81),
      (480, 82),
      (600, 83),
      (1300, 87),
      (2000, 91)
    )
    withClue("from the second minute on: ")(
      told.drop(2).filter((_, _, left, _) => left.isEmpty) shouldBe empty
    )
    val percents = views(None, inTurn(100, 2908, "first" -> 10000, "photos" -> 82000)*)
      .map(_.percent)
    percents shouldBe percents.sorted
  }

  /** The times of a last count with the small activities alone. */
  private val OfSmall = RunTimes(
    Map("lists" -> 600, "history" -> 50, "counting" -> 60, "writing" -> 1),
    Map(
      "lists" -> Small.map(_ -> 20.0).toMap,
      "counting" -> Small.map(_ -> 2.0).toMap
    ),
    Small.map(_ -> 100).toMap
  )

  "A contest that the last count did not have" should "weigh by its size, not as the others" in {
    val told = toldInTurn(Some(OfSmall), 650, "photos" -> 82000)(0, 60, 180, 290, 310, 1300, 2480)
    told.map((second, percent, _, _) => (second, percent)) shouldBe Vector(
      (0, 28),
      (60, 30),
      (180, 34),
      (290, 37),
      (310, 37),
      (1300, 62),
      (2480, 91)
    )
    told.map((_, _, left, _) => left).filter(_.isEmpty) shouldBe empty
    withClue("before it has a pace, in the scale of the last count: ")(
      told.head match
        case (_, _, left, _) => left.get should (be >= 1600 and be <= 1700)
    )
    // Of the last minutes the participants, who are still to be asked about, are a part.
    areNear(told.slice(2, 6))
  }

  it should "do so too when it was much smaller then" in {
    val before = OfSmall.copy(
      activities = OfSmall.activities.updatedWith("counting")(_.map(_ + ("photos" -> 3.0))),
      sizes = OfSmall.sizes + ("photos" -> 100)
    )
    val told = toldInTurn(Some(before), 650, "photos" -> 82000)(0, 60, 180, 310, 1300)
    told.map((_, percent, _, _) => percent).max should be < 80
    areNear(told.drop(2))
  }

  it should "take as much less as it has become smaller" in {
    val last = RunTimes(
      Map("counting" -> 1000, "writing" -> 1),
      Map("counting" -> Map("a" -> 1000, "b" -> 100)),
      Map("a" -> 10000, "b" -> 9000)
    )
    val events = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> SizesKnown(Map("a" -> 1000, "b" -> 9000)),
      0L -> StageBegun(Counting, Vector(Vector("a", "b"))),
      100L -> counted("a")
    )
    // Each has a hundred of the last count's seconds.
    after(Some(last), events*).view(at(100)).get.secondsLeft shouldBe Some(101)
  }

  "Accounts asked one by one" should "move the percentage of a count without lists" in {
    def tagged(done: Int) = ActivitySteps(
      "campaign",
      Vector(
        StepAt(ActivityStep.Beginnings, 0, None, StepState.Waiting),
        StepAt(ActivityStep.Edits, 0, None, StepState.Waiting),
        StepAt(ActivityStep.Tagged, done, Some(600), StepState.Doing),
        StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
      )
    )
    val begun = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> SizesKnown(Map("articles" -> 5000)),
      0L -> StageBegun(Counting, Vector(Vector("articles"), Vector("campaign"))),
      0L -> ActivityBegun("campaign"),
      1L -> tagged(0),
      40L -> counted("articles")
    )
    def percent(done: Int) =
      after(None, begun :+ (40L + done -> tagged(done))*).view(at(40L + done)).get.percent
    percent(0) shouldBe 0
    Vector(150, 300, 600).map(percent) shouldBe Vector(15, 31, 63)
  }

  "The time that an activity took before it failed" should "be none of its group" in {
    val events = Vector(
      0L -> Stages(Vector(Counting, Writing)),
      0L -> SizesKnown((Small.map(_ -> 100) ++ Vector("lost" -> 82000, "photos" -> 82000)).toMap),
      0L -> StageBegun(Counting, Vector(Small, Vector("lost", "photos"))),
      0L -> ActivityBegun("lost")
    ) ++ Small.map(id => 60L -> counted(id)) ++ Vector(
      1200L -> failed("lost"),
      1200L -> ActivityBegun("photos")
    ) ++ (0L to 310L by 10).map(at => 1200 + at -> contest(at))
    for times <- Vector(None, Some(OfSmall)) do
      val left = after(times, events*).view(at(1510)).get.secondsLeft.get
      left should (be >= 2000 and be <= 2600)
  }

  "A small activity" should "not take the time left away" in {
    val events = onlyCounting(10, 60, 5)
    def left(size: Int) =
      val sizes = SizesKnown(group(10).flatten.map(_ -> 100).toMap + ("a5" -> size))
      after(None, (events :+ (300L -> sizes)) :+ (300L -> ActivityBegun("a5"))*)
        .view(at(300))
        .get
        .secondsLeft
    left(100) should not be empty
    withClue("one larger by far than all of those counted does: ")(left(11000) shouldBe None)
  }

  "An activity without a pace of its own" should "leave a first count without a time" in {
    val events = onlyCounting(10, 60, 5)
    after(None, events*).view(at(300)).get.secondsLeft should not be empty
    after(None, events :+ (300L -> ActivityBegun("a5"))*)
      .view(at(300))
      .get
      .secondsLeft shouldBe None
  }

  "A step that has nothing to do" should "hold nothing back while more of it may come" in {
    def percent(of: Int) =
      val steps = Vector(
        StepAt(ActivityStep.Beginnings, of, Some(of), StepState.Waiting),
        StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
      )
      val events = Vector(
        0L -> Stages(Vector(Counting)),
        0L -> StageBegun(Counting, Vector(Vector("a"))),
        1L -> ActivitySteps("a", steps)
      )
      after(None, events*).view(at(1)).get.percent
    percent(3) shouldBe 50
    percent(0) shouldBe 50
  }

  "A long list" should "tell its own time once a twentieth and a minute of it are done" in {
    def left(done: Int, second: Long) =
      val events = WithContest :+ (second -> photos(done, 82000))
      after(None, events*).leftOf(RunUnit.ofYear("photos"), at(second))
    left(41000, 160) shouldBe None
    left(4000, 701) shouldBe None
    left(4100, 701) shouldBe Some(11400)
    left(41000, 161) shouldBe Some(60)
    val events = WithContest :+ (701L -> photos(20500, 82000))
    after(None, events*).leftOf(RunUnit.ofYear("a"), at(701)) shouldBe None
    after(None, events*).leftOf(RunUnit.ofYear("unknown"), at(701)) shouldBe None
  }

  it should "leave what was kept from before out of its pace" in {
    def edits(done: Int, kept: Int) = ActivitySteps(
      "photos",
      Vector(StepAt(ActivityStep.Edits, done, Some(1000), StepState.Doing, None, kept))
    )
    val events = WithContest ++ Vector(102L -> edits(0, 0), 202L -> edits(600, 500))
    withClue("a hundred in 100 s: ")(
      after(None, events*).leftOf(RunUnit.ofYear("photos"), at(202)) shouldBe Some(400)
    )
  }

  it should "be the least that a first count still takes, while nothing else tells it" in {
    val lists = Vector(
      0L -> Stages(Vector(Lists, History, Counting, Writing)),
      0L -> StageBegun(Lists, Vector(Vector("photos", "a"), Vector("b"))),
      0L -> ActivityBegun("photos"),
      0L -> photos(0, 82000)
    )
    def left(done: Int, second: Long, times: Option[RunTimes]) =
      val view = after(times, lists :+ (second -> photos(done, 82000))*).view(at(second)).get
      (view.secondsLeft, view.atLeast)
    left(2000, 600, None) shouldBe (None, false)
    left(20500, 600, None) shouldBe (Some(1800), true)
    withClue("less than a minute tells nothing: ")(
      left(81000, 600, None) shouldBe (None, false)
    )
    left(20500, 600, Some(Times)) match
      case (known, atLeast) => (known.nonEmpty, atLeast) shouldBe (true, false)
  }

  it should "be told as the least also after a last count, when it takes longer than the rest" in {
    val last = timesOf(
      Map("lists" -> 900, "history" -> 1, "counting" -> 1, "writing" -> 1),
      Map("lists" -> Map("a" -> 900, "photos" -> 100))
    )
    val events = Vector(
      0L -> Stages(Vector(Lists, History, Counting, Writing)),
      0L -> StageBegun(Lists, Vector(Vector("a"), Vector("photos"))),
      0L -> ActivityBegun("photos"),
      0L -> photos(0, 82000),
      500L -> ListsRead("a", NoSizes),
      600L -> photos(20500, 82000)
    )
    val view = after(Some(last), events*).view(at(600)).get
    (view.secondsLeft.exists(_ >= 1800), view.atLeast) shouldBe (true, true)
  }

  "What is asked and found before the count" should "change nothing of how far it is" in {
    val events = Vector(
      AskingUserPages,
      NamesAsWritten(PrefixesLeft(1, Vector("en.wikipedia"))),
      DecisionsDiffer(ReadError("decisions.tsv", None, None, "they differ"))
    )
    after(None, events.map(0L -> _)*).view(at(1)) shouldBe None
    val told = Whole.flatMap((seconds, event) => (events :+ event).map(seconds -> _))
    views(None, told*).distinct shouldBe views(None, Whole*).distinct
    after(None, told*).times shouldBe after(None, Whole*).times
  }

  "The times to keep" should "be those of a run that asked the wikis at least half of it" in {
    val run = Whole.filterNot { case (_, event) => event == failed("c") } :+ (90L -> Written)
    def kept(events: RunEvent*) =
      after(None, run ++ events.map(90L -> _)*).timesToKeep
    kept() should not be empty
    kept(AnswersUsed(100, 100)) should not be empty
    kept(AnswersUsed(101, 100)) shouldBe None
    kept(PickedUsed("en.wikipedia")) shouldBe None
    kept(failed("c")) shouldBe None
    kept(CohortNotCounted("c", "IOException")) shouldBe None
  }

  "The times of a run" should "have how much each activity had" in {
    val events = Whole.head +: (0L -> SizesKnown(Map("b" -> 500))) +: Whole.tail
    after(None, events*).times.sizes.get("b") shouldBe Some(500)
  }

  it should "be how long each stage and activity took" in {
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

  private val Ten = Vector.tabulate(10)(n => s"a$n")

  /** The steps of a campaign with 40 people who signed up, `asked` of whose 600 accounts are asked
    * for their edits with a hashtag.
    */
  private def campaign(asked: Int): RunEvent = ActivitySteps(
    "campaign",
    Vector(
      StepAt(ActivityStep.Lists, 40, Some(40), StepState.Done),
      StepAt(ActivityStep.Tagged, asked, Some(600), StepState.Doing),
      StepAt(ActivityStep.Accounts, 0, None, StepState.Waiting)
    )
  )

  /** Ten small activities of 100 articles on one wiki, 12 s each, then a campaign that is read
    * live: its 600 accounts are known only when its turn comes, at 120, and take 900 s. The events
    * until `second`, with `sizes` told before the stage.
    */
  private def thenCampaign(second: Long, sizes: RunEvent*): Vector[(Long, RunEvent)] =
    val small = Ten.zipWithIndex.flatMap((id, n) =>
      Vector(n * 12L -> ActivityBegun(id), n * 12L + 12 -> counted(id))
    )
    val large = (120L -> ActivityBegun("campaign")) +:
      (121L +: (130L to 1020L by 10).toVector).map(at => at -> campaign(((at - 120) * 2 / 3).toInt))
    val begun = (0L -> Stages(Vector(Counting, Writing))) +: sizes.toVector.map(0L -> _) :+
      (0L -> StageBegun(Counting, Vector(Ten :+ "campaign")))
    begun ++ (small ++ large).filter((at, _) => at <= second)

  private val SmallSizes = Ten.map(_ -> 100).toMap

  /** What is known of the campaign from the start: only those who signed up. */
  private val SignedUpOnly =
    Vector(SizesInPart(Set("campaign")), SizesKnown(SmallSizes + ("campaign" -> 40)))

  private def toldOfCampaign(times: Option[RunTimes], sizes: Seq[RunEvent])(seconds: Long*) =
    seconds.toVector.map { second =>
      val view = after(times, thenCampaign(second, sizes*)*).view(at(second)).get
      (second, view.percent, view.secondsLeft)
    }

  "A size that is known of some rows only" should "leave the time of the last count as it was" in {
    val last = RunTimes(
      Map("counting" -> 1020, "writing" -> 1),
      Map("counting" -> (Ten.map(_ -> 12.0) :+ ("campaign" -> 900.0)).toMap),
      SmallSizes + ("campaign" -> 6040)
    )
    // 990, 960, 920, 902 and 899 s are left.
    toldOfCampaign(Some(last), SignedUpOnly)(30, 60, 100, 118, 121) shouldBe Vector(
      (30, 2, Some(997)),
      (60, 5, Some(961)),
      (100, 9, Some(964)),
      (118, 10, Some(998)),
      (121, 19, Some(513))
    )
  }

  it should "make nothing known of the activity in a first count" in {
    val moments = Vector(30L, 60L, 100L, 118L, 121L, 300L)
    val told = toldOfCampaign(None, SignedUpOnly)(moments*)
    told shouldBe toldOfCampaign(None, Vector(SizesKnown(SmallSizes)))(moments*)
    withClue("as far as the group has got, each activity as much as another: ")(
      told.map((_, percent, _) => percent).take(5) shouldBe Vector(16, 40, 64, 72, 80)
    )
    withClue("while it waits, the pace of the others tells nothing of it: ")(
      told.map((_, _, left) => left).take(4) shouldBe Vector(None, None, None, None)
    )
  }

  it should "raise what the activity had in the last count, and never lower it" in {
    val last = RunTimes(
      Map("counting" -> 200, "writing" -> 1),
      Map("counting" -> Map("a" -> 100, "b" -> 100)),
      Map("a" -> 1000, "b" -> 1000)
    )
    def left(least: Int) =
      val events = Vector(
        0L -> Stages(Vector(Counting, Writing)),
        0L -> SizesInPart(Set("b")),
        0L -> SizesKnown(Map("a" -> 1000, "b" -> least)),
        0L -> StageBegun(Counting, Vector(Vector("a", "b"))),
        100L -> counted("a")
      )
      after(Some(last), events*).view(at(100)).get.secondsLeft.get
    withClue("as long as it took: ")(left(40) shouldBe 101)
    // What it has more takes as long as so many things took: 8,000 at a tenth of a second.
    left(9000) should (be >= 900 and be <= 902)
  }

  "Contests that share a wiki" should "be taken in turn before their stage begins" in {
    val five = Vector.tabulate(5)(n => s"c$n" -> 20000)
    val groups = InTurn(Vector(Small, five.map((id, _) => id)))
    // Each takes 631 s, so 3155 s together, after 650 s of lists and edit history.
    def told(second: Long) =
      val events = inTurn(650, math.max(0, second - 650), five*).filter((at, _) => at <= second)
      val view = after(Some(OfSmall), events.head +: (0L -> groups) +: events.tail*)
        .view(at(second))
        .get
      (second, view.percent, view.secondsLeft)
    withClue("five times 400 s by the last count, not once: ")(
      told(0) shouldBe (0, 0, Some(2651))
    )
    val counting = Vector(650L, 1250L, 1850L, 2450L, 3050L, 3650L).map(told)
    counting.map((second, percent, _) => (second, percent)) shouldBe Vector(
      (650, 24),
      (1250, 37),
      (1850, 51),
      (2450, 66),
      (3050, 80),
      (3650, 95)
    )
  }

  "An activity that has only its accounts to ask about" should
    "weigh as many things as it has questions" in {
      def asked(done: Int) = ActivitySteps(
        "named",
        Vector(StepAt(ActivityStep.Accounts, done, Some(900), StepState.Doing))
      )
      val begun = Vector(
        0L -> Stages(Vector(Counting)),
        0L -> SizesKnown(Map("articles" -> 300)),
        0L -> StageBegun(Counting, Vector(Vector("articles", "named"))),
        0L -> asked(0),
        9L -> counted("articles"),
        9L -> ActivityBegun("named")
      )
      def percent(done: Int) =
        after(None, begun :+ (9L + done -> asked(done))*).view(at(9L + done)).get.percent
      // 300 articles of 1,200 things, then half of the 900 questions.
      Vector(0, 450).map(percent) shouldBe Vector(25, 62)
      after(None, begun*).times.sizes shouldBe Map("articles" -> 300, "named" -> 900)
    }
