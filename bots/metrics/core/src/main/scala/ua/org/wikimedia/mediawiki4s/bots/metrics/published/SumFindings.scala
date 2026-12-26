package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import ua.org.wikimedia.mediawiki4s.bots.metrics.Year

/** A total of a published part against its rows. Nothing is found where a row or the column was not
  * read whole. `counted` tells what the count knows of a row that a total takes away.
  */
private[published] final class SumFindings(
    of: PublishedPart,
    counted: PublishedFigure => Option[Remark]
):
  import PublishedPart.key

  def all: Vector[Finding] = of.directions.flatMap(inDirection) ++ ofYear

  /** The rows that a total should have: `parts` those with a figure of its metric, `known` the
    * names of all, and `line` the totals of the other metrics beside it.
    */
  private final case class Made(
      parts: Vector[PublishedFigure],
      known: Set[String],
      line: Vector[PublishedFigure]
  ):
    val whole: Long = parts.map(_.figure).sum

  private def inDirection(direction: String): Vector[Finding] =
    val sums = of.ofDirection(Level.Rows, direction)
    val own = sums.flatMap(found(_, direction, sums))
    val totals = of.ofDirection(Level.Direction, direction)
    val lost = own.filter(_.names.nonEmpty).map(one => one.metric -> one.names).toSet
    val further = totals
      .filterNot(total => of.isUnsure(direction, total.metric))
      .flatMap { total =>
        SumFindings.preliminary(total) match
          case Some(sum) => sums.find(_.metric == total.metric).flatMap(scaled(total, sum, _))
          case None      => found(total, direction, totals)
      }
    own ++ further.filterNot(one => lost(one.metric -> one.names))

  private def found(
      total: PublishedFigure,
      direction: String,
      line: Vector[PublishedFigure]
  ): Vector[Finding] =
    val rows = of.rowsOf(direction)
    val made =
      Made(rows.filter(_.metric == total.metric), rows.map(row => key(row.name)).toSet, line)
    if of.isUnsure(direction, total.metric) || isInherited(total, line, direction) then Vector.empty
    else check(total, made)

  /** The total of a direction that its formula makes of the sum of the rows. */
  private def scaled(
      total: PublishedFigure,
      sum: PublishedSum,
      rows: PublishedFigure
  ): Option[Finding] =
    Option.unless(SumFindings.isMade(total, sum, rows.figure))(
      Finding.of(
        kind(FindingKind.SumDiffers),
        total,
        Some(SumFindings.scaled(sum, rows.figure)),
        Vector.empty,
        Vector.empty
      )
    )

  private def ofYear: Vector[Finding] =
    val totals = of.directions.flatMap(of.ofDirection(Level.Direction, _))
    of.ofYear.flatMap { year =>
      val made = Made(
        totals.filter(_.metric == year.metric),
        totals.map(total => key(total.name)).toSet,
        of.ofYear
      )
      if of.isUnsure(year.metric) || lacksTotal(year.metric) then Vector.empty
      else check(year, made)
    }

  /** Whether a direction with something of the metric has no total of it. */
  private def lacksTotal(metric: String): Boolean = of.directions.exists(direction =>
    val below = of.rowsOf(direction) ++ of.ofDirection(Level.Rows, direction)
    below.exists(_.metric == metric) &&
    !of.ofDirection(Level.Direction, direction).exists(_.metric == metric)
  )

  private def check(total: PublishedFigure, made: Made): Vector[Finding] =
    if made.parts.isEmpty then Vector.empty
    else
      total.sum match
        case Some(sum) if isKnown(total, sum, made)                  => byFormula(total, sum, made)
        case _ if total.level == Level.Direction                     => Vector.empty
        case None                                                    => byDifference(total, made)
        case Some(sum) if SumFindings.isMade(total, sum, made.whole) => Vector.empty
        case Some(sum)                                               =>
          Vector(differs(total, SumFindings.scaled(sum, made.whole), Vector.empty))

  /** Whether it is known what the formula takes. A name that no figure has is of a row with none,
    * when the total is what the others make.
    */
  private def isKnown(total: PublishedFigure, sum: PublishedSum, made: Made): Boolean =
    SumFindings.takesOnly(sum, made.known) ||
      SumFindings.isMade(total, sum, SumFindings.taken(sum, made.parts))

  private def byFormula(total: PublishedFigure, sum: PublishedSum, made: Made): Vector[Finding] =
    val other = SumFindings.scaled(sum, made.whole)
    val filled = made.parts.filter(_.figure != 0)
    def isIn(names: Vector[String])(part: PublishedFigure) = names.exists(key(_) == key(part.name))
    val taken = filled.filter(isIn(sum.without))
    val left = filled.filterNot(isIn(sum.rows ++ sum.without))
    if SumFindings.isMade(total, sum, made.whole) then Vector.empty
    else if !SumFindings.isMade(
        total,
        sum,
        SumFindings.taken(sum, made.parts)
      ) || (left ++ taken).isEmpty
    then Vector(differs(total, other, Vector.empty))
    else named(total, other, left, taken, made.line)

  /** Of a total whose formula is not known only the one row, or pair of rows, that makes the very
    * difference is named.
    */
  private def byDifference(total: PublishedFigure, made: Made): Vector[Finding] =
    val lacking = made.whole - total.figure
    val filled = made.parts.filter(_.figure != 0)
    val single = filled.filter(_.figure == lacking).map(Vector(_))
    val pairs = for
      (first, at) <- filled.zipWithIndex
      second <- filled.drop(at + 1)
      if first.figure + second.figure == lacking
    yield Vector(first, second)
    single ++ pairs match
      case _ if lacking == 0 => Vector.empty
      case Vector(left)      => named(total, made.whole, left, Vector.empty, made.line)
      case Vector()          => Vector(differs(total, made.whole, Vector.empty))
      case _                 => Vector(differs(total, made.whole, Vector(Remark.Several)))

  private def differs(total: PublishedFigure, other: Long, remarks: Vector[Remark]): Finding =
    Finding.of(kind(FindingKind.SumDiffers), total, Some(other), Vector.empty, remarks)

  private def kind(ofResults: FindingKind): FindingKind = of.part match
    case Part.Result => ofResults
    case Part.Target => FindingKind.TargetSum

  /** A finding for the rows left out and one for those taken away; one of targets for both. */
  private def named(
      total: PublishedFigure,
      other: Long,
      left: Vector[PublishedFigure],
      taken: Vector[PublishedFigure],
      line: Vector[PublishedFigure]
  ): Vector[Finding] =
    def finding(kind: FindingKind, rows: Vector[PublishedFigure], remarks: Vector[Remark]) =
      Option.when(rows.nonEmpty) {
        val names = rows.map(row => row.name -> row.figure)
        val made = Finding.of(kind, total, Some(other), names, remarks)
        made.copy(
          comments = (made.comments ++ rows.flatMap(_.comment)).distinct,
          isSmall = Finding.isSmall(rows.map(_.figure).sum, other)
        )
      }
    val takenFor = SumFindings.takenFor(total, left ++ taken, line).toVector
    of.part match
      case Part.Target =>
        val away = Option.when(taken.nonEmpty)(Remark.TakesAway(taken.map(_.name)))
        finding(FindingKind.TargetSum, left ++ taken, away.toVector ++ takenFor).toVector
      case Part.Result =>
        finding(
          FindingKind.RowsLeftOut,
          left,
          SumFindings.takenFor(total, left, line).toVector
        ).toVector ++
          finding(
            FindingKind.RowsTakenAway,
            taken,
            SumFindings.takenFor(total, taken, line).toVector ++ ofAll(taken).toVector
          )

  /** What the count knows of the rows, where that is the same of all. How many count under others
    * is of one row alone.
    */
  private def ofAll(taken: Vector[PublishedFigure]): Option[Remark] = taken.map(counted) match
    case Vector(one)                                         => one
    case each if each.forall(_.contains(Remark.NowhereElse)) => Some(Remark.NowhereElse)
    case _                                                   => None

  /** Whether a sum of people lacks only what its parts lack, which is found there. */
  private def isInherited(
      total: PublishedFigure,
      line: Vector[PublishedFigure],
      direction: String
  ): Boolean =
    val rows = of.rowsOf(direction)
    def lacking(metric: String): Option[Long] =
      line
        .find(_.metric == metric)
        .map(sum => rows.filter(_.metric == metric).map(_.figure).sum - sum.figure)
    val inParts = PeopleFindings.PartsOf.get(total.metric).map(_.map(lacking))
    total.sum.isEmpty && inParts.exists(parts =>
      parts.forall(_.isDefined) && lacking(total.metric).contains(parts.flatten.sum)
    )

