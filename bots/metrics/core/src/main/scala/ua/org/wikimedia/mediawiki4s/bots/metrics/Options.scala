package ua.org.wikimedia.mediawiki4s.bots.metrics

import java.nio.file.Path
import java.time.{ZoneId, ZoneOffset}

/** What a run counts and where it writes. `year` picks the activities that start in it, `zone` is
  * the one their days are in, when it was given, and `out` is the report's folder. Answers are kept
  * in `cache`, for a day or, with `keep`, for good.
  */
final case class Options(
    year: Int,
    register: Path,
    rules: Option[Path],
    decisions: Option[Path],
    notPeople: Option[Path],
    zone: Option[ZoneId],
    out: Path,
    cache: Path,
    keep: Boolean
):

  /** The time zone of the register's days: the one given, else UTC. */
  def days: ZoneId = zone.getOrElse(ZoneOffset.UTC)
