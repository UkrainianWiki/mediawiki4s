package ua.org.wikimedia.mediawiki4s.bots.popular.publish

/** What an edit of a page would change, as lines a person reads before it is made. */
object PageDiff:

  /** The unchanged lines shown before and after a change. */
  private val Context = 2

  private val Same = "  "
  private val Removed = "- "
  private val Added = "+ "

  /** The change from `before` (`None`: there is no page yet) to `after`: one block from the first
    * line that differs to the last, the removed lines (`- `) before the added ones (`+ `), with up
    * to two unchanged lines (marked by two spaces, `  `) on each side; nothing when no line
    * differs. Line ends are not compared, as the wiki normalises them.
    */
  def lines(before: Option[String], after: String): Vector[String] =
    val old = before.fold(Vector.empty[String])(_.linesIterator.toVector)
    val fresh = after.linesIterator.toVector
    val start = common(old, fresh)
    val end = common(old.drop(start).reverse, fresh.drop(start).reverse)
    val removed = old.slice(start, old.size - end)
    val added = fresh.slice(start, fresh.size - end)
    if removed.isEmpty && added.isEmpty then Vector.empty
    else
      fresh.take(start).takeRight(Context).map(Same + _) ++
        removed.map(Removed + _) ++
        added.map(Added + _) ++
        fresh.takeRight(end).take(Context).map(Same + _)

  /** How many lines the two start with alike. */
  private def common(one: Vector[String], other: Vector[String]): Int =
    one.zip(other).takeWhile(_ == _).size
