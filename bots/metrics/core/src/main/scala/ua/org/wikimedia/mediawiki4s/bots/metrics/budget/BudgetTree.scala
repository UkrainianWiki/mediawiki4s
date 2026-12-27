package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.bots.metrics.published.PublishedText

/** The lines of a section, each with what it stands under, and what of their places is told. */
private[budget] final case class PlacedLines(lines: Vector[ReadLine], told: Vector[String])

/** Finds what each line stands under. The workbook's own sums decide: a line stands under the one
  * whose formula takes it, whatever its number. One that no formula takes stands under its expense
  * type, else under the line that its number names, else under the heading above it. A total among
  * the lines that takes all that a heading without a sum has is this heading's sum, and no line of
  * its own.
  *
  * `rows` are those of the section without its own total, and `total` the rows that this one takes.
  */
private[budget] final class BudgetTree private (rows: Vector[BudgetRow], total: Set[Int]):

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

  private val byRow: Map[Int, Int] = lines.map(of => row(of).row -> of).toMap

  private val byType: Map[String, Int] =
    nodes.indices.filter(nodes(_).isType).flatMap(of => types.get(row(of).row).map(_ -> of)).toMap

  private val byNumber: Map[Vector[String], Vector[Int]] =
    lines
      .flatMap(of => row(of).number.map(_.parts -> of))
      .groupMap { case (parts, _) => parts } { case (_, of) => of }

  private val written: Map[Int, Set[Int]] =
    lines
      .map(of => of -> row(of).takes.flatMap(byRow.get))
      .filter { case (_, of) =>
        of.nonEmpty
      }
      .toMap

  private val totalled: Set[Int] = total.flatMap(byRow.get)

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

  /** The heading above each line, up to the next heading, total or sum of others. */
  private val headed: Map[Int, Int] =
    lines
      .foldLeft(Headed(None, Map.empty)) { (before, of) =>
        if row(of).isAlone && !row(of).isTotal then before.copy(heading = Some(of))
        else if row(of).isTotal || written.contains(of) then before.copy(heading = None)
        else
          // Two numbers would tell it themselves.
          val own = before.heading
            .filterNot(above => row(above).number.isDefined && row(of).number.isDefined)
          before.copy(found = before.found ++ own.map(of -> _))
      }
      .found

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
    val at = lines.indexOf(total)
    val found = Vector(lines.take(at).reverse, lines.drop(at + 1)).flatMap { beside =>
      val run = beside
        .takeWhile(of => !row(of).isTotal && !row(of).isAlone)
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

  /** The totals that are the sum of a heading, each with this heading. */
  private val merged: Map[Int, Int] = byFormula.collect {
    case Taken(by, of) if row(by).isTotal && of.sizeIs == 1 && of.forall(!hasSum(_)) =>
      by -> of.head
  }.toMap

  private val placed: Map[Int, Int] =
    val sums =
      byFormula.filterNot(of => merged.contains(of.by)).flatMap(of => of.lines.map(_ -> of.by))
    val all = natural ++ sums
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
    val sumsOf = merged.map { case (total, heading) => heading -> row(total) }
    val shown =
      nodes.indices.toVector.filterNot(merged.contains).filter(of => !isType(of) || above(of))
    PlacedLines(
      shown.map(of => line(of, parents.get(of).map(row(_).at), sumsOf.get(of))),
      told.map((of, why) => s"${rowsOf(of.map(row(_).at))}: $why")
    )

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
        else if own.name.nonEmpty then own.name
        else own.typed.orElse(own.number.map(_.written)).getOrElse(""),
      budgeted = sums.flatMap(_.budgeted.sum),
      spent = sums.flatMap(_.spent.sum),
      note = Some(notes.mkString("; ")).filter(_.nonEmpty)
    )

  /** What is told of some lines, those first. */
  private def told: Vector[(Vector[Int], String)] =
    def isPlaced(of: Int): Boolean = totalled(of) || takers(of).nonEmpty
    val repeated = byNumber.values.toVector
      .filter(of => of.sizeIs > 1 && !of.forall(isPlaced))
      .sortBy(_.min)
      .map(_ -> "one number of several lines, so what stands under what is not certain")
    val several = lines.filter(takers(_).sizeIs > 1)
    val unknown = totals.filterNot(takes.contains)
    val untaken = lines.filter(of =>
      row(of).hasSum && !takes.contains(of) && !isPlaced(of) && !natural.get(of).exists(hasSum) &&
        (totalled.nonEmpty || isLeftOut(of))
    )
    repeated ++ Vector(
      several -> "taken by several sums, so what it stands under is not certain",
      unknown -> "a total of which it is not known what it adds up",
      untaken -> "not taken by any sum of the sheet",
      cut -> "a sum that takes itself in a circle"
    ).filter { case (of, _) => of.nonEmpty }

private[budget] object BudgetTree:

  def of(rows: Vector[BudgetRow], total: Set[Int]): PlacedLines = BudgetTree(rows, total).result

  /** Some rows as a person is told of them. */
  def rowsOf(rows: Vector[Int]): String =
    s"${if rows.sizeIs == 1 then "row" else "rows"} ${rows.sorted.mkString(", ")}"

  private val Penny = BigDecimal("0.01")

  /** A line, or the expense type that the row names first. */
  private final case class Node(row: BudgetRow, isType: Boolean)

  private final case class Headed(heading: Option[Int], found: Map[Int, Int])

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
