package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.time.ZoneOffset.UTC
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.time.{Instant, ZoneId, ZonedDateTime}
import java.util.Locale

/** The variables of the time, in the language of the page. */
private[expand] object Clock:

  /** What each gives, by its id without `current` or `local`. */
  private val Forms: Map[String, ZonedDateTime => String] =
    Map(
      "year" -> written("uuuu"),
      "month" -> written("MM"),
      "month1" -> written("M"),
      "day" -> written("d"),
      "day2" -> written("dd"),
      "hour" -> written("HH"),
      "timestamp" -> written("uuuuMMddHHmmss"),
      "dow" -> (time => (time.getDayOfWeek.getValue % DaysOfWeek).toString),
      "week" -> (time => time.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR).toString)
    )

  private val DaysOfWeek = 7

  private def written(form: String): ZonedDateTime => String =
    val formatter = DateTimeFormatter.ofPattern(form, Locale.ROOT)
    _.format(formatter)

  /** Those that are no numbers of the language. */
  private val Plain = "timestamp"

  /** Those that MediaWiki writes as numbers that may have groups. */
  private val Grouped = Set("dow", "week")

  val Variables: Map[String, Run => String] =
    val numbers = Forms.map((id, form) =>
      id -> ((run: Run, time: ZonedDateTime) =>
        val text = form(time)
        if id == Plain then text
        else if Grouped(id) then run.numbers.written(text)
        else run.numbers.ungrouped(text)
      )
    )
    val all = numbers + ("time" -> ((run: Run, time: ZonedDateTime) =>
      run.times.written(run.language.time.formats("time"), time, run.language)
    ))
    all.flatMap: (id, text) =>
      Map(
        s"current$id" -> variable(s"current$id", _ => UTC, text),
        s"local$id" -> variable(s"local$id", _.site.zone, text)
      )

  private def variable(
      name: String,
      zone: Run => ZoneId,
      text: (Run, ZonedDateTime) => String
  ): Run => String =
    run =>
      if !hasFourDigits(run.now) then throw Unsupported(Problem.Kind.NoVariable(name))
      else text(run, run.now.atZone(zone(run)))

  /** Whether the year of `time` is written with four digits, in any time zone. Of a time beyond
    * that nothing is written.
    */
  def hasFourDigits(time: Instant): Boolean = time.isAfter(First) && time.isBefore(Last)

  private val First = Instant.parse("0001-01-02T00:00:00Z")
  private val Last = Instant.parse("9999-12-31T00:00:00Z")