private[published] object SumFindings:

  /** Whether the formula names nothing but `rows`, names as compared. */
  def takesOnly(sum: PublishedSum, rows: Set[String]): Boolean =
    (sum.rows ++ sum.without).forall(name => rows(PublishedPart.key(name)))

  /** What the formula takes of the figures of its rows, before its coefficient. */
  def taken(sum: PublishedSum, rows: Vector[PublishedFigure]): Long =
    def times(names: Vector[String], row: PublishedFigure) =
      names.count(PublishedPart.key(_) == PublishedPart.key(row.name))
    rows.map(row => row.figure * (times(sum.rows, row) - times(sum.without, row))).sum

  /** What the formula makes of a sum, rounded as [[Year]] does it. */
  def scaled(sum: PublishedSum, n: Long): Long =
    Year.times(n, sum.times.getOrElse(BigDecimal(1)), sum.roundedTo.getOrElse(1))

  /** Whether the total is what its formula makes of `n`. One that rounds nothing is shown in whole
    * numbers, either of the two next to it.
    */
  def isMade(total: PublishedFigure, sum: PublishedSum, n: Long): Boolean =
    if sum.roundedTo.isDefined then scaled(sum, n) == total.figure
    else (sum.times.getOrElse(BigDecimal(1)) * n - total.figure).abs < 1

  /** The formula of a total that takes the sum of the direction's rows alone. */
  def preliminary(total: PublishedFigure): Option[PublishedSum] = total.sum.filter(sum =>
    sum.without.isEmpty && sum.rows.size == 1 && sum.rows.forall(SheetLine.isPreliminary)
  )

  /** The other totals of the `line` that do take all of the `rows`. */
  private def takenFor(
      total: PublishedFigure,
      rows: Vector[PublishedFigure],
      line: Vector[PublishedFigure]
  ): Option[Remark] =
    val names = rows.map(row => PublishedPart.key(row.name)).toSet
    def takes(sum: PublishedSum) =
      names.subsetOf(sum.rows.map(PublishedPart.key).toSet -- sum.without.map(PublishedPart.key))
    val others = line.filter(of => of.metric != total.metric && of.sum.exists(takes)).map(_.metric)
    Option.when(others.nonEmpty)(Remark.TakenFor(others))
