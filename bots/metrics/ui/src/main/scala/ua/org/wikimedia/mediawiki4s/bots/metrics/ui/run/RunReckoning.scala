package ua.org.wikimedia.mediawiki4s.bots.metrics.ui.run

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{HistoryPass, RunUnit}

/** Reckons how long the reading and counting of the activities still takes, by what is done of the
  * `works`, in the groups `inTurn`, and of the `passes` over the history files. Those that `failed`
  * are neither work done nor work to do, and their time is nobody's. `last` has the times of the
  * last whole count, and `sizes`, `atLeast` and `foreseen` are those of [[RunProgress]].
  */
private[ui] final class RunReckoning(
    last: Option[RunTimes],
    sizes: Map[String, Int],
    atLeast: Map[String, Int],
    foreseen: Set[String],
    failed: Set[RunUnit],
    inTurn: Vector[Vector[RunUnit]],
    works: Map[RunUnit, UnitWork],
    passes: Vector[PassWork]
):
  import RunReckoning.*
  import Work.PartWithPace

  private val groups: Vector[Group] =
    for
      all <- inTurn
      units = all.filterNot(failed)
      if units.nonEmpty
    yield Group(
      units.flatMap(unit => works.get(unit).map(unit -> _)),
      passes.find(_.of.units.exists(all.contains))
    )

  private val weigh: Map[Phase, String => Option[Double]] =
    Phase.values.map(phase => phase -> weights(phase)).toMap

  /** Whether it is known of any activity how much work it is, or at least is. While it is of none,
    * each weighs as much as another, and the pace of those that are done tells how long the others
    * take.
    */
  private val isAnyKnown: Boolean =
    groups.flatMap(_.units).exists { (unit, work) =>
      atLeast.contains(unit.activity) ||
      work.phases.exists((phase, _) => weigh(phase)(unit.activity).nonEmpty)
    }

  /** How many seconds one that waits takes of which nobody knows how much work it is, while it is
    * known of others: as long as those did on average that were such, once there are enough of
    * them, or else what is [[Usual]].
    */
  private val learned: Map[Phase, Double] =
    val units = groups.flatMap(_.units).toMap
    val took = for
      (unit, work) <- units.toVector
      // What is counted for its cohort too has its answers from the year's count.
      if !foreseen(unit.activity) &&
        (!unit.ofCohort || !units.contains(RunUnit.ofYear(unit.activity)))
      (phase, ofPhase) <- work.phases
      if ofPhase.isDone && !isOfLast(phase, unit.activity)
      seconds <- ofPhase.took
    yield phase -> seconds
    Usual ++ took
      .groupMap((phase, _) => phase)((_, seconds) => seconds)
      .filter((_, all) => all.size >= FewestToLearn)
      .view
      .mapValues(all => math.max(all.sum / all.size, LeastSeconds))

  private def isOfLast(phase: Phase, id: String): Boolean =
    tookOfLast(phase).contains(id)

  /** How long all of it takes, in the seconds of the last count: the longest way of a group. */
  def whole: Double = longest(groups.map(wayOf(_, _.cost, pass => Some(costOf(pass)))))

  /** How many seconds are left at the time `at`: those of the longest way, each group by the pace
    * at which it asks the wikis, or while it has none by that of all, and each pass by the pace at
    * which files are read. `None` while something that takes longer than it should, for longer than
    * all the rest does, has no pace: nothing then tells how much longer. Without the last count it
    * is `None` too while a group, or a pass that is still to come, has no pace to go by, and while
    * the one that has the most to ask has none of its own: how fast short lists came tells nothing
    * of a contest's files.
    */
  def left(at: Instant): Option[Double] =
    val ofAll = pace(at)
    val ofPasses = passPace(at)
    // What nothing in this count tells goes as in the last one.
    val asBefore = last.map(_ => 1.0)
    val paces = groups.map(group => paceOf(group, at).orElse(ofAll).orElse(asBefore))
    def readAt(pass: PassWork) = paceOf(pass, at).orElse(ofPasses).orElse(asBefore)
    val open = groups.zip(paces).filterNot((group, _) => group.isDone)
    val areToldAll = (last.nonEmpty || isLargestPaced(at)) && open.forall((group, pace) =>
      pace.nonEmpty && group.pass.forall(pass => pass.isEnded || readAt(pass).nonEmpty)
    )
    Option
      .when(areToldAll)(open.map { (group, pace) =>
        val asked = pace.getOrElse(1.0)
        val way = wayOf(
          group,
          toGo(_, asked, at),
          pass => Option.unless(pass.isEnded)(toRead(pass) * readAt(pass).getOrElse(1.0))
        )
        (group, asked, way)
      })
      .flatMap { all =>
        val ends = Way.ends(all.map((_, _, way) => way))
        val end = ends.maxOption.getOrElse(0.0)
        val isLonger = all.zip(ends).exists { case ((group, asked, _), ending) =>
          val longer = overdue(group, asked, at) ++
            group.pass.flatMap(pass => overdue(pass, readAt(pass).getOrElse(1.0), at))
          longer.exists(spent => ending >= end || spent > end)
        }
        Option.unless(isLonger)(end)
      }

  /** Whether the group that has the most to ask, if any, has a pace of its own. */
  def isLargestPaced(at: Instant): Boolean =
    groups.filterNot(_.isDone).maxByOption(toAsk).forall(paceOf(_, at).nonEmpty)

  /** How many seconds are left as far as anybody can say at the time `at`, also while [[left]]
    * tells none: what has no pace takes as long as in the last count, or as it usually does, and
    * what was begun and has shown none lasts at least as long again as it did so far, or by the
    * little of it that is done.
    */
  def expected(at: Instant): Double = longest(expectedWays(at).map((_, way) => way))

  /** Whether the group whose way is expected to end last has shown its own pace in all that it has
    * left. Until then the time that is [[left]] is a guess, and may be much too short.
    */
  def isLastPaced(at: Instant): Boolean =
    val ways = expectedWays(at)
    ways
      .zip(Way.ends(ways.map((_, way) => way)))
      .maxByOption((_, end) => end)
      .forall { case ((group, _), _) => isPaced(group, at) }

  private def isPaced(group: Group, at: Instant): Boolean =
    val open = pieces(group).filterNot(_.work.isDone)
    val isAsked = open.isEmpty || paceOf(group, at).nonEmpty
    val isRead =
      group.pass.forall(pass => pass.isEnded || pass.seemsKept || paceOf(pass, at).nonEmpty)
    isAsked && isRead && open.filter(_.isGuess).forall(ownLeft(_, at).nonEmpty)

  private def expectedWays(at: Instant): Vector[(Group, Way)] =
    val ofOthers = atLeastAsBefore(pace(at))
    val ofPasses = passPace(at).getOrElse(1.0)
    groups.filterNot(_.isDone).map { group =>
      val asked = paceOf(group, at).getOrElse(ofOthers)
      def ofPiece(piece: Piece) =
        val spent = piece.work.spent(at).filter(_ => piece.work.isBeingDone)
        ownLeft(piece, at)
          .filter(_ => piece.isGuess)
          .getOrElse(
            lasting(piece.cost * (if piece.isGuess then 1 else asked), piece.part, spent)
          )
      def ofPass(pass: PassWork) = Option.unless(pass.isEnded)(
        lasting(costOf(pass) * paceOf(pass, at).getOrElse(ofPasses), pass.part, pass.spent(at))
      )
      group -> wayOf(group, ofPiece, ofPass)
    }

  /** What `piece` has left by how long the part of it took that is done, once that is enough, and
    * no less than is known of it: its short rows may be those that are done.
    */
  private def ownLeft(piece: Piece, at: Instant): Option[Double] =
    piece.work
      .spent(at)
      .filter(_ => piece.part >= PartWithPace)
      .map(spent => math.max(spent * (1 - piece.part) / piece.part, piece.least - spent))

  /** What `piece` has left at the pace `asked`. How long one takes of which nothing is known is a
    * guess in seconds, which no pace changes.
    */
  private def toGo(piece: Piece, asked: Double, at: Instant): Double =
    val left = piece.cost * (1 - piece.part)
    if piece.isGuess then ownLeft(piece, at).getOrElse(left) else left * asked

  private def toRead(pass: PassWork): Double = costOf(pass) * (1 - pass.part)

  /** What is left of `whole` seconds of which a `part` is done, and that has taken `spent`. */
  private def lasting(whole: Double, part: Double, spent: Option[Double]): Double =
    val left = whole * (1 - part)
    if part >= PartWithPace then left
    else
      math.max(left, spent.fold(0.0)(took => if part > 0 then took * (1 - part) / part else took))

  private def atLeastAsBefore(pace: Option[Double]): Double = math.max(pace.getOrElse(1.0), 1)

  /** How long the group still asks the wikis, in the seconds of the last count. */
  private def toAsk(group: Group): Double =
    pieces(group).map(piece => piece.cost * (1 - piece.part)).sum

  /** By how much more time than in the last count the wikis are asked; `None` while too little is
    * done to tell it. What an activity took that has not told yet how far it is tells nothing, nor
    * does one whose work is a guess.
    */
  def pace(at: Instant): Option[Double] =
    val told = groups.flatMap(pieces).filter(_.part > 0)
    paceOf(told, groups.map(asked).maxOption.getOrElse(0), at)

  private def paceOf(group: Group, at: Instant): Option[Double] =
    paceOf(pieces(group), asked(group), at)

  private def paceOf(of: Vector[Piece], all: Double, at: Instant): Option[Double] =
    val timed = of
      .filter(piece => !piece.isGuess && (piece.work.isDone || piece.work.tellsPace))
      .flatMap(piece => piece.work.spent(at).map(_ -> piece.cost * piece.part))
    val done = timed.map((_, done) => done).sum
    Option.when(done > 0 && done >= all * PartWithPace)(timed.map((spent, _) => spent).sum / done)

  private def paceOf(pass: PassWork, at: Instant): Option[Double] =
    pass.spent(at).filter(_ => pass.part >= PartWithPace).map(_ / (costOf(pass) * pass.part))

  private def passPace(at: Instant): Option[Double] =
    val timed = passes.flatMap(pass => paceOf(pass, at).map(_ -> costOf(pass) * pass.part))
    Option.when(timed.nonEmpty)(
      timed.map((pace, done) => pace * done).sum / timed.map((_, done) => done).sum
    )

  /** How long the activities of the group were worked at that have no pace and take longer than
    * they did, or than they would by the pace `asked`.
    */
  private def overdue(group: Group, asked: Double, at: Instant): Vector[Double] =
    if paceOf(group, at).nonEmpty then Vector.empty
    else
      pieces(group)
        .filter(_.work.isBeingDone)
        .flatMap(piece => piece.work.spent(at).filter(_ > piece.cost * limit(asked)))

  private def overdue(pass: PassWork, read: Double, at: Instant): Option[Double] =
    if pass.isEnded || paceOf(pass, at).nonEmpty then None
    else pass.spent(at).filter(_ > costOf(pass) * limit(read))

  private def limit(pace: Double): Double = if last.isEmpty then pace else math.min(1, pace)

  /** What the group has to do: each piece as long as `ofPiece` tells, the pass as `ofPass`. */
  private def wayOf(
      group: Group,
      ofPiece: Piece => Double,
      ofPass: PassWork => Option[Double]
  ): Way =
    val all = pieces(group)
    def of(phase: Phase) = all.filter(_.phase == phase).map(ofPiece).sum
    Way(
      of(Phase.Lists),
      group.pass.flatMap(ofPass),
      group.pass.exists(_.isBeingMade),
      of(Phase.Whole),
      of(Phase.Rest)
    )

  private def longest(ways: Vector[Way]): Double = Way.ends(ways).maxOption.getOrElse(0)

  /** How long the group asks the wikis, in the seconds of the last count, without what is a guess.
    */
  private def asked(group: Group): Double = pieces(group).filterNot(_.isGuess).map(_.cost).sum

  private def pieces(group: Group): Vector[Piece] =
    for
      (unit, work) <- group.units
      (phase, ofPhase) <- work.phases
    yield weigh(phase)(unit.activity)
      .map(Piece(phase, ofPhase, _, isGuess = false, 0))
      .getOrElse(unknown(unit, phase, ofPhase))

  /** Beside others that are known one that is done tells nothing any more, and has nothing left.
    * One that is being done and has not told how much it has may be larger than those before it.
    * What it has at least is the least that it takes.
    */
  private def unknown(unit: RunUnit, phase: Phase, work: Work): Piece =
    val isOver = work.isDone && (isAnyKnown || work.took.isEmpty)
    val least =
      if work.isDone then 0.0 else atLeast.get(unit.activity).fold(0.0)(_ * perThing(phase))
    val seconds =
      if isOver then LeastSeconds
      else if isAnyKnown && work.isWaiting then math.max(learned(phase), least)
      else math.max(Usual(phase), least)
    Piece(phase, work, seconds, isAnyKnown, least)

  private def costOf(pass: PassWork): Double =
    if pass.seemsKept then LeastSeconds else secondsOf(pass.of)

  /** How long the pass takes by the last count, or by how long that took for so many bytes. */
  private def secondsOf(pass: HistoryPass): Double =
    val before = last.fold(Map.empty[String, PassTime])(_.passes)
    val read = before.values.map(_.bytes).sum
    val perByte = if read > 0 then before.values.map(_.seconds).sum / read else SecondsPerByte
    val own = before.get(RunTimes.keyOf(pass.wikis)).filter(_.bytes > 0)
    val each = own.fold(perByte)(time => time.seconds / time.bytes)
    math.max(LeastSeconds, pass.bytes * each)

  private def tookOfLast(phase: Phase): Map[String, Double] =
    last.flatMap(_.activities.get(phase.id)).getOrElse(Map.empty)

  private def hadInLast: Map[String, Int] =
    last.fold(Map.empty[String, Int])(_.sizes).view.mapValues(math.max(_, 1)).toMap

  /** How many seconds a thing takes in `phase`: as it did on average in the last count, where that
    * tells it.
    */
  private def perThing(phase: Phase): Double =
    val (took, had) = (tookOfLast(phase), hadInLast)
    val both = took.keySet.intersect(had.keySet).toVector
    if both.isEmpty then SecondsPerThing(phase) else both.map(took).sum / both.map(had).sum

  /** How many seconds the work of an activity in `phase` is, by the last count: as long as it took
    * there, and for what its lists have more by now, or for all of one that is new, as long as so
    * many things took there on average; for lists that have less, so much less of its own time.
    * Lists of which only the least that they have is known count as they were, or as that least
    * when it is more. Without such times every thing takes as long as any other. `None` while
    * neither its time nor its things are known.
    */
  private def weights(phase: Phase): String => Option[Double] =
    val took = tookOfLast(phase)
    val had = hadInLast
    val each = perThing(phase)
    def changed(seconds: Double, before: Int, now: Int) =
      if now > before then seconds + (now - before) * each else seconds * now / before
    id =>
      val now = sizes.get(id).map(math.max(_, 1))
      def grown(before: Int) = now.orElse(atLeast.get(id).filter(_ > before))
      val work = (took.get(id), had.get(id)) match
        case (Some(seconds), Some(before)) =>
          Some(grown(before).fold(seconds)(changed(seconds, before, _)))
        case (Some(seconds), None) => Some(seconds)
        case _                     => now.map(_ * each)
      work.map(math.max(_, LeastSeconds))

