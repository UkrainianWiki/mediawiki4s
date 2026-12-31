package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.CellAmount
import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** The lines of a section, each with what it stands under, and what of their places is told.
  * `budgeted` and `spent` are what the lines under none add up to, where that is known.
  */
private[budget] final case class PlacedLines(
    lines: Vector[ReadLine],
    budgeted: Option[BigDecimal],
    spent: Option[BigDecimal],
    told: Vector[String]
):

  /** What the lines under none come to, one without a sum by those that stand under it. */
  def sum: BigDecimal =
    val under = lines.indices.groupBy(lines(_).under)
    def of(above: Option[Int]): BigDecimal = under
      .getOrElse(above, Vector.empty)
      .map(at => lines(at).budgeted.orElse(lines(at).spent).getOrElse(of(Some(at))))
      .sum
    of(None)

/** Finds what each line stands under. The workbook's own sums decide: a line stands under the one
  * whose formula takes it, whatever its number. One that no formula takes stands under its expense
  * type, else under the line that its number names, else under the heading above it. Lines that
  * every sum leaves out stand under the line right above them where they add up to this one. A
  * total among the lines that takes what a heading without a sum has is this heading's sum, and no
  * line of its own.
  *
  * `rows` are those of the section without its own `total`, which is that of the only heading too.
  */
