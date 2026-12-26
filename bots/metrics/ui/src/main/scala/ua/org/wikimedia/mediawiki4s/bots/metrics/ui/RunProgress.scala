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
  * failed is neither work done nor work to do, and its time is nobody's, so it tells nothing of the
  * pace. One that a person skipped is one of the `failed` too, and is not among those to be done.
  * While something is `putOff` until the person continues it, nobody can tell how long is left.
  * `sizes` has how much there is to do for each activity, once that is known: the people, articles
  * and files of its lists together. Of an activity of which that is known of some rows only,
  * `atLeast` has what those rows have: the least that its lists can have, which is not its size;
  * `inPart` are the activities of which the sizes that are told next are such. `groups` are the
  * units of work that are done in turn, as that is told before their stage begins. An activity
  * counted for its cohort too is two of them, each done, skipped or put off by itself, with the
  * same lists. `isWhole` tells whether the times of this count are those of the whole work.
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
    groups: Vector[Vector[RunUnit]],
    isWhole: Boolean,
    percent: Int
):
  import RunProgress.*

  def after(event: RunEvent, at: Instant): RunProgress =
    val next = event match
      case RunEvent.Stages(all)        => copy(stages = all)
      case RunEvent.InTurn(all)        => copy(groups = all)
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
      case RunEvent.ListsRead(id, listed) =>
        finished(RunUnit.ofYear(id), at).sized(id, Some(sizeOf(listed)))
      case RunEvent.CohortListsRead(id)       => finished(RunUnit.ofCohort(id), at)
      case RunEvent.Counted(id, _, _)         => finished(RunUnit.ofYear(id), at)
      case RunEvent.CohortCounted(id)         => finished(RunUnit.ofCohort(id), at)
      case RunEvent.NotCounted(id, why)       => without(RunUnit.ofYear(id), why.why, at)
      case RunEvent.CohortNotCounted(id, why) => without(RunUnit.ofCohort(id), why, at)
      case RunEvent.PutOff(unit)              => ofPutOff(unit)
      case RunEvent.Resumed(unit)             => copy(putOff = putOff - unit)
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
        else
          val works = run.works.removedAll(skipped).values
          (works.count(_.isDone), works.size, ProgressView.Activities)
      val least = longestLeft(run, at).filter(_ >= LongSeconds).map(Left(_, isLeast = true))
      val left =
        if putOff.nonEmpty || run.hadPutOff then None else secondsLeft(run, at).orElse(least)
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

  /** Whether all that is left of this stage was put off, so that it waits for a person. */
  def waits: Boolean = current.exists { run =>
    val left = run.works.filterNot((_, work) => work.isDone).keySet
    left.nonEmpty && left.subsetOf(putOff)
  }

  /** What is done in turn with `unit` in this stage, itself among it. */
  def inTurnWith(unit: RunUnit): Vector[RunUnit] =
    current.flatMap(_.inTurn.find(_.contains(unit))).getOrElse(Vector.empty)

  /** About how many seconds the step that is being done for `unit` has left, as [[Work.stepLeft]]
    * tells it.
    */
  def leftOf(unit: RunUnit, at: Instant): Option[Int] =
    current.flatMap(_.works.get(unit)).filterNot(_.isDone).flatMap(_.stepLeft(at)).map(rounded)

  /** The [[times]], when the next count can go by them: `None` when something failed, was skipped
    * or was put off, when the edits that an earlier count picked of the history files were used, or
    * when more than half of the answers, by their size, were saved by an earlier one. Such a count
    * is over sooner than one that has all the work to do.
    */
  def timesToKeep: Option[RunTimes] = Option.when(isWhole && failed.isEmpty)(times)

  /** How long each stage took that ended, and in it each activity that was not a failure, with how
    * much the lists of each had. Of one counted for its cohort too it is the year's count, which
    * comes first and asks the wikis.
    */
  def times: RunTimes =
    val ofStages = for
      run <- past
      ended <- run.endedAt
    yield run.stage.id -> seconds(run.begunAt, ended)
    val ofActivities = for
      run <- past
      took = timesOf(run)
      if took.nonEmpty
    yield run.stage.id -> took
    RunTimes(ofStages.toMap, ofActivities.toMap, sizes)

  private def timesOf(run: StageRun): Map[String, Double] =
    val each = for
      (unit, work) <- run.works.removedAll(failed)
      if !unit.ofCohort || !run.works.contains(RunUnit.ofYear(unit.activity))
      took <- work.took
    yield unit.activity -> took
    each.toMap

  private def begun(stage: RunStage, inTurn: Vector[Vector[RunUnit]], at: Instant): RunProgress =
    val works = inTurn.flatten.map(unit => unit -> Work.waiting.copy(isDone = failed(unit))).toMap
    val run =
      StageRun(stage, at, None, inTurn, works, 0, 0, hasFailed = false, putOff.nonEmpty)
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

  private def working(unit: RunUnit)(to: Work => Work): RunProgress =
    copy(current = current.map(run => run.copy(works = run.works.updatedWith(unit)(_.map(to)))))

  private def sized(id: String, size: Option[Int]): RunProgress =
    size.fold(this)(things =>
      copy(sizes = sizes.updatedWith(id)(known => Some(math.max(known.getOrElse(0), things))))
    )

  private def finished(unit: RunUnit, at: Instant): RunProgress =
    working(unit)(_.copy(isDone = true, endedAt = Some(at)))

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
    val cut = working(unit)(_ => Work.waiting)
    cut.copy(
      current = cut.current.map(_.copy(hadPutOff = true)),
      putOff = putOff + unit,
      isWhole = false
    )

  /** How long `stage` took in the last count; `None` when that did not have it. */
  private def lastTime(stage: RunStage): Option[Double] =
    last.flatMap(_.stages.get(stage.id)).map(math.max(_, LeastSeconds))

  /** What `stage` weighs among those of the count: how long it took in the last one, or its longest
    * group now when that takes longer; or else what it usually takes, on the scale of those that
    * are known.
    */
  private def weight(stage: RunStage): Double =
    lastTime(stage).map(math.max(_, longest(stage))).getOrElse {
      val known = stages.flatMap(one => lastTime(one).map(one -> _))
      val scale =
        if known.isEmpty then 1
        else known.map((_, took) => took).sum / known.map((one, _) => Usual(one)).sum
      Usual(stage) * scale
    }

  /** How long the longest group of `stage` takes in the seconds of the last count: of its own
    * groups once it has begun, before that of those told with the sizes, and the longest activity
    * while none are told; 0 when that count had no activities in it.
    */
  private def longest(stage: RunStage): Double =
    if last.flatMap(_.activities.get(stage.id)).forall(_.isEmpty) then 0
    else
      val weigh = weights(stage)
      def told =
        if groups.nonEmpty then groups
        else sizes.keys.toVector.map(id => Vector(RunUnit.ofYear(id)))
      val inTurn = (past ++ current).find(_.stage == stage).fold(told)(_.inTurn)
      inTurn
        .map(_.filterNot(failed).flatMap(unit => weigh(unit.activity)).sum)
        .maxOption
        .getOrElse(0)

  /** How many seconds the work of an activity in `stage` is, by the last count: as long as it took
    * there, and for what its lists have more by now, or for all of one that is new, as long as so
    * many things took there on average; for lists that have less, so much less of its own time.
    * Lists of which only the least that they have is known count as they were, or as that least
    * when it is more. Without such times every thing takes as long as any other. `None` while
    * neither its time nor its things are known.
    */
  private def weights(stage: RunStage): String => Option[Double] =
    val took = last.flatMap(_.activities.get(stage.id)).getOrElse(Map.empty)
    val had = last.fold(Map.empty[String, Int])(_.sizes).view.mapValues(math.max(_, 1)).toMap
    val both = took.keySet.intersect(had.keySet).toVector
    val perThing =
      if both.isEmpty then SecondsPerThing else both.map(took).sum / both.map(had).sum
    def changed(seconds: Double, before: Int, now: Int) =
      if now > before then seconds + (now - before) * perThing else seconds * now / before
    id =>
      val now = sizes.get(id).map(math.max(_, 1))
      def grown(before: Int) = now.orElse(atLeast.get(id).filter(_ > before))
      val work = (took.get(id), had.get(id)) match
        case (Some(seconds), Some(before)) =>
          Some(grown(before).fold(seconds)(changed(seconds, before, _)))
        case (Some(seconds), None) => Some(seconds)
        case _                     => now.map(_ * perThing)
      work.map(math.max(_, LeastSeconds))

  /** The percentage of the count that its stages so far weigh. */
  private def byWeights: Int =
    val before = past.map(_.stage).toSet
    val done = stages.filter(before).map(weight).sum
    val now = current.fold(0.0)(run => weight(run.stage) * part(run))
    val all = stages.map(weight).sum
    if all > 0 then math.floor(Whole * (done + now) / all).toInt else 0

  private def part(run: StageRun): Double = reached(run).part

  /** How far `run` is. One that goes by activities is as far as the group that has the most work
    * left, since the groups go on at once; an activity's work is that of [[weights]], and those
    * that failed are left out. While the work of one that is still to be done is not known, all
    * weigh the same and the stage is as far as the group that has done the smallest part of its
    * own.
    */
  private def reached(run: StageRun): Reached =
    val inTurn = run.inTurn.map(_.filterNot(failed)).filter(_.nonEmpty)
    if run.works.isEmpty then
      Reached(if run.of > 0 then math.min(1, run.done.toDouble / run.of) else 0, Vector.empty)
    else if inTurn.isEmpty then Reached(1, Vector.empty)
    else
      val weigh = weights(run.stage)
      def left(unit: RunUnit) =
        run.works.get(unit).fold(0.0)(work => 1 - partOf(unit, work, run.stage))
      def isKnown(unit: RunUnit) =
        weigh(unit.activity).nonEmpty || run.works.get(unit).exists(_.isDone)
      def weightOf(unit: RunUnit) = weigh(unit.activity).getOrElse(LeastSeconds)
      if inTurn.flatten.forall(isKnown) then
        def whole(units: Vector[RunUnit]) = units.map(weightOf).sum
        def ofWhole(units: Vector[RunUnit]) = units.map(one => weightOf(one) * left(one)).sum
        val by = inTurn.maxBy(ofWhole)
        Reached(1 - ofWhole(by) / inTurn.map(whole).max, by)
      else
        def done(units: Vector[RunUnit]) = 1 - units.map(left).sum / units.size
        val by = inTurn.minBy(done)
        Reached(done(by), by)

  /** How long `run` has worked at what it is to be judged by, the group of [[reached]]: without the
    * time of those of it that failed.
    */
  private def spent(run: StageRun, at: Instant): Double =
    val by = reached(run).by
    val lost = for
      unit <- run.inTurn.find(units => by.exists(units.contains)).getOrElse(Vector.empty)
      if failed(unit)
      took <- run.works.get(unit).flatMap(_.took)
    yield took
    math.max(0, seconds(run.begunAt, run.endedAt.getOrElse(at)) - lost.sum)

  /** The part of an activity's work in `stage` that is done, by its steps. Its lists are a part of
    * the counting only when the stage before did not have them: that lists only the activities
    * whose edits come from the files, so not a contest on Commons alone.
    */
  private def partOf(unit: RunUnit, work: Work, stage: RunStage): Double =
    val here = work.steps.filter { of =>
      if stage == RunStage.Lists then OfLists(of.step)
      else !(OfLists(of.step) && wasListed(unit))
    }
    if work.isDone then 1
    else if here.isEmpty then 0
    else
      here.map(of => StepWeight(of.step) * ofStep(of)).sum / here.map(of => StepWeight(of.step)).sum

  private def wasListed(unit: RunUnit): Boolean =
    past.exists(run => run.stage == RunStage.Lists && run.works.contains(unit))

  private def secondsLeft(run: StageRun, at: Instant): Option[Left] =
    if last.nonEmpty then byLast(run, at) else byPace(run, at)

  /** With the times of the last count: what is left of this stage by its own pace, once it has one,
    * and of the later ones as long as they took, those that ask the wikis by the pace of this
    * count; a stage with an activity that failed, there or before, had less to do and tells no
    * pace, nor does one that had an activity put off. `None` for a stage without a pace of its own
    * that takes longer than it did, or than it would by this count's pace: nothing then tells how
    * much longer.
    */
  private def byLast(run: StageRun, at: Instant): Option[Left] =
    val now = run.copy(hasFailed = run.works.keys.exists(failed))
    val asking = (past :+ now).filter(of => Asking(of.stage) && !of.hasFailed && !of.hadPutOff)
    val usual = asking.map(of => weight(of.stage) * (if of == now then part(run) else 1)).sum
    val took = asking.map(of => seconds(of.begunAt, of.endedAt.getOrElse(at))).sum
    val pace = if usual >= weight(run.stage) * PartWithPace then took / usual else 1.0
    def expected(stage: RunStage) = weight(stage) * (if Asking(stage) then pace else 1)
    def byExpected =
      val whole = expected(run.stage)
      val isLonger = spent(run, at) > math.min(whole, weight(run.stage))
      Option.unless(isLonger)(whole * (1 - part(run)))
    ownLeft(run, at)
      .orElse(byExpected)
      .map(here => orLongest(here, run, at).and(stagesAfter(run).map(expected).sum))

  /** Without them only by the pace of the activities counted, once there are enough of them, and
    * while each that is being counted has a pace of its own, or is not too large for that of the
    * others: a large one may take much longer.
    */
  private def byPace(run: StageRun, at: Instant): Option[Left] =
    for
      counting <- (past :+ run).find(_.stage == RunStage.Counting)
      if !counting.hadPutOff
      works = counting.works.removedAll(failed).values
      if works.count(_.isDone) >=
        math.max(FewestCounted, math.ceil(works.size * PartCounted))
      if run.works.forall((unit, work) =>
        !work.isBeingDone || work.hasPace(at) || isSmall(unit, run)
      )
      // Once sizes are known, one that still waits without one tells nothing of how long it takes.
      if sizes.isEmpty || run.works.forall((unit, work) =>
        !work.isWaiting || sizes.contains(unit.activity)
      )
      here <-
        if run.stage == RunStage.Counting then ownLeft(run, at).map(orLongest(_, run, at))
        else Some(Left(0, isLeast = false))
    yield
      val whole = spent(counting, at) + here.seconds
      def expected(stage: RunStage) = whole * Usual(stage) / Usual(RunStage.Counting)
      val ofLater =
        if run.stage == RunStage.Counting || run.stage == RunStage.Writing then 0.0
        else ownLeft(run, at).getOrElse(expected(run.stage) * (1 - part(run)))
      // The report is written in moments.
      val after = stagesAfter(run).filterNot(_ == RunStage.Writing)
      here.and(ofLater + after.map(expected).sum)

  /** Whether what `run` has counted by now is at least [[PartWithPace]] of `unit`. */
  private def isSmall(unit: RunUnit, run: StageRun): Boolean =
    val counted = run.works.removedAll(failed).filter((_, work) => work.isDone).keys.toVector
    sizes
      .get(unit.activity)
      .exists(_ * PartWithPace <= counted.flatMap(one => sizes.get(one.activity)).sum)

  private def stagesAfter(run: StageRun): Vector[RunStage] =
    stages.dropWhile(_ != run.stage).drop(1)

  /** What is left of `run` by its own pace; `None` while too little of it is done to have one. */
  private def ownLeft(run: StageRun, at: Instant): Option[Double] =
    val done = part(run)
    Option.when(done >= PartWithPace)(spent(run, at) * (1 - done) / done)

  /** `here`, or what the longest list has left when that is more: then the least that it can be. */
  private def orLongest(here: Double, run: StageRun, at: Instant): Left =
    longestLeft(run, at).filter(_ > here).fold(Left(here, isLeast = false))(Left(_, isLeast = true))

  /** The longest that a step being done now has left, by its own pace. */
  private def longestLeft(run: StageRun, at: Instant): Option[Double] =
    run.works.values.filterNot(_.isDone).flatMap(_.stepLeft(at)).maxOption

