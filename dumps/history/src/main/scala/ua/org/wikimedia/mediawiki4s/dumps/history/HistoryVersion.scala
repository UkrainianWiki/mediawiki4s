package ua.org.wikimedia.mediawiki4s.dumps.history

import java.time.{Instant, YearMonth, ZoneOffset}

import scala.util.Try

/** A version of the edit history files: the whole set, made anew every month and named by the month
  * before, the last one it covers.
  */
final case class HistoryVersion(month: YearMonth):

  /** The version as the site names it: `2026-11`. */
  def text: String = month.toString

  /** The end of what the version covers, not covered itself: the first instant after its month, in
    * UTC. A wiki's newest file may hold a few edits made after it, before the file was: not all of
    * that time.
    */
  def until: Instant = month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant

object HistoryVersion:

  /** The version `text` names; `None` for anything but a year and a month (`2026-11`). */
  def parse(text: String): Option[HistoryVersion] = monthOf(text).map(HistoryVersion(_))

  /** `text` as a month, written with four digits and two. */
  private[history] def monthOf(text: String): Option[YearMonth] =
    if text.matches("[0-9]{4}-[0-9]{2}") then Try(YearMonth.parse(text)).toOption else None

  /** `versions`, each once, the newest first. */
  private[history] def newestFirst(versions: Vector[HistoryVersion]): Vector[HistoryVersion] =
    versions.distinct.sortBy(_.month)(using Ordering[YearMonth].reverse)
