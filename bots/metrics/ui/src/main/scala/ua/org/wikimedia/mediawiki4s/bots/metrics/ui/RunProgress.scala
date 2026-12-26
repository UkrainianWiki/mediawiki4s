package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.{Duration, Instant}

import ua.org.wikimedia.mediawiki4s.bots.metrics.*

/** How far a count has got. `stage` is one of `stages`, the ids of those that this count has, in
  * order; of it `done` of `of` are done, in `unit`: activities, or a percentage (the constants of
  * [[ProgressView$ ProgressView]]). `percent` is that of the whole count: it never falls, and is
  * 100 only once the report is written. `secondsLeft` is an estimate, `None` while nothing supports
  * one; with `atLeast` it is only the least that it can be, what one long list still takes.
  */
final case class ProgressView(
    stage: String,
    done: Int,
    of: Int,
    unit: String,
    percent: Int,
    secondsLeft: Option[Int],
    atLeast: Boolean,
    stages: Vector[String]
)

object ProgressView:
  val Activities: String = "activities"
  val Percent: String = "percent"

/** Follows a count by its events, each with the time it came, and estimates how long is left: by
  * `last`, the times of the last whole count, until the pace of this one is known. An activity that
  * failed is neither work done nor work to do, so it tells nothing of the pace. `sizes` has how
  * much the lists of each activity have, once that is known: people, articles and files together.
  * `isWhole` tells whether the times of this count are those of the whole work.
  */
