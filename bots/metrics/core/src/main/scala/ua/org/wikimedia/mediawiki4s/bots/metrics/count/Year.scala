package ua.org.wikimedia.mediawiki4s.bots.metrics.count

import scala.math.BigDecimal.RoundingMode

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*

/** People by what they did. `returning` are the editors less the new ones, as an affiliate reports
  * them, so those of whom it is not known whether they are new are in it.
  */
final case class People(returning: Long, newEditors: Long, nonEditors: Long):

  def editors: Long = returning + newEditors

  def participants: Long = editors + nonEditors

  private[metrics] def +(other: People): People = People(
    returning + other.returning,
    newEditors + other.newEditors,
    nonEditors + other.nonEditors
  )

  /** The figure of a metric of people; `None` for another metric. */
  def of(metric: Metric): Option[Long] = metric match
    case Metric.Participants     => Some(participants)
    case Metric.Editors          => Some(editors)
    case Metric.NewEditors       => Some(newEditors)
    case Metric.ReturningEditors => Some(returning)
    case Metric.NonEditors       => Some(nonEditors)
    case _                       => None

object People:

  val Zero: People = People(0, 0, 0)

  /** The metrics of people. */
  val Metrics: Set[Metric] = Set(
    Metric.Participants,
    Metric.Editors,
    Metric.NewEditors,
    Metric.ReturningEditors,
    Metric.NonEditors
  )

  /** The people of so many editors, of whom so many are new, and so many others. */
  private[metrics] def of(editors: Long, newEditors: Long, nonEditors: Long): People =
    People(editors - newEditors, newEditors, nonEditors)

/** What an affiliate adds up over its activities. `known` are the metrics of `people` that some
  * activity counted or typed: the number of another is 0 only for the arithmetic, so a figure to be
  * shown is taken with [[of]]. The organisers and the partnerships are only ever typed: `None`
  * where no activity types them.
  */
final case class Figures(
    people: People,
    organisers: Option[Long],
    partnerships: Option[Long],
    known: Set[Metric]
):

  private[metrics] def +(other: Figures): Figures = Figures(
    people + other.people,
    Figures.added(organisers, other.organisers),
    Figures.added(partnerships, other.partnerships),
    known ++ other.known
  )

  /** The figure of a metric; `None` for one of the content, and for one that is not known. */
  def of(metric: Metric): Option[Long] = metric match
    case Metric.Organisers   => organisers
    case Metric.Partnerships => partnerships
    case _                   => people.of(metric).filter(_ => known(metric))

object Figures:
  val Nothing: Figures = Figures(People.Zero, None, None, Set.empty)

  private def added(one: Option[Long], other: Option[Long]): Option[Long] =
    (one ++ other).reduceOption(_ + _)

/** The distinct accounts, and beside them the people who were typed, whom nothing matches to an
  * account. Whoever is new in one activity is new, and whoever edited in one is an editor. The
  * accounts of a part are left out of each of the numbers that the whole types, which holds them:
  * so where the editors are typed without the new, there may be new accounts and no editors.
  *
  * `known` are the metrics that some activity counted or typed, and `counted` those of the accounts
  * alone. A number of another is 0 only for the arithmetic, so a figure to be shown is taken with
  * [[of]] or [[accounts]].
  */
final case class Exact(
    editors: Int,
    newEditors: Int,
    nonEditors: Int,
    typed: People,
    known: Set[Metric],
    counted: Set[Metric]
):

  /** The accounts and the typed people together, what a target is compared with; `None` for a
    * figure that is not known. So is a returning below 0, which comes only of a typed number that
    * its part contradicts ([[YearCount.typedTooLow]]).
    */
  def of(metric: Metric): Option[Long] =
    val both = People.of(editors.toLong, newEditors.toLong, nonEditors.toLong) + typed
    both.of(metric).filter(_ >= 0 && known(metric))

  /** The distinct accounts alone, of the editors, the new ones or the non-editors: `None` where
    * none were counted, or all are in a typed number.
    */
  def accounts(metric: Metric): Option[Int] =
    val number = metric match
      case Metric.Editors    => Some(editors)
      case Metric.NewEditors => Some(newEditors)
      case Metric.NonEditors => Some(nonEditors)
      case _                 => None
    number.filter(_ => counted(metric))

/** The activities that a year's totals lack or may still change by: those that failed, those that
  * had not begun, and those counted before they were over. The totals lack also the objects of
  * those in `objectsUnknown`, the objects pictured for the first time of those in `firstUnknown`,
  * and the pages proofread of those in `notProofread`. Of the `failed` those in `waiting` have only
  * still to be counted, in a run that goes on, and those in `skipped` a person left out.
  */
final case class Incomplete(
    failed: Vector[Activity],
    notBegun: Vector[Activity],
    notFinal: Vector[Activity],
    objectsUnknown: Vector[Activity],
    firstUnknown: Vector[Activity],
    notProofread: Vector[Activity],
    waiting: Vector[Activity],
    skipped: Vector[Activity]
):

  /** Those whose objects pictured for the first time are not in the totals. */
  private[metrics] def withoutFirst: Vector[Activity] = objectsUnknown ++ firstUnknown

  /** Whether the totals are of a part of the activities alone, as those of a run that goes on or of
    * which a person left something out.
    */
  private[metrics] def isOfPart: Boolean = waiting.nonEmpty || skipped.nonEmpty

  /** Those of one programme. */
  def of(programme: String): Incomplete = of(Set(programme))

  private[metrics] def of(programmes: Set[String]): Incomplete =
    def own(activities: Vector[Activity]) =
      activities.filter(activity => programmes(activity.programme))
    Incomplete(
      own(failed),
      own(notBegun),
      own(notFinal),
      own(objectsUnknown),
      own(firstUnknown),
      own(notProofread),
      own(waiting),
      own(skipped)
    )

object Incomplete:
  val Nothing: Incomplete =
    Incomplete(
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty,
      Vector.empty
    )

/** What a number of the content is made of. */
enum Origin:
  case Counted, Typed

