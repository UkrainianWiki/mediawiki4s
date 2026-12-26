package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant
import java.time.ZoneOffset.UTC
import java.time.format.DateTimeFormatter
import java.util.Locale

import ua.org.wikimedia.mediawiki4s.pageviews.DumpSpan

/** Months, days and times as a run's lines tell them. */
private[popular] object Spans:
  private val Month = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
  private val Day = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)
  private val Minute = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)

  /** `November 2026` or `7 December 2026`. */
  def text(span: DumpSpan): String = span match
    case DumpSpan.Month(month) => month.format(Month)
    case DumpSpan.Day(day)     => day.format(Day)

  /** `30 November 2026, 00:00 UTC`. */
  def text(time: Instant): String = time.atOffset(UTC).format(Minute)

  /** `fetching the page views of 11 months and 1 day`. */
  def fetching(spans: Vector[DumpSpan]): String =
    val (months, days) = spans.partition {
      case DumpSpan.Month(_) => true
      case DumpSpan.Day(_)   => false
    }
    val counted = Vector(counting(months.size, "month"), counting(days.size, "day")).flatten
    s"fetching the page views of ${counted.mkString(" and ")}"

  private def counting(count: Int, unit: String): Option[String] =
    Option.when(count > 0)(s"${count.toString} $unit${if count == 1 then "" else "s"}")
