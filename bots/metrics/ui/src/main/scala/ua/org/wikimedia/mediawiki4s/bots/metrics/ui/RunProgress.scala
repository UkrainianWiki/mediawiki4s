package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.metrics.*

/** How far a count has got. `stage` is one of `stages`, the ids of those that this count has, in
  * order; of it `done` of `of` are done, in `unit`: activities, or a percentage (the constants of
  * [[ProgressView$ ProgressView]]). `percent` is that of the whole count: it never falls, and is
  * 100 only once the report is written. `secondsLeft` is an estimate, `None` while nothing supports
  * one; with `atLeast` it is only the least that it can be, what one long list still takes. `pass`
  * is there while the edit history files of some wikis are read.
  */
final case class ProgressView(
    stage: String,
    done: Int,
    of: Int,
    unit: String,
    percent: Int,
    secondsLeft: Option[Int],
    atLeast: Boolean,
    stages: Vector[String],
    pass: Option[PassView]
)

object ProgressView:
  val Activities: String = "activities"
  val Percent: String = "percent"

/** The pass over the edit history files of `wikis` that is being made, `percent` of it done. */
final case class PassView(wikis: Vector[String], percent: Int)

/** Follows a count by its events, each with the time it came, and estimates how long is left: by
  * `last`, the times of the last whole count, until the pace of this one is known. An activity that
  * failed is neither work done nor work to do, and its time is nobody's, so it tells nothing of the
  * pace. One that a person skipped is one of the `failed` too, and is not among those to be done.
  * While something is `putOff` until the person continues it, nobody can tell how long is left.
  * `sizes` has how much there is to do for each activity, once that is known: the people, articles
  * and files of its lists together. Of an activity of which that is known of some rows only,
  * `atLeast` has what those rows have: the least that its lists can have, which is not its size;
  * `inPart` are the activities of which the sizes that are told next are such. An activity counted
  * for its cohort too is two units of work, each done, skipped or put off by itself, with the same
  * lists. The groups go on at once, and make their `passes` over the history files one after
  * another; [[RunReckoning]] tells how far they are together. Those counted `before` the stage
  * begins, as they are typed alone, are work of no time. `isWhole` tells whether the times of this
  * count are those of the whole work.
  */