/** A programme's figures, its editors multiplied by its `overlap`, before the coefficients of its
  * direction. `content`, `origins`, `newUnknown` and `peopleNotAdded` are as in [[YearCount]], for
  * the programme's activities alone: whoever signed up in it and edited in another programme only
  * is none of its editors. The `figures` are what the direction and the year are made of, so they
  * lack the people and the typed numbers of a part of an activity in another programme; `inAll` has
  * them.
  */
final case class ProgrammeRow(
    programme: Programme,
    figures: Figures,
    content: Map[Metric, Long],
    origins: Map[Metric, Set[Origin]],
    newUnknown: Long,
    peopleNotAdded: Vector[PartPeople],
    inAll: InAll
)

/** How many, `n`, of a programme's people, pages, files or the like count in the year's totals by
  * activities of other `programmes`.
  */
final case class UnderOthers(n: Long, programmes: Vector[Programme])

/** All that a programme has, which its targets are compared with: its [[ProgrammeRow]] and the
  * parts of activities in other programmes, multiplied by the same `overlap`. A part of an activity
  * in the same programme stays out as it does there. So the programmes added up may be more than
  * the year.
  *
  *   - `underOthers` tells of a figure how many of it are in the totals under other programmes, and
  *     `exactUnderOthers` the same of an exact one: what is left are the programme's own and those
  *     whom the other activity lacks. A metric without any is not there. `pagesUnderOthers` is the
  *     same of a project's pages created and improved together.
  *   - The rest is as in [[YearCount]], among the programme's activities alone.
  */
final case class InAll(
    figures: Figures,
    exact: Exact,
    content: Map[Metric, Long],
    origins: Map[Metric, Set[Origin]],
    newUnknown: Long,
    underOthers: Map[Metric, UnderOthers],
    exactUnderOthers: Map[Metric, UnderOthers],
    pagesUnderOthers: Map[String, UnderOthers],
    partsNotAdded: Vector[PartNumber],
    peopleNotAdded: Vector[PartPeople],
    contestsNotAdded: Vector[PartContests],
    typedTooLow: Vector[TypedNumber],
    overlapTooLow: Boolean
):

  /** The figure of a metric, by the affiliate's method where it has one. */
  def of(metric: Metric): Option[Long] = figures.of(metric).orElse(content.get(metric))

object InAll:

  /** That of a programme without activities. */
  val Nothing: InAll = InAll(
    Figures.Nothing,
    Exact(0, 0, 0, People.Zero, Set.empty, Set.empty),
    Map.empty,
    Map.empty,
    0,
    Map.empty,
    Map.empty,
    Map.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector.empty,
    false
  )

/** A direction's figures after its coefficients, rounded; `newUnknown` is that of its programmes
  * added.
  */
final case class DirectionRow(direction: Direction, figures: Figures, newUnknown: Long)

/** How a figure may differ from the true one, where the new of some editors are not known. */
enum Bound:
  case AtLeast, AtMost

object Bound:

  /** The bound of a figure among whose editors are so many of whom it is not known whether they are
    * new.
    */
  private[metrics] def of(metric: Metric, newUnknown: Long): Option[Bound] = metric match
    case Metric.NewEditors if newUnknown > 0       => Some(AtLeast)
    case Metric.ReturningEditors if newUnknown > 0 => Some(AtMost)
    case _                                         => None

/** A part that was counted while `whole`, which it is within, was not and may still be. */
private[metrics] final case class PartBefore(part: Activity, whole: Activity)

/** Which bounds hold for the figures of a year that lacks what is in `incomplete`. In a finished
  * report each does. While activities are missing on purpose, still waiting or left out by a
  * person, a figure is at most so many only where nothing of its own is missing, since any activity
  * may bring more; and at least so many only where no part was counted before its whole, whose own
  * numbers may be fewer ([[Reached]] has the reasons).
  */
private[metrics] final case class Bounds(incomplete: Incomplete, partsBefore: Vector[PartBefore]):

  /** That of a figure of some programmes, or of the year without any given, among whose editors are
    * so many of whom it is not known whether they are new.
    */
  def of(programmes: Option[Set[String]], metric: Metric, newUnknown: Long): Option[Bound] =
    def in(activity: Activity) = programmes.forall(_(activity.programme))
    held(metric, newUnknown)(in, before => in(before.part))

  /** That of a figure of all that a programme has ([[InAll]]), from which a whole in another
    * programme takes nothing.
    */
  def inAll(programme: String, metric: Metric, newUnknown: Long): Option[Bound] =
    def in(activity: Activity) = activity.programme == programme
    held(metric, newUnknown)(in, before => in(before.part) && in(before.whole))

  private def held(metric: Metric, newUnknown: Long)(
      isOwn: Activity => Boolean,
      isBefore: PartBefore => Boolean
  ): Option[Bound] =
    Bound.of(metric, newUnknown).filter { bound =>
      !incomplete.isOfPart || (bound match
        case Bound.AtMost  => !incomplete.failed.exists(isOwn)
        case Bound.AtLeast => !partsBefore.exists(isBefore))
    }

/** What was reached of a target, by its basis, `None` where nothing was counted or typed for it;
  * and for a metric of people the exact count. With a `bound` the report has to say that both are
  * at least, or at most, so many. For a target of a programme both are of all that it has
  * ([[InAll]]), and `underOthers` tells how many of what was reached count under other programmes.
  */
final case class TargetRow(
    target: Target,
    reached: Option[Long],
    exact: Option[Long],
    bound: Option[Bound],
    underOthers: Option[UnderOthers]
)

/** A number that the register types for an activity. */
final case class TypedNumber(activity: Activity, metric: Metric)

/** A number `n` that the register types for a part of `whole`, the outermost that was counted. */
final case class PartNumber(part: Activity, whole: Activity, metric: Metric, n: Long)

/** How many accounts, `n`, were counted for `metric` in `parts` of `whole`, the outermost that was
  * counted, and not in the whole itself.
  */
final case class PartPeople(
    whole: Activity,
    parts: Vector[Activity],
    metric: Metric,
    n: Int
)

