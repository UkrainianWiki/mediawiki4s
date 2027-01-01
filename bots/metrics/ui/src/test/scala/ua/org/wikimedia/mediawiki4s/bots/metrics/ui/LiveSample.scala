package ua.org.wikimedia.mediawiki4s.bots.metrics.ui

import java.time.{Instant, LocalDate, YearMonth}

import ua.org.wikimedia.mediawiki4s.bots.metrics.input.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.*
import ua.org.wikimedia.mediawiki4s.bots.metrics.{Example, YearSoFar}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion

/** The report of the count that `run-counting` tells of, whose photos alone are counted, made by
  * the code that makes every report.
  */
object LiveSample extends YearSoFar:

  private val OfPhotos =
    val photos = Contest.copy(id = "photos", name = "Example photos")
    count(photos, accounts(1 to 100*), accounts(1 to 40*), Map(Metric.Organisers -> 3L))
      .copy(files = this.photos(400), decisionsApplied = 2)

  /** Those still to be counted, of which none is asked for organisers. */
  private val Later =
    def later(id: String, programme: String)(rows: (String, Reading)*) =
      val sources = Example.activity(rows*).sources
      named(id, programme).copy(name = s"Example $id", sources = sources)
    Vector(
      later("contest", "contests")(
        Example.Wikipedia -> Reading.Template("Example contest", Listed.Auto),
        SignUp
      ),
      later("monuments", "contests")(Photos),
      later("training", "training")(SignUp, "" -> Reading.Typed(Metric.Editors, 15))
    )

  private val Affiliated = Affiliate(
    Vector(
      Programme("contests", "Contests", "content", 1, Some("Contests and campaigns")),
      Programme("training", "Training", "content", 1, None)
    ),
    Vector(Content.copy(people = 1)),
    Vector(
      Target(2025, TargetMetric.Counted(Metric.Participants), None, 200, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.Files), None, 300, Basis.Method),
      Target(2025, TargetMetric.Counted(Metric.NewEditors), Some("training"), 20, Basis.Exact)
    )
  )

  val Report: ReportData =
    val soFar = counted(OfPhotos).copy(
      failed = Later.map(_ -> Failure.Waiting),
      countedOn = Instant.parse("2025-06-01T12:00:00Z"),
      oldestAnswer = Some(Instant.parse("2025-05-31T12:00:00Z")),
      history = Some(HistoryVersion(YearMonth.of(2025, 5)))
    )
    ReportData.of(
      soFar,
      Some(yearOf(soFar, Affiliated)),
      Labels.English,
      LocalDate.of(2025, 6, 1),
      keptAnswers = true,
      historyAllowed = true,
      Map("register" -> "ab12", "zone" -> "UTC", "language" -> "en")
    )