private[ui] final case class RunProgress private (
    last: Option[RunTimes],
    stages: Vector[RunStage],
    past: Vector[RunProgress.StageRun],
    current: Option[RunProgress.StageRun],
    failed: Set[String],
    sizes: Map[String, Int],
    isWhole: Boolean,
    percent: Int
):
  import RunProgress.*

  def after(event: RunEvent, at: Instant): RunProgress =
    val next = event match
      case RunEvent.Stages(all)               => copy(stages = all)
      case RunEvent.StageBegun(stage, inTurn) => begun(stage, inTurn, at)
      case RunEvent.Writing                   => begun(RunStage.Writing, Vector.empty, at)
      case RunEvent.Measured(stage, done, of) => in(stage)(_.copy(done = done, of = of))
      case RunEvent.ActivityBegun(id)         => working(id)(_.copy(begunAt = Some(at)))
      case RunEvent.ActivitySteps(id, steps)  =>
        working(id)(_.stepped(steps, at)).sized(id, listedBy(steps))
      case RunEvent.ListsRead(id, listed)     => finished(id, at).sized(id, Some(sizeOf(listed)))
      case RunEvent.CohortListsRead(id)       => finished(id, at)
      case RunEvent.Counted(id, _, _)         => finished(id, at)
      case RunEvent.CohortCounted(id)         => finished(id, at)
      case RunEvent.NotCounted(id, _)         => ofFailed(id, at)
      case RunEvent.CohortNotCounted(id, _)   => ofFailed(id, at)
      case RunEvent.AnswersUsed(saved, asked) => copy(isWhole = isWhole && saved <= asked)
      case RunEvent.PickedUsed(_)             => copy(isWhole = false)
      case RunEvent.Written                   => ended(at)
      case _                                  => this
    val reached = if event == RunEvent.Written then Whole else math.min(next.byWeights, Whole - 1)
    next.copy(percent = math.max(percent, reached))

  /** What is shown at the time `at`; `None` before the first stage begins. */
  def view(at: Instant): Option[ProgressView] =
    for run <- current.orElse(past.lastOption)
    yield
      val (done, of, unit) =
        if run.works.isEmpty then (math.floor(part(run) * Whole).toInt, Whole, ProgressView.Percent)
        else (run.works.values.count(_.isDone), run.works.size, ProgressView.Activities)
      val least = longestLeft(run, at).filter(_ >= LongSeconds).map(Left(_, isLeast = true))
      val left = secondsLeft(run, at).orElse(least)
      ProgressView(
        run.stage.id,
        done,
        of,
        unit,
        percent,
        left.map(of => rounded(of.seconds)),
        left.exists(_.isLeast),
        stages.map(_.id)
      )

  /** The activities that are done in turn with `id` in this stage, itself among them. */
  def inTurnWith(id: String): Vector[String] =
    current.flatMap(_.inTurn.find(_.contains(id))).getOrElse(Vector.empty)

  /** About how many seconds the step that is being done for the activity `id` has left, as
    * [[Work.stepLeft]] tells it.
    */
  def leftOf(id: String, at: Instant): Option[Int] =
    current.flatMap(_.works.get(id)).filterNot(_.isDone).flatMap(_.stepLeft(at)).map(rounded)

  /** The [[times]], when the next count can go by them: `None` when something failed, when the
    * edits that an earlier count picked of the history files were used, or when more than half of
    * the answers, by their size, were saved by an earlier one. Such a count is over sooner than one
    * that has all the work to do.
    */
  def timesToKeep: Option[RunTimes] = Option.when(isWhole && failed.isEmpty)(times)

  /** How long each stage took that ended, and in it each activity that was not a failure. */
  def times: RunTimes =
    val ofStages = for
      run <- past
      ended <- run.endedAt
    yield run.stage.id -> seconds(run.begunAt, ended)
    val ofActivities = for
      run <- past
      took = run.works.flatMap((id, work) => work.took.map(id -> _))
      if took.nonEmpty
    yield run.stage.id -> took
    RunTimes(ofStages.toMap, ofActivities.toMap)

  private def begun(stage: RunStage, inTurn: Vector[Vector[String]], at: Instant): RunProgress =
    val works = inTurn.flatten.map(id => id -> Work.waiting.copy(isDone = failed(id))).toMap
    val run = StageRun(stage, at, None, inTurn, works, 0, 0, hasFailed = false)
    ended(at).copy(current = Some(run))

  private def ended(at: Instant): RunProgress =
    copy(
      past = past ++ current.map(run =>
        run.copy(endedAt = Some(at), hasFailed = run.works.keys.exists(failed))
      ),
      current = None
    )

  private def in(stage: RunStage)(to: StageRun => StageRun): RunProgress =
    copy(current = current.map(run => if run.stage == stage then to(run) else run))

  private def working(id: String)(to: Work => Work): RunProgress =
    copy(current = current.map(run => run.copy(works = run.works.updatedWith(id)(_.map(to)))))

  private def sized(id: String, size: Option[Int]): RunProgress =
    size.fold(this)(things =>
      copy(sizes = sizes.updatedWith(id)(known => Some(math.max(known.getOrElse(0), things))))
    )

  private def finished(id: String, at: Instant): RunProgress =
    working(id)(_.copy(isDone = true, endedAt = Some(at)))

  /** One that failed is done with, in this stage and those after it. */
  private def ofFailed(id: String, at: Instant): RunProgress =
    working(id)(_.copy(isDone = true, begunAt = None, endedAt = Some(at)))
      .copy(failed = failed + id)

  /** How long `stage` took in the last count; `None` when that did not have it. */
  private def lastTime(stage: RunStage): Option[Double] =
    last.flatMap(_.stages.get(stage.id)).map(math.max(_, LeastSeconds))

  /** What `stage` weighs among those of the count: how long it took in the last one, or else what
    * it usually takes, on the scale of those that are known.
    */
  private def weight(stage: RunStage): Double =
    lastTime(stage).getOrElse {
      val known = stages.flatMap(one => lastTime(one).map(one -> _))
      val scale =
        if known.isEmpty then 1
        else known.map((_, took) => took).sum / known.map((one, _) => Usual(one)).sum
      Usual(stage) * scale
    }

  /** The percentage of the count that its stages so far weigh. */
  private def byWeights: Int =
    val before = past.map(_.stage).toSet
    val done = stages.filter(before).map(weight).sum
    val now = current.fold(0.0)(run => weight(run.stage) * part(run))
    val all = stages.map(weight).sum
    if all > 0 then math.floor(Whole * (done + now) / all).toInt else 0

  /** The part of `run` that is done. That of one that goes by activities is that of its longest
    * group, since the groups go on at once; those that failed are left out.
    *
    * An activity weighs as long as it took in the last count, or else as much as its lists have. As
    * long as that is not known of each that is still to be done, all weigh the same and the stage
    * is as far as the group that has done the smallest part of its own.
    */
  private def part(run: StageRun): Double =
    val inTurn = run.inTurn.map(_.filterNot(failed)).filter(_.nonEmpty)
    if run.works.isEmpty then if run.of > 0 then math.min(1, run.done.toDouble / run.of) else 0
    else if inTurn.isEmpty then 1
    else
      val known = last.flatMap(_.activities.get(run.stage.id)).getOrElse(Map.empty)
      def left(id: String) = run.works.get(id).fold(0.0)(work => 1 - partOf(id, work, run.stage))
      def byLongest(weighs: String => Double) =
        val whole = inTurn.map(_.map(weighs).sum).max
        1 - inTurn.map(_.map(id => weighs(id) * left(id)).sum).max / whole
      if known.nonEmpty then
        val usual = known.values.sum / known.size
        byLongest(id => math.max(known.getOrElse(id, usual), LeastSeconds))
      else if inTurn.flatten.forall(id => sizes.contains(id) || run.works.get(id).exists(_.isDone))
      then byLongest(id => math.max(sizes.getOrElse(id, 0), 1))
      else inTurn.map(ids => 1 - ids.map(left).sum / ids.size).min

  /** The part of an activity's work in `stage` that is done, by its steps. Its lists are a part of
    * the counting only when the stage before did not have them: that lists only the activities
    * whose edits come from the files, so not a contest on Commons alone.
    */
  private def partOf(id: String, work: Work, stage: RunStage): Double =
    val here = work.steps.filter { of =>
      if stage == RunStage.Lists then OfLists(of.step)
      else !(OfLists(of.step) && wasListed(id))
    }
    if work.isDone then 1
    else if here.isEmpty then 0
    else
      here.map(of => StepWeight(of.step) * ofStep(of)).sum / here.map(of => StepWeight(of.step)).sum

  private def wasListed(id: String): Boolean =
    past.exists(run => run.stage == RunStage.Lists && run.works.contains(id))

  private def secondsLeft(run: StageRun, at: Instant): Option[Left] =
    if last.nonEmpty then byLast(run, at) else byPace(run, at)

  /** With the times of the last count: what is left of this stage by its own pace, once it has one,
    * and of the later ones as long as they took, those that ask the wikis by the pace of this
    * count; a stage with an activity that failed, there or before, had less to do and tells no
    * pace. `None` for a stage without a pace of its own that takes longer than it did, or than it
    * would by this count's pace: nothing then tells how much longer.
    */
  private def byLast(run: StageRun, at: Instant): Option[Left] =
    val now = run.copy(hasFailed = run.works.keys.exists(failed))
    val asking = (past :+ now).filter(of => Asking(of.stage) && !of.hasFailed)
    val usual = asking.map(of => weight(of.stage) * (if of == now then part(run) else 1)).sum
    val took = asking.map(of => seconds(of.begunAt, of.endedAt.getOrElse(at))).sum
    val pace = if usual >= weight(run.stage) * PartWithPace then took / usual else 1.0
    def expected(stage: RunStage) = weight(stage) * (if Asking(stage) then pace else 1)
    def byExpected =
      val whole = expected(run.stage)
      val isLonger = seconds(run.begunAt, at) > math.min(whole, weight(run.stage))
      Option.unless(isLonger)(whole * (1 - part(run)))
    ownLeft(run, at)
      .orElse(byExpected)
      .map(here => orLongest(here, run, at).and(stagesAfter(run).map(expected).sum))

  /** Without them only by the pace of the activities counted, once there are enough of them, and
    * while each that is being counted has a pace of its own: a large one may take much longer.
    */
  private def byPace(run: StageRun, at: Instant): Option[Left] =
    for
      counting <- (past :+ run).find(_.stage == RunStage.Counting)
      works = counting.works.removedAll(failed).values
      if works.count(_.isDone) >=
        math.max(FewestCounted, math.ceil(works.size * PartCounted))
      if run.works.values.filter(_.isBeingDone).forall(_.hasPace(at))
      here <-
        if run.stage == RunStage.Counting then ownLeft(run, at).map(orLongest(_, run, at))
        else Some(Left(0, isLeast = false))
    yield
      val whole = seconds(counting.begunAt, counting.endedAt.getOrElse(at)) + here.seconds
      def expected(stage: RunStage) = whole * Usual(stage) / Usual(RunStage.Counting)
      val ofLater =
        if run.stage == RunStage.Counting || run.stage == RunStage.Writing then 0.0
        else ownLeft(run, at).getOrElse(expected(run.stage) * (1 - part(run)))
      // The report is written in moments.
      val after = stagesAfter(run).filterNot(_ == RunStage.Writing)
      here.and(ofLater + after.map(expected).sum)

  private def stagesAfter(run: StageRun): Vector[RunStage] =
    stages.dropWhile(_ != run.stage).drop(1)

  /** What is left of `run` by its own pace; `None` while too little of it is done to have one. */
  private def ownLeft(run: StageRun, at: Instant): Option[Double] =
    val done = part(run)
    Option.when(done >= PartWithPace)(seconds(run.begunAt, at) * (1 - done) / done)

  /** `here`, or what the longest list has left when that is more: then the least that it can be. */
  private def orLongest(here: Double, run: StageRun, at: Instant): Left =
    longestLeft(run, at).filter(_ > here).fold(Left(here, isLeast = false))(Left(_, isLeast = true))

  /** The longest that a step being done now has left, by its own pace. */
  private def longestLeft(run: StageRun, at: Instant): Option[Double] =
    run.works.values.filterNot(_.isDone).flatMap(_.stepLeft(at)).maxOption

