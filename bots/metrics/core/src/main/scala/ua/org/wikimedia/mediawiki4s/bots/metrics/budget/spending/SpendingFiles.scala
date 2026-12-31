package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import ua.org.wikimedia.mediawiki4s.bots.metrics.budget.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.Checked

/** What a project keeps beside the lines of its budget once it follows the money spent: five TSV
  * files that staff may edit, none of which has to be there. The `categories` are `None` without
  * their file, unlike a list from which a person took them all.
  */
final case class SpendingFiles(
    rates: Rates,
    pairs: Vector[LinePair],
    moves: Vector[Move],
    choices: Vector[PaymentChoice],
    categories: Option[Vector[Category]]
):

  /** How many payments have each category, also those that count nowhere now. */
  def paymentsByCategory: Map[CategoryKey, Int] =
    choices.flatMap(_.categories).groupMapReduce(identity)(_ => 1)(_ + _)

  /** The moves of a fund and year. */
  def movesOf(fund: String, year: Option[Int]): Vector[Move] =
    moves.filter(move => move.fund == fund && move.year == year)

  /** The pairs of a fund and year. */
  def pairsOf(fund: String, year: Option[Int]): Vector[LinePair] =
    pairs.filter(pair => pair.fund == fund && pair.year == year)

  /** The lines of a fund and year on which a person put payments, each once for a payment. */
  def chosenOf(fund: String, year: Option[Int]): Vector[LineKey] =
    choices.flatMap(
      _.parts
        .flatMap(_.line)
        .collect { case LineAt(`fund`, `year`, key) => key }
        .distinct
    )

  /** The lines of a fund and year that a move, a pair or a payment names. */
  def named(fund: String, year: Option[Int]): Set[LineKey] =
    (movesOf(fund, year).flatMap(move => Vector(move.from, move.to)) ++
      pairsOf(fund, year).map(_.key) ++ chosenOf(fund, year)).toSet

object SpendingFiles:

  val Empty: SpendingFiles =
    SpendingFiles(Rates.Empty, Vector.empty, Vector.empty, Vector.empty, None)

  /** What the files have of a `budget`, by the bytes that `held` gives of each, `None` for one that
    * is not there; or every problem of all five, which quotes no cell.
    */
  def of(
      held: BudgetFile => Checked[Option[Array[Byte]]],
      budget: Budget
  ): Checked[SpendingFiles] =
    def file[A](of: BudgetFile, none: A)(read: Array[Byte] => Checked[A]): Checked[A] =
      held(of).flatMap(_.fold(Right(none))(read))
    val rates = file(BudgetFile.LocalRates, Rates.Empty)(Rates.read)
    val pairs = file(BudgetFile.LinePairs, Vector.empty)(LinePair.read(_, budget))
    val moves = file(BudgetFile.Moves, Vector.empty)(Move.read(_, budget))
    val choices = file(BudgetFile.Payments, Vector.empty)(PaymentChoice.read(_, budget))
    val categories =
      file(BudgetFile.Categories, Option.empty[Vector[Category]])(Category.read(_).map(Some(_)))
    (rates, pairs, moves, choices, categories) match
      case (Right(of), Right(paired), Right(moved), Right(chosen), Right(listed)) =>
        Right(SpendingFiles(of, paired, moved, chosen, listed))
      case _ =>
        Left(
          Vector(rates, pairs, moves, choices, categories).flatMap(_.left.getOrElse(Vector.empty))
        )