private[ui] object RunProgress:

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
      isWhole = true,
      0
    )

  private val Whole = 100

  /** So little a stage or an activity takes at least, as a share of nothing tells nothing. */
  private val LeastSeconds = 0.05

  /** What a page, a file or a person of the lists takes, as long as no last count tells it: the
    * photos of a contest come about 34 a second.
    */
  private val SecondsPerThing = 0.03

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

  /** What the steps weigh in an activity: a wiki lists hundreds of pages in one answer, gives the
    * files by the fifty, and is asked for the edits with a hashtag account by account.
    */
  private val StepWeight: Map[ActivityStep, Double] = Map(
    ActivityStep.Lists -> 1,
    ActivityStep.Files -> 10,
    ActivityStep.Beginnings -> 1,
    ActivityStep.Edits -> 2,
    ActivityStep.Tagged -> 10,
    ActivityStep.Accounts -> 1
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

  /** The `part` of a stage that is done, told `by` the units of one of its groups; by none for a
    * stage without any.
    */
  private final case class Reached(part: Double, by: Vector[RunUnit])

  /** A stage that was begun: `inTurn` and `works` have its units of work, and `done` of `of` is the
    * measure of one without any. `hasFailed` tells, once it ended, whether an activity of it had
    * failed by then, and `hadPutOff` whether one was put off in it.
    */
  final case class StageRun(
      stage: RunStage,
      begunAt: Instant,
      endedAt: Option[Instant],
      inTurn: Vector[Vector[RunUnit]],
      works: Map[RunUnit, Work],
      done: Long,
      of: Long,
      hasFailed: Boolean,
      hadPutOff: Boolean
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

    def isWaiting: Boolean = begunAt.isEmpty && !isDone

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
