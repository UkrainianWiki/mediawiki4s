package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.time.{Duration, Instant}

import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{ActivityStep, HistoryPass, StepAt, StepState}

/** What a count does for an activity at one go: all of it, or, when its edits come from the history
  * files, first its lists and, after the pass over these, the rest. By its `id` the times of the
  * last count are kept.
  */
private[ui] enum Phase(val id: String):
  case Lists extends Phase("lists")
  case Rest extends Phase("counting")
  case Whole extends Phase("whole")

/** What is done for an activity in one phase; `stepBegunAt` is when the step being done began, and
  * `stepBefore` how far it was then, by its earlier rows.
  */
private[ui] final case class Work(
    begunAt: Option[Instant],
    endedAt: Option[Instant],
    isDone: Boolean,
    steps: Vector[StepAt],
    stepBegunAt: Option[Instant],
    stepBefore: Option[StepAt]
):
  import Work.*

  def took: Option[Double] = endedAt.flatMap(spent)

  /** How long it was worked at by `at`; `None` for one that was not begun. */
  def spent(at: Instant): Option[Double] = begunAt.map(secondsBetween(_, endedAt.getOrElse(at)))

  def isBeingDone: Boolean = begunAt.nonEmpty && !isDone

  def isWaiting: Boolean = begunAt.isEmpty && !isDone

  /** Whether it can be told how long the step being done takes, and that is more than its lists. */
  def hasPace(at: Instant): Boolean =
    !doing(steps).exists(_.step == ActivityStep.Lists) && stepLeft(at).nonEmpty

  /** Whether enough of the step being done is done to tell how long things take: lists that were
    * saved tell nothing of the files that are asked after them, nor does what was kept of these.
    */
  def tellsPace: Boolean = doing(steps).forall { now =>
    now.of.fold(ofStep(now) >= PartWithPace)(all => isPartOf(now, all))
  }

  /** What of the step being done was done before it began, or kept from before. */
  private def beforehand(now: StepAt): Int =
    stepBefore.fold(0)(before => before.done - before.kept) + now.kept

  private def isPartOf(now: StepAt, all: Int): Boolean =
    now.done - beforehand(now) >= (all - beforehand(now)) * PartWithPace

  def stepped(now: Vector[StepAt], at: Instant): Work =
    def step(of: Vector[StepAt]) = doing(of).map(_.step)
    if step(now) == step(steps) then copy(steps = now)
    else copy(steps = now, stepBegunAt = Some(at), stepBefore = doing(now))

  /** The part of it that is done, by the steps that belong to `phase`: the lists of one that is
    * counted from the files are no part of its counting.
    */
  def part(phase: Phase): Double =
    val here = steps.filter(of =>
      phase match
        case Phase.Lists => OfLists(of.step)
        case Phase.Rest  => !OfLists(of.step)
        case Phase.Whole => true
    )
    if isDone then 1
    else if here.isEmpty then 0
    else
      here.map(of => StepWeight(of.step) * ofStep(of)).sum / here.map(of => StepWeight(of.step)).sum

  /** How long the step being done still takes, by its own pace: what was kept from before is left
    * out of that. `None` before a twentieth of it is done and a minute is over, and while nobody
    * knows how much there is to do.
    */
  def stepLeft(at: Instant): Option[Double] =
    for
      now <- doing(steps)
      all <- now.of
      begun <- stepBegunAt
      took = secondsBetween(begun, at)
      done = now.done - beforehand(now)
      if took >= LongSeconds && done > 0 && isPartOf(now, all)
    yield took * (all - now.done) / done

private[ui] object Work:

  val waiting: Work = Work(None, None, isDone = false, Vector.empty, None, None)

  /** From this part on the pace of what is done tells how long the rest takes. */
  val PartWithPace: Double = 0.05

  /** A step has a pace, and a time worth telling, after so long. */
  val LongSeconds: Double = 60.0

  private val MillisInSecond = 1000.0

  /** The steps that belong to the lists, where a count reads those first. */
  val OfLists: Set[ActivityStep] = Set(ActivityStep.Lists, ActivityStep.Files)

  /** What the steps weigh in an activity: a wiki lists hundreds of pages in one answer, gives the
    * files by the fifty, and is asked for the edits with a hashtag account by account.
    */
  private val StepWeight: Map[ActivityStep, Double] = Map(
    ActivityStep.Lists -> 1,
    ActivityStep.Files -> 10,
    ActivityStep.Beginnings -> 1,
    ActivityStep.Edits -> 2,
    ActivityStep.Tagged -> 10,
    ActivityStep.Accounts -> 1,
    ActivityStep.Sources -> 2
  )

  def secondsBetween(from: Instant, until: Instant): Double =
    math.max(0, Duration.between(from, until).toMillis / MillisInSecond)

  private def doing(of: Vector[StepAt]): Option[StepAt] = of.find(_.state == StepState.Doing)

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