private[budget] final class BudgetTree private (
    rows: Vector[BudgetRow],
    total: Option[BudgetRow]
):

  import BudgetTree.*

  private val types: Map[Int, String] =
    rows.zip(typesOf(rows)).flatMap { case (row, of) => of.map(row.row -> _) }.toMap

  /** The expense types, each at the row that names it first, and the lines. */
  private val nodes: Vector[Node] =
    val named = rows.filter(_.typed.isDefined).distinctBy(row => types.get(row.row))
    (named.map(Node(_, isType = true)) ++
      rows.filter(row => row.isNamed || row.hasSum).map(Node(_, isType = false)))
      .sortBy(node => (node.row.row, !node.isType))

  private val lines: Vector[Int] = nodes.indices.filterNot(nodes(_).isType).toVector

  /** Where each line stands among the lines. */
  private val place: Map[Int, Int] = lines.zipWithIndex.toMap

  private val byRow: Map[Int, Int] = lines.map(of => row(of).row -> of).toMap

  private val byType: Map[String, Int] =
    nodes.indices.filter(nodes(_).isType).flatMap(of => types.get(row(of).row).map(_ -> of)).toMap

  private val byNumber: Map[Vector[String], Vector[Int]] =
    lines
      .flatMap(of => row(of).number.map(_.parts -> of))
      .groupMap { case (parts, _) => parts } { case (_, of) => of }

  private val written: Map[Int, Set[Int]] =
    lines
      // A line that has the sum of another does not hold it.
      .filter(of => row(of).isTotal || !row(of).isCopy)
      .map(of => of -> row(of).takes.flatMap(byRow.get))
      .filter { case (_, taken) => taken.nonEmpty }
      .toMap

  private val totalled: Set[Int] = total.fold(Set.empty)(_.takes.flatMap(byRow.get))

  private def row(of: Int): BudgetRow = nodes(of).row

  /** The nearest line whose number each one's begins with, where only one has it. */
  private val numbered: Map[Int, Int] =
    val found = for
      of <- lines
      number <- row(of).number
      above <- number.parts.inits
        .drop(1)
        .flatMap(byNumber.get)
        .collectFirst { case Vector(one) => one }
    yield of -> above
    found.toMap

  private def isLeftOut(of: Int): Boolean =
    numbered.get(of).exists(above => written.get(above).exists(!_(of)))

  /** The heading above each line, up to the next heading, total or sum of lines above it. A table's
    * title is that of the headings in the table too, and so is a heading right above another one,
    * up to its total or to a heading with a whole number, which only a number could hold.
    */
  private val headed: Map[Int, Int] =
    val parts = written.view.filterKeys(!row(_).isTotal).values.flatten.toSet
    lines
      .foldLeft(Headed(None, None, Map.empty)) { (before, of) =>
        def under(above: Option[Int]): Map[Int, Int] =
          // Two numbers would tell it themselves.
          before.found ++ above
            .filterNot(above => row(above).number.isDefined && row(of).number.isDefined)
            .filterNot(_ => parts(of))
            .map(of -> _)
        if row(of).isTitle then Headed(Some(of), None, before.found)
        else if row(of).isTotal || written.get(of).exists(_.exists(_ < of)) then
          before.copy(
            title = before.title.filterNot(isEnded(_, before.heading, of)),
            heading = None
          )
        else if row(of).isAlone then
          before.heading.filter(above => place(above) + 1 == place(of)) match
            case Some(above) if !before.title.exists(row(_).isTitle) =>
              val outer = before.copy(title = Some(above), found = before.found - above)
              outer.copy(heading = Some(of), found = under(outer.title) - above)
            case _ =>
              val title = before.title.filter(above =>
                row(above).isTitle || row(above).number.isDefined || !row(of).number
                  .exists(_.isWhole)
              )
              before.copy(title = title, heading = Some(of), found = under(title))
        else before.copy(found = under(before.heading.orElse(before.title)))
      }
      .found

  /** Whether a total is that of a title with headings, and not of the last of these alone. */
  private def isEnded(title: Int, heading: Option[Int], total: Int): Boolean =
    BudgetGroups.isEnded(row(title), heading.map(row), row(total))

  /** Where a line stands by all but the formulas. */
  private val natural: Map[Int, Int] = lines.flatMap { of =>
    types
      .get(row(of).row)
      .flatMap(byType.get)
      .orElse(numbered.get(of).filterNot(_ => isLeftOut(of)))
      .orElse(headed.get(of).filterNot(_ => numbered.contains(of)))
      .map(of -> _)
  }.toMap

  private val totals: Vector[Int] = lines.filter(of => row(of).isTotal && row(of).hasSum)

  /** What each line adds up: by its formula, or for a total without one by its sum. */
  private val takes: Map[Int, Set[Int]] =
    written ++ totals.filterNot(written.contains).flatMap(of => added(of).map(of -> _))

  /** The lines right above a total, or right below it, whose sum it is, where only one of the two
    * can be.
    */
  private def added(total: Int): Option[Set[Int]] =
    val at = place(total)
    val found = Vector(lines.take(at).reverse, lines.drop(at + 1)).flatMap { beside =>
      val run = beside
        // The headings in a table have one total, that of the table.
        .takeWhile(of => !row(of).isTotal && (!row(of).isAlone || headed.contains(of)))
        // The parts of a line are in its own sum.
        .filterNot(of => natural.get(of).exists(row(_).hasSum && !isType(natural(of))))
      val sums = run.scanLeft(BigDecimal(0))((sum, of) => sum + row(of).sum.getOrElse(0)).drop(1)
      row(total).sum
        .map(own => sums.indexWhere(sum => (sum - own).abs < Penny))
        .filter(_ >= 0)
        .map(last => run.take(last + 1).toSet)
    }
    Option(found).collect { case Vector(one) => one }

  private def isType(of: Int): Boolean = nodes(of).isType

  private def hasSum(of: Int): Boolean = !isType(of) && row(of).hasSum

  /** The sums that take a line, without those that take one of the others. */
  private val takers: Map[Int, Vector[Int]] =
    val pairs = for
      by <- lines
      of <- takes.getOrElse(by, Set.empty)
    yield of -> by
    pairs
      .groupMap { case (of, _) => of } { case (_, by) => by }
      .view
      .mapValues(all => all.filterNot(by => all.exists(other => other != by && takes(by)(other))))
      .toMap
      .withDefaultValue(Vector.empty)

  /** What a sum takes, headings without a sum in place of all that they have. */
  @tailrec
  private def lifted(by: Int, taken: Set[Int]): Set[Int] =
    val headings = taken
      .flatMap(natural.get)
      .filter(of => of != by && !hasSum(of) && !taken(of) && under(of).forall(taken))
    if headings.isEmpty then taken.filterNot(natural.get(_).exists(taken))
    else lifted(by, taken ++ headings)

  private lazy val under: Map[Int, Vector[Int]] =
    natural.toVector.groupMap { case (_, above) => above } { case (of, _) => of }

  private val byFormula: Vector[Taken] = lines.filter(takes.contains).map { by =>
    Taken(by, lifted(by, takes(by).filter(takers(_) == Vector(by))))
  }

  /** The totals that are the sum of a heading, each with this heading. One called just a total is
    * that also where it leaves out some of the lines.
    */
  private val merged: Map[Int, Int] = byFormula.flatMap { case Taken(by, of) =>
    of.toVector match
      case Vector(one) if row(by).isTotal && !hasSum(one) => Some(by -> one)
      case all if BudgetWords.isOverall(row(by).name)     =>
        all.map(natural.get).distinct match
          case Vector(Some(one)) if !hasSum(one) && !isType(one) => Some(by -> one)
          case _                                                 => None
      case _ => None
  }.toMap

  /** What the total of its heading leaves out. */
  private val omitted: Set[Int] = byFormula.flatMap { case Taken(by, of) =>
    merged
      .get(by)
      .filterNot(of)
      .toVector
      .flatMap(under.getOrElse(_, Vector.empty))
      .filterNot(part => of(part) || takers(part).nonEmpty)
  }.toSet

  /** The lines with a sum that no other sum has, though the sheet has sums. */
  private val untaken: Vector[Int] = lines.filter(of =>
    row(of).hasSum && !takes.contains(of) && !isPlaced(of) && !natural.get(of).exists(hasSum) &&
      (totalled.nonEmpty || isLeftOut(of) || omitted(of))
  )

  private def isPlaced(of: Int): Boolean = totalled(of) || takers(of).nonEmpty

  /** The lines that all sums leave out, each under the line above whose sum they are together. */
  private val belonging: Map[Int, Int] =
    val left = untaken.toSet
    lines
      .foldLeft(Vector.empty[Vector[Int]]) { (before, of) =>
        if left(of) && before.nonEmpty then before.init :+ (before.last :+ of)
        else before :+ Vector(of)
      }
      .collect {
        case above +: parts
            if parts.sizeIs > 1 && isPlaced(above) && !takes.contains(above) &&
              isSumOf(above, parts) =>
          parts.map(_ -> above)
      }
      .flatten
      .toMap

  /** Whether the parts add up to a line in each sort of sums. */
  private def isSumOf(of: Int, parts: Vector[Int]): Boolean =
    def isIn(sort: BudgetRow => CellAmount): Boolean =
      val sums = parts.map(row).flatMap(sort(_).sum)
      sort(row(of)).sum
        .fold(sums.isEmpty)(own => (own - sums.sum).abs < Penny * (parts.size + 1))
    row(of).hasSum && isIn(_.budgeted) && isIn(_.spent)

  private val placed: Map[Int, Int] =
    val sums =
      byFormula.filterNot(of => merged.contains(of.by)).flatMap(of => of.lines.map(_ -> of.by))
    val all = natural -- omitted ++ sums ++ belonging
    // A heading that has the sum of a total stands where this one does.
    val moved = merged.flatMap { case (total, heading) =>
      all
        .get(total)
        .filterNot(_ => sums.exists { case (line, _) => line == heading })
        .map(heading -> _)
    }
    (all ++ moved -- merged.keys).map { case (of, by) => of -> merged.getOrElse(by, by) }

  private def isInCircle(of: Int): Boolean =
    @tailrec
    def reaches(at: Int, left: Int): Boolean = placed.get(at) match
      case Some(by) => by == of || (left > 0 && reaches(by, left - 1))
      case None     => false
    reaches(of, nodes.size)

  /** The first of each circle, where it is cut. */
  private val cut: Vector[Int] =
    nodes.indices.filter(isInCircle).foldLeft(Vector.empty[Int]) { (before, of) =>
      if before.exists(other => isAbove(other, of)) then before else before :+ of
    }

  private def isAbove(other: Int, of: Int): Boolean =
    Iterator.iterate(Option(of))(_.flatMap(placed.get)).take(nodes.size + 1).flatten.contains(other)

  private def result: PlacedLines =
    val parents = placed -- cut
    val above = parents.values.toSet
    val shown =
      nodes.indices.toVector.filterNot(merged.contains).filter(of => !isType(of) || above(of))
    val own = merged.map { case (total, heading) => heading -> row(total) }
    val sumsOf = shown.filterNot(parents.contains) match
      case Vector(one) if !isType(one) && !hasSum(one) && !own.contains(one) && above(one) =>
        own ++ total.map(one -> _)
      case _ => own
    val at = shown.zipWithIndex.toMap
    val sums = Vector(
      Sort("budgeted", _.budgeted),
      Sort("spent", _.spent)
    ).map(sort => added(shown, parents, sumsOf, sort))
    PlacedLines(
      shown.map(of => line(of, parents.get(of).map(at), sumsOf.get(of))),
      budgeted = sums.headOption.flatMap(_.top),
      spent = sums.lastOption.flatMap(_.top),
      told.map((of, why) => s"${rowsOf(of.map(row(_).at))}: $why") ++ sums.flatMap(_.told)
    )

  /** What the lines come to in one sort of sums, and the lines whose own sum is another than that
    * of those under them.
    */
  private def added(
      shown: Vector[Int],
      parents: Map[Int, Int],
      sumsOf: Map[Int, BudgetRow],
      sort: Sort
  ): Added =
    val under = shown.groupBy(parents.get)
    def of(above: Int): Vector[Int] = under.getOrElse(Some(above), Vector.empty)
    val levels = Iterator
      .iterate(under.getOrElse(None, Vector.empty))(_.flatMap(of))
      .takeWhile(_.nonEmpty)
      .toVector
    // From the lowest, so that the parts of each are known before it.
    val all = levels.reverse.flatten.foldLeft(Added(Map.empty, Vector.empty, None)) {
      (before, line) =>
        val own = sumsOf.get(line).orElse(Option.unless(isType(line))(row(line)))
        val parts = sumOf(of(line), before.known)
        val known = own.map(sort.ofRow).getOrElse(CellAmount.Blank) match
          case CellAmount.Sum(sum)   => Some(sum)
          case CellAmount.Blank      => parts
          case CellAmount.Unclear(_) => None
        val differs = for
          from <- own
          sum <- sort.ofRow(from).sum
          other <- parts
          why <- differing(sort.name, sum, other)
        yield s"row ${from.at}: $why"
        before.copy(known = before.known ++ known.map(line -> _), told = before.told ++ differs)
    }
    all.copy(top = sumOf(under.getOrElse(None, Vector.empty), all.known))

  /** The sum of lines, `None` where that of one is not known. An empty heading has nothing. */
  private def sumOf(lines: Vector[Int], known: Map[Int, BigDecimal]): Option[BigDecimal] =
    val sums = lines.flatMap(known.get)
    val isKnown =
      lines.forall(of => known.contains(of) || (isEmptyHeading(of) && !under.contains(of)))
    Option.when(sums.nonEmpty && isKnown)(sums.sum)

  private def isEmptyHeading(of: Int): Boolean =
    !isType(of) && row(of).isAlone && row(of).number.isEmpty

  private def line(of: Int, under: Option[Int], total: Option[BudgetRow]): ReadLine =
    val own = row(of)
    val sums = total.orElse(Option.unless(isType(of))(own))
    val notes = Option.unless(isType(of))(own.note).flatten ++ total.flatMap(_.note)
    ReadLine(
      at = own.at,
      under = under,
      number = own.number.filterNot(_ => isType(of)).map(_.written),
      name =
        if isType(of) then own.typed.getOrElse("")
        else if own.isTotal && types.nonEmpty && takes.contains(of) then
          BudgetWords.ofTotal(own.name)
        else if own.name.nonEmpty then own.name
        else own.typed.orElse(own.number.map(_.written)).getOrElse(""),
      budgeted = sums.flatMap(_.budgeted.sum),
      spent = sums.flatMap(_.spent.sum),
      note = Some(notes.mkString("; ")).filter(_.nonEmpty)
    )

  /** What is told of some lines, those first. */
  private def told: Vector[(Vector[Int], String)] =
    val repeated = byNumber.values.toVector
      .filter(of => of.sizeIs > 1 && !of.forall(isPlaced))
      .sortBy(_.min)
      .map(_ -> "one number of several lines, so what stands under what is not certain")
    val several = lines.filter(takers(_).sizeIs > 1)
    val unknown = totals.filterNot(takes.contains)
    repeated ++ Vector(
      several -> "taken by several sums, so what it stands under is not certain",
      unknown -> "a total of which it is not known what it adds up",
      untaken.filterNot(belonging.contains) -> "not taken by any sum of the sheet",
      cut -> "a sum that takes itself in a circle"
    ).filter { case (of, _) => of.nonEmpty }