private[ui] final case class RunProgress private (
    last: Option[RunTimes],
    stages: Vector[RunStage],
    past: Vector[RunProgress.StageRun],
    current: Option[RunProgress.StageRun],
    failed: Set[RunUnit],
    skipped: Set[RunUnit],
    putOff: Set[RunUnit],
    sizes: Map[String, Int],
    atLeast: Map[String, Int],
    inPart: Set[String],
    passes: Vector[PassWork],
    before: Set[RunUnit],
    isWhole: Boolean,
    percent: Int
):
  import RunProgress.*
  import Work.{LongSeconds, PartWithPace, secondsBetween}

  def after(event: RunEvent, at: Instant): RunProgress =
    val next = event match
      case RunEvent.Stages(all)        => copy(stages = all)
      case RunEvent.SizesInPart(ids)   => copy(inPart = ids)
      case RunEvent.SizesKnown(things) =>
        things.foldLeft(this) { case (run, (id, size)) =>
          if inPart(id) then run.copy(atLeast = run.atLeast.updated(id, size))
          else run.sized(id, Some(size))
        }
      case RunEvent.StageBegun(stage, inTurn)  => begun(stage, inTurn, at)
      case RunEvent.Writing                    => begun(RunStage.Writing, Vector.empty, at)
      case RunEvent.Measured(stage, done, of)  => in(stage)(_.copy(done = done, of = of))
      case RunEvent.ActivityBegun(unit)        => working(unit)(_.copy(begunAt = Some(at)))
      case RunEvent.ActivitySteps(unit, steps) =>
        working(unit)(_.stepped(steps, at)).sized(unit.activity, sizeBy(steps))
      case RunEvent.Passes(all)                   => copy(passes = all.map(PassWork.of))
      case RunEvent.PassBegun(wikis)              => reading(wikis)(_.copy(begunAt = Some(at)))
      case RunEvent.PassMeasured(wikis, done, of) =>
        reading(wikis)(_.copy(done = done, all = of))
      case RunEvent.PassEnded(wikis)      => reading(wikis)(_.copy(endedAt = Some(at)))
      case RunEvent.ListsRead(id, listed) =>
        listsRead(RunUnit.ofYear(id), at).sized(id, Some(sizeOf(listed)))
      case RunEvent.CohortListsRead(id)       => listsRead(RunUnit.ofCohort(id), at)
      case RunEvent.Counted(id, _, _)         => finished(RunUnit.ofYear(id), at)
      case RunEvent.CohortCounted(id)         => finished(RunUnit.ofCohort(id), at)
      case RunEvent.NotCounted(id, why)       => without(RunUnit.ofYear(id), why.why, at)
      case RunEvent.CohortNotCounted(id, why) => without(RunUnit.ofCohort(id), why, at)
      case RunEvent.PutOff(unit)              => ofPutOff(unit)
      case RunEvent.Resumed(unit)             => copy(putOff = putOff - unit)
      case RunEvent.AnswersUsed(saved, asked) => copy(isWhole = isWhole && saved <= asked)
      case RunEvent.PickedUsed(wiki)          =>
        val kept =
          passes.map(one => if one.of.wikis.contains(wiki) then one.copy(isKept = true) else one)
        copy(isWhole = false, passes = kept)
      case RunEvent.Written => ended(at)
      case _                => this
    val reached = if event == RunEvent.Written then Whole else math.min(next.byWeights, Whole - 1)
    next.copy(percent = math.max(percent, reached))

  /** What is shown at the time `at`; `None` before the first stage begins. */
  def view(at: Instant): Option[ProgressView] =
    for run <- current.orElse(past.lastOption)
    yield
      val (done, of, unit) =
        if !run.isCounting then (math.floor(part(run) * Whole).toInt, Whole, ProgressView.Percent)
        else
          val works = run.works.removedAll(skipped).values
          (works.count(_.isDone), works.size, ProgressView.Activities)
      val least = longestLeft(run, at).filter(_ >= LongSeconds).map(Left(_, isLeast = true))
      val left =
        if putOff.nonEmpty || run.hadPutOff then None else secondsLeft(run, at).orElse(least)
      val pass = passes
        .find(_.isBeingMade)
        .map(one => PassView(one.of.wikis, one.percent))
      ProgressView(
        run.stage.id,
        done,
        of,
        unit,
        percent,
        left.map(of => rounded(of.seconds)),
        left.exists(_.isLeast),
        stages.map(_.id),
        pass
      )

  /** Whether all that could go on now was put off, so that the count waits for a person. */
  def waits: Boolean = current.exists { run =>
    val groups = run.inTurn.map(_.filterNot(unit => run.works.get(unit).forall(_.isDone)))
    groups.exists(_.nonEmpty) && !groups.filter(_.nonEmpty).exists(goesOn(run, _))
  }

  /** Whether something can be done of the units `left` of a group: its lists come first, then the
    * pass over the files, and then all others.
    */
  private def goesOn(run: StageRun, left: Vector[RunUnit]): Boolean =
    val toList = left.filterNot(unit => run.works.get(unit).forall(_.areListsDone))
    if toList.nonEmpty then !toList.forall(putOff)
    else left.flatMap(historyOf).nonEmpty || !left.forall(putOff)

  /** The pass over the history files that `unit` needs, until it is made. */
  def historyOf(unit: RunUnit): Option[PassWork] =
    passes.find(_.of.units.contains(unit)).filterNot(_.isEnded)

  /** What is done in turn with `unit` in this stage, itself among it. */
  def inTurnWith(unit: RunUnit): Vector[RunUnit] =
    current.flatMap(_.inTurn.find(_.contains(unit))).getOrElse(Vector.empty)

  /** About how many seconds the step that is being done for `unit` has left, as [[Work.stepLeft]]
    * tells it.
    */
  def leftOf(unit: RunUnit, at: Instant): Option[Int] =
    current.flatMap(_.works.get(unit)).filterNot(_.isDone).flatMap(_.now.stepLeft(at)).map(rounded)

  /** The [[times]], when the next count can go by them: `None` when something failed, was skipped
    * or was put off, when the edits that an earlier count picked of the history files were used, or
    * when more than half of the answers, by their size, were saved by an earlier one. Such a count
    * is over sooner than one that has all the work to do.
    */
  def timesToKeep: Option[RunTimes] = Option.when(isWhole && failed.isEmpty)(times)

  /** How long each stage took that ended, and in the counting each activity that was not a failure,
    * with how much the lists of each had, and each pass over the history files. Of one counted for
    * its cohort too it is the year's count, which comes first and asks the wikis.
    */
  def times: RunTimes =
    val ofStages = for
      run <- past
      ended <- run.endedAt
    yield run.stage.id -> secondsBetween(run.begunAt, ended)
    val ofActivities = for
      run <- past
      (unit, work) <- run.works.removedAll(failed)
      if !unit.ofCohort || !run.works.contains(RunUnit.ofYear(unit.activity))
      (phase, ofPhase) <- work.phases
      took <- ofPhase.took
    yield (phase.id, unit.activity, took)
    val ofPasses = for
      pass <- passes
      ended <- pass.endedAt
      took <- pass.spent(ended)
    yield RunTimes.keyOf(pass.of.wikis) -> PassTime(took, pass.of.bytes)
    RunTimes(
      ofStages.toMap,
      ofActivities
        .groupMap((phase, _, _) => phase)((_, id, took) => id -> took)
        .view
        .mapValues(_.toMap)
        .toMap,
      ofPasses.toMap,
      sizes
    )

  private def begun(stage: RunStage, inTurn: Vector[Vector[RunUnit]], at: Instant): RunProgress =
    val byFiles = passes.flatMap(_.of.units).toSet
    val works = inTurn.flatten.map { unit =>
      val isOver = failed(unit) || before(unit)
      unit -> (if isOver then UnitWork.over(byFiles(unit)) else UnitWork.waiting(byFiles(unit)))
    }.toMap
    val run = StageRun(stage, at, None, inTurn, works, 0, 0, putOff.nonEmpty)
    ended(at).copy(current = Some(run))

  private def ended(at: Instant): RunProgress =
    copy(past = past ++ current.map(_.copy(endedAt = Some(at))), current = None)

  private def in(stage: RunStage)(to: StageRun => StageRun): RunProgress =
    copy(current = current.map(run => if run.stage == stage then to(run) else run))

  private def reading(wikis: Vector[String])(to: PassWork => PassWork): RunProgress =
    copy(passes = passes.map(one => if one.of.wikis == wikis then to(one) else one))

  private def changed(unit: RunUnit)(to: UnitWork => UnitWork): RunProgress =
    copy(current = current.map(run => run.copy(works = run.works.updatedWith(unit)(_.map(to)))))

  private def working(unit: RunUnit)(to: Work => Work): RunProgress =
    changed(unit)(_.updated(to))

  private def sized(id: String, size: Option[Int]): RunProgress =
    size.fold(this)(things =>
      copy(sizes = sizes.updatedWith(id)(known => Some(math.max(known.getOrElse(0), things))))
    )

  private def listsRead(unit: RunUnit, at: Instant): RunProgress =
    changed(unit)(_.listed(turnOf(unit, at), at))

  private def finished(unit: RunUnit, at: Instant): RunProgress =
    val done = changed(unit)(_.finished(turnOf(unit, at), at))
    if current.exists(_.isCounting) then done else done.copy(before = before + unit)

  /** When the turn of `unit` came, for one that was not told to begin: once the last before it in
    * its group was done.
    */
  private def turnOf(unit: RunUnit, at: Instant): Instant =
    current.fold(at) { run =>
      val ends = for
        other <- inTurnWith(unit)
        work <- run.works.get(other).toVector
        (_, ofPhase) <- work.phases
        ended <- ofPhase.endedAt
      yield ended
      ends.maxOption.getOrElse(run.begunAt)
    }

  /** One that failed is done with, in this stage and those after it; so is one that a person
    * skipped, as `why` then says.
    */
  private def without(unit: RunUnit, why: String, at: Instant): RunProgress =
    val isSkipped = why == Failure.Skipped.why
    finished(unit, at).copy(
      failed = failed + unit,
      skipped = if isSkipped then skipped + unit else skipped,
      putOff = putOff - unit
    )

  /** What was done for it is lost, and the time that this took is part of no pace. */
  private def ofPutOff(unit: RunUnit): RunProgress =
    val cut = changed(unit)(work => UnitWork.waiting(work.lists.nonEmpty))
    cut.copy(
      current = cut.current.map(_.copy(hadPutOff = true)),
      putOff = putOff + unit,
      isWhole = false
    )

  /** How long `stage` took in the last count; `None` when that did not have it. */
  private def lastTime(stage: RunStage): Option[Double] =
    last.flatMap(_.stages.get(stage.id)).map(math.max(_, RunReckoning.LeastSeconds))

  /** What `stage` weighs among those of the count: how long it took in the last one, or the longest
    * way of a group now when that takes longer; or else what it usually takes, on the scale of
    * those that are known.
    */
  private def weight(stage: RunStage): Double =
    lastTime(stage).map(math.max(_, longest(stage))).getOrElse {
      val known = stages.flatMap(one => lastTime(one).map(one -> _))
      val scale =
        if known.isEmpty then 1
        else known.map((_, took) => took).sum / known.map((one, _) => Usual(one)).sum
      Usual(stage) * scale
    }

  /** How long the longest way of `stage` takes in the seconds of the last count, once it has begun;
    * 0 when that count had no activities.
    */
  private def longest(stage: RunStage): Double =
    if last.forall(_.activities.isEmpty) then 0
    else
      (past ++ current)
        .find(run => run.stage == stage && run.isCounting)
        .fold(0.0)(reckoned(_).whole)

  private def reckoned(run: StageRun): RunReckoning =
    RunReckoning(last, sizes, atLeast, failed, run.inTurn, run.works, passes)

  /** The percentage of the count that its stages so far weigh. */
  private def byWeights: Int =
    val before = past.map(_.stage).toSet
    val done = stages.filter(before).map(weight).sum
    val now = current.fold(0.0)(run => weight(run.stage) * part(run))
    val all = stages.map(weight).sum
    if all > 0 then math.floor(Whole * (done + now) / all).toInt else 0

  private def part(run: StageRun): Double =
    if run.isCounting then reckoned(run).part
    else if run.of > 0 then math.min(1, run.done.toDouble / run.of)
    else 0

  private def secondsLeft(run: StageRun, at: Instant): Option[Left] =
    if last.nonEmpty then byLast(run, at) else byPace(run, at)

  /** With the times of the last count: what is left of this stage, by its own pace once it has one,
    * and of the later ones as long as they took, those that ask the wikis by the pace of this
    * count. `None` for a stage without a pace of its own that takes longer than it did, or than it
    * would by this count's pace: nothing then tells how much longer.
    */
  private def byLast(run: StageRun, at: Instant): Option[Left] =
    val pace = (past :+ run).find(_.isCounting).filterNot(_.hadPutOff).flatMap(reckoned(_).pace(at))
    def expected(stage: RunStage) =
      weight(stage) * (if stage == RunStage.Later then pace.getOrElse(1.0) else 1)
    def byExpected =
      val whole = expected(run.stage)
      Option.unless(run.spent(at) > math.min(whole, weight(run.stage)))(whole * (1 - part(run)))
    val here =
      if run.isCounting then reckoned(run).left(at) else ownLeft(run, at).orElse(byExpected)
    here.map(orLongest(_, run, at).and(stagesAfter(run).map(expected).sum))

  /** Without them only by the pace of the activities counted, once there are enough of them, and
    * while each that is being counted has a pace of its own, or is not too large for that of the
    * others: a large one may take much longer. Those counted `before` tell nothing of it.
    */
  private def byPace(run: StageRun, at: Instant): Option[Left] =
    for
      counting <- (past :+ run).find(_.isCounting)
      if !counting.hadPutOff
      works = counting.works.removedAll(failed ++ before).values
      if works.count(_.isDone) >=
        math.max(FewestCounted, math.ceil(works.size * PartCounted))
      if run.works.forall((unit, work) =>
        !work.now.isBeingDone || work.now.hasPace(at) || isSmall(unit, run)
      )
      // Once sizes are known, one that still waits without one tells nothing of how long it takes.
      if sizes.isEmpty || run.works.forall((unit, work) =>
        !work.now.isWaiting || sizes.contains(unit.activity)
      )
      here <-
        if run.isCounting then reckoned(run).left(at).map(orLongest(_, run, at))
        else Some(Left(0, isLeast = false))
    yield
      val whole = counting.spent(at) + here.seconds
      def expected(stage: RunStage) = whole * Usual(stage) / Usual(RunStage.Counting)
      val ofLater =
        if run.isCounting || run.stage == RunStage.Writing then 0.0
        else ownLeft(run, at).getOrElse(expected(run.stage) * (1 - part(run)))
      // The report is written in moments.
      val after = stagesAfter(run).filterNot(_ == RunStage.Writing)
      here.and(ofLater + after.map(expected).sum)

  /** Whether what `run` has counted by now is at least [[PartWithPace]] of `unit`. */
  private def isSmall(unit: RunUnit, run: StageRun): Boolean =
    val counted =
      run.works.removedAll(failed ++ before).filter((_, work) => work.isDone).keys.toVector
    sizes
      .get(unit.activity)
      .exists(_ * PartWithPace <= counted.flatMap(one => sizes.get(one.activity)).sum)

  private def stagesAfter(run: StageRun): Vector[RunStage] =
    stages.dropWhile(_ != run.stage).drop(1)

  /** What is left of `run` by its own pace; `None` while too little of it is done to have one. */
  private def ownLeft(run: StageRun, at: Instant): Option[Double] =
    val done = part(run)
    Option.when(done >= PartWithPace)(run.spent(at) * (1 - done) / done)

  /** `here`, or what the longest list has left when that is more: then the least that it can be. */
  private def orLongest(here: Double, run: StageRun, at: Instant): Left =
    longestLeft(run, at).filter(_ > here).fold(Left(here, isLeast = false))(Left(_, isLeast = true))

  /** The longest that a step being done now has left, by its own pace. */
  private def longestLeft(run: StageRun, at: Instant): Option[Double] =
    run.works.values.map(_.now).filterNot(_.isDone).flatMap(_.stepLeft(at)).maxOption

