package ua.org.wikimedia.mediawiki4s.bots.metrics.published

import java.lang.management.ManagementFactory

import com.sun.management.ThreadMXBean
import ua.org.wikimedia.mediawiki4s.bots.metrics.input.{Affiliate, Direction, Programme}

/** A made-up report of many figures, and how much work something is without a clock, which a busy
  * machine would slow.
  */
object LargeTable:

  private val Directions = 5
  private val Metrics = Vector("files", "organisers", "partnerships", "pages_created:wikipedia")
  private val Tabs = Vector(Part.Result -> "2025 Results", Part.Target -> "2025 Plan")

  /** What the rows of a direction in a sheet are apart from its programmes. */
  private val OtherRows = 3

  /** `rows` programmes in each of five directions, by four metrics, in the results and the targets:
    * 40 figures for each of the `rows`, and 40 totals that lack the first programme.
    */
  def figures(rows: Int): Vector[PublishedFigure] = for
    (part, tab) <- Tabs
    direction <- (1 to Directions).toVector
    (metric, at) <- Metrics.zipWithIndex
    name = directionName(direction)
    first = (direction - 1) * (rows + OtherRows) + OtherRows
    names = (1 to rows).toVector.map(programmeName(direction, _))
    left = PublishedSum(names.drop(1), Vector.empty, None, None)
    figure = (level: Level, of: String, n: Long, row: Int, sum: Option[PublishedSum]) =>
      val place = s"$tab!${('B' + at).toChar.toString}${(first + row).toString}"
      PublishedFigure(part, level, of, Some(name), metric, n, place, None, sum)
    one <- names.zipWithIndex.map((of, row) => figure(Level.Programme, of, 100, row, None)) :+
      figure(Level.Rows, name, 100L * (rows - 1), rows, Some(left)) :+
      figure(Level.Direction, name, 100L * (rows - 1), rows + 1, Some(left))
  yield one

  def affiliate(rows: Int): Affiliate = Affiliate(
    for
      direction <- (1 to Directions).toVector
      row <- 1 to rows
    yield Programme(
      s"p${direction.toString}-${row.toString}",
      programmeName(direction, row),
      s"d${direction.toString}",
      BigDecimal(1),
      None
    ),
    (1 to Directions).toVector.map(direction =>
      Direction(
        s"d${direction.toString}",
        directionName(direction),
        BigDecimal(1),
        BigDecimal(1),
        BigDecimal(1),
        1
      )
    ),
    Vector.empty
  )

  private def directionName(direction: Int): String = s"Example direction ${direction.toString}"
  private def programmeName(direction: Int, row: Int): String =
    s"Example programme ${direction.toString}.${row.toString}"

  /** The bytes that this thread takes for `act`: nearly the same each time, on any machine. */
  def allocated(act: => Any): Long = measured(_.getCurrentThreadAllocatedBytes)(act)

  /** The nanoseconds that this thread works for `act`, without those in which it waits its turn. */
  def worked(act: => Any): Long = measured(_.getCurrentThreadCpuTime)(act)

  private def measured(by: ThreadMXBean => Long)(act: => Any): Long =
    ManagementFactory.getThreadMXBean match
      case bean: ThreadMXBean =>
        val before = by(bean)
        val _ = act
        by(bean) - before
      case _ => throw IllegalStateException("this machine does not tell the work of a thread")