private[budget] object BudgetTree:

  def of(rows: Vector[BudgetRow], total: Option[BudgetRow]): PlacedLines =

    val (over, own) = BudgetGroups.withoutOver(rows)
    val placed = BudgetTree(own, total).result
    val told =
      over.map(row => s"${rowsOf(Vector(row.at))}: a heading over those below it, which is no line")
    placed.copy(told = told ++ placed.told)

  /** Some rows as a person is told of them. */
  def rowsOf(rows: Vector[Int]): String =
    s"${if rows.sizeIs == 1 then "row" else "rows"} ${rows.sorted.mkString(", ")}"

  /** What a sum and that of its lines are told by, `None` where rounding explains it. */
  def differing(sort: String, sum: BigDecimal, lines: BigDecimal): Option[String] =
    Option.when((sum - lines).abs >= BudgetRows.Tolerance)(
      s"${shown(sum)} $sort, while its lines add up to ${shown(lines)}"
    )

  private def shown(sum: BigDecimal): String =
    sum.bigDecimal.stripTrailingZeros.toPlainString

  /** What is budgeted or what is spent, as a note calls it. */
  private final case class Sort(name: String, ofRow: BudgetRow => CellAmount)

  private final case class Added(
      known: Map[Int, BigDecimal],
      told: Vector[String],
      top: Option[BigDecimal]
  )

  private val Penny = BigDecimal("0.01")

  /** A line, or the expense type that the row names first. */
  private final case class Node(row: BudgetRow, isType: Boolean)

  private final case class Headed(
      title: Option[Int],
      heading: Option[Int],
      found: Map[Int, Int]
  )

  private final case class Taken(by: Int, lines: Set[Int])

  /** The type of each row, as compared. It may stand in the first of its rows alone; where rows one
    * below another name the same, each names its own.
    */
  private def typesOf(rows: Vector[BudgetRow]): Vector[Option[String]] =
    val own = rows.map(_.typed.map(PublishedText.name))
    val isInEach = own.zip(own.drop(1)).exists { case (one, next) => one.isDefined && one == next }
    rows
      .zip(own)
      .scanLeft(Option.empty[String]) { case (before, (row, name)) =>
        if row.isTotal then None
        else name.orElse(before.filter(_ => row.isTypeMerged || !isInEach))
      }
      .drop(1)
