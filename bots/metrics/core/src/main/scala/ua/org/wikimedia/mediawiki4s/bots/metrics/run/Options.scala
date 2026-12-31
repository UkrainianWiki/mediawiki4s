package ua.org.wikimedia.mediawiki4s.bots.metrics.run

import java.nio.file.Path
import java.time.{ZoneId, ZoneOffset}

import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.HistoryChoice

/** The affiliate's targets, those of every year in one `file`. `of` is the year whose targets a
  * count is compared with when a person chose one; without it they are the counted year's own, and
  * none when it has none: another year's are never used by themselves.
  */
final case class TargetsFile(file: Path, of: Option[Int])

/** The affiliate's files: its programmes, its directions and, where it has any, its targets. */
final case class AffiliateFiles(programmes: Path, directions: Path, targets: Option[TargetsFile])

/** What a run counts and where it writes. `year` picks the activities, by the rule `year` for one
  * across the new year, `zone` is the one their days are in, when it was given, and `out` is the
  * report's folder. Answers are kept in `cache`, for a day or, with `keep`, for good, and there
  * too, for good, the edits picked from the history files. The year as a whole is reported, in the
  * language of `labels`, only when the affiliate's files are given. `history` tells which edit
  * history files the edits are read from, and `replicas` whether the wikis' replicas may be read
  * where they can be reached.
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
    keep: Boolean,
    affiliate: Option[AffiliateFiles],
    labels: Messages,
    history: HistoryChoice,
    replicas: Boolean
):

  /** The time zone of the register's days: the one given, else UTC. */
  def days: ZoneId = zone.getOrElse(ZoneOffset.UTC)