/** How many objects, `n`, the contests of a part have for `metric` that are not added to those of
  * `whole`, the outermost that has such a number itself.
  */
final case class PartContests(part: Activity, whole: Activity, metric: Metric, n: Long)

/** An activity that is a part of one in another programme: `whole` is the outermost that was
  * counted, and `typed` are the metrics that the register types for the part.
  */
final case class PartElsewhere(part: Activity, whole: Activity, typed: Set[Metric])

/** A year: the activities' counts added (`sum`), added by the affiliate's `method`, and `exact`.
  *
  *   - `content` has a metric when an activity counted or typed it, a 0 too: one it lacks is not
  *     known. `origins` says of each whether what was counted is in it, what was typed, or both.
  *   - `directions` are what the `method` adds up.
  *   - `newUnknown` is how many of the editors were typed without how many of them are new. They
  *     are among the returning; it is a number of the sum, before any coefficient. Where it is over
  *     0, the report has to say beside every figure of the new editors that they are at least so
  *     many, and beside every one of the returning that they are at most so many.
  *   - `partsAdded` are the activities within another that is not counted this year: the sums have
  *     them, since nothing else brings them in.
  *   - `partsElsewhere` are the parts whose people and typed numbers are not in the row of their
  *     own programme; its exact count has their accounts.
  *   - `partsNotAdded` are the numbers typed for a part of which the whole has none, or fewer: they
  *     are in no total of the year, and the report has to say so. Where the whole is of another
  *     programme, the part's own may have them ([[InAll]]).
  *   - `peopleNotAdded` are the people counted for a part whom its whole lacks, where the whole
  *     does not type how many it has: the exact count has them, and the sum and the method do not.
  *   - `contestsNotAdded` are the numbers of objects of a part whose whole has its own from another
  *     page, or for another year: a page's number does not tell which objects are in both, so the
  *     total has that of the whole alone.
  *   - `typedTooLow` are the typed numbers of a whole that cannot hold what was counted for its
  *     parts: one of the two is wrong, and so may be the totals with it.
  *   - `overlapTooLow` are the programmes whose `overlap` leaves fewer editors than the new ones
  *     alone are: they have no returning editors, and as many editors as new ones.
  *   - `names` are those of the register's activities by their ids, of every year.
  *   - `bounds` tells which figures are at least or at most so many.
  */
final case class YearCount(
    programmes: Vector[ProgrammeRow],
    directions: Vector[DirectionRow],
    sum: Figures,
    method: Figures,
    exact: Exact,
    content: Map[Metric, Long],
    origins: Map[Metric, Set[Origin]],
    targets: Vector[TargetRow],
    incomplete: Incomplete,
    newUnknown: Long,
    partsAdded: Vector[Activity],
    partsElsewhere: Vector[PartElsewhere],
    partsNotAdded: Vector[PartNumber],
    peopleNotAdded: Vector[PartPeople],
    contestsNotAdded: Vector[PartContests],
    typedTooLow: Vector[TypedNumber],
    overlapTooLow: Vector[Programme],
    names: Map[String, String],
    private[metrics] val bounds: Bounds
):

  /** Whether any of the figures `metrics` of the programmes, or of the whole year without any
    * given, lacks an activity or a part of one.
    */
  private[metrics] def isIncomplete(of: Option[Set[String]], metrics: Set[Metric]): Boolean =
    val lacks = lacking(of)
    lacks.failed.nonEmpty || lacksOwn(lacks, metrics)

  /** Whether what one of such figures lacks may still come: an activity that is still to be counted
    * is asked for it, or nothing is missing but such activities, so that nothing of it failed or
    * was left out.
    */
  private[metrics] def isWaiting(of: Option[Set[String]], metrics: Set[Metric]): Boolean =
    val lacks = lacking(of)
    def isAsked =
      lacks.waiting.exists(activity => metrics.exists(ActivityCount.isAsked(activity, _)))
    def isAll = lacks.failed.forall(lacks.waiting.contains) && !lacksOwn(lacks, metrics)
    lacks.waiting.nonEmpty && (isAsked || isAll)

  /** Whether an activity that was counted lacks one of the figures `metrics`. */
  private def lacksOwn(lacks: Incomplete, metrics: Set[Metric]): Boolean =
    (lacks.objectsUnknown.nonEmpty && metrics(Metric.Objects)) ||
      (lacks.withoutFirst.nonEmpty && metrics(Metric.ObjectsFirst)) ||
      (lacks.notProofread.nonEmpty && metrics(YearCount.Proofread))

  /** The metrics of the content that a programme, or the whole year, has or should have: the
    * objects too where they are not known, and so the pages proofread.
    */
  private[metrics] def contentMetrics(programme: Option[String]): Set[Metric] =
    val found = programme.fold(content)(id =>
      programmes.find(_.programme.id == id).fold(Map.empty)(_.content)
    )
    val lacks = lacking(programme.map(Set(_)))
    found.keySet ++ Option.when(lacks.objectsUnknown.nonEmpty)(Metric.Objects) ++
      Option.when(lacks.withoutFirst.nonEmpty)(Metric.ObjectsFirst) ++
      Option.when(lacks.notProofread.nonEmpty)(YearCount.Proofread)

  /** Whether such a figure may still change, as an activity has not begun or was not over. */
  private[metrics] def isOpen(of: Option[Set[String]]): Boolean =
    val lacks = lacking(of)
    lacks.notBegun.nonEmpty || lacks.notFinal.nonEmpty

  private def lacking(of: Option[Set[String]]): Incomplete = of.fold(incomplete)(incomplete.of)

  /** The metrics whose figure, of the programmes or of the whole year without any given, is not to
    * be read without what the report tells of it: that a typed number contradicts it or is not in
    * it, that a coefficient is too low, that it lacks people or objects of a part, or that a part's
    * people and typed numbers are not in it, as the part is of an activity in another programme.
    */
  private[metrics] def doubtful(of: Option[Set[String]]): Set[Metric] =
    def in(programme: String) = of.forall(_(programme))
    val notAdded = partsNotAdded
      .filter(number => in(number.part.programme) || in(number.whole.programme))
      .map(_.metric)
    val ofYear =
      peopleNotAdded.filter(of => (of.whole +: of.parts).map(_.programme).exists(in))
    // A programme alone may lack more people than the year does.
    val ofRows =
      if of.isEmpty then Vector.empty
      else programmes.filter(row => in(row.programme.id)).flatMap(_.peopleNotAdded)
    val people = (ofYear ++ ofRows).map(_.metric)
    val contests = contestsNotAdded.filter(of => in(of.whole.programme)).map(_.metric)
    val tooLow = typedTooLow.filter(number => in(number.activity.programme)).map(_.metric)
    val low = overlapTooLow.filter(programme => in(programme.id)).map(_ => Metric.Editors)
    val elsewhere = partsElsewhere
      .filter(at => in(at.part.programme) && !in(at.whole.programme))
      .flatMap(People.Metrics + Metric.Organisers + Metric.Partnerships ++ _.typed)
    (notAdded ++ people ++ contests ++ tooLow ++ low).flatMap(YearCount.madeOf).toSet ++ elsewhere

  /** The same of all that a programme has ([[InAll]]): what an activity of another programme lacks
    * of its part here is no doubt of this figure, which has the part itself.
    */
  private[metrics] def doubtfulInAll(programme: String): Set[Metric] =
    def isIn(activity: Activity) = activity.programme == programme
    val own = programmes.filter(_.programme.id == programme).map(_.inAll)
    val notAdded = partsNotAdded.filter(of => isIn(of.whole)) ++ own.flatMap(_.partsNotAdded)
    val people = peopleNotAdded.filter(of => isIn(of.whole)) ++ own.flatMap(_.peopleNotAdded)
    val contests = contestsNotAdded.filter(of => isIn(of.whole)) ++ own.flatMap(_.contestsNotAdded)
    val tooLow = typedTooLow.filter(of => isIn(of.activity)) ++ own.flatMap(_.typedTooLow)
    val low = own.filter(_.overlapTooLow).map(_ => Metric.Editors)
    (notAdded.map(_.metric) ++ people.map(_.metric) ++ contests.map(_.metric) ++
      tooLow.map(_.metric) ++ low).flatMap(YearCount.madeOf).toSet

