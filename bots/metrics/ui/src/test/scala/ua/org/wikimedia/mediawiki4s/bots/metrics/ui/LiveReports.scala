package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.Instant

import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*

/** Made-up reports of a count that runs. */
trait LiveReports:

  protected val Now: Instant = Instant.parse("2025-06-01T12:00:00Z")

  /** A report that says how many activities it has by its rules, and whom it skipped. */
  protected def report(done: Int, skipped: Set[String]): ReportData = ReportData(
    ReportData.Format,
    2025,
    Now,
    None,
    false,
    false,
    Completeness.CountAgain,
    false,
    None,
    Map.empty,
    Vector.empty,
    skipped.toVector.sorted.map(NotCountedData(_, "", None, None)),
    Vector.empty,
    Vector.empty,
    Vector.empty,
    Vector(RuleData("", "done", done.toString, true)),
    None
  )

  protected def soFar(done: Int)(make: Set[String] => ReportData): CountSoFar =
    CountSoFar(done, make, Vector.empty)
