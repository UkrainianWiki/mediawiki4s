package ua.org.wikimedia.mediawiki4s.bots.metrics

import scala.math.BigDecimal.RoundingMode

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
  * had not begun, and those counted before they were over.
  */
final case class Incomplete(
    failed: Vector[Activity],
    notBegun: Vector[Activity],
    notFinal: Vector[Activity]
):

  /** Those of one programme. */
  def of(programme: String): Incomplete =
    def own(activities: Vector[Activity]) = activities.filter(_.programme == programme)
    Incomplete(own(failed), own(notBegun), own(notFinal))

object Incomplete:
  val Nothing: Incomplete = Incomplete(Vector.empty, Vector.empty, Vector.empty)

/** A programme's figures, its editors multiplied by its `overlap`, before the coefficients of its
  * direction. `content` and `newUnknown` are as in [[YearCount]].
  */
final case class ProgrammeRow(
    programme: Programme,
    figures: Figures,
    content: Map[Metric, Long],
    newUnknown: Long
)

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

/** What was reached of a target, by its basis, `None` where nothing was counted or typed for it;
  * and for a metric of people the exact count. With a `bound` the report has to say that both are
  * at least, or at most, so many.
  */
final case class TargetRow(
    target: Target,
    reached: Option[Long],
    exact: Option[Long],
    bound: Option[Bound]
)

/** A number that the register types for an activity. */
final case class TypedNumber(activity: Activity, metric: Metric)

/** An activity that is a part of one in another programme, which has its people and its typed
  * numbers in its figures: `whole` is the outermost that was counted.
  */
final case class PartElsewhere(part: Activity, whole: Activity)

/** A year: the activities' counts added (`sum`), added by the affiliate's `method`, and `exact`.
  *
  *   - `content` has a metric when an activity counted or typed it, a 0 too: one it lacks is not
  *     known.
  *   - `newUnknown` is how many of the editors were typed without how many of them are new. They
  *     are among the returning; it is a number of the sum, before any coefficient. Where it is over
  *     0, the report has to say beside every figure of the new editors that they are at least so
  *     many, and beside every one of the returning that they are at most so many.
  *   - `partsAdded` are the activities within another that is not counted this year: the sums have
  *     them, since nothing else brings them in.
  *   - `partsElsewhere` are the parts whose people are not in the row of their own programme.
  *   - `partsNotAdded` are the numbers typed for a part that the whole neither types nor counts:
  *     they are in no total, and the report has to say so.
  *   - `typedTooLow` are the typed numbers of a whole that cannot hold what was counted for its
  *     parts: one of the two is wrong, and so may be the totals with it.
  *   - `overlapTooLow` are the programmes whose `overlap` leaves fewer editors than the new ones
  *     alone are: they have no returning editors, and as many editors as new ones.
  *   - `unplaced` are the activities whose programme, or its direction, the affiliate does not
  *     have: every figure has them but the method, which has no coefficients for them.
  */
final case class YearCount(
    programmes: Vector[ProgrammeRow],
    sum: Figures,
    method: Figures,
    exact: Exact,
    content: Map[Metric, Long],
    targets: Vector[TargetRow],
    incomplete: Incomplete,
    newUnknown: Long,
    partsAdded: Vector[Activity],
    partsElsewhere: Vector[PartElsewhere],
    partsNotAdded: Vector[TypedNumber],
    typedTooLow: Vector[TypedNumber],
    overlapTooLow: Vector[Programme],
    unplaced: Vector[Activity]
):

  /** Whether a figure of the programme, or of the whole year without one, lacks an activity. */
  private[metrics] def isIncomplete(programme: Option[String]): Boolean =
    lacking(programme).failed.nonEmpty || (programme.isEmpty && unplaced.nonEmpty)

  /** Whether such a figure may still change, as an activity has not begun or was not over. */
  private[metrics] def isOpen(programme: Option[String]): Boolean =
    val of = lacking(programme)
    of.notBegun.nonEmpty || of.notFinal.nonEmpty

  private def lacking(programme: Option[String]): Incomplete =
    programme.fold(incomplete)(incomplete.of)

  /** The metrics whose figure, of the programme or of the whole year without one, is not to be read
    * without what the report tells of it: that a typed number contradicts it or is not in it, that
    * the coefficient is too low, or that the figures of another programme have a part's people.
    */
  private[metrics] def doubtful(programme: Option[String]): Set[Metric] =
    val typed = (partsNotAdded ++ typedTooLow)
      .filter(number => programme.forall(_ == number.activity.programme))
      .flatMap(number => YearCount.madeOf(number.metric))
    val low = overlapTooLow
      .filter(of => programme.forall(_ == of.id))
      .flatMap(_ => YearCount.madeOf(Metric.Editors))
    val elsewhere = partsElsewhere
      .filter(of => programme.contains(of.part.programme))
      .flatMap(_ => People.Metrics + Metric.Organisers + Metric.Partnerships)
    (typed ++ low ++ elsewhere).toSet

