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

/** What an affiliate adds up over its activities. */
final case class Figures(people: People, organisers: Long, partnerships: Long):

  private[metrics] def +(other: Figures): Figures = Figures(
    people + other.people,
    organisers + other.organisers,
    partnerships + other.partnerships
  )

  /** The figure of a metric; `None` for one of the content. */
  def of(metric: Metric): Option[Long] = metric match
    case Metric.Organisers   => Some(organisers)
    case Metric.Partnerships => Some(partnerships)
    case _                   => people.of(metric)

object Figures:
  val Zero: Figures = Figures(People.Zero, 0, 0)

/** The distinct accounts, and beside them the people who were typed, whom nothing matches to an
  * account. Whoever is new in one activity is new, and whoever edited in one is an editor.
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
  * direction. `content` has a metric only when something of it was counted or typed. `newUnknown`
  * is as in [[YearCount]].
  */
final case class ProgrammeRow(
    programme: Programme,
    figures: Figures,
    content: Map[Metric, Long],
    newUnknown: Long
)

/** What was reached of a target, by its basis, and for a metric of people the exact count. */
final case class TargetRow(target: Target, reached: Long, exact: Option[Long])

/** A year: the activities' counts added (`sum`), added by the affiliate's `method`, and `exact`.
  *
  *   - `newUnknown` is how many of the editors were typed without how many of them are new. They
  *     are among the returning; it is a number of the sum, before any coefficient.
  *   - `partsAdded` are the activities within another that is not counted this year: the sums have
  *     them, since nothing else brings them in.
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
        times(figures.organisers, direction.organisers, RoundedTo),
        times(figures.partnerships, direction.partnerships, direction.partnershipsTo)
      )
    }
    rounded.foldLeft(Figures.Zero)(_ + _)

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
    val parts = partsOfCounted(activities, incomplete)
    val year = Group(counts, parts)
    val groups = affiliate.programmes.map(programme =>
      programme -> Group(counts.filter(_.activity.programme == programme.id), parts)
    )
    val rows = groups.map((programme, group) =>
      ProgrammeRow(
        programme,
        overlapped(group.sum, programme.overlap),
        group.content,
        group.newUnknown
      )
    )
    val subtotals = affiliate.directions.map(direction =>
      direction -> rows
        .filter(_.programme.direction == direction.id)
        .map(_.figures)
        .foldLeft(Figures.Zero)(_ + _)
    )
    val byMethod = method(subtotals)
    val exact = groups.map((programme, group) => programme.id -> group.exact).toMap
    val row = rows.map(row => row.programme.id -> row).toMap
    val targets = affiliate.targets.map(target =>
      target.programme match
        case Some(id) => reached(target, row(id).figures, exact(id), row(id).content)
        case None     => reached(target, byMethod, year.exact, year.content)
    )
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
      activities.filter(activity => activity.within.nonEmpty && !parts(activity.id)),
      activities.filterNot(activity => placed(activity.programme))
    )

  /** The ids of the activities within a counted one, directly or through others: their numbers are
    * in it already. The register lets no activity be within itself.
    */
  private def partsOfCounted(counted: Vector[Activity], incomplete: Incomplete): Set[String] =
    val ids = counted.map(_.id).toSet
    val within = (counted ++ incomplete.failed ++ incomplete.notBegun)
      .flatMap(activity => activity.within.map(activity.id -> _))
      .toMap
    def isPart(id: String): Boolean =
      within.get(id).exists(whole => ids(whole) || isPart(whole))
    ids.filter(isPart)

  private def overlapped(sum: Figures, overlap: BigDecimal): Figures =
    val people = sum.people
    sum.copy(people =
      People.of(times(people.editors, overlap, 1), people.newEditors, people.nonEditors)
    )

  private def reached(
      target: Target,
      figures: Figures,
      exact: Exact,
      content: Map[Metric, Long]
  ): TargetRow =
    val exactly = exact.withTyped.of(target.metric)
    val byMethod = figures.of(target.metric)
    val people = target.basis match
      case Basis.Method => byMethod
      case Basis.Exact  => exactly.orElse(byMethod)
    TargetRow(target, people.orElse(content.get(target.metric)).getOrElse(0L), exactly)

  /** `n` by a coefficient, rounded to a multiple of `to`, a half up. */
  private def times(n: Long, coefficient: BigDecimal, to: Int): Long =
    ((BigDecimal(n) * coefficient / to).setScale(0, RoundingMode.HALF_UP) * to).toLong

  /** Some activities joined. Of those whose ids are in `parts`, only the accounts, pages and files
    * are taken.
    */
  private final class Group(counts: Vector[ActivityCount], parts: Set[String]):

    private val added = counts.filterNot(count => parts(count.activity.id))

    private def typed(metric: Metric): Long = added.flatMap(_.typed.get(metric)).sum

    val newUnknown: Long = added.map(_.newUnknown).sum

    val sum: Figures = Figures(
      added.map(_.people).foldLeft(People.Zero)(_ + _),
      typed(Metric.Organisers),
      typed(Metric.Partnerships)
    )

    val exact: Exact =
      val editors = counts.flatMap(_.editors).toSet
      Exact(
        editors.size,
        counts.flatMap(_.newEditors).toSet.size,
        (counts.flatMap(_.signedUp).toSet -- editors).size,
        added.map(_.typedPeople).foldLeft(People.Zero)(_ + _)
      )

    /** A page created in one activity and improved in another is created. */
    val content: Map[Metric, Long] =
      val created = counts.flatMap(_.created).toSet
      val improved = counts.flatMap(_.improved).toSet -- created
      val files = counts.flatMap(_.files).toSet
      val counted = created.toVector.map(page => Metric.PagesCreated(page.project)) ++
        improved.toVector.map(page => Metric.PagesImproved(page.project)) ++
        files.toVector.map(_ => Metric.Files)
      val byHand = added.flatMap(_.typed).filter((metric, _) => isContent(metric))
      (counted.map(_ -> 1L) ++ byHand).groupMapReduce((metric, _) => metric)((_, n) => n)(_ + _)

  private def isContent(metric: Metric): Boolean = metric match
    case Metric.PagesCreated(_) | Metric.PagesImproved(_) | Metric.Files | Metric.Objects |
        Metric.ObjectsFirst =>
      true
    case _ => false
