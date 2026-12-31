package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.statement

import scala.jdk.CollectionConverters.*
import scala.math.Ordering.Implicits.infixOrderingOps

/** Finds what parts the cells of a `.csv` file: what a person `told`, or else the separator that
  * parts the row of the headings, which has none of the commas of the texts and amounts below. That
  * row is known by the `names` of the columns chosen, by the words in it, or by the `head` that a
  * person told.
  */
private[budget] final class ExpenseParting(
    told: Option[Separator],
    head: Option[HeadRow],
    names: Vector[String]
):

  import ExpenseParting.*

  /** `None` where two part the `text` alike. */
  def separator(text: String): Option[Separator] = told.orElse {
    val headAt = head.collect { case HeadRow.At(row) => row }
    val first = text.lines.iterator.asScala.take(headAt.fold(Looked)(_.max(Looked))).toVector
    val parted = Separator.values.toVector.map(by => by -> partedBy(first, by.sign, headAt))
    parted
      .collectFirst {
        case (by, one) if parted.forall((other, of) => other == by || one.isSurerThan(of)) => by
      }
      .orElse {
        // A table of one column has none of them.
        Option.when(parted.forall((_, of) => of.rows == 0))(Separator.Semicolon)
      }
  }

  private def partedBy(first: Vector[String], by: Char, headAt: Option[Int]): Parted =
    val rows = ExpenseRecords
      .quoted(first.mkString("\n"), by)
      .getOrElse(ExpenseRecords.plain(first.iterator, by))
    val common = ExpenseRecords.commonWidth(rows)
    val told = headAt.flatMap(at => rows.lift(at - 1))
    val lines = told.fold(rows.take(ExpenseHead.MostAbove))(Vector(_)).map(ExpenseLine.of(1, _))
    Parted(
      HeadParted(
        lines.map(ExpenseHead.count(_, names)).maxOption.getOrElse(0),
        lines.map(ExpenseHead.words).maxOption.filter(_ >= ExpenseHead.FewestWords).getOrElse(0),
        isParted = told.exists(_.sizeIs > 1),
        isAsMost = told.exists(row => common.rows > 0 && row.sizeIs == common.width)
      ),
      common.rows,
      rows.count(_.sizeIs > 1)
    )

private[budget] object ExpenseParting:

  /** The rows by which a separator is chosen. */
  private val Looked = 200

  /** What a separator makes of the headings: how many of the columns chosen and how many words for
    * columns stand in one row, and whether the row told is parted, and as most others are.
    */
  private final case class HeadParted(
      names: Int,
      words: Int,
      isParted: Boolean,
      isAsMost: Boolean
  )

  private given Ordering[HeadParted] =
    Ordering.by(of => (of.names, of.words, of.isParted, of.isAsMost))

  /** `even` is how many rows have the same number of cells, and `rows` how many have several. */
  private final case class Parted(head: HeadParted, even: Int, rows: Int):

    /** By the headings; else by more rows of one width and more rows parted at all, since commas
      * may stand as evenly in the texts and amounts, but not in the row of the headings too.
      */
    def isSurerThan(other: Parted): Boolean =
      if head equiv other.head then even > other.even && rows > other.rows else head > other.head
