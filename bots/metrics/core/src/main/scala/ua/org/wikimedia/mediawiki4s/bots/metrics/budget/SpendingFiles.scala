package ua.org.wikimedia.mediawiki4s.bots.metrics.budget

import ua.org.wikimedia.mediawiki4s.bots.metrics.Checked

/** What a project keeps beside the lines of its budget once it follows the money spent: three TSV
  * files that staff may edit, none of which has to be there.
  */
final case class SpendingFiles(rates: Rates, pairs: Vector[LinePair], moves: Vector[Move]):

  /** The moves of a fund and year. */
  def movesOf(fund: String, year: Option[Int]): Vector[Move] =
    moves.filter(move => move.fund == fund && move.year == year)

  /** The pairs of a fund and year. */
  def pairsOf(fund: String, year: Option[Int]): Vector[LinePair] =
    pairs.filter(pair => pair.fund == fund && pair.year == year)

  /** The lines of a fund and year that a move or a pair names. */
  def named(fund: String, year: Option[Int]): Set[LineKey] =
    (movesOf(fund, year).flatMap(move => Vector(move.from, move.to)) ++
      pairsOf(fund, year).map(_.key)).toSet

object SpendingFiles:

  val Empty: SpendingFiles = SpendingFiles(Rates.Empty, Vector.empty, Vector.empty)

  /** What the files have of a `budget`, by the bytes that `held` gives of each, `None` for one that
    * is not there; or every problem of all three, which quotes no cell.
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
    (rates, pairs, moves) match
      case (Right(of), Right(paired), Right(moved)) => Right(SpendingFiles(of, paired, moved))
      case _ => Left(Vector(rates, pairs, moves).flatMap(_.left.getOrElse(Vector.empty)))
