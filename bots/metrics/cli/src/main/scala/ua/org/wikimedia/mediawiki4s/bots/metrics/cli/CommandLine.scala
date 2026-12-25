package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.Path
import java.time.ZoneId

import scala.util.Try

import cats.data.Validated
import cats.syntax.all.*
import com.monovore.decline.{Command, Opts}
import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.{AffiliateFiles, HistoryChoice, Labels, Options}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion

/** The command line: the arguments read into the [[Options]] of a run. */
object CommandLine:
  private val Name = "metrics"
  private val Header = "Counts a year's activities from the register that staff keep."
  private val FourDigits = 1000 to 9999

  /** Why there are no options: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** The options that `args` ask for, or what to show instead. */
  def parse(args: Seq[String], defaultCache: Path): Either[Stop, Options] =
    Command(Name, Header)(options(defaultCache))
      .parse(args, Map.empty)
      .left
      .map(help => Stop(help.toString, help.errors.isEmpty))

  private def options(defaultCache: Path): Opts[Options] =
    val year = Opts
      .option[Int](
        "year",
        "count the activities of this year; the rule year is for one across the new year",
        metavar = "yyyy"
      )
      .validate("--year is a year of four digits")(FourDigits.contains)
    val zone = Opts
      .option[String](
        "zone",
        "the time zone of the register's days, as Europe/Paris; UTC without it",
        metavar = "zone"
      )
      .mapValidated(text =>
        Validated
          .fromOption(
            Try(ZoneId.of(text)).toOption,
            "--zone is a time zone's name, as Europe/Paris or +02:00"
          )
          .toValidatedNel
      )
      .orNone
    (
      year,
      Opts.option[Path]("register", "the register of activities (TSV)"),
      Opts.option[Path]("rules", "who counts, where it differs from the built-in rules").orNone,
      Opts.option[Path]("decisions", "a differences.tsv with what a person decided").orNone,
      Opts.option[Path]("not-people", "names that are not people, one a line").orNone,
      zone,
      Opts.option[Path]("out", "the folder the report is written to"),
      Opts
        .option[Path](
          "cache",
          "the folder that keeps the wikis' answers and the edits picked from the files"
        )
        .withDefault(defaultCache),
      Opts.flag("keep", "reuse kept answers however old they are").orFalse,
      affiliate,
      language,
      history
    ).mapN(Options.apply)

  /** The affiliate's files, all that the year as a whole needs; none of them, or not a part. */
  private def affiliate: Opts[Option[AffiliateFiles]] =
    (
      Opts.option[Path]("programmes", "the affiliate's programmes, to report the year").orNone,
      Opts.option[Path]("directions", "the directions of the programmes").orNone,
      Opts.option[Path]("targets", "the year's targets").orNone
    ).tupled.mapValidated {
      case (Some(programmes), Some(directions), targets) =>
        Some(AffiliateFiles(programmes, directions, targets)).validNel
      case (None, None, None) => None.validNel
      case _                  =>
        "--programmes and --directions go together, and --targets with them".invalidNel
    }

  private def history: Opts[HistoryChoice] =
    val off = Opts
      .flag("no-history", "ask the wikis for every edit, not Wikimedia's edit history files")
      .orFalse
    val version = Opts
      .option[String](
        "history-version",
        "the version of the edit history files, as 2026-11; the newest without it. The files are " +
          "kept in mediawiki4s/history of the user's cache folder",
        metavar = "yyyy-mm"
      )
      .mapValidated(text =>
        Validated
          .fromOption(
            HistoryVersion.parse(text),
            "--history-version is a month, as 2026-11"
          )
          .toValidatedNel
      )
      .orNone
    (off, version).tupled.mapValidated {
      case (true, Some(_)) => "--no-history and --history-version do not go together".invalidNel
      case (true, None)    => HistoryChoice.Off.validNel
      case (false, Some(version)) => HistoryChoice.Of(version).validNel
      case (false, None)          => HistoryChoice.Newest.validNel
    }

  private def language: Opts[Messages] =
    Opts
      .option[String](
        "language",
        s"the language of report.wiki: ${Labels.Languages.mkString(", ")}; ${Messages.English} without it",
        metavar = "code"
      )
      .mapValidated(Labels.of(_).left.map(why => s"--language: $why").toValidatedNel)
      .withDefault(Labels.English)
