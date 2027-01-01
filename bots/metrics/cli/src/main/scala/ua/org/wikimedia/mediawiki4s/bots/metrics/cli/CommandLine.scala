package ua.org.wikimedia.mediawiki4s.bots.metrics.cli

import java.nio.file.Path
import java.time.ZoneId

import scala.util.Try

import cats.data.Validated
import cats.syntax.all.*
import com.monovore.decline.{Command, Help, Opts}
import ua.org.wikimedia.mediawiki4s.bots.Messages
import ua.org.wikimedia.mediawiki4s.bots.metrics.reads.HistoryChoice
import ua.org.wikimedia.mediawiki4s.bots.metrics.report.Labels
import ua.org.wikimedia.mediawiki4s.bots.metrics.run.{AffiliateFiles, Options, TargetsFile}
import ua.org.wikimedia.mediawiki4s.dumps.history.HistoryVersion

/** What a line asks for. */
enum Invocation:
  /** A count of `options`, whose report is written. */
  case Count(options: Options)

  /** The local page of the project in `folder` (`metrics ui`), opened in the browser unless
    * `--no-browser` is given.
    */
  case Ui(folder: Path, browser: Boolean)

/** The command line: the arguments read into an [[Invocation]]. */
object CommandLine:
  private val Name = "metrics"
  private val Header = "Counts a year's activities from the register that staff keep."
  private val UiWord = "ui"
  private val FourDigits = 1000 to 9999

  /** Why there are no options: the help was asked for, or the command line is wrong. */
  final case class Stop(text: String, helpWanted: Boolean)

  /** What `args` ask for, or what to show instead: `ui` is the local page, any other line a count,
    * which is read by the count's command alone, so that its errors and usage are the count's. The
    * help asked for on a line with nothing wrong names both.
    */
  def parse(args: Seq[String], defaultCache: Path): Either[Stop, Invocation] =
    val count = options(defaultCache).map(Invocation.Count(_))
    val whole = Command(Name, Header)(ui.orElse(count))
    def stop(help: Help) = Stop(help.toString, help.errors.isEmpty)
    if args.headOption.contains(UiWord) then whole.parse(args, Map.empty).left.map(stop)
    else
      Command(Name, Header)(count)
        .parse(args, Map.empty)
        .left
        .map(help => stop(if help.errors.isEmpty then Help.fromCommand(whole) else help))

  private val ui: Opts[Invocation] =
    Opts.subcommand(
      UiWord,
      "open the page of a project, a folder with its register: check its files and count a year"
    )(
      (
        Opts.argument[Path]("folder").withDefault(Path.of(".")),
        Opts
          .flag(
            "no-browser",
            "for a program that shows the page itself: open no browser, print the address alone " +
              "on the standard output and stop when the standard input closes"
          )
          .orTrue
      ).mapN(Invocation.Ui(_, _))
    )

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
      history,
      Opts
        .flag("no-replicas", "ask the wikis' API alone, not their replicas on Toolforge")
        .orTrue
    ).mapN(Options.apply)

  /** The affiliate's files, all that the year as a whole needs; none of them, or not a part. */
  private def affiliate: Opts[Option[AffiliateFiles]] =
    (
      Opts.option[Path]("programmes", "the affiliate's programmes, to report the year").orNone,
      Opts.option[Path]("directions", "the directions of the programmes").orNone,
      Opts.option[Path]("targets", "the targets, each with its year").orNone,
      targetsOf
    ).tupled.mapValidated {
      case (_, _, None, Some(_)) => "--targets-of chooses a year of --targets: give both".invalidNel
      case (Some(programmes), Some(directions), targets, of) =>
        Some(AffiliateFiles(programmes, directions, targets.map(TargetsFile(_, of)))).validNel
      case (None, None, None, None) => None.validNel
      case _                        =>
        "--programmes and --directions go together, and --targets with them".invalidNel
    }

  private def targetsOf: Opts[Option[Int]] =
    Opts
      .option[Int](
        "targets-of",
        "compare with the targets of this year; without it with those of --year, and with none " +
          "when it has none",
        metavar = "yyyy"
      )
      .validate("--targets-of is a year of four digits")(FourDigits.contains)
      .orNone

  private def history: Opts[HistoryChoice] =
    val off = Opts
      .flag("no-history", "ask the wikis for every edit, not Wikimedia's edit history files")
      .orFalse
    val version = Opts
      .option[String](
        "history-version",
        "the version of the edit history files, as 2026-11; the newest without it. Those " +
          "downloaded are kept in mediawiki4s/dumps of the user's cache folder",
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
