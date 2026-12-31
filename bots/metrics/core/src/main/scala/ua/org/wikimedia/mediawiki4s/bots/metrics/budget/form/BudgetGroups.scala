package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form

/** The groups of a table's lines that each end with a total, by the headings above their lines. */
private[budget] object BudgetGroups:

  /** The headings that are over several groups and are no line of any, and the other rows. Such is
    * one right above a heading with a whole number, when it has none itself, and the first of the
    * first group's headings where a later group has fewer of them.
    */
  def withoutOver(rows: Vector[BudgetRow]): (Vector[BudgetRow], Vector[BudgetRow]) =
    val aboveNumbers = rows
      .zip(rows.drop(1))
      .collect {
        case (above, next)
            if isHeading(above) && isHeading(next) && above.number.isEmpty &&
              next.number.exists(_.isWhole) =>
          above.row
      }
      .toSet
    val others = rows.filterNot(row => aboveNumbers(row.row))
    // The titles of tables tell their groups themselves.
    val groups = of(others.takeWhile(!_.isTitle)).filter(_.hasSum)
    val first = groups.headOption
      .filter(group => groups.drop(1).exists(of => isFewer(of.headings, group.headings)))
      .flatMap(_.headings.headOption)
      .map(_.row)
    rows.partition(row => aboveNumbers(row.row) || first.contains(row.row))

  /** Whether a total is that of an outer heading, and not of the last `heading` in it alone. */
  def isEnded(outer: BudgetRow, heading: Option[BudgetRow], total: BudgetRow): Boolean =
    val name = BudgetWords.bare(total.name)
    BudgetWords.isOverall(name) || name.contains(BudgetWords.bare(outer.name)) ||
    heading.exists(of => total.takes.exists(part => part > outer.row && part < of.row))

  private def isHeading(row: BudgetRow): Boolean = row.isAlone && !row.isTotal && !row.isTitle

  /** One heading at least, and fewer than the others. */
  private def isFewer(some: Vector[BudgetRow], others: Vector[BudgetRow]): Boolean =
    some.nonEmpty && some.sizeIs < others.size

  /** `headings` are those above its first line, and `last` the nearest one above the next row. */
  private final case class Group(
      headings: Vector[BudgetRow],
      last: Option[BudgetRow],
      hasLines: Boolean,
      hasSum: Boolean
  ):

    def having(row: BudgetRow): Group =
      if !isHeading(row) then copy(hasLines = true, hasSum = hasSum || row.hasSum)
      else copy(headings = if hasLines then headings else headings :+ row, last = Some(row))

    def isEndedBy(row: BudgetRow): Boolean = row.isTotal && (headings match
      case outer +: _ +: _ => isEnded(outer, last, row)
      case _               => true)

  private val Empty = Group(Vector.empty, None, hasLines = false, hasSum = false)

  private def of(rows: Vector[BudgetRow]): Vector[Group] =
    rows.foldLeft(Vector(Empty)) { (before, row) =>
      val group = before.last
      if group.isEndedBy(row) then before :+ Empty else before.init :+ group.having(row)
    }