private[ui] object RunProgress:

  /** The progress of a count that is about to begin. */
  def of(last: Option[RunTimes]): RunProgress =
    RunProgress(last, Vector.empty, Vector.empty, None, Set.empty, Map.empty, isWhole = true, 0)

  private val Whole = 100

  /** So little a stage or an activity takes at least, as a share of nothing tells nothing. */
  private val LeastSeconds = 0.05

  /** From this part on the pace of what is done tells how long the rest takes. */
  private val PartWithPace = 0.05

  /** A step has a pace, and a time worth telling, after so long. */
  private val LongSeconds = 60.0

  /** Without the last count, so large a part of the activities, and so many, have to be counted. */
  private val PartCounted = 0.1
  private val FewestCounted = 3.0

  private val MillisInSecond = 1000.0

  /** What the stages take of a usual count, in percent: most of it is asking the wikis for lists.
    */
  private val Usual: Map[RunStage, Double] = Map(
    RunStage.Download -> 10,
    RunStage.Lists -> 45,
    RunStage.History -> 20,
    RunStage.Counting -> 15,
    RunStage.Later -> 8,
    RunStage.Writing -> 2
  )

  /** The stages that ask the wikis, and so go faster with answers kept from before. */
  private val Asking = Set(RunStage.Lists, RunStage.Counting, RunStage.Later)

  /** The steps that belong to the lists, where a count reads those first. */
  private val OfLists = Set(ActivityStep.Lists, ActivityStep.Files)

  /** What the steps weigh in an activity: a wiki lists hundreds of pages in one answer, and gives
    * the files by the fifty.
    */
  private val StepWeight: Map[ActivityStep, Double] = Map(
    ActivityStep.Lists -> 1,
    ActivityStep.Files -> 10,
    ActivityStep.Beginnings -> 1,
    ActivityStep.Edits -> 2,
    ActivityStep.Tagged -> 1,
    ActivityStep.Accounts -> 1
  )

  /** How many seconds are left, or are at least. */
  private final case class Left(seconds: Double, isLeast: Boolean):
    def and(more: Double): Left = copy(seconds = seconds + more)

  private def sizeOf(listed: ListedSizes): Int =
    listed.articles + listed.files + listed.signedUp + listed.named

  /** How much the lists of an activity with these `steps` have; `None` while that is not known. */
  private def listedBy(steps: Vector[StepAt]): Option[Int] =
    steps.find(of => OfLists(of.step)).fold(Option.when(steps.nonEmpty)(0))(_.of)

  private def seconds(from: Instant, until: Instant): Double =
    math.max(0, Duration.between(from, until).toMillis / MillisInSecond)

  private def rounded(left: Double): Int = math.max(0, math.ceil(left)).toInt

  /** The part of a step that is done: of its things, or of its rows while those are not known. One
    * with nothing to do is done.
    */
  private def ofStep(step: StepAt): Double =
    if step.state == StepState.Done then 1
    else
      step.of
        .map(of => if of > 0 then math.min(1, step.done.toDouble / of) else 1)
        .orElse(step.rows.map(_.part))
        .getOrElse(0)

  /** A stage that was begun: `inTurn` and `works` have its activities, by their ids, and `done` of
    * `of` is the measure of one without any. `hasFailed` tells, once it ended, whether an activity
    * of it had failed by then.
    */
  final case class StageRun(
      stage: RunStage,
      begunAt: Instant,
      endedAt: Option[Instant],
      inTurn: Vector[Vector[String]],
      works: Map[String, Work],
      done: Long,
      of: Long,
      hasFailed: Boolean
  )

  /** What is done for an activity in a stage; `stepBegunAt` is when the step being done began, and
    * `stepBefore` how far it was then, by its earlier rows.
    */
  final case class Work(
      begunAt: Option[Instant],
      endedAt: Option[Instant],
      isDone: Boolean,
      steps: Vector[StepAt],
      stepBegunAt: Option[Instant],
      stepBefore: Option[StepAt]
  ):
    def took: Option[Double] =
      for
        begun <- begunAt
        ended <- endedAt
      yield seconds(begun, ended)

    def isBeingDone: Boolean = begunAt.nonEmpty && !isDone

    /** Whether it can be told how long the step being done takes, and that is more than its lists.
      */
    def hasPace(at: Instant): Boolean =
      !doing(steps).exists(_.step == ActivityStep.Lists) && stepLeft(at).nonEmpty

    def stepped(now: Vector[StepAt], at: Instant): Work =
      def step(of: Vector[StepAt]) = doing(of).map(_.step)
      if step(now) == step(steps) then copy(steps = now)
      else copy(steps = now, stepBegunAt = Some(at), stepBefore = doing(now))

    /** How long the step being done still takes, by its own pace: what was kept from before is left
      * out of that. `None` before a twentieth of it is done and a minute is over, and while nobody
      * knows how much there is to do.
      */
    def stepLeft(at: Instant): Option[Double] =
      for
        now <- doing(steps)
        all <- now.of
        begun <- stepBegunAt
        before <- stepBefore
        took = seconds(begun, at)
        beforehand = before.done + now.kept - before.kept
        done = now.done - beforehand
        if took >= LongSeconds && done > 0 && done >= (all - beforehand) * PartWithPace
      yield took * (all - now.done) / done

    private def doing(of: Vector[StepAt]): Option[StepAt] = of.find(_.state == StepState.Doing)

  private object Work:
    val waiting: Work = Work(None, None, isDone = false, Vector.empty, None, None)
