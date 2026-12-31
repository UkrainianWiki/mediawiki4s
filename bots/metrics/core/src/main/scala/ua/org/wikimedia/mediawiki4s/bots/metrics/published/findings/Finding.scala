package ua.org.wikimedia.mediawiki4s.bots.metrics.published.findings

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Mark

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

  /** What the names of such a finding are. */
  def namesAre: NamesAre = this match
    case PeopleParts | OnlyPublished | OnlyCounted => NamesAre.Metrics
    case Counted                                   => NamesAre.Ours
    case _                                         => NamesAre.Published

/** What the names that explain a finding are; `id` is its name in the data. */
enum NamesAre(val id: String):

  /** Those of rows or directions, as published. */
  case Published extends NamesAre("published")

  /** The ids of metrics. */
  case Metrics extends NamesAre("metrics")

  /** Those of the project's programmes. */
  case Ours extends NamesAre("ours")

/** What findings are about, in the order in which they are told: the report itself, the count, the
  * targets of the project's file, and those that the file lacks.
  */
private[published] enum FindingGroup:
  case Report, Count, Targets, NoTarget

/** What is to be said of a finding beside its figures. */
enum Remark:

  /** More than one row, or pair of rows, would explain the difference, so none is named. */
  case Several

  /** Of the names those that the formula takes away; the others it leaves out. */
  case TakesAway(names: Vector[String])

  /** The totals of these metrics on the same line do take the rows. */
  case TakenFor(metrics: Vector[String])

  /** By the count, none of what is taken away counts under another programme. */
  case NowhereElse

  case Coefficients(published: BigDecimal, ours: BigDecimal)
  case Rounding(published: Int, ours: Int)

  /** One of the two figures is of all that the programme has, of which so many count under others.
    */
  case UnderOthers(n: Long, programmes: Vector[String])

  /** So much of the difference is there because the year has a page once, and the programmes of the
    * `names` have it each.
    */
  case OnceInYear(n: Long)

  /** The counted figure is only a bound, [[Mark.AtLeast]] or [[Mark.AtMost]]. */
  case Bounded(mark: Mark)

  /** One of the notes of the count changes how its figure is to be read. */
  case SeeNotes

  /** These activities have days in the year and count whole in another, so that it may be theirs.
    */
  case InOtherYears(activities: Vector[String])

  /** The targets' file has none of pages created and improved together, only this one of the two.
    */
  case TargetAlone(metric: String, target: Long)

  /** So many published figures have a counted one that is not complete yet. */
  case NotCompared(figures: Int)

/** Something in a published report that a person should look at. `name` is that of the programme or
  * direction, as published where it is there, and `direction` the published one that a programme
  * stands in; `other` is what `published` is compared with. The `names` explain the finding, each
  * with its figure, and `comments` are those of the cells involved. `figures` are the published
  * ones that it is of, all of them where several were added up, and none for one of what only the
  * count has.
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
    remarks: Vector[Remark],
    figures: Vector[PublishedFigure]
):

  /** The finding without its figures, by which an explained one is known again. It has the tab too,
    * since the page and a sheet may both have it; and of a programme in no known direction the
    * cell, since one name may stand in two. Two programmes may differ by quotation marks alone.
    */
  lazy val key: String =
    val isProgramme = level == Level.Programme
    val within = direction.filter(_ => isProgramme)
    val cell = place.filter(_ => isProgramme && direction.isEmpty)
    val source = cell.orElse(place.flatMap(PublishedTable.cellAt).map(_.tab))
    val called = name.map(if isProgramme then PublishedText.name else KeptCell.key)
    val parts = Vector(kind.id, PublishedTable.word(part), PublishedTable.word(level)) ++
      Vector(called, within.map(KeptCell.key), metric, source).map(_.getOrElse(""))
    Finding.key(parts)

  def difference: Long = (published, other) match
    case (Some(one), Some(two)) => (one - two).abs
    case _                      => published.orElse(other).getOrElse(0L)

  private[published] def group: FindingGroup = kind match
    case FindingKind.Counted | FindingKind.OnlyPublished | FindingKind.OnlyCounted =>
      FindingGroup.Count
    case FindingKind.TargetDiffers if other.isEmpty => FindingGroup.NoTarget
    case FindingKind.TargetDiffers                  => FindingGroup.Targets
    case _                                          => FindingGroup.Report

  /** Whether the difference is too small a part of the larger figure to be shown among the others.
    * What only one side has is never small, unless it is 0, and neither is a finding without
    * figures.
    */
  def isSmall: Boolean =
    val limit = group match
      case FindingGroup.Report => Finding.SmallInReport
      case FindingGroup.Count | FindingGroup.Targets | FindingGroup.NoTarget => Finding.SmallBeside
    published.orElse(other).isDefined && share < limit

  /** The difference as a part of the larger figure. */
  private[published] def share: BigDecimal =
    val largest = Vector(published, other).flatten.map(_.abs).maxOption.filter(_ > 0)
    largest.fold(BigDecimal(0))(BigDecimal(difference) / _)

private[metrics] object Finding:

  private val Separator = "|"
  private val Escape = "\\"

  /** The key that these parts make. */
  def key(parts: Vector[String]): String = parts.map(escaped).mkString(Separator)

  /** A part of a key, so that no `|` of a name is taken for the end of one. */
  private def escaped(part: String): String =
    part.replace(Escape, Escape + Escape).replace(Separator, Escape + Separator)

  /** Below this share a published figure is close to the counted one, or a target to the file's.
    * The page names both limits (`smallBelow` of `findingCards.ts`).
    */
  private val SmallBeside = BigDecimal("0.1")

  /** The same of figures of the report itself, which ought to fit each other exactly. */
  private val SmallInReport = BigDecimal("0.01")

  /** A finding on a published figure, which is compared with `other`. Where `figure` is made of
    * several, the caller gives the finding those.
    */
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
    remarks,
    Vector(figure)
  )