private object YearCount:

  /** What pages proofread count as. */
  private val Proofread: Metric = Metric.PagesCreated(PageKey.Wikisource)

  /** The metrics whose figure is made of `metric`, itself among them. */
  private def madeOf(metric: Metric): Set[Metric] = metric match
    case Metric.Editors    => Set(metric, Metric.Participants, Metric.ReturningEditors)
    case Metric.NewEditors => Set(metric, Metric.ReturningEditors)
    case Metric.NonEditors => Set(metric, Metric.Participants)
    case _                 => Set(metric)

/** Joins the activities' counts into a year; it reads nothing. */
object Year:

  /** What people and organisers are rounded to, once a direction's coefficients are applied. */
  private[metrics] val RoundedTo = 10

  /** What a contest's page tells by a number alone. */
  private val OfContests = Vector(Metric.Objects, Metric.ObjectsFirst)

  /** The affiliate's own method: the figures of each direction multiplied by its coefficients and
    * rounded, then added.
    */
  def method(subtotals: Vector[(Direction, Figures)]): Figures =
    subtotals.map(multiplied).foldLeft(Figures.Nothing)(_ + _)

  /** A direction's figures by its coefficients, rounded. */
  private def multiplied(direction: Direction, figures: Figures): Figures =
    def people(n: Long) = times(n, direction.people, RoundedTo)
    Figures(
      People(
        people(figures.people.returning),
        people(figures.people.newEditors),
        people(figures.people.nonEditors)
      ),
      figures.organisers.map(times(_, direction.organisers, RoundedTo)),
      figures.partnerships.map(times(_, direction.partnerships, direction.partnershipsTo)),
      figures.known
    )

  /** The year of `counts`, for an affiliate that has the programme of each, that programme's
    * direction and the programmes of its targets: a run is refused otherwise. `incomplete` has the
    * activities that `counts` lacks or that were not over. `register` is the whole register, other
    * years too, as what an activity is within may be of another year.
    */
  def count(
      counts: Vector[ActivityCount],
      affiliate: Affiliate,
      incomplete: Incomplete,
      register: Register
  ): YearCount =
    val activities = counts.map(_.activity)
    val wholes = Wholes(activities, register)
    val year = Group(counts, wholes)
    val groups = affiliate.programmes.map(programme =>
      programme -> Group(counts.filter(_.activity.programme == programme.id), wholes)
    )
    val rows = groups.map((programme, group) =>
      ProgrammeRow(
        programme,
        overlapped(group.sum, programme),
        group.content,
        group.origins,
        group.newUnknown,
        group.peopleNotAdded,
        inAll(programme, counts, affiliate, wholes, register)
      )
    )
    val byDirection = affiliate.directions.map { direction =>
      val own = rows.filter(_.programme.direction == direction.id)
      val sum = own.map(_.figures).foldLeft(Figures.Nothing)(_ + _)
      DirectionRow(direction, multiplied(direction, sum), own.map(_.newUnknown).sum)
    }
    val byMethod = byDirection.map(_.figures).foldLeft(Figures.Nothing)(_ + _)
    val inAllOf = rows.map(row => row.programme.id -> row.inAll).toMap
    val missing = incomplete.failed ++ incomplete.notBegun
    val bounds = Bounds(
      incomplete,
      for
        part <- activities
        id <- wholes.of(part.id)
        whole <- missing.find(_.id == id)
      yield PartBefore(part, whole)
    )
    val targets = affiliate.targets.map(target =>
      target.programme.fold(reached(target, year, byMethod, bounds))(id =>
        reached(target, id, inAllOf(id), bounds)
      )
    )
    YearCount(
      rows,
      byDirection,
      year.sum,
      byMethod,
      year.exact,
      year.content,
      year.origins,
      targets,
      incomplete,
      year.newUnknown,
      activities.filter(activity => activity.within.nonEmpty && !wholes.isPart(activity.id)),
      for
        count <- counts
        part = count.activity
        whole <- wholes.countedOf(part)
        if whole.programme != part.programme
      yield PartElsewhere(part, whole, count.typed.keySet),
      year.partsNotAdded,
      year.peopleNotAdded,
      year.contestsNotAdded,
      year.typedTooLow,
      groups.collect { case (programme, group) if isTooLow(programme, group.sum) => programme },
      register.activities.map(activity => activity.id -> activity.name).toMap,
      bounds
    )

  /** The editors that the programme's coefficient leaves of the sum. */
  private def left(programme: Programme, sum: Figures): Long =
    times(sum.people.editors, programme.overlap, 1)

  private def isTooLow(programme: Programme, sum: Figures): Boolean =
    left(programme, sum) < sum.people.newEditors

  /** The metrics that the coefficient of a programme changes, by [[overlapped]]: those that have
    * the returning editors in them. The others are a programme's plain sums.
    */
  private[metrics] val Overlapped: Set[Metric] =
    People.Metrics.filter(People(1, 0, 0).of(_).exists(_ > 0))

  /** The `sum` with as many returning editors as the programme's coefficient leaves. */
  private def overlapped(sum: Figures, programme: Programme): Figures =
    val returning = (left(programme, sum) - sum.people.newEditors).max(0)
    sum.copy(people = sum.people.copy(returning = returning))

  /** What was reached of a target of the whole affiliate. */
  private def reached(
      target: Target,
      year: Group,
      byMethod: Figures,
      bounds: Bounds
  ): TargetRow =
    target.metric match
      case TargetMetric.Counted(metric) =>
        val exactly = year.exact.of(metric)
        val people = if isExact(metric, target) then exactly else byMethod.of(metric)
        val bound = bounds.of(None, metric, year.newUnknown)
        TargetRow(target, people.orElse(year.content.get(metric)), exactly, bound, None)
      case pages: TargetMetric.Pages =>
        TargetRow(target, pagesOf(pages, year.content), None, None, None)

  /** The pages created and improved together; `None` where nobody looked for either. */
  private def pagesOf(pages: TargetMetric.Pages, content: Map[Metric, Long]): Option[Long] =
    pages.metrics.toVector.flatMap(content.get).reduceOption(_ + _)

  /** What was reached of a target of `programme`, which has `inAll`. */
  private def reached(
      target: Target,
      programme: String,
      inAll: InAll,
      bounds: Bounds
  ): TargetRow =
    target.metric match
      case TargetMetric.Counted(metric) =>
        val exactly = inAll.exact.of(metric)
        val bound = bounds.inAll(programme, metric, inAll.newUnknown)
        if isExact(metric, target) then
          TargetRow(target, exactly, exactly, bound, inAll.exactUnderOthers.get(metric))
        else TargetRow(target, inAll.of(metric), exactly, bound, inAll.underOthers.get(metric))
      case pages: TargetMetric.Pages =>
        val under = inAll.pagesUnderOthers.get(pages.project)
        TargetRow(target, pagesOf(pages, inAll.content), None, None, under)

  /** The basis matters only for people. */
  private def isExact(metric: Metric, target: Target): Boolean =
    target.basis == Basis.Exact && People.Metrics(metric)

  /** All that `programme` has of `counts`, the whole year's, whose `wholes` are of every programme.
    */
  private def inAll(
      programme: Programme,
      counts: Vector[ActivityCount],
      affiliate: Affiliate,
      wholes: Wholes,
      register: Register
  ): InAll =
    val own = counts.filter(_.activity.programme == programme.id)
    val among = Wholes(own.map(_.activity), register)
    val all = Group(own, among)
    // Each part of an activity in another programme, without what the year has by that one.
    val shared =
      for
        part <- own
        whole <- wholes.countedOf(part.activity).flatMap(of => counts.find(_.activity == of))
        if whole.activity.programme != programme.id
      yield Shared(part, beyond(part, whole), whole)
    val restOf = shared.map(of => of.part.activity.id -> of.rest).toMap
    val rest = Group(own.map(count => restOf.getOrElse(count.activity.id, count)), among)
    val figures = overlapped(all.sum, programme)
    val left = overlapped(rest.sum, programme)

    /** Those of the figure `of` that are not in what is `left`, but for those whom the numbers
      * typed for the others have no room for, `tooMany`.
      */
    def under(metric: Metric, n: Long, tooMany: Long): Option[(Metric, UnderOthers)] =
      underAny(Set(metric), n, tooMany).map(metric -> _)

    def underAny(metrics: Set[Metric], n: Long, tooMany: Long): Option[UnderOthers] =
      val others =
        shared.filter(of => metrics.exists(of.has)).map(_.whole.activity.programme).toSet
      Some(n - tooMany)
        .filter(_ > 0 && others.nonEmpty)
        .map(UnderOthers(_, affiliate.programmes.filter(of => others(of.id))))

    /** The excess as the figure has it: of the participants the coefficient takes the editors
      * alone.
      */
    def excessByMethod(metric: Metric): Long = metric match
      case Metric.Participants =>
        excessByMethod(Metric.Editors) + excessByMethod(Metric.NonEditors)
      case _ =>
        val coefficient = if Overlapped(metric) then programme.overlap else BigDecimal(1)
        times(excess(shared, metric), coefficient, 1)

    def byMethod(metric: Metric): Option[(Metric, UnderOthers)] =
      figures.of(metric).flatMap { n =>
        val lost = n - left.of(metric).getOrElse(0L)
        val least = metric match
          case Metric.ReturningEditors => shareOfReturning(n, all.sum.people, rest.sum.people)
          case _                       => 0L
        under(metric, lost.max(least), excessByMethod(metric))
      }

    val exactly = for
      metric <- People.Metrics
      _ <- all.exact.of(metric)
      of <- under(metric, lostOf(Set(metric), all, rest), excess(shared, metric))
    yield of
    val ofContent =
      all.content.keySet.flatMap(metric =>
        under(
          metric,
          lostOf(Set(metric), all, rest),
          excess(shared, metric, rest.members(metric))
        )
      )
    val projects = all.content.keySet.collect {
      case Metric.PagesCreated(project)  => project
      case Metric.PagesImproved(project) => project
    }
    val ofPages = for
      project <- projects
      metrics = TargetMetric.Pages(project).metrics
      kept = metrics.flatMap(rest.members)
      tooMany = metrics.toVector.map(excess(shared, _, kept)).sum
      of <- underAny(metrics, lostOf(metrics, all, rest), tooMany)
    yield project -> of
    val ofMethod = People.Metrics + Metric.Organisers + Metric.Partnerships
    InAll(
      figures,
      all.exact,
      all.content,
      all.origins,
      all.newUnknown,
      (ofMethod.flatMap(byMethod) ++ ofContent).toMap,
      exactly.toMap,
      ofPages.toMap,
      all.partsNotAdded,
      all.peopleNotAdded,
      all.contestsNotAdded,
      all.typedTooLow,
      isTooLow(programme, all.sum)
    )

  /** How many of what `all` has of the `metrics` the group `rest` lacks, one by one. It is not what
    * the two numbers differ by: without the others one that is left may count as something else, a
    * page created as improved, or an editor as somebody who only signed up.
    */
  private def lostOf(metrics: Set[Metric], all: Group, rest: Group): Long =
    ActivityCount.sizeOf(metrics.flatMap(all.members) -- metrics.flatMap(rest.members)) +
      metrics.toVector
        .map(metric => (all.typedNumber(metric) - rest.typedNumber(metric)).max(0))
        .sum

  /** How many of the `n` returning editors that a coefficient leaves count elsewhere, by the share
    * of those whom `rest` lacks: where many of these are new, the coefficient takes more from them
    * than from the others, so that the two figures may differ by too little or by nothing.
    */
  private def shareOfReturning(n: Long, all: People, rest: People): Long =
    if all.returning <= 0 then 0
    else times(n * (all.returning - rest.returning).max(0), BigDecimal(1) / all.returning, 1)

  /** How many of `metric` the parts have that count nowhere: they are taken for those whom the
    * whole typed, and are more than its number.
    */
  private def excess(shared: Vector[Shared], metric: Metric): Long =
    excess(shared, metric, Set.empty)

  /** The same without the `kept`, which count under the programme itself. */
  private def excess(
      shared: Vector[Shared],
      metric: Metric,
      kept: Set[ActivityCount.Found]
  ): Long = metric match
    case Metric.Participants =>
      excess(shared, Metric.Editors) + excess(shared, Metric.NonEditors)
    case Metric.ReturningEditors =>
      (excess(shared, Metric.Editors) - excess(shared, Metric.NewEditors)).max(0)
    case _ =>
      val ofWholes = for
        (whole, parts) <- shared.groupBy(_.whole).toVector
        typed <- whole.typed.get(metric)
        taken = parts.flatMap(_.part.found(metric)).toSet -- heldBy(whole, metric) -- kept
      yield (ActivityCount.sizeOf(taken) - typed).max(0)
      ofWholes.sum

  /** What the `whole` has itself of what counts for a part as `metric`, in whatever way. */
  private def heldBy(whole: ActivityCount, metric: Metric): Set[ActivityCount.Found] =
    metric match
      case Metric.Editors | Metric.NewEditors | Metric.NonEditors =>
        whole.found(Metric.Editors) ++ whole.found(Metric.NonEditors)
      case Metric.PagesCreated(project) =>
        whole.found(metric) ++ whole.found(Metric.PagesImproved(project))
      case Metric.PagesImproved(project) =>
        whole.found(metric) ++ whole.found(Metric.PagesCreated(project))
      case _ => whole.found(metric)

  /** A `part` of an activity in another programme, the `whole`, and the `rest` of it that the whole
    * lacks.
    */
  private final case class Shared(part: ActivityCount, rest: ActivityCount, whole: ActivityCount):

    /** Whether the other has any of the part's `metric`. */
    def has(metric: Metric): Boolean = amount(part, metric) > amount(rest, metric)

    private def amount(count: ActivityCount, metric: Metric): Long =
      count.people
        .of(metric)
        .getOrElse(
          ActivityCount.sizeOf(count.found(metric)) + count.typed.getOrElse(metric, 0L)
        )

  /** The `part` without what its `whole` has too: the people it has in whatever way, the pages, the
    * files, the contests, what it types a number for, and the typed numbers that it has room for.
    */
  private def beyond(part: ActivityCount, whole: ActivityCount): ActivityCount =
    val types = whole.typed.keySet
    def held(metric: Metric)(accounts: Set[String]) =
      if types(metric) then accounts else Set.empty[String]
    val people = whole.editors ++ whole.signedUp ++
      held(Metric.Editors)(part.editors) ++ held(Metric.NewEditors)(part.newEditors) ++
      held(Metric.NonEditors)(part.signedUp -- part.editors)
    val pages = whole.created ++ whole.improved
    def pagesLeft(of: Set[PageKey], metric: String => Metric) =
      of.filterNot(page => pages(page) || types(metric(page.project)))
    def contestsLeft(of: Option[Set[ContestNumber]], metric: Metric) =
      val contests = whole.contests(metric).map(_.contest)
      of.map(_.filterNot(own => types(metric) || contests(own.contest)))
    // The new among the typed editors are the same people.
    def isLeft(metric: Metric, n: Long): Boolean = (metric, part.typed.get(Metric.Editors)) match
      case (Metric.NewEditors, Some(editors)) => lacks(whole, Metric.Editors, editors)
      case _                                  => lacks(whole, metric, n)
    part.copy(
      editors = part.editors -- people,
      newEditors = part.newEditors -- people,
      signedUp = part.signedUp -- people,
      created = pagesLeft(part.created, Metric.PagesCreated(_)),
      improved = pagesLeft(part.improved, Metric.PagesImproved(_)),
      files = if types(Metric.Files) then Set.empty else part.files -- whole.files,
      pictured = part.pictured.copy(
        objects = contestsLeft(part.pictured.objects, Metric.Objects),
        first = contestsLeft(part.pictured.first, Metric.ObjectsFirst)
      ),
      typed = part.typed.filter(isLeft(_, _))
    )

  /** `n` by a coefficient, rounded to a multiple of `to`, a half up. */
  private[metrics] def times(n: Long, coefficient: BigDecimal, to: Int): Long =
    ((BigDecimal(n) * coefficient / to).setScale(0, RoundingMode.HALF_UP) * to).toLong

  /** What each activity is within, followed through those that were not counted. */
  private final class Wholes(counted: Vector[Activity], register: Register):

    private val ids = counted.map(_.id).toSet
    private val within = register.activities
      .flatMap(activity => activity.within.map(activity.id -> _))
      .toMap

    /** The one an activity is within, the one that is within, and so on. The register lets no
      * activity be within itself.
      */
    def of(id: String): Vector[String] =
      within.get(id).fold(Vector.empty)(whole => whole +: of(whole))

    /** The outermost counted activity that this one is within: the sums have its numbers. */
    def countedOf(part: Activity): Option[Activity] =
      of(part.id).flatMap(id => counted.find(_.id == id)).lastOption

    /** Whether the activity is within a counted one, whose numbers have its own already. */
    def isPart(id: String): Boolean = of(id).exists(ids)

  /** Some activities joined. Of the parts of a counted one only the accounts, pages, files and
    * contests are taken, and of these none for a metric that a whole of theirs among `counts`
    * types: the typed number has them. The numbers of its contests are not taken either where a
    * whole of theirs among `counts` has its own.
    */
  private final class Group(counts: Vector[ActivityCount], wholes: Wholes):

    private val added = counts.filterNot(count => wholes.isPart(count.activity.id))

    /** The outermost of the group that `id` is within and that has a number of contests itself for
      * `metric`.
      */
    private def withContests(id: String, metric: Metric): Option[ActivityCount] =
      if OfContests.contains(metric) then
        wholes
          .of(id)
          .flatMap(whole => counts.find(_.activity.id == whole))
          .filter(_.found(metric).nonEmpty)
          .lastOption
      else None

    /** The metrics of each activity that a number of this group has already: one typed for a whole,
      * or that of a whole's contests.
      */
    private val held: Map[String, Set[Metric]] =
      val typed = added.map(count => count.activity.id -> count.typed.keySet).toMap
      counts
        .map(_.activity.id)
        .map(id =>
          id -> (wholes.of(id).flatMap(typed.get).flatten ++
            OfContests.filter(withContests(id, _).nonEmpty)).toSet
        )
        .toMap

    /** What the activities have of `metric`, each once, but for those whose own is held. */
    private def joined[A](metric: Metric)(of: ActivityCount => Set[A]): Set[A] =
      counts.filterNot(count => held(count.activity.id)(metric)).flatMap(of).toSet

    private def joinedPages(metric: String => Metric)(of: ActivityCount => Set[PageKey]) =
      counts
        .flatMap(count =>
          of(count).filterNot(page => held(count.activity.id)(metric(page.project)))
        )
        .toSet

    private def typed(metric: Metric): Option[Long] =
      added.flatMap(_.typed.get(metric)).reduceOption(_ + _)

    val newUnknown: Long = added.map(_.newUnknown).sum

    val sum: Figures = Figures(
      added.map(_.people).foldLeft(People.Zero)(_ + _),
      typed(Metric.Organisers),
      typed(Metric.Partnerships),
      People.Metrics.filter(metric => added.exists(_.has(metric)))
    )

    private val editors = joined(Metric.Editors)(_.editors)

    /** An editor who is new in any activity is new, also where the accounts of that one are held.
      */
    private val newEditors =
      val newAnywhere = counts.flatMap(_.newEditors).toSet
      joined(Metric.NewEditors)(_.newEditors) ++ editors.intersect(newAnywhere)

    /** Whoever edited in any activity is none. */
    private val nonEditors = joined(Metric.NonEditors)(_.signedUp) -- counts.flatMap(_.editors)

    private val typedPeople = added.map(_.typedPeople).foldLeft(People.Zero)(_ + _)

    val exact: Exact =
      Exact(
        editors.size,
        newEditors.size,
        nonEditors.size,
        typedPeople,
        People.Metrics.filter(metric =>
          added.exists(_.has(metric)) || counts.exists(_.counted(metric))
        ),
        People.Metrics.filter(metric =>
          counts.exists(count => count.counted(metric) && !held(count.activity.id)(metric))
        )
      )

    private val created = joinedPages(Metric.PagesCreated(_))(_.created)

    /** A page created in one activity and improved in another is created, also where the created
      * are held.
      */
    private val improved =
      joinedPages(Metric.PagesImproved(_))(_.improved) -- counts.flatMap(_.created)

    private val files = joined(Metric.Files)(_.files)
    private val objects = joined(Metric.Objects)(_.contests(Metric.Objects))
    private val first = joined(Metric.ObjectsFirst)(_.contests(Metric.ObjectsFirst))

    /** The accounts, pages, files or numbers of objects that are in the exact count of `metric` or
      * in the content, each once.
      */
    def members(metric: Metric): Set[ActivityCount.Found] = metric match
      case Metric.Participants           => (editors ++ nonEditors).toSet
      case Metric.Editors                => editors.toSet
      case Metric.NewEditors             => newEditors.toSet
      case Metric.ReturningEditors       => (editors -- newEditors).toSet
      case Metric.NonEditors             => nonEditors.toSet
      case Metric.PagesCreated(project)  => created.filter(_.project == project).toSet
      case Metric.PagesImproved(project) => improved.filter(_.project == project).toSet
      case Metric.Files                  => files.toSet
      case Metric.Objects                => objects.toSet
      case Metric.ObjectsFirst           => first.toSet
      case _                             => Set.empty

    /** What is typed of `metric`, beside its [[members]]. */
    def typedNumber(metric: Metric): Long =
      typedPeople.of(metric).orElse(typed(metric)).getOrElse(0L)

    /** What the activities looked for and did not find is 0. */
    val content: Map[Metric, Long] =
      val counted = created.toVector.map(page => Metric.PagesCreated(page.project)) ++
        improved.toVector.map(page => Metric.PagesImproved(page.project)) ++
        files.toVector.map(_ => Metric.Files)
      val ofContests = Vector(Metric.Objects -> objects, Metric.ObjectsFirst -> first)
        .collect { case (metric, of) if of.nonEmpty => metric -> ContestNumber.sum(of) }
      val numbers = counts.flatMap(_.lookedFor).map(_ -> 0L) ++ counted.map(_ -> 1L) ++
        ofContests ++ added.flatMap(_.typed)
      numbers
        .filter((metric, _) => isContent(metric))
        .groupMapReduce((metric, _) => metric)((_, n) => n)(_ + _)

    /** Of each metric of the content, whether anything counted is in its number, or typed: not what
      * a typed number of a whole holds, nor what is typed for a part.
      */
    val origins: Map[Metric, Set[Origin]] =
      content.map { (metric, _) =>
        val isCounted =
          counts.exists(count => count.counted(metric) && !held(count.activity.id)(metric))
        val isTyped = added.exists(_.typed.contains(metric))
        val of = Option.when(isCounted)(Origin.Counted) ++ Option.when(isTyped)(Origin.Typed)
        metric -> of.toSet
      }

    /** Each added activity with its parts, those that have any. */
    private def withParts: Vector[(ActivityCount, Vector[ActivityCount])] =
      added
        .map(whole =>
          whole -> counts.filter(part => wholes.of(part.activity.id).contains(whole.activity.id))
        )
        .filter((_, parts) => parts.nonEmpty)

    def partsNotAdded: Vector[PartNumber] =
      for
        (whole, parts) <- withParts
        part <- parts
        (metric, n) <- part.typed.toVector.sortBy((metric, _) => metric.id)
        if n > 0 && isAdded(metric) && lacks(whole, metric, n)
      yield PartNumber(part.activity, whole.activity, metric, n)

    def peopleNotAdded: Vector[PartPeople] =
      for
        (whole, parts) <- withParts
        metric <- Vector(Metric.Editors, Metric.NewEditors, Metric.NonEditors)
        if !whole.typed.contains(metric)
        own = metric match
          case Metric.NonEditors =>
            // Whoever edited in any activity of the group is no non-editor of the exact count.
            whole.found(metric) ++ counts.flatMap(_.found(Metric.Editors))
          case _ => whole.found(metric)
        lacking = parts
          .map(part => part.activity -> (part.found(metric) -- own))
          .filter((_, people) => people.nonEmpty)
        if lacking.nonEmpty
      yield
        val people = lacking.flatMap((_, people) => people).toSet
        PartPeople(whole.activity, lacking.map((part, _) => part), metric, people.size)

    def contestsNotAdded: Vector[PartContests] =
      for
        part <- counts
        metric <- OfContests
        whole <- withContests(part.activity.id, metric)
        n = ContestNumber.sum(
          part
            .contests(metric)
            .filterNot(own => whole.contests(metric).exists(_.contest == own.contest))
        )
        if n > 0
      yield PartContests(part.activity, whole.activity, metric, n)

    /** Only for a metric by which whoever or whatever counts in a part counts in the whole. */
    def typedTooLow: Vector[TypedNumber] =
      for
        (whole, parts) <- withParts
        (metric, n) <- whole.typed.toVector.sortBy((metric, _) => metric.id)
        own <- ownOf(whole, metric)
        ofParts = parts.filter(part => withContests(part.activity.id, metric).isEmpty)
        if ActivityCount.sizeOf(ofParts.flatMap(_.found(metric)).toSet -- own) > n
      yield TypedNumber(whole.activity, metric)

  /** Whether `n`, typed for a part, cannot be in what the whole has of `metric`. */
  private def lacks(whole: ActivityCount, metric: Metric, n: Long): Boolean =
    !whole.has(metric) || n > roomFor(whole, metric)

  /** The most that a part may have of `metric` by what the whole counted and typed: who only signed
    * up for the part may have edited in the whole, any of the whole's editors may be new where that
    * is not known, and a page improved in the part may be one created in the whole.
    */
  private def roomFor(whole: ActivityCount, metric: Metric): Long =
    def all(of: Metric): Long =
      ActivityCount.sizeOf(whole.found(of)) + whole.typed.getOrElse(of, 0L)
    metric match
      case Metric.NewEditors             => all(metric) + whole.newUnknown
      case Metric.NonEditors             => all(metric) + all(Metric.Editors)
      case Metric.PagesImproved(project) => all(metric) + all(Metric.PagesCreated(project))
      case _                             => all(metric)

  /** What the whole counted itself, which its typed number of `metric` need not hold; `None` for a
    * metric that a part may have more of: who only signed up for the part may have edited in the
    * whole, and a page improved in the part may be one created in the whole.
    */
  private def ownOf(whole: ActivityCount, metric: Metric): Option[Set[ActivityCount.Found]] =
    metric match
      case Metric.NewEditors => Some(whole.found(Metric.Editors))
      case Metric.Editors | Metric.Files | Metric.Objects | Metric.ObjectsFirst |
          Metric.PagesCreated(_) =>
        Some(whole.found(metric))
      case _ => None

  /** Whether a year adds the metric up. */
  private def isAdded(metric: Metric): Boolean = metric match
    case Metric.Other(_) | Metric.Edits | Metric.EditsWithSources | Metric.SourcesAdded |
        Metric.PagesValidated(_) =>
      false
    case _ => true

  private def isContent(metric: Metric): Boolean = metric match
    case Metric.PagesCreated(_) | Metric.PagesImproved(_) | Metric.Files | Metric.Objects |
        Metric.ObjectsFirst =>
      true
    case _ => false
