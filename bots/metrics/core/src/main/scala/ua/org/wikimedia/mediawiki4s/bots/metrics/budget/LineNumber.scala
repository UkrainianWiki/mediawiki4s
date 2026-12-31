package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import java.util.Locale

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.form.BudgetRow

/** The number of a budget's line: as `written`, and its `parts` as they are compared. `isSure` is
  * `false` for a whole number before a name, which may be a part of it, as in "10 workshops".
  */
private[budget] final case class LineNumber(
    written: String,
    parts: Vector[String],
    isSure: Boolean
):

  /** Whether it is `1`, and no part of another. */
  def isWhole: Boolean = parts.sizeIs == 1

private[budget] object LineNumber:

  private val Part = "(?:[0-9]{1,4}|[XxХх])"
  private val Whole = s"$Part(?:\\.$Part)*(?:(?<=\\.[0-9]{1,4})[-–][0-9]{1,4})?"
  private val Alone = s"""($Whole)[.)]?""".r
  private val Before = s"""($Whole)([.)]?)\\s+(\\S.*)""".r

  /** `1.3.2`, `1.3.2-6` for several in one, or `1.X` for what is kept apart, where the letter may
    * be a Cyrillic one.
    */
  def read(text: String): Option[LineNumber] = text match
    case Alone(number) if number.exists(_.isDigit) => Some(of(number, isSure = true))
    case _                                         => None

  /** The number that a name begins with, and the name without it; a letter alone is none. */
  def before(name: String): (Option[LineNumber], String) = name match
    case Before(number, mark, rest) if number.exists(_.isDigit) =>
      (Some(of(number, isSure = mark.nonEmpty || number.contains("."))), rest)
    case _ => (None, name)

  /** The numbers of `rows` that are ones for certain, the others put back into the names: a whole
    * number is one where another row has a part of it.
    */
  def settled(rows: Vector[BudgetRow]): Vector[BudgetRow] =
    val whole = rows.flatMap(_.number).filter(_.parts.sizeIs > 1).flatMap(_.parts.headOption).toSet
    rows.map(row =>
      row.number
        .filterNot(number => number.isSure || number.parts.exists(whole))
        .fold(row)(number => row.copy(number = None, name = s"${number.written} ${row.name}"))
    )

  private def of(number: String, isSure: Boolean): LineNumber =
    LineNumber(
      number,
      number.toLowerCase(Locale.ROOT).replace('х', 'x').split('.').toVector,
      isSure
    )
