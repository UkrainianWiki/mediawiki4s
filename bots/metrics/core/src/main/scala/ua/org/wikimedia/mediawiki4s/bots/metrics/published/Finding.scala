package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.Mark

/** What was found; `id` is its name in the data. */
enum FindingKind(val id: String):

  /** A total whose rows make more, as it lacks those of the `names`. */
  case RowsLeftOut extends FindingKind("rows-left-out")

  /** A total whose formula takes the `names` away. */
  case RowsTakenAway extends FindingKind("rows-taken-away")

  /** A total that is not what its rows make, and no row can be named for it. */
  case SumDiffers extends FindingKind("sum-differs")

  /** A direction's total by another coefficient or rounding than the affiliate's. */
  case Coefficient extends FindingKind("coefficient")

  /** The page, `published`, and the sheet, `other`, have two figures of one metric. */
  case PageAndSheet extends FindingKind("page-and-sheet")

  /** People whose parts, the `names` by their metrics, do not make the whole, or one part is larger
    * than it.
    */
  case PeopleParts extends FindingKind("people-parts")

  /** The published figure is not the one counted. Without figures it tells of those that were not
    * compared.
    */
  case Counted extends FindingKind("counted")

  /** A figure, or without a metric a programme, that the count has nothing of. */
  case OnlyPublished extends FindingKind("only-published")

  /** The same of what the count has and the report has not. */
  case OnlyCounted extends FindingKind("only-counted")

  /** A published target is another than that of the targets' file, or not there at all. */
  case TargetDiffers extends FindingKind("target-differs")

  /** A total of targets that is not what its rows make. */
  case TargetSum extends FindingKind("target-sum")

/** What is to be said of a finding beside its figures. */
enum Remark:

  /** More than one row, or pair of rows, would explain the difference, so none is named. */
  case Several

  /** Of the names those that the formula takes away; the others it leaves out. */
  case TakesAway(names: Vector[String])

  /** The totals of these metrics on the same line do take the rows. */
  case TakenFor(metrics: Vector[String])

  /** By the count, what is taken away counts under no other programme. */
  case NowhereElse

  case Coefficients(published: BigDecimal, ours: BigDecimal)
  case Rounding(published: Int, ours: Int)

  /** The published figure is of all that the programme has, and so many count under others. */
  case UnderOthers(n: Long, programmes: Vector[String])

  /** So much of the difference is there because the year has a page once, and the programmes of the
    * `names` have it each.
    */
  case OnceInYear(n: Long)

  /** The counted figure is only a bound, [[Mark.AtLeast]] or [[Mark.AtMost]]. */
  case Bounded(mark: Mark)

  /** So many published figures have a counted one that is not complete yet. */
  case NotCompared(figures: Int)

/** Something in a published report that a person should look at. `name` is that of the programme or
  * direction, as published where it is there, and `direction` the published one that a programme
  * stands in; `other` is what `published` is compared with. The `names` explain the finding, each
  * with its figure, and `comments` are those of the cells involved.
  */
final case class Finding(
    kind: FindingKind,
    part: Part,
    level: Level,
    name: Option[String],
    direction: Option[String],
    metric: Option[String],
    published: Option[Long],
    other: Option[Long],
    names: Vector[(String, Long)],
    place: Option[String],
    comments: Vector[String],
    isSmall: Boolean,
    remarks: Vector[Remark]
):

  /** The finding without its figures, by which an explained one is known again. */
  def key: String =
    val within = direction.filter(_ => level == Level.Programme)
    (Vector(kind.id, PublishedTable.word(part), PublishedTable.word(level)) ++
      Vector(name, within).map(_.fold("")(KeptCell.key)) :+ metric.getOrElse("")).mkString("|")

  def difference: Long = (published, other) match
    case (Some(one), Some(two)) => (one - two).abs
    case _                      => published.orElse(other).getOrElse(0L)

  /** The difference as a part of the larger figure. */
  private[published] def share: BigDecimal =
    val largest = Vector(published, other).flatten.map(_.abs).maxOption.filter(_ > 0)
    largest.fold(BigDecimal(0))(BigDecimal(difference) / _)

private[published] object Finding:

  private val SmallNumber = 10
  private val Percents = 100

  /** Less than 10, or less than 1 % of the figure `of`. */
  def isSmall(difference: Long, of: Long): Boolean =
    difference.abs < SmallNumber || BigDecimal(difference.abs) * Percents < BigDecimal(of.abs)

  /** A finding on a published figure, which is compared with `other`. */
  def of(
      kind: FindingKind,
      figure: PublishedFigure,
      other: Option[Long],
      names: Vector[(String, Long)],
      remarks: Vector[Remark]
  ): Finding = Finding(
    kind,
    figure.part,
    figure.level,
    Some(figure.name).filter(_.nonEmpty),
    figure.direction,
    Some(figure.metric),
    Some(figure.figure),
    other,
    names,
    Some(figure.place).filter(_.nonEmpty),
    figure.comment.toVector,
    isSmall(other.fold(figure.figure)(figure.figure - _), other.getOrElse(figure.figure)),
    remarks
  )