private[ui] object RunProgress:
  import Work.{OfLists, secondsBetween}

  /** The progress of a count that is about to begin. */
  def of(last: Option[RunTimes]): RunProgress =
    RunProgress(
      last,
      Vector.empty,
      Vector.empty,
      None,
      Set.empty,
      Set.empty,
      Set.empty,
      Map.empty,
      Map.empty,
      Set.empty,
      Vector.empty,
      Set.empty,
      isWhole = true,
      0
    )

  private val Whole = 100

  /** Without the last count, so large a part of the activities, and so many, have to be counted. */
  private val PartCounted = 0.1
  private val FewestCounted = 3.0

  /** What the stages take of a usual count, in percent: most of it is asking the wikis for lists.
    */
  private val Usual: Map[RunStage, Double] = Map(
    RunStage.Download -> 10,
    RunStage.Counting -> 80,
    RunStage.Later -> 8,
    RunStage.Writing -> 2
  )

  /** How many seconds are left, or are at least. */
  private final case class Left(seconds: Double, isLeast: Boolean):
    def and(more: Double): Left = copy(seconds = seconds + more)

  private def sizeOf(listed: ListedSizes): Int =
    listed.articles + listed.files + listed.signedUp + listed.named

  /** An account that is asked for its edits is as much work as so many files, which come by the
    * fifty.
    */
  private val ThingsOfAccount = 10

  /** How much an activity with these `steps` has to do: what its lists have, and the accounts that
    * are asked for their edits with a hashtag; without either the questions about its accounts.
    * `None` while that is not known.
    */
  private def sizeBy(steps: Vector[StepAt]): Option[Int] =
    val listed = steps.find(of => OfLists(of.step)).map(_.of)
    val tagged = steps.find(_.step == ActivityStep.Tagged).map(_.of.map(_ * ThingsOfAccount))
    val parts = (listed ++ tagged).toVector
    if parts.isEmpty then steps.find(_.step == ActivityStep.Accounts).flatMap(_.of)
    else Option.when(parts.forall(_.nonEmpty))(parts.flatten.sum)

  private def rounded(left: Double): Int = math.max(0, math.ceil(left)).toInt

  /** A stage that was begun: `inTurn` and `works` have the units of work of the counting, and
    * `done` of `of` is the measure of another. `hadPutOff` tells whether an activity was put off in
    * it.
    */
  final case class StageRun(
      stage: RunStage,
      begunAt: Instant,
      endedAt: Option[Instant],
      inTurn: Vector[Vector[RunUnit]],
      works: Map[RunUnit, UnitWork],
      done: Long,
      of: Long,
      hadPutOff: Boolean
  ):
    def isCounting: Boolean = stage == RunStage.Counting

    def spent(at: Instant): Double = secondsBetween(begunAt, endedAt.getOrElse(at))
