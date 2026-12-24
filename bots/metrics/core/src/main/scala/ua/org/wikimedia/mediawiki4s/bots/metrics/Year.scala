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

  /** The people of so many editors, of whom so many are new, and so many others. */
  private[metrics] def of(editors: Long, newEditors: Long, nonEditors: Long): People =
    People(editors - newEditors, newEditors, nonEditors)

/** What an affiliate adds up over its activities. The organisers and the partnerships are only ever
  * typed: `None` where no activity types them.
  */
final case class Figures(people: People, organisers: Option[Long], partnerships: Option[Long]):

  private[metrics] def +(other: Figures): Figures = Figures(
    people + other.people,
    Figures.added(organisers, other.organisers),
    Figures.added(partnerships, other.partnerships)
  )

  /** The figure of a metric; `None` for one of the content, and for one that is not known. */
  def of(metric: Metric): Option[Long] = metric match
    case Metric.Organisers   => organisers
    case Metric.Partnerships => partnerships
    case _                   => people.of(metric)

object Figures:
  val Nothing: Figures = Figures(People.Zero, None, None)

  private def added(one: Option[Long], other: Option[Long]): Option[Long] =
    (one ++ other).reduceOption(_ + _)

/** The distinct accounts, and beside them the people who were typed, whom nothing matches to an
  * account. Whoever is new in one activity is new, and whoever edited in one is an editor. The
  * accounts of a part are left out of each of the numbers that the whole types, which holds them:
  * so where the editors are typed without the new, there may be new accounts and no editors.
  */
final case class Exact(editors: Int, newEditors: Int, nonEditors: Int, typed: People):

  /** The accounts and the typed people together: what a target is compared with. */
  def withTyped: People =
    People.of(editors.toLong, newEditors.toLong, nonEditors.toLong) + typed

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

/** What was reached of a target, by its basis, `None` where nothing was counted or typed for it;
  * and for a metric of people the exact count.
  */
final case class TargetRow(target: Target, reached: Option[Long], exact: Option[Long])

/** A year: the activities' counts added (`sum`), added by the affiliate's `method`, and `exact`.
  *
  *   - `content` has a metric when an activity counted or typed it, a 0 too: one it lacks is not
  *     known.
  *   - `newUnknown` is how many of the editors were typed without how many of them are new. They
  *     are among the returning; it is a number of the sum, before any coefficient.
  *   - `partsAdded` are the activities within another that is not counted this year: the sums have
  *     them, since nothing else brings them in.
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
    overlapTooLow: Vector[Programme],
    unplaced: Vector[Activity]
)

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
        figures.partnerships.map(times(_, direction.partnerships, direction.partnershipsTo))
      )
    }
    rounded.foldLeft(Figures.Nothing)(_ + _)

  /** The year of `counts`, for an affiliate whose targets name programmes of its own, as
    * [[Affiliate.read]] gives it. `incomplete` has the activities that `counts` lacks or that were
    * not over.
    */
  def count(
      counts: Vector[ActivityCount],
      affiliate: Affiliate,
      incomplete: Incomplete
  ): YearCount =
    val activities = counts.map(_.activity)
    val wholes = Wholes(activities, incomplete)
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
    val exactly = group.exact.withTyped.of(metric).filter(_ != 0 || group.isKnownExactly(metric))
    val byMethod = figures.of(metric).filter(_ != 0 || group.isKnown(metric))
    val of = target.basis match
      case Basis.Method => byMethod
      case Basis.Exact  => exactly.orElse(byMethod)
    TargetRow(target, of.orElse(group.content.get(metric)), exactly)

  /** `n` by a coefficient, rounded to a multiple of `to`, a half up. */
  private def times(n: Long, coefficient: BigDecimal, to: Int): Long =
    ((BigDecimal(n) * coefficient / to).setScale(0, RoundingMode.HALF_UP) * to).toLong

  /** What each activity of the year is within, followed through those that were not counted. */
  private final class Wholes(counted: Vector[Activity], incomplete: Incomplete):

    private val ids = counted.map(_.id).toSet
    private val within = (counted ++ incomplete.failed ++ incomplete.notBegun)
      .flatMap(activity => activity.within.map(activity.id -> _))
      .toMap

    /** The one an activity is within, the one that is within, and so on. The register lets no
      * activity be within itself.
      */
    def of(id: String): Vector[String] =
      within.get(id).fold(Vector.empty)(whole => whole +: of(whole))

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
      typed(Metric.Partnerships)
    )

    /** Whoever edited in any activity is no non-editor, also where the editors are held. */
    val exact: Exact = Exact(
      joined(Metric.Editors)(_.editors).size,
      joined(Metric.NewEditors)(_.newEditors).size,
      (joined(Metric.NonEditors)(_.signedUp) -- counts.flatMap(_.editors)).size,
      added.map(_.typedPeople).foldLeft(People.Zero)(_ + _)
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

    /** Whether the sum's figure of people is known, so that its 0 is one. */
    def isKnown(metric: Metric): Boolean = isKnown(metric, added)

    /** The same of the exact count. */
    def isKnownExactly(metric: Metric): Boolean = isKnown(metric, counts)

    private def isKnown(metric: Metric, among: Vector[ActivityCount]): Boolean =
      def counted(of: Metric) = among.exists(_.lookedFor(of))
      metric match
        case Metric.Participants =>
          isKnown(Metric.Editors, among) || isKnown(Metric.NonEditors, among)
        case Metric.ReturningEditors => isKnown(Metric.Editors, among)
        case Metric.NewEditors       => counted(Metric.Editors) || typed(metric).nonEmpty
        case _                       => counted(metric) || typed(metric).nonEmpty

  private def isContent(metric: Metric): Boolean = metric match
    case Metric.PagesCreated(_) | Metric.PagesImproved(_) | Metric.Files | Metric.Objects |
        Metric.ObjectsFirst =>
      true
    case _ => false
