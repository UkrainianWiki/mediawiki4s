package ua.org.wikimedia.mediawiki4s.bots.metrics.budget.spending

import scala.annotation.tailrec

/** Which tables stand in the place of which: by the name of each those that it `replaces`. */
final class Replacing(replaces: Map[String, Set[String]]):

  /** Whether another table stands in the place of the one of this `name`, also by way of a third,
    * and is not itself said to be replaced by it.
    */
  def isReplaced(name: String): Boolean =
    val replacedByIt = replacedBy(name)
    replacedBy.exists((other, of) => other != name && of(name) && !replacedByIt(other))

  /** The tables that are left out now, and would be counted if the one of this `name` were taken
    * away, by their names in order.
    */
  def countAgain(name: String): Vector[String] =
    val without = Replacing((replaces - name).map((other, of) => other -> (of - name)))
    replaces.keys
      .filter(of => of != name && isReplaced(of) && !without.isReplaced(of))
      .toVector
      .sorted

  private lazy val replacedBy: Map[String, Set[String]] =
    @tailrec def all(found: Set[String]): Set[String] =
      val more = found ++ found.flatMap(replaces.getOrElse(_, Set.empty))
      if more == found then found else all(more)
    replaces.map((name, of) => name -> all(of))

object Replacing:

  def of(tables: Vector[TableOfExpenses]): Replacing =
    Replacing(tables.map(table => table.name -> table.replaces).toMap)
