package ua.org.wikimedia.mediawiki4s.pageviews

import java.time.format.DateTimeFormatter
import java.time.{LocalDate, YearMonth}

import scala.annotation.tailrec

/** What one dump file covers: a calendar month or a day (UTC). */
enum DumpSpan:
  case Month(month: YearMonth)
  case Day(day: LocalDate)

object DumpSpan:

  /** The fewest files that cover `from` to `to`, both included: whole months where they fit, single
    * days elsewhere, in order. Empty when `from` is after `to`.
    */
  def covering(from: LocalDate, to: LocalDate): Vector[DumpSpan] =
    @tailrec
    def go(next: LocalDate, done: Vector[DumpSpan]): Vector[DumpSpan] =
      val month = YearMonth.from(next)
      if next.isAfter(to) then done
      else if next == month.atDay(1) && !month.atEndOfMonth.isAfter(to) then
        go(month.plusMonths(1).atDay(1), done :+ Month(month))
      else go(next.plusDays(1), done :+ Day(next))
    go(from, Vector.empty)

/** A file of the `pageview_complete` dumps. `agent` is one of [[Agent.InDumps]].
  * https://dumps.wikimedia.org/other/pageview_complete/readme.html
  */
final case class DumpFile(span: DumpSpan, agent: Agent):
  require(Agent.InDumps(agent), s"the dumps have no ${agent.wire} files")

  /** The name without its extension: `pageviews-202512-user` or `pageviews-20251231-user`. */
  def stem: String =
    val date = span match
      case DumpSpan.Month(month) => month.format(DumpFile.MonthDigits)
      case DumpSpan.Day(day)     => day.format(DumpFile.DayDigits)
    s"pageviews-$date-${agent.wire}"

  /** `pageviews-202512-user.bz2` or `pageviews-20251231-user.bz2`. */
  def name: String = stem + DumpFile.Extension

  /** The path under the dumps' folder. */
  def path: String = span match
    case DumpSpan.Month(month) => s"monthly/${month.getYear}/$month/$name"
    case DumpSpan.Day(day)     => s"${day.getYear}/${YearMonth.from(day)}/$name"

object DumpFile:
  /** The first whole month counted by the current definition of a page view. */
  val Earliest: LocalDate = LocalDate.of(2015, 7, 1)

  /** The files are compressed with bzip2. */
  val Extension: String = ".bz2"

  private val MonthDigits = DateTimeFormatter.ofPattern("yyyyMM")
  private val DayDigits = DateTimeFormatter.ofPattern("yyyyMMdd")