private[ui] object RunReckoning:

  /** How many seconds such an activity takes while no others tell it: rather too many, so that the
    * percentage does not run ahead of what turns out to be large.
    */
  private val Usual: Map[Phase, Double] =
    Map(Phase.Lists -> 450.0, Phase.Rest -> 150.0, Phase.Whole -> 600.0)

  /** So many of them tell how long the others take. */
  private val FewestToLearn = 3

  /** So little a stage or an activity takes at least, as a share of nothing tells nothing. */
  val LeastSeconds: Double = 0.05

  /** What a page, a file or a person of the lists takes, as long as no last count tells it: the
    * photos of a contest come about 34 a second.
    */
  private val SecondsPerThing: Map[Phase, Double] =
    Map(Phase.Lists -> 0.03, Phase.Rest -> 0.01, Phase.Whole -> 0.03)

  /** What reading the history files takes as long as no last count tells it: about 4 MB a second.
    */
  private val SecondsPerByte = 0.25e-6

  /** A group without those of it that failed, and the pass over the files of its wikis. */
  private final case class Group(units: Vector[(RunUnit, UnitWork)], pass: Option[PassWork]):
    def isDone: Boolean = units.forall((_, work) => work.isDone) && pass.forall(_.isEnded)

  /** What is done of an activity in `phase`, which takes as many seconds as `cost`: a guess while
    * nobody knows how much work it is, though it is known of others. Of a guess `least` are the
    * seconds of what is known of it, 0 when nothing is.
    */
  private final case class Piece(
      phase: Phase,
      work: Work,
      cost: Double,
      isGuess: Boolean,
      least: Double
  ):
    def part: Double = work.part(phase)