private object YearCount:

  /** The metrics whose figure is made of `metric`, itself among them. */
  private def madeOf(metric: Metric): Set[Metric] = metric match
    case Metric.Editors    => Set(metric, Metric.Participants, Metric.ReturningEditors)
    case Metric.NewEditors => Set(metric, Metric.ReturningEditors)
    case Metric.NonEditors => Set(metric, Metric.Participants)
    case _                 => Set(metric)

/** Joins the activities' counts into a year; it reads nothing. */
object Year:

  /** What people and organisers are rounded to, once a direction's coefficients are applied. */
  private val RoundedTo = 10

  /** The affiliate's own method: the figures of each direction multiplied by its coefficients and
    * rounded, then added.
    */
  def method(subtotals: Vector[(Direction, Figures)]): Figures =
    val rounded = subtotals.map { (direction, figures) =>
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
    }
    rounded.foldLeft(Figures.Nothing)(_ + _)

  /** The year of `counts`, for an affiliate whose targets name programmes of its own, as
    * [[Affiliate.read]] gives it. `incomplete` has the activities that `counts` lacks or that were
    * not over. `register` is the whole register, other years too, as what an activity is within may
    * be of another year.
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
        group.newUnknown
      )
    )
    val subtotals = affiliate.directions.map(direction =>
      direction -> rows
        .filter(_.programme.direction == direction.id)
        .map(_.figures)
        .foldLeft(Figures.Nothing)(_ + _)
    )
    val byMethod = method(subtotals)
    val ofProgramme = groups
      .zip(rows)
      .map { case ((programme, group), row) => programme.id -> (group, row.figures) }
      .toMap
    val targets = affiliate.targets.map { target =>
      val (group, figures) = target.programme.fold((year, byMethod))(ofProgramme)
      reached(target, group, figures)
    }
    val directions = affiliate.directions.map(_.id).toSet
    val placed =
      affiliate.programmes.filter(programme => directions(programme.direction)).map(_.id).toSet
    YearCount(
      rows,
      year.sum,
      byMethod,
      year.exact,
      year.content,
      targets,
      incomplete,
      year.newUnknown,
      activities.filter(activity => activity.within.nonEmpty && !wholes.isPart(activity.id)),
      for
        part <- activities
        whole <- wholes.countedOf(part)
        if whole.programme != part.programme
      yield PartElsewhere(part, whole),
      year.partsNotAdded,
      year.typedTooLow,
      groups.collect { case (programme, group) if isTooLow(programme, group.sum) => programme },
      activities.filterNot(activity => placed(activity.programme))
    )

  /** The editors that the programme's coefficient leaves of the sum. */
  private def left(programme: Programme, sum: Figures): Long =
    times(sum.people.editors, programme.overlap, 1)

  private def isTooLow(programme: Programme, sum: Figures): Boolean =
    left(programme, sum) < sum.people.newEditors

  private def overlapped(sum: Figures, programme: Programme): Figures =
    val returning = (left(programme, sum) - sum.people.newEditors).max(0)
    sum.copy(people = sum.people.copy(returning = returning))

  private def reached(target: Target, group: Group, figures: Figures): TargetRow =
    val metric = target.metric
    val exactly = group.exact.of(metric)
    val people = target.basis match
      case Basis.Exact if People.Metrics(metric) => exactly
      case _                                     => figures.of(metric)
    val bound = Bound.of(metric, group.newUnknown)
    TargetRow(target, people.orElse(group.content.get(metric)), exactly, bound)

  /** `n` by a coefficient, rounded to a multiple of `to`, a half up. */
  private def times(n: Long, coefficient: BigDecimal, to: Int): Long =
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

  /** Some activities joined. Of the parts of a counted one only the accounts, pages and files are
    * taken, and of these none for a metric that a whole of theirs among `counts` types: the typed
    * number has them.
    */
  private final class Group(counts: Vector[ActivityCount], wholes: Wholes):

    private val added = counts.filterNot(count => wholes.isPart(count.activity.id))

    /** The metrics of each activity that a typed number of this group has already. */
    private val held: Map[String, Set[Metric]] =
      val typed = added.map(count => count.activity.id -> count.typed.keySet).toMap
      counts
        .map(_.activity.id)
        .map(id => id -> wholes.of(id).flatMap(typed.get).flatten.toSet)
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

    /** Whoever edited in any activity is no non-editor, and an editor who is new in any is new,
      * also where the accounts of that one are held.
      */
    val exact: Exact =
      val editors = joined(Metric.Editors)(_.editors)
      val newAnywhere = counts.flatMap(_.newEditors).toSet
      Exact(
        editors.size,
        (joined(Metric.NewEditors)(_.newEditors) ++ editors.intersect(newAnywhere)).size,
        (joined(Metric.NonEditors)(_.signedUp) -- counts.flatMap(_.editors)).size,
        added.map(_.typedPeople).foldLeft(People.Zero)(_ + _),
        People.Metrics.filter(metric =>
          added.exists(_.has(metric)) || counts.exists(_.counted(metric))
        ),
        People.Metrics.filter(metric =>
          counts.exists(count => count.counted(metric) && !held(count.activity.id)(metric))
        )
      )

    /** A page created in one activity and improved in another is created, also where the created
      * are held. What the activities looked for and did not find is 0.
      */
    val content: Map[Metric, Long] =
      val created = joinedPages(Metric.PagesCreated(_))(_.created)
      val improved =
        joinedPages(Metric.PagesImproved(_))(_.improved) -- counts.flatMap(_.created)
      val files = joined(Metric.Files)(_.files)
      val counted = created.toVector.map(page => Metric.PagesCreated(page.project)) ++
        improved.toVector.map(page => Metric.PagesImproved(page.project)) ++
        files.toVector.map(_ => Metric.Files)
      val numbers = counts.flatMap(_.lookedFor).map(_ -> 0L) ++ counted.map(_ -> 1L) ++
        added.flatMap(_.typed)
      numbers
        .filter((metric, _) => isContent(metric))
        .groupMapReduce((metric, _) => metric)((_, n) => n)(_ + _)

    /** Each added activity with its parts, those that have any. */
    private def withParts: Vector[(ActivityCount, Vector[ActivityCount])] =
      added
        .map(whole =>
          whole -> counts.filter(part => wholes.of(part.activity.id).contains(whole.activity.id))
        )
        .filter((_, parts) => parts.nonEmpty)

    def partsNotAdded: Vector[TypedNumber] =
      for
        (whole, parts) <- withParts
        part <- parts
        (metric, n) <- part.typed.toVector.sortBy((metric, _) => metric.id)
        if n > 0 && isAdded(metric) && !whole.has(metric)
      yield TypedNumber(part.activity, metric)

    /** Only for a metric by which whoever or whatever counts in a part counts in the whole. */
    def typedTooLow: Vector[TypedNumber] =
      for
        (whole, parts) <- withParts
        (metric, n) <- whole.typed.toVector.sortBy((metric, _) => metric.id)
        own <- ownOf(whole, metric)
        if (parts.flatMap(_.found(metric)).toSet -- own).size > n
      yield TypedNumber(whole.activity, metric)

  /** What the whole counted itself, which its typed number of `metric` need not hold; `None` for a
    * metric that a part may have more of: who only signed up for the part may have edited in the
    * whole, and a page improved in the part may be one created in the whole.
    */
  private def ownOf(whole: ActivityCount, metric: Metric): Option[Set[ActivityCount.Found]] =
    metric match
      case Metric.NewEditors => Some(whole.found(Metric.Editors))
      case Metric.Editors | Metric.Files | Metric.PagesCreated(_) => Some(whole.found(metric))
      case _                                                      => None

  /** Whether a year adds the metric up. */
  private def isAdded(metric: Metric): Boolean = metric match
    case Metric.Other(_) => false
    case _               => true

  private def isContent(metric: Metric): Boolean = metric match
    case Metric.PagesCreated(_) | Metric.PagesImproved(_) | Metric.Files | Metric.Objects |
        Metric.ObjectsFirst =>
      true
    case _ => false