/** All that is done for a unit of a count: its `lists` by themselves when its edits come from the
  * history files, and the `counting`.
  */
private[ui] final case class UnitWork(lists: Option[Work], counting: Work):

  def isDone: Boolean = counting.isDone

  def areListsDone: Boolean = lists.forall(_.isDone)

  /** Whether a person can still leave it out: until its lists are read or, when these are not read
    * by themselves, until it is over.
    */
  def canBeLeftOut: Boolean = !lists.getOrElse(counting).isDone

  /** What is done now, or next. */
  def now: Work = lists.filterNot(_.isDone).getOrElse(counting)

  /** Each phase that it has, with its work. */
  def phases: Vector[(Phase, Work)] =
    lists.fold(Vector(Phase.Whole -> counting))(first =>
      Vector(Phase.Lists -> first, Phase.Rest -> counting)
    )

  /** With what is done now changed. */
  def updated(to: Work => Work): UnitWork =
    if areListsDone then copy(counting = to(counting)) else copy(lists = lists.map(to))

  /** With its lists read at `at`; they were begun at `since` when nothing told it. */
  def listed(since: Instant, at: Instant): UnitWork =
    if areListsDone then this else updated(UnitWork.over(since, at))

  /** With all of it done at `at`. */
  def finished(since: Instant, at: Instant): UnitWork =
    if isDone then this
    else UnitWork(lists.map(_.copy(isDone = true)), UnitWork.over(since, at)(counting))

private[ui] object UnitWork:

  /** One that waits, `byFiles` when its edits come from the history files. */
  def waiting(byFiles: Boolean): UnitWork =
    UnitWork(Option.when(byFiles)(Work.waiting), Work.waiting)

  /** One that is done with, and tells nothing of how long anything takes. */
  def over(byFiles: Boolean): UnitWork =
    val done = Work.waiting.copy(isDone = true)
    UnitWork(Option.when(byFiles)(done), done)

  private def over(since: Instant, at: Instant)(work: Work): Work =
    work.copy(isDone = true, begunAt = work.begunAt.orElse(Some(since)), endedAt = Some(at))

/** How far the pass `of` is: `done` of its `all` bytes. `isKept` tells that the edits that an
  * earlier count picked are used for it, so that it is no work and has no pace, and `seemsKept`
  * that these are there, before anybody has read them.
  */
private[ui] final case class PassWork(
    of: HistoryPass,
    begunAt: Option[Instant],
    endedAt: Option[Instant],
    done: Long,
    all: Long,
    isKept: Boolean,
    seemsKept: Boolean
):
  def isEnded: Boolean = endedAt.nonEmpty

  def isBeingMade: Boolean = begunAt.nonEmpty && !isEnded

  def part: Double =
    if isEnded then 1 else if all > 0 then math.min(1, done.toDouble / all) else 0

  /** With `done` of `all` read. When only a part is, the files are read after all. */
  def measured(done: Long, all: Long): PassWork =
    copy(done = done, all = all, seemsKept = seemsKept && done >= all)

  def percent: Int = math.floor(part * PassWork.Whole).toInt

  def view: HistoryView = HistoryView(of.wikis, Option.when(isBeingMade)(percent))

  /** How long it was worked at by `at`; `None` when it tells nothing of how long files take. */
  def spent(at: Instant): Option[Double] =
    begunAt.filterNot(_ => isKept).map(Work.secondsBetween(_, endedAt.getOrElse(at)))

private[ui] object PassWork:
  private val Whole = 100

  def of(pass: HistoryPass): PassWork =
    PassWork(pass, None, None, 0, pass.bytes, isKept = false, seemsKept = false)

/** What a group of activities that are counted in turn has to do, in seconds: its `lists`, then the
  * `pass` over the files, `beside` which it counts what needs none, and then the `rest`. Without a
  * pass, or once it is made, all is one after another.
  */
private[ui] final case class Way(
    lists: Double,
    pass: Option[Double],
    isPassBegun: Boolean,
    beside: Double,
    rest: Double
)

private[ui] object Way:

  /** When each of `ways` is over that begin now and go on at once, but for the passes: these are
    * made one at a time, that which has begun and then each as its lists are read.
    */
  def ends(ways: Vector[Way]): Vector[Double] =
    val inOrder =
      ways.zipWithIndex
        .filter((way, _) => way.pass.nonEmpty)
        .sortBy((way, _) => (!way.isPassBegun, way.lists))
    val passed = inOrder
      .scanLeft((0.0, -1)) { case ((free, _), (way, at)) =>
        (math.max(free, way.lists) + way.pass.sum, at)
      }
      .map((end, at) => at -> end)
      .toMap
    ways.zipWithIndex.map((way, at) =>
      math.max(way.lists + way.beside, passed.getOrElse(at, 0.0)) + way.rest
    )
